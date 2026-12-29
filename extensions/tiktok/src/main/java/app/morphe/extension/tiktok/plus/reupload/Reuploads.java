package app.morphe.extension.tiktok.plus.reupload;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Build;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.morphe.extension.tiktok.plus.BlueTools;

/** Only read the active video surface. Never copy a Window, decor or UI bitmap. */
public final class Reuploads {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static ReuploadHistory history; // IO thread only
    private static Session active; // UI thread only
    private static FeedIds feed;

    private Reuploads() {}

    private static final class Session {
        final String account, id;
        final VideoPattern pattern;
        final WeakReference<View> source;
        boolean pending, notified, advanced, autoSkip;
        long lastAttempt = -1;

        Session(String account, String id, long duration, View source) {
            this.account = account;
            this.id = id;
            pattern = new VideoPattern(duration);
            this.source = new WeakReference<>(source);
        }
    }

    private static ReuploadHistory history(Context app) {
        if (history == null) history = new ReuploadHistory(app.getNoBackupFilesDir());
        return history;
    }

    public static void disable() { active = null; }

    public static void clear(Context c) {
        disable();
        Context app = c.getApplicationContext();
        IO.execute(() -> history(app).clear());
    }

    static boolean allowed(Activity a, View root) {
        return Build.VERSION.SDK_INT >= 26 && a != null && !a.isFinishing() && !a.isDestroyed()
                && root != null && a.getWindow() != null && root == a.getWindow().peekDecorView()
                && (a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) == 0
                && root.getLayoutParams() instanceof WindowManager.LayoutParams
                && (((WindowManager.LayoutParams) root.getLayoutParams()).flags
                    & WindowManager.LayoutParams.FLAG_SECURE) == 0
                && root.hasWindowFocus() && root.isAttachedToWindow() && root.isShown();
    }

    public static void tick(Activity a, View root, String id, long positionMs, long durationMs, boolean autoSkip) {
        if (a == null || a.getWindow() == null || root != a.getWindow().peekDecorView()) return;
        try {
            String account = BlueTools.account();
            if (!allowed(a, root) || !ReuploadHistory.valid(id) || !id.equals(BlueTools.currentVideo())
                    || !ReuploadHistory.valid(account)) {
                disable();
                return;
            }
            if (active != null && (!active.id.equals(id) || !active.account.equals(account)
                    || durationMs != active.pattern.duration)) disable();
            if (active != null) active.autoSkip = autoSkip;
            VideoPattern pattern = active == null ? new VideoPattern(durationMs) : active.pattern;
            int slot = pattern.slot(positionMs);
            if (slot < 0 || pattern.frames[slot] != null || (active != null
                    && (active.advanced || active.pending || active.lastAttempt == positionMs))) return;
            View source = renderer(root);
            if (source == null) return;
            if (active == null || source != active.source.get()) active = new Session(account, id, durationMs, source);
            active.autoSkip = autoSkip;
            active.lastAttempt = positionMs;
            sample(a, root, active, source, slot, (int) positionMs);
        } catch (RuntimeException | LinkageError unavailable) {
            disable();
        }
    }

    // Both releases retain semantic feed resource names. Cache the package-specific IDs.
    // The measured 48.4.2 IDs are also usable when resource table names are stripped.
    private static final class FeedIds {
        final int container, wrapper, pager, cell, player, widgets;

        FeedIds(View root) {
            container = id(root, "viewpager_container", 0x7f0a9b12);
            wrapper = id(root, "view_pager_layout_wrapper", 0x7f0a9a2c);
            pager = id(root, "viewpager", 0x7f0a9b0f);
            cell = id(root, "view_rootview", 0x7f0a9a4f);
            player = id(root, "player_view", 0x7f0a5c76);
            widgets = id(root, "top_widget_container", 0x7f0a8843);
        }

        private static int id(View view, String name, int fixed) {
            int id = view.getResources().getIdentifier(name, "id", view.getContext().getPackageName());
            return id > 0 ? id : fixed;
        }
    }

    private static FeedIds ids(View root) {
        if (feed == null) feed = new FeedIds(root);
        return feed;
    }

    // The feed holds several off-screen or preloaded cells. Refuse transitions and small previews.
    static View renderer(View root) {
        FeedIds ids = ids(root);
        View wrapper = root.findViewById(ids.wrapper);
        View source = fromPager(root, wrapper, ids);
        if (source != null) return source;
        // Some feeds attach the pager directly to viewpager_container.
        View container = root.findViewById(ids.container);
        return container != wrapper ? fromPager(root, container, ids) : null;
    }

    private static View fromPager(View root, View wrapper, FeedIds ids) {
        if (wrapper == null || !wrapper.isShown() || wrapper.getAlpha() < .95f) return null;
        View pager = wrapper.findViewById(ids.pager);
        if (!(pager instanceof ViewGroup) || pager.getAlpha() < .95f
                || !pager.getClass().getSimpleName().equals("VerticalViewPager")
                || pager.getWidth() < root.getWidth() * .85f || pager.getHeight() < root.getHeight() * .5f) return null;
        boolean measured = wrapper.getId() == 0x7f0a9a2c && pager.getId() == 0x7f0a9b0f
                && ids.cell == 0x7f0a9a4f && ids.player == 0x7f0a5c76;
        if (!measured && !BlueTools.isActivePanel(pager)) return null;
        ViewGroup pages = (ViewGroup) pager;
        Rect bounds = new Rect();
        for (int i = 0; i < pages.getChildCount(); i++) {
            View cell = pages.getChildAt(i);
            if (cell.getId() != ids.cell || !cell.isShown() || cell.getAlpha() < .95f
                    || !cell.getClass().getSimpleName().equals("VideoViewCellRootView")
                    || !cell.getGlobalVisibleRect(bounds) || bounds.height() < pager.getHeight() * .9f
                    || bounds.width() < pager.getWidth() * .9f
                    || (measured && cell.findViewById(ids.widgets) == null)) continue;
            View slot = cell.findViewById(ids.player);
            if (slot instanceof ViewGroup && slot.getAlpha() >= .95f) {
                return surface((ViewGroup) slot, pager, 4, bounds);
            }
        }
        return null;
    }

    private static View surface(ViewGroup group, View wrapper, int depth, Rect bounds) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View v = group.getChildAt(i);
            if (!v.isShown() || v.getAlpha() < .95f || !v.getGlobalVisibleRect(bounds)
                    || bounds.width() < wrapper.getWidth() * .65f || bounds.height() < wrapper.getHeight() * .20f) continue;
            if (v instanceof SurfaceView || v instanceof TextureView) return v;
            if (depth > 1 && v instanceof ViewGroup) {
                View result = surface((ViewGroup) v, wrapper, depth - 1, bounds);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static void sample(Activity a, View root, Session s, View source, int slot, int ms) {
        int n = VideoPattern.GRID;
        Bitmap tiny = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        long now = SystemClock.uptimeMillis();
        boolean requested = false;
        try {
            if (source instanceof TextureView) {
                TextureView texture = (TextureView) source;
                if (texture.isAvailable() && texture.getBitmap(tiny) == tiny) accept(a, root, s, slot, ms, tiny, now);
            } else if (source instanceof SurfaceView && source.getHandler() != null) {
                SurfaceView video = (SurfaceView) source;
                if (!video.getHolder().getSurface().isValid()) return;
                s.pending = true;
                PixelCopy.request(video.getHolder().getSurface(), tiny, result -> {
                    s.pending = false;
                    try {
                        if (result == PixelCopy.SUCCESS) accept(a, root, s, slot, ms, tiny, now);
                    } catch (RuntimeException ignored) {
                        // Surface or activity disappeared during the copy.
                    } finally {
                        dispose(tiny);
                    }
                }, source.getHandler());
                requested = true;
            }
        } finally {
            if (!requested) dispose(tiny);
        }
    }

    private static void dispose(Bitmap bitmap) {
        bitmap.eraseColor(0);
        bitmap.recycle();
    }

    private static boolean current(Activity a, View root, Session s) {
        View source = s.source.get();
        return s == active && !s.advanced && source != null && allowed(a, root)
                && s.id.equals(BlueTools.currentVideo()) && s.account.equals(BlueTools.account())
                && renderer(root) == source;
    }

    private static void accept(Activity a, View root, Session s, int slot, int ms, Bitmap tiny, long now) {
        if (SystemClock.uptimeMillis() - now > 450 || !current(a, root, s)) return;
        int n = VideoPattern.GRID;
        int[] pixels = new int[n * n];
        try {
            tiny.getPixels(pixels, 0, n, 0, 0, n, n);
            s.pattern.frames[slot] = VideoPattern.sample(pixels, ms);
        } finally {
            Arrays.fill(pixels, 0);
        }
        if (s.pattern.frames[slot] == null || !s.pattern.moving()) return;
        VideoPattern copy = s.pattern.snapshot();
        Context app = a.getApplicationContext();
        IO.execute(() -> {
            int match = history(app).remember(s.account, s.id, copy, System.currentTimeMillis());
            if (match != VideoPattern.NONE) root.post(() -> {
                try {
                    if (SystemClock.uptimeMillis() - now > 1500 || !current(a, root, s)) return;
                    s.advanced = match == VideoPattern.STRONG && s.autoSkip && advance(s.source.get());
                    if (s.advanced || !s.notified) {
                        s.notified = true;
                        Toast.makeText(app, s.advanced ? "Skipped a likely reupload."
                                : "Similar video seen on this device.", Toast.LENGTH_SHORT).show();
                    }
                } catch (RuntimeException ignored) {
                    // Ignore a stale pager or window.
                }
            });
        });
    }

    // Only the feed pager enclosing this exact renderer may advance. Unsupported pagers remain on screen.
    static boolean advance(View source) {
        if (!(source instanceof SurfaceView || source instanceof TextureView)) return false;
        FeedIds ids = ids(source);
        View v = source;
        while (v.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) v.getParent();
            if (v.getId() == ids.cell && parent.getId() == ids.pager
                    && parent.getClass().getSimpleName().equals("VerticalViewPager")
                    && parent.canScrollVertically(1)) {
                return parent.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null);
            }
            v = parent;
        }
        return false;
    }
}
