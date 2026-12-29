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
    private static final FeedIds FEED_48 = new FeedIds(0x7f0a9a2c, 0x7f0a9b0f, 0x7f0a9a4f, 0x7f0a5c76);
    private static final FeedIds FEED_46 = new FeedIds(0x7f0a9a95, 0x7f0a9b7e, 0x7f0a9ab7, 0x7f0a5d95);
    private static int containerId;

    private Reuploads() {}

    private static final class Session {
        final String account, id;
        final VideoPattern pattern;
        final WeakReference<View> source;
        boolean pending, notified, advanced, autoSkip;
        boolean compared;
        int bestMatch;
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

    // Snapshot on the UI thread, before the tools dialog takes window focus.
    public static String status() {
        Session s = active;
        if (s == null || !s.id.equals(BlueTools.currentVideo()) || !s.account.equals(BlueTools.account())) {
            return "Waiting for playback in a focused video with a known account.";
        }
        return describe(s.pattern, s.source.get() != null, s.lastAttempt >= 0, s.compared, s.bestMatch);
    }

    static String describe(VideoPattern pattern, boolean renderer, boolean attempted, boolean compared, int match) {
        if (pattern.duration < 4000 || pattern.duration > 7_200_000) return "Unsupported video length.";
        if (!attempted) return renderer ? "Waiting for a sample." : "Waiting for a supported video surface.";
        int count = 0;
        for (VideoPattern.Frame frame : pattern.frames) if (frame != null) count++;
        String prefix = count + "/" + VideoPattern.COUNT + " samples. ";
        if (match == VideoPattern.STRONG) return prefix + "High-confidence match.";
        if (match == VideoPattern.POSSIBLE) return prefix + "Similar video found.";
        if (compared) return prefix + "Checked against local history. No match.";
        if (count == 0) return prefix + "No usable video frames yet.";
        if (!pattern.moving()) return prefix + "Waiting for three distinct frames.";
        return prefix + "Checking local history.";
    }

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
            if (active == null) active = new Session(account, id, durationMs, null);
            active.autoSkip = autoSkip;
            int slot = active.pattern.slot(positionMs);
            if (slot < 0 || active.pattern.frames[slot] != null || active.advanced
                    || active.pending || active.lastAttempt == positionMs) return;
            View source = renderer(root);
            if (source == null) return;
            if (source != active.source.get()) active = new Session(account, id, durationMs, source);
            active.autoSkip = autoSkip;
            active.lastAttempt = positionMs;
            sample(a, root, active, source, slot, (int) positionMs);
        } catch (RuntimeException | LinkageError unavailable) {
            disable();
        }
    }

    // APK-specific IDs. 46.7.3 has no top_widget_container, so require a verified active panel.
    private static final class FeedIds {
        final int wrapper, pager, cell, player;
        FeedIds(int wrapper, int pager, int cell, int player) {
            this.wrapper = wrapper;
            this.pager = pager;
            this.cell = cell;
            this.player = player;
        }
    }

    // The feed holds several off-screen or preloaded cells. Refuse transitions and small previews.
    static View renderer(View root) {
        // A detail player can be stacked above another pager with identical IDs.
        // Never fall through to a background feed when the visible detail surface is still loading.
        View detail = detailFeed(root);
        if (detail != null) {
            if (profileCovers(detail)) return null;
            return fromPager(root, detail.findViewById(FEED_48.wrapper), FEED_48);
        }
        View source = fromPager(root, root.findViewById(FEED_48.wrapper), FEED_48);
        if (source != null) return source;
        source = fromPager(root, root.findViewById(FEED_46.wrapper), FEED_46);
        if (source != null) return source;
        // Some feeds attach the pager directly to viewpager_container.
        if (containerId == 0) {
            containerId = root.getResources().getIdentifier("viewpager_container", "id",
                    root.getContext().getPackageName());
            if (containerId == 0) containerId = 0x7f0a9b12;
        }
        View container = root.findViewById(containerId);
        source = fromPager(root, container, FEED_48);
        return source == null ? fromPager(root, container, FEED_46) : source;
    }

    static View detailFeed(View root) {
        View seek = root.findViewById(0x7f0a71f8); // xp8 in the 48.4.2 search player
        if (seek == null || !seek.isShown() || !(seek.getParent() instanceof ViewGroup)) return null;
        ViewGroup host = (ViewGroup) seek.getParent();
        if (host.getId() != 0x7f0a6dd0 || host.getAlpha() < .95f) return null;
        View feed = host.findViewById(0x7f0a69fc);
        if (!(feed instanceof ViewGroup) || feed.getParent() != host || host.findViewById(0x7f0a0dae) == null) return null;
        Rect bounds = new Rect();
        return host.getGlobalVisibleRect(bounds) && bounds.width() >= root.getWidth() * .85f ? feed : null;
    }

    static boolean profileCovers(View feed) {
        View host = (View) feed.getParent();
        if (!(host.getParent() instanceof ViewGroup)) return false;
        ViewGroup children = (ViewGroup) host.getParent();
        Rect bounds = new Rect();
        for (int i = children.indexOfChild(host) + 1; i < children.getChildCount(); i++) {
            View page = children.getChildAt(i);
            if (page.getId() == 0x7f0a64fe && page.isShown() && page.getAlpha() > 0
                    && page.findViewById(0x7f0a5249) != null && page.getGlobalVisibleRect(bounds)
                    && bounds.width() > host.getWidth() * .15f) return true;
        }
        return false;
    }

    private static View fromPager(View root, View wrapper, FeedIds ids) {
        if (wrapper == null || !wrapper.isShown() || wrapper.getAlpha() < .95f) return null;
        View pager = wrapper.findViewById(ids.pager);
        if (!(pager instanceof ViewGroup) || pager.getAlpha() < .95f
                || !pager.getClass().getSimpleName().equals("VerticalViewPager")
                || pager.getWidth() < root.getWidth() * .85f || pager.getHeight() < root.getHeight() * .5f) return null;
        boolean measured = ids == FEED_48 && wrapper.getId() == ids.wrapper;
        if (!measured && !BlueTools.isActivePanel(pager)) return null;
        ViewGroup pages = (ViewGroup) pager;
        Rect bounds = new Rect();
        for (int i = 0; i < pages.getChildCount(); i++) {
            View cell = pages.getChildAt(i);
            if (cell.getId() != ids.cell || !cell.isShown() || cell.getAlpha() < .95f
                    || (measured && !cell.getClass().getSimpleName().equals("VideoViewCellRootView"))
                    || !cell.getGlobalVisibleRect(bounds) || bounds.height() < pager.getHeight() * .9f
                    || bounds.width() < pager.getWidth() * .9f
                    || (measured && cell.findViewById(0x7f0a8843) == null)) continue;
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
            root.post(() -> {
                if (active != s) return;
                s.compared = true;
                s.bestMatch = Math.max(s.bestMatch, match);
                if (match == VideoPattern.NONE) return;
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
        View v = source;
        while (v.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) v.getParent();
            if (((v.getId() == FEED_48.cell && parent.getId() == FEED_48.pager)
                    || (v.getId() == FEED_46.cell && parent.getId() == FEED_46.pager))
                    && parent.getClass().getSimpleName().equals("VerticalViewPager")
                    && parent.canScrollVertically(1)) {
                return parent.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null);
            }
            v = parent;
        }
        return false;
    }
}
