package app.morphe.extension.tiktok.theme;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.WeakHashMap;

/** Keep the caption, author and action counts legible over a moving video. */
final class FeedOverlayContrast {
    private static final int SHADOW = 0xFA000000;
    private static final Map<View, Shade> SHADES = new WeakHashMap<>();
    private static final Map<TextView, Style> STYLES = new WeakHashMap<>();
    private static final Map<View, LayoutStyle> LAYOUTS = new WeakHashMap<>();

    private FeedOverlayContrast() { }

    static void beforeDraw(ViewGroup pager) {
        if (homePager(pager)) refresh(pager);
    }

    // DetailActivity uses the same feed cells for offline videos but has no home pager.
    static void refresh(ViewGroup pager) {
        if ("default".equals(ThemeStateStore.currentPreset(pager.getContext()))) {
            for (Map.Entry<View, Shade> entry : SHADES.entrySet()) {
                View target = entry.getKey();
                if (target != null) entry.getValue().restore(target);
            }
            SHADES.clear();
            if (!STYLES.isEmpty()) {
                for (Map.Entry<TextView, Style> entry : STYLES.entrySet()) {
                    TextView text = entry.getKey();
                    if (text != null) entry.getValue().restore(text);
                }
                STYLES.clear();
            }
            if (!LAYOUTS.isEmpty()) {
                for (Map.Entry<View, LayoutStyle> entry : LAYOUTS.entrySet()) {
                    View view = entry.getKey();
                    if (view != null) entry.getValue().restore(view);
                }
                LAYOUTS.clear();
            }
            return;
        }
        apply(pager, 0, 0);
    }

    private static boolean homePager(ViewGroup pager) {
        // Several pagers inherit dispatchDraw from the same base. Only the concrete
        // HomepageViewPagerAssem pager verified in 48.4.2 owns these view IDs.
        for (Class<?> type = pager.getClass(); type != ViewGroup.class && type != null;
                type = type.getSuperclass()) {
            if ("X.0615".equals(type.getName())) return true;
        }
        return false;
    }

    // IDs from the 48.4.2 home feed hierarchy. Names such as "title" and "desc"
    // are reused by other panels, so require a matching video branch first.
    private static final int CAPTION = 1, ACTIONS = 2, LABEL = 3;
    private static final int HEADER = 4, TABS = 5, VIDEO = 6, STICKERS = 7;

    private static int role(int parentRole, int id) {
        switch (id) {
            case 0x7f0a8624: return HEADER; // title_bar_container
            case 0x7f0a8843: return VIDEO; // top_widget_container
            case 0x7f0a9955: return STICKERS; // video_sticker_container_area
            case 0x7f0a6dd0: // wxg, video author row
            case 0x7f0a1a0a: return CAPTION; // h9s, video caption
            case 0x7f0a3bf0: return ACTIONS; // nlb
        }
        if (parentRole == HEADER && id == 0x7f0a6d86) {
            return TABS; // wvg, feed tabs; exclude other title bars and their controls
        } else if (parentRole == VIDEO) {
            switch (id) {
                case 0x7f0a9133: // tv_post_time is also a sibling of the author row
                case 0x7f0a1a04: // h9m holds the anonymous translation action
                case 0x7f0a2b73: // ki9, disclosure
                case 0x7f0a9878: // video_caption_layout, auto captions
                case 0x7f0a2baa: // feed_multi_tag_layout, including content disclosures
                case 0x7f0a8903: // translation_status_view, also used in comments
                    return LABEL;
            }
        } else if (parentRole == STICKERS && id == 0x7f0a84c8) {
            return LABEL; // text_translate on video stickers
        } else if (parentRole == CAPTION) {
            switch (id) {
                case 0x7f0a1fcf: // desc
                case 0x7f0a8605: // title
                case 0x7f0a9133: // tv_post_time
                case 0x7f0a8e13: // tv_desc
                case 0x7f0a8e19: // tv_desc_txt_only
                case 0x7f0a0dca: // ez1, inline caption actions including anonymous translation labels
                case 0x7f0a9351: // tv_toggle
                case 0x7f0a88f0: // translate_button_container
                case 0x7f0a88ef: // translate_button
                case 0x7f0a0292: // cve, alternate action beside the caption toggle
                case 0x7f0a1369: // g0x, secondary caption action
                case 0x7f0a5300: // rwy, secondary caption text
                    return LABEL;
            }
        } else if (parentRole == ACTIONS) {
            switch (id) {
                case 0x7f0a210e: // ikb, like count
                case 0x7f0a1837: // gx6, comment count
                case 0x7f0a2b13: // kfn, bookmark count
                case 0x7f0a7483: // y6t, share count
                    return LABEL;
            }
        }
        return parentRole;
    }

    private static void apply(ViewGroup group, int parentRole, int depth) {
        if (depth > 80) return;
        for (int i = 0; i < group.getChildCount(); i++) {
            View view = group.getChildAt(i);
            if (view == null || view.getVisibility() != View.VISIBLE) continue;
            int id = view.getId();
            // The generic wxg id also appears on sheets and the root of DetailActivity.
            int role = id == 0x7f0a6dd0 && !"InteractLinearLayout".equals(view.getClass().getSimpleName())
                    ? 0 : role(parentRole, id);
            if (role == TABS && id == 0x7f0a6d86) Shade.apply(view, 1);
            if (role == LABEL && (id == 0x7f0a2b73 || id == 0x7f0a1a04 || id == 0x7f0a9133)) Shade.apply(view, 0);
            if (id == 0x7f0a3252 && view.getParent() instanceof View && ((View) view.getParent()).getId() == 0x7f0a9a4f
                    && view.getHeight() > 0 && view.getHeight() < group.getHeight() / 2) Shade.apply(view, 2);
            if (view instanceof ViewGroup) {
                if (id != 0x7f0a2d2e && !ThemeNativeTargets.isOwned(view)) {
                    apply((ViewGroup) view, role, depth + 1);
                }
            } else if (view instanceof TextView && (role == LABEL ||
                    // TUX assigns android.R.id.text1 to all four titles on 48.4.2.
                    (role == TABS && (view.getBackground() == null || "TuxTextView".equals(view.getClass().getSimpleName())) &&
                            (id == android.R.id.text1 || id == View.NO_ID || (id >>> 24) == 0)))) {
                TextView text = (TextView) view;
                Style style = STYLES.get(text);
                if (style == null) {
                    style = new Style(text);
                    STYLES.put(text, style);
                }
                style.apply(text);
            } else if (role == LABEL && "X.08dT".equals(view.getClass().getName())) {
                LayoutStyle.apply(view);
            }
        }
    }

    // Never paint title_bar_container itself. It is the size of the whole player.
    private static final class Shade implements View.OnAttachStateChangeListener {
        android.graphics.drawable.Drawable nativeValue, applied;

        static void apply(View view, int type) {
            Shade s = SHADES.get(view);
            if (s == null) {
                s = new Shade();
                SHADES.put(view, s);
                view.addOnAttachStateChangeListener(s);
            } else if (view.getBackground() == s.applied) return;
            s.nativeValue = view.getBackground();
            android.graphics.drawable.GradientDrawable fill;
            if (type == 2) {
                fill = new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{0x00000000, 0x70000000, 0xB5000000});
            } else if (type == 1) {
                fill = new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{0xb5000000, 0x9a000000, 0x85000000, 0x08000000});
            } else {
                fill = new android.graphics.drawable.GradientDrawable();
                fill.setColor(0x9c000000);
                fill.setCornerRadius(4 * view.getResources().getDisplayMetrics().density);
            }
            int l = view.getPaddingLeft(), t = view.getPaddingTop(), r = view.getPaddingRight(), b = view.getPaddingBottom();
            view.setBackground(s.applied = fill);
            if (l != view.getPaddingLeft() || t != view.getPaddingTop() || r != view.getPaddingRight()
                    || b != view.getPaddingBottom()) view.setPadding(l, t, r, b);
        }

        void restore(View view) {
            view.removeOnAttachStateChangeListener(this);
            if (view.getBackground() == applied) view.setBackground(nativeValue);
        }

        @Override public void onViewAttachedToWindow(View view) { }
        @Override public void onViewDetachedFromWindow(View view) {
            SHADES.remove(view);
            restore(view);
        }
    }

    // 48.4.2 draws the actual caption with X.08dT.onDraw -> LL:Layout.draw.
    // Keep TikTok's line breaks, text offsets and hit testing intact.
    private static final class LayoutStyle implements View.OnAttachStateChangeListener {
        private static Field layoutField;
        private static boolean unavailable;
        private final TextPaint original = new TextPaint();
        private final ContrastSpan span = new ContrastSpan();
        private WeakReference<Layout> active;

        static void apply(View view) {
            if (unavailable) return;
            Layout layout;
            try {
                if (layoutField == null) {
                    Field field = view.getClass().getDeclaredField("LL");
                    if (field.getType() != Layout.class) {
                        unavailable = true;
                        return;
                    }
                    field.setAccessible(true);
                    layoutField = field;
                }
                layout = (Layout) layoutField.get(view);
            } catch (ReflectiveOperationException | SecurityException ignored) {
                unavailable = true;
                return;
            }
            TextPaint paint = layout == null ? null : layout.getPaint();
            LayoutStyle style = LAYOUTS.get(view);
            if (style != null && style.active != null && style.active.get() != layout) {
                style.release();
            }
            if (paint == null) return;
            if (style == null) {
                style = new LayoutStyle();
                LAYOUTS.put(view, style);
                view.addOnAttachStateChangeListener(style);
            }
            if (style.active != null && paint.getColor() == Color.WHITE) return;
            style.update(layout, view.getResources().getDisplayMetrics().density);
            view.invalidate();
        }

        private void update(Layout layout, float density) {
            TextPaint paint = layout.getPaint();
            if (active == null) {
                original.set(paint);
                active = new WeakReference<>(layout);
            }
            paint.setColor(Color.WHITE);
            paint.linkColor = Color.WHITE;
            paint.setShadowLayer(Math.max(1f, 2f * density), 0f, Math.max(1f, density), SHADOW);
            CharSequence caption = layout.getText();
            if (caption instanceof Spannable && caption.length() > 0) {
                ((Spannable) caption).setSpan(span, 0, caption.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }

        private void release() {
            Layout layout = active == null ? null : active.get();
            if (layout != null) {
                TextPaint paint = layout.getPaint();
                if (paint.getColor() == Color.WHITE) paint.set(original);
                CharSequence caption = layout.getText();
                if (caption instanceof Spannable) ((Spannable) caption).removeSpan(span);
            }
            active = null;
        }

        void restore(View view) {
            view.removeOnAttachStateChangeListener(this);
            release();
            view.invalidate();
        }

        @Override public void onViewAttachedToWindow(View view) { }
        @Override public void onViewDetachedFromWindow(View view) {
            LAYOUTS.remove(view);
            restore(view);
        }
    }

    // TikTok captions may have clickable ranges and foreground spans whose draw state
    // overrides TextView.setTextColor(). Add only a paint override, after the native spans.
    private static final class ContrastSpan extends CharacterStyle {
        @Override public void updateDrawState(TextPaint paint) {
            paint.setColor(Color.WHITE);
        }
    }

    private static final class Style implements View.OnAttachStateChangeListener {
        final ContrastSpan span = new ContrastSpan();
        ColorStateList text, links;
        int shadow;
        float radius, dx, dy;
        WeakReference<CharSequence> lastCaption;

        Style(TextView view) {
            text = view.getTextColors();
            links = view.getLinkTextColors();
            saveShadow(view);
            view.addOnAttachStateChangeListener(this);
        }

        @Override public void onViewAttachedToWindow(View view) { }

        @Override public void onViewDetachedFromWindow(View view) {
            STYLES.remove(view);
            restore((TextView) view);
        }

        private void saveShadow(TextView view) {
            shadow = view.getShadowColor();
            radius = view.getShadowRadius();
            dx = view.getShadowDx();
            dy = view.getShadowDy();
        }

        void apply(TextView view) {
            if (view.getCurrentTextColor() != Color.WHITE) {
                text = view.getTextColors();
                view.setTextColor(Color.WHITE);
            }
            ColorStateList linkColors = view.getLinkTextColors();
            if (linkColors != null && linkColors.getColorForState(view.getDrawableState(),
                    linkColors.getDefaultColor()) != Color.WHITE) {
                links = linkColors;
                view.setLinkTextColor(Color.WHITE);
            }
            float density = view.getResources().getDisplayMetrics().density;
            float blur = Math.max(1f, 2f * density);
            float offset = Math.max(1f, density);
            if (view.getShadowColor() != SHADOW || view.getShadowRadius() != blur ||
                    view.getShadowDx() != 0f || view.getShadowDy() != offset) {
                saveShadow(view);
                view.setShadowLayer(blur, 0f, offset, SHADOW);
            }

            CharSequence caption = view.getText();
            if (!(caption instanceof Spanned) || caption.length() == 0) return;
            Spanned rich = (Spanned) caption;
            if (rich.getSpanStart(span) == 0 && rich.getSpanEnd(span) == rich.length()) return;
            if (lastCaption != null && lastCaption.get() == caption) return;
            if (rich.getSpans(0, rich.length(), CharacterStyle.class).length == 0) {
                lastCaption = new WeakReference<>(caption);
                return;
            }
            // Preserve links and the model's text without copying NoCopySpan watchers.
            SpannableStringBuilder copy = new SpannableStringBuilder(caption);
            copy.setSpan(span, 0, copy.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            view.setText(copy, TextView.BufferType.SPANNABLE);
            lastCaption = new WeakReference<>(view.getText());
        }

        void restore(TextView view) {
            view.removeOnAttachStateChangeListener(this);
            if (view.getCurrentTextColor() == Color.WHITE) view.setTextColor(text);
            if (links != null && view.getLinkTextColors() != null &&
                    view.getLinkTextColors().getDefaultColor() == Color.WHITE) {
                view.setLinkTextColor(links);
            }
            if (view.getShadowColor() == SHADOW) view.setShadowLayer(radius, dx, dy, shadow);
            CharSequence value = view.getText();
            if (value instanceof Spannable) ((Spannable) value).removeSpan(span);
        }
    }
}
