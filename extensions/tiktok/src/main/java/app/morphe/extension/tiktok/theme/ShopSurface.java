package app.morphe.extension.tiktok.theme;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsetsController;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

/** TikTok 48.4.2. The shop inbox is native. The tracked order uses a separate Lynx renderer. */
final class ShopSurface {
    private ShopSurface() { }

    static void apply(Activity activity) {
        try {
            String name = activity.getClass().getName();
            boolean inbox = name.endsWith(".MessageCenterActivity");
            if (!inbox && (Build.VERSION.SDK_INT < 33
                    || !"com.bytedance.hybrid.spark.page.SparkActivity".equals(name))) return;
            View root = activity.getWindow().getDecorView();
            boolean enabled = !activity.isFinishing()
                    && !"default".equals(ThemeStateStore.currentPreset(activity))
                    && ThemeEngine.isDarkUi(activity);
            if (inbox) notices(root, enabled);
            else Orders.apply(root, enabled);
        } catch (RuntimeException | LinkageError ignored) { }
    }

    private static final Map<View, WeakReference<Notices>> LISTS = new WeakHashMap<>();

    private static void notices(View root, boolean enabled) {
        WeakReference<Notices> ref = LISTS.get(root);
        Notices previous = ref == null ? null : ref.get();
        View page = enabled ? root.findViewById(0x7f0a1ab4) : null;
        View nav = page == null ? null : page.findViewById(0x7f0a5249);
        View title = nav == null ? null : nav.findViewById(0x7f0a5257);
        // Only compare the static navigation label. The message body and seller rows are untouched.
        View host = title instanceof TextView && "TikTok Shop".contentEquals(((TextView) title).getText())
                ? page.findViewById(0x7f0a4e2e) : null;
        View list = host == null ? null : host.findViewById(0x7f0a4e28);
        if (previous != null && previous.list != list) {
            previous.release();
            LISTS.remove(root);
            previous = null;
        }
        if (!(list instanceof ViewGroup)) return;
        if (previous == null) {
            previous = new Notices((ViewGroup) list);
            LISTS.put(root, new WeakReference<>(previous));
        }
        previous.ink = ThemeEngine.textColor(root.getContext());
        previous.refresh();
    }

    private static final class Notices implements View.OnLayoutChangeListener {
        final ViewGroup list;
        final Map<TextView, ColorStateList> original = new WeakHashMap<>();
        int ink;

        Notices(ViewGroup list) {
            this.list = list;
            list.addOnLayoutChangeListener(this);
        }

        @Override public void onLayoutChange(View view, int l, int t, int r, int b,
                                             int oldL, int oldT, int oldR, int oldB) {
            try { refresh(); } catch (RuntimeException | LinkageError ignored) { }
        }

        void refresh() {
            for (int i = 0; i < Math.min(list.getChildCount(), 32); i++) {
                View row = list.getChildAt(i);
                View label;
                if (row.getId() == 0x7f0a5474) {
                    View content = row.findViewById(0x7f0a5460);
                    label = content == null ? null : content.findViewById(0x7f0a5464);
                } else {
                    label = row.findViewById(0x7f0a933b);
                }
                if (!(label instanceof TextView) || !label.isShown()) continue;
                TextView text = (TextView) label;
                int current = text.getCurrentTextColor();
                if (current == ink) continue;
                int high = Math.max(Color.red(current), Math.max(Color.green(current), Color.blue(current)));
                int low = Math.min(Color.red(current), Math.min(Color.green(current), Color.blue(current)));
                if (high < 160 && high - low <= 48 && Color.alpha(current) > 40) {
                    original.put(text, text.getTextColors());
                } else if (!original.containsKey(text)) continue;
                text.setTextColor(ink);
            }
        }

        void release() {
            list.removeOnLayoutChangeListener(this);
            for (Map.Entry<TextView, ColorStateList> entry : original.entrySet()) {
                TextView text = entry.getKey();
                if (text != null && text.getCurrentTextColor() == ink) text.setTextColor(entry.getValue());
            }
            original.clear();
        }
    }

    // Keep references to API 33 types out of the native inbox path on older devices.
    private static final class Orders {
        private static final Map<View, Orders> ACTIVE = new WeakHashMap<>();
        private static final Map<View, Integer> LAST = new WeakHashMap<>();
        private static final int LIGHT = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        final WeakReference<View> cards, header;
        final Map<View, android.graphics.drawable.ColorDrawable> layers = new WeakHashMap<>();
        final int nativeIcons;
        int background, surface, ink;
        float[] exclusions;
        RenderEffect bodyEffect, barEffect;

        private Orders(View rows, View bar, WindowInsetsController controller) {
            cards = new WeakReference<>(rows);
            header = new WeakReference<>(bar);
            nativeIcons = controller == null ? 0 : controller.getSystemBarsAppearance() & LIGHT;
        }

        private static void stage(View root, int code) {
            // Only a stage number. No layout dump, page content, errors or identifiers.
            Integer last = LAST.put(root, code);
            if (last == null || last != code) android.util.Log.d("BlueIT-Shop", "stage " + code);
        }

        private static View child(View parent, String type) {
            if (!(parent instanceof ViewGroup)) return null;
            ViewGroup group = (ViewGroup) parent;
            for (int i = 0; i < Math.min(group.getChildCount(), 12); i++) {
                View v = group.getChildAt(i);
                if (v.getVisibility() == View.VISIBLE && type.equals(v.getClass().getName())) return v;
            }
            return null;
        }

        private static final String LYNX_VIEW = "com.lynx.tasm.behavior.ui.view.AndroidView";

        static void apply(View root, boolean enabled) {
            try {
                bind(root, enabled);
            } catch (RuntimeException | LinkageError ignored) {
                stage(root, 30);
                Orders active = ACTIVE.remove(root);
                if (active != null) active.restore(root);
            }
        }

        private static void bind(View root, boolean enabled) {
            Orders active = ACTIVE.get(root);
            View frame = enabled ? root.findViewById(0x7f0a0180) : null;
            View renderer = child(child(frame, "X.0BED"), "X.0D60");
            View content = child(child(renderer, "X.1UKl"), "X.1Ohd");
            // The order and recommendation sections live in the same scroller. Only
            // the former has this direct pair of IDs. Never apply to the scroller.
            View rows = content == null ? null : content.findViewById(0x7f0a072f);
            ViewGroup sheet = rows instanceof ViewGroup && rows.getParent() == content ? (ViewGroup) rows : null;
            View slot = sheet == null ? null : sheet.findViewById(0x7f0a177c);
            View column = slot != null && slot.getParent() == sheet ? child(slot, "X.1OJq") : null;
            View header = child(renderer, LYNX_VIEW);
            if (header != null && (header.getTop() != 0 || header.getWidth() != renderer.getWidth()
                    || header.getHeight() >= renderer.getHeight() / 4)) header = null;
            View[] protectedViews = new View[8];
            float[] clips = column instanceof ViewGroup && sheet != null && sheet.isShown()
                    && sheet.isHardwareAccelerated() ? tracking(sheet, (ViewGroup) column, protectedViews) : null;
            if (active != null && (clips == null || active.cards.get() != sheet || active.header.get() != header)) {
                ACTIVE.remove(root);
                active.restore(root);
                active = null;
            }
            if (clips == null) {
                if (enabled && frame != null)
                    stage(root, renderer == null ? 9 : content == null ? 10 : sheet == null ? 11 : column == null ? 12
                            : !sheet.isShown() || !sheet.isHardwareAccelerated() ? 13 : 14);
                return;
            }
            if (active == null) {
                active = new Orders(sheet, header, root.getWindowInsetsController());
                ACTIVE.put(root, active);
            }
            int bg = ThemeEngine.backgroundColor(root.getContext()) | Color.BLACK;
            int fg = ThemeEngine.textColor(root.getContext()) | Color.BLACK;
            int panel = ThemeEngine.compositeOver(ThemeEngine.surfaceColor(root.getContext()), bg);
            boolean changed = active.background != bg || active.surface != panel || active.ink != fg
                    || !Arrays.equals(clips, active.exclusions);
            if (changed) {
                active.releaseLayers();
                try {
                    active.bodyEffect = effect(bg, panel, fg, clips);
                    active.barEffect = header == null ? null : effect(bg, bg, fg, new float[0]);
                } catch (RuntimeException | LinkageError unsupported) {
                    active.bodyEffect = active.barEffect = null;
                }
                active.background = bg;
                active.surface = panel;
                active.ink = fg;
                active.exclusions = clips;
            }
            if (active.bodyEffect != null) {
                try {
                    // Reassert after a Lynx rebind even when all dimensions stayed constant.
                    sheet.setRenderEffect(active.bodyEffect);
                    if (header != null) header.setRenderEffect(active.barEffect);
                    stage(root, header == null ? 21 : 20);
                } catch (RuntimeException | LinkageError unsupported) {
                    active.bodyEffect = active.barEffect = null;
                }
            }
            if (active.bodyEffect == null) {
                sheet.setRenderEffect(null);
                if (header != null) header.setRenderEffect(null);
                active.hardware(sheet, header, protectedViews);
                stage(root, active.layers.containsKey(sheet) ? 22 : 23);
            }
            try {
                ThemePanelContrast.sparkInsets(root, sheet);
                ThemeEngine.updateSystemBarIconContrast(root, bg, panel);
            } catch (RuntimeException | LinkageError ignored) { stage(root, 31); }
        }

        // Match a horizontal delivery tracker with two stacked action buttons and an item thumbnail.
        // Coordinates are local to the moving order card, never to the screen or the suggestions list.
        private static float[] tracking(ViewGroup sheet, ViewGroup column, View[] protectedViews) {
            if (column == null || column.getWidth() <= 0) return null;
            float[] clips = new float[8 * 4];
            boolean actions = false;
            int count = 1;
            int width = column.getWidth();
            for (int i = 0; i < Math.min(column.getChildCount(), 24); i++) {
                View block = column.getChildAt(i);
                if (!(block instanceof ViewGroup)) continue;
                ViewGroup group = (ViewGroup) block;
                for (int j = 0; j < Math.min(group.getChildCount(), 16); j++) {
                    View row = group.getChildAt(j);
                    if (!(row instanceof ViewGroup) || row.getWidth() < width * .8f) continue;
                    ViewGroup card = (ViewGroup) row;
                    View timeline = child(card, "X.0DXh");
                    boolean tracker = timeline != null && timeline.getWidth() >= width * .8f
                            && child(child(timeline, "X.0HNl"), "X.0HNd") != null;
                    int buttons = 0;
                    for (int k = 0; k < Math.min(card.getChildCount(), 20); k++) {
                        View item = card.getChildAt(k);
                        if (item.getVisibility() != View.VISIBLE
                                || !LYNX_VIEW.equals(item.getClass().getName())) continue;
                        if (tracker && item.getTop() >= timeline.getBottom() && item.getWidth() >= width * .75f) {
                            if (++buttons == 1) protectedViews[0] = item;
                            if (buttons == 2) actions = true;
                        } else if (item.getWidth() > width * .14f && item.getWidth() < width * .42f
                                && Math.abs(item.getWidth() - item.getHeight()) <= 3) {
                            if (count == 8) return null;
                            protectedViews[count++] = item;
                        }
                    }
                }
            }
            if (!actions || count < 2) return null;
            for (int i = 0; i < count; i++) exclude(sheet, protectedViews[i], clips, i);
            return Arrays.copyOf(clips, 4 * count);
        }

        private static void exclude(ViewGroup parent, View view, float[] clips, int n) {
            Rect rect = new Rect();
            view.getDrawingRect(rect);
            parent.offsetDescendantRectToMyCoords(view, rect);
            // Leave the primary action's rounded corners in the card palette.
            if (n == 0) rect.inset(rect.width() / 12, 0);
            clips[4 * n] = rect.left;
            clips[4 * n + 1] = rect.top;
            clips[4 * n + 2] = rect.right;
            clips[4 * n + 3] = rect.bottom;
        }

        private static RenderEffect effect(int bg, int panel, int fg, float[] clips) {
            // Lynx flattens labels and fills into the same node. Recolour neutral pixels only.
            // Some Android implementations reject bulk writes to arrays of vector uniforms.
            StringBuilder uniforms = new StringBuilder(), exclusions = new StringBuilder();
            for (int i = 0; i < clips.length; i += 4) {
                uniforms.append("uniform float4 box").append(i).append(";");
                exclusions.append("{float4 r=box").append(i)
                        .append(";if(p.x>=r.x && p.y>=r.y && p.x<r.z && p.y<r.w) return c;}");
            }
            RuntimeShader shader = new RuntimeShader("uniform shader src;" +
                    "uniform float3 base; uniform float3 surface; uniform float3 ink;" + uniforms +
                    "half4 main(float2 p){ half4 c=src.eval(p);" + exclusions +
                    "float3 rgb=c.rgb+(1.0-c.a); float hi=max(max(rgb.r,rgb.g),rgb.b);" +
                    "float lo=min(min(rgb.r,rgb.g),rgb.b);" +
                    "float v=dot(rgb,float3(0.299,0.587,0.114));" +
                    "float3 paper=mix(base,surface,smoothstep(0.97,0.997,v)*c.a);" +
                    "float3 mapped=mix(ink,paper,smoothstep(0.15,0.95,v));" +
                    "return half4(mix(mapped,rgb,smoothstep(0.06,0.20,hi-lo)),1.0);}");
            uniform(shader, "base", bg);
            uniform(shader, "surface", panel);
            uniform(shader, "ink", fg);
            for (int i = 0; i < clips.length; i += 4)
                shader.setFloatUniform("box" + i, clips[i], clips[i + 1], clips[i + 2], clips[i + 3]);
            return RenderEffect.createRuntimeShaderEffect(shader, "src");
        }

        // A hardware layer also works when RuntimeShader is unavailable. The same
        // inversion on nested photos and the primary action cancels the outer one.
        private void hardware(View sheet, View bar, View[] protectedViews) {
            for (View part : protectedViews) {
                if (part != null && !layers.containsKey(part)) {
                    releaseLayers();
                    break;
                }
            }
            if (!layers.isEmpty() || sheet.getLayerType() != View.LAYER_TYPE_NONE) return;
            android.graphics.Paint paint = new android.graphics.Paint();
            paint.setColorFilter(new android.graphics.ColorMatrixColorFilter(new float[] {
                    -1, 0, 0, 0, 255, 0, -1, 0, 0, 255, 0, 0, -1, 0, 255, 0, 0, 0, 1, 0
            }));
            for (View part : protectedViews) if (part != null) layer(part, paint, false);
            layer(sheet, paint, true);
            if (bar != null) layer(bar, paint, true);
        }

        private void layer(View target, android.graphics.Paint paint, boolean opaque) {
            if (target.getLayerType() != View.LAYER_TYPE_NONE) return;
            android.graphics.drawable.ColorDrawable backing = opaque && target.getBackground() == null
                    ? new android.graphics.drawable.ColorDrawable(Color.WHITE) : null;
            layers.put(target, backing);
            if (backing != null) target.setBackground(backing);
            target.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
        }

        private void releaseLayers() {
            for (Map.Entry<View, android.graphics.drawable.ColorDrawable> item : layers.entrySet()) {
                View view = item.getKey();
                if (view == null) continue;
                if (view.getLayerType() == View.LAYER_TYPE_HARDWARE) view.setLayerType(View.LAYER_TYPE_NONE, null);
                if (item.getValue() != null && view.getBackground() == item.getValue()) view.setBackground(null);
            }
            layers.clear();
        }

        private static void uniform(RuntimeShader shader, String name, int color) {
            shader.setFloatUniform(name, Color.red(color)/255f, Color.green(color)/255f, Color.blue(color)/255f);
        }

        private void restore(View root) {
            releaseLayers();
            View sheet = cards.get(), bar = header.get();
            if (sheet != null) sheet.setRenderEffect(null);
            if (bar != null) bar.setRenderEffect(null);
            ThemePanelContrast.restore(root);
            WindowInsetsController controller = root.getWindowInsetsController();
            if (controller != null && (controller.getSystemBarsAppearance() & LIGHT) == 0)
                controller.setSystemBarsAppearance(nativeIcons, LIGHT);
        }
    }
}
