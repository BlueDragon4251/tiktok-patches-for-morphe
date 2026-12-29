package app.morphe.extension.tiktok.theme;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import java.lang.ref.WeakReference;

/** The home player ends above the tabs. Continue its edge colours behind both
 * navigation rows without resizing the video, moving hit targets or blurring glyphs. */
final class FeedGlass {
    final Pane tabs = new Pane(false);
    private final Pane bottom = new Pane(true);
    private final Rect bounds = new Rect();
    private final int[] colours = new int[8];
    private WeakReference<View> inset, player;
    private Bitmap edge;
    private long nextCheck, nextSample;
    private int surface, divider, generation;
    private boolean active, pending;

    boolean update(View bar, ThemeNavigation palette) {
        long now = SystemClock.uptimeMillis();
        if (!bar.isShown() || bar.getId() != ThemeNavigation.BOTTOM) {
            stop();
            return false;
        }
        View previous = player == null ? null : player.get();
        if (now < nextCheck && (now < nextSample || !bar.hasWindowFocus() || !(previous instanceof SurfaceView))
                && surface == palette.surface && divider == palette.divider
                && active && previous != null && previous.isShown() && previous.getGlobalVisibleRect(bounds)) return true;
        if (!active && now < nextCheck) return false;
        nextCheck = now + 200;
        View current = visiblePlayer(bar);
        if (current == null) {
            stop();
            nextCheck = now + 180;
            return false;
        }
        if (!active || previous != current || surface != palette.surface || divider != palette.divider) {
            generation++;
            nextSample = 0;
            active = true;
            surface = palette.surface;
            divider = palette.divider;
            player = new WeakReference<>(current);
            shade(null);
        }
        View gap = bar.getRootView().findViewById(0x7f0a23f8); // j4h, no controls
        if (gap != null && (!gap.isShown() || gap.getWidth() != bar.getWidth()
                || gap.getHeight() <= 0 || gap.getHeight() >= bar.getRootView().getHeight() / 8
                || gap.getBottom() != bar.getRootView().getHeight())) gap = null;
        if ((inset == null ? null : inset.get()) != gap) {
            removeInset();
            if (gap != null) {
                inset = new WeakReference<>(gap);
                gap.getOverlay().add(bottom);
            }
        }
        if (gap != null) bottom.setBounds(0, 0, gap.getWidth(), gap.getHeight());
        if (!pending && now >= nextSample && bar.hasWindowFocus() && Build.VERSION.SDK_INT >= 26
                && current instanceof SurfaceView && current.isHardwareAccelerated()) {
            nextSample = now + 480;
            sample((SurfaceView) current);
            // Surface playback by itself does not necessarily invalidate the UI.
            bar.postInvalidateDelayed(Math.max(500L, nextSample - now));
        }
        return true;
    }

    // The pager also keeps adjacent cells attached. Never use a hidden page.
    private View visiblePlayer(View bar) {
        if (!(bar.getParent() instanceof ViewGroup) || !bar.getGlobalVisibleRect(bounds)) return null;
        ViewGroup host = (ViewGroup) bar.getParent();
        if (host.getId() != 0x7f0a4c43) return null;
        int top = bounds.top;
        View wrapper = host.findViewById(0x7f0a9a2c);
        if (wrapper == null || !wrapper.isShown() || !wrapper.getGlobalVisibleRect(bounds)
                || Math.abs(bounds.bottom - top) > 3 || bounds.width() < bar.getWidth() * .95f) return null;
        View pager = wrapper.findViewById(0x7f0a9b0f);
        if (!(pager instanceof ViewGroup)) return null;
        ViewGroup pages = (ViewGroup) pager;
        for (int i = 0; i < pages.getChildCount(); i++) {
            View cell = pages.getChildAt(i);
            if (cell.getId() != 0x7f0a9a4f || !cell.isShown() || !cell.getGlobalVisibleRect(bounds)
                    || bounds.height() < wrapper.getHeight() / 2 || cell.findViewById(0x7f0a8843) == null) continue;
            View slot = cell.findViewById(0x7f0a5c76);
            if (!(slot instanceof ViewGroup) || !slot.isShown() || !slot.getGlobalVisibleRect(bounds)) continue;
            ViewGroup group = (ViewGroup) slot;
            for (int j = 0; j < group.getChildCount(); j++) {
                View child = group.getChildAt(j);
                if (child instanceof SurfaceView && child.isShown() && child.getGlobalVisibleRect(bounds)) return child;
            }
            return slot; // Other renderers get a tinted gradient only.
        }
        return null;
    }

    // One asynchronous 8x2 swatch from the player's lower edge. Never read a
    // Window, a profile, or the UI. Retain only the blended palette.
    private void sample(SurfaceView source) {
        if (source.getRootView().getLayoutParams() instanceof WindowManager.LayoutParams
                && (((WindowManager.LayoutParams) source.getRootView().getLayoutParams()).flags
                    & WindowManager.LayoutParams.FLAG_SECURE) != 0) return;
        try {
            Rect frame = source.getHolder().getSurfaceFrame();
            if (frame.isEmpty() || !source.getHolder().getSurface().isValid() || source.getHandler() == null) return;
            if (edge == null) edge = Bitmap.createBitmap(colours.length, 2, Bitmap.Config.ARGB_8888);
            Rect strip = new Rect(0, frame.height() * 9 / 10, frame.width(), frame.height());
            int request = generation;
            pending = true;
            PixelCopy.request(source, strip, edge, result -> {
                pending = false;
                try {
                    if (!active || request != generation) return;
                    if (result == PixelCopy.SUCCESS) shade(edge);
                    else {
                        shade(null);
                        nextSample = SystemClock.uptimeMillis() + 1500;
                    }
                } catch (RuntimeException | LinkageError unavailable) {
                    nextSample = SystemClock.uptimeMillis() + 1500;
                } finally {
                    edge.eraseColor(Color.TRANSPARENT);
                }
            }, source.getHandler());
        } catch (RuntimeException | LinkageError unavailable) {
            pending = false;
            nextSample = SystemClock.uptimeMillis() + 1500;
        }
    }

    private void shade(Bitmap sample) {
        int base = surface | Color.BLACK;
        int last = base;
        boolean changed = false;
        for (int i = 0; i < colours.length; i++) {
            int ambient = divider;
            if (sample != null) {
                int pair = mix(sample.getPixel(i, 0), sample.getPixel(i, 1), 128);
                ambient = i == 0 ? pair : mix(last, pair, 155);
                last = pair;
            }
            int width = colours.length - 1;
            int reflection = Math.abs(width - i * 2);
            // Cap brightness shifts from white frames while keeping coloured
            // reflections on dark scenes. Inactive captions use a muted ink.
            int delta = Math.abs(luma(base) - luma(ambient));
            int tinted = mix(base, ambient, Math.min(93, 37 * 255 / Math.max(1, delta)));
            int value = mix(tinted, divider, 12 + reflection * 5);
            changed |= colours[i] != value;
            colours[i] = value;
        }
        if (changed) {
            tabs.refresh();
            bottom.refresh();
        }
    }

    private static int luma(int colour) {
        return (54 * Color.red(colour) + 183 * Color.green(colour) + 19 * Color.blue(colour)) >> 8;
    }

    private static int mix(int from, int to, int amount) {
        return ThemeEngine.compositeOver((to & 0x00ffffff) | (amount << 24), from);
    }

    void stop() {
        if (!active) return;
        active = false;
        generation++;
        nextCheck = 0;
        player = null;
        removeInset();
    }

    private void removeInset() {
        View view = inset == null ? null : inset.get();
        if (view != null) view.getOverlay().remove(bottom);
        inset = null;
    }

    final class Pane extends Drawable {
        final boolean lower;
        final Paint paint = new Paint();
        final Paint light = new Paint();
        Pane(boolean lower) { this.lower = lower; }
        @Override protected void onBoundsChange(Rect b) { refresh(); }
        void refresh() {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            paint.setShader(new LinearGradient(0, 0, b.width(), 0, colours, null, Shader.TileMode.CLAMP));
            int base = surface & 0x00ffffff;
            light.setShader(new LinearGradient(0, 0, 0, b.height(),
                    lower ? base | 0x24000000 : 0x0affffff,
                    lower ? base | 0x69000000 : base | 0x24000000, Shader.TileMode.CLAMP));
            invalidateSelf();
        }
        @Override public void draw(Canvas canvas) {
            canvas.drawRect(getBounds(), paint);
            canvas.drawRect(getBounds(), light);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); light.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
