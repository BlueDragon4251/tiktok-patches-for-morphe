package app.morphe.extension.tiktok.theme;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

/** Repair neutral stock paints inside known TikTok panels. All entry points run on the UI thread. */
final class ThemePanelContrast {
    private enum Area { SCAN, PROFILE, BIO, SIDEBAR, CELL, INBOX, SEARCH, SHARE, COMMENTS, PREFS, DIALOG, GRID }
    private static final SparseArray<String> NAMES = new SparseArray<>();
    private static final WeakHashMap<View, Saved> CHANGES = new WeakHashMap<>();
    private static final WeakHashMap<View, Long> NEXT = new WeakHashMap<>();

    static void apply(View root) { run(root, Area.SCAN); }

    static boolean ownsPlane(View view) {
        Saved value = CHANGES.get(view);
        return value != null && value.plane != null && view.getBackground() == value.plane;
    }

    static void settingsInsets(View root) {
        // On edge-to-edge builds, the areas outside hb_ are drawn by the host, not system bars.
        View host = root.findViewById(0x7f0a625f);
        if (host == null || host.findViewById(0x7f0a1a66) == null) return;
        ThemePanelContrast panel = new ThemePanelContrast(root.getContext());
        // Some builds inset the ComposeView itself, others inset an unnamed intermediate
        // wrapper. Supply the actual backing plane all the way up to the host.
        View content = host.findViewById(0x7f0a1a66);
        for (int i = 0; i < 6 && content != null; i++) {
            panel.plane(content);
            if (content == host || !(content.getParent() instanceof View)) break;
            content = (View) content.getParent();
        }
    }
    static void profile(View root) { run(root, Area.PROFILE); }
    static void sidebar(View root) { run(root, Area.SIDEBAR); }
    static void search(View root) { run(root, Area.SEARCH); }
    static void recognizeDialog(View window) {
        // Only fixed TikTok headings, no matching on recipient names or text in input fields.
        java.util.ArrayDeque<View> queue = new java.util.ArrayDeque<>();
        queue.add(window);
        for (int i = 0; !queue.isEmpty() && i < 100; i++) {
            View view = queue.removeFirst();
            if (view.getVisibility() != View.VISIBLE || view instanceof WebView
                    || view instanceof EditText) continue;
            if (view instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) view;
                // A separate comments window has no fixed heading. Only style its sheet.
                if (commentSheet(group)) {
                    run(group, Area.COMMENTS);
                    return;
                }
                for (int j = 0; j < group.getChildCount() && queue.size() < 100; j++) {
                    queue.addLast(group.getChildAt(j));
                }
            } else if (view instanceof TextView) {
                CharSequence raw = ((TextView) view).getText();
                if (raw == null || raw.length() > 80) continue;
                String title = raw.toString().trim();
                if ("Senden an".equals(title) || "Send to".equals(title) || "Share to".equals(title)) {
                    run(window, Area.SHARE);
                    return;
                }
                if ("Willkommen im MINT-Feed".equals(title) || "Welcome to the STEM feed".equals(title)
                        || "Dein Avatar, dein Style".equals(title)
                        || "Automatische Anpassung aktivieren".equals(title)
                        || "Abonnieren, um Updates per E-Mail zu erhalten?".equals(title)
                        || "Feedback".equals(title) || "Mit Medien".equals(title) || "With media".equals(title)) {
                    run(window, Area.DIALOG);
                    return;
                }
            }
        }
    }

    private static void run(View root, Area area) {
        if (root == null || !root.isShown()) return;
        try {
            long now = SystemClock.uptimeMillis();
            Long next = NEXT.get(root);
            if (next != null && now < next) return;
            NEXT.put(root, now + 240L);
            Context context = root.getContext();
            if ("default".equals(ThemeStateStore.currentPreset(context))) {
                restore(root);
                return;
            }
            new ThemePanelContrast(context).visit(root, area, 0);
        } catch (RuntimeException | LinkageError ignored) { }
    }

    static void restore(View root) {
        if (root == null || CHANGES.isEmpty()) return;
        View window = root.getRootView();
        Iterator<Map.Entry<View, Saved>> it = CHANGES.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<View, Saved> item = it.next();
            View view = item.getKey();
            if (view == null || (view.isAttachedToWindow() && view.getRootView() != window)) continue;
            try { item.getValue().restore(view); } catch (RuntimeException | LinkageError ignored) { }
            it.remove();
        }
    }

    private final int surface, text, secondary;
    private int remaining = 2400;

    private ThemePanelContrast(Context context) {
        surface = ThemeEngine.surfaceColor(context);
        text = ThemeEngine.textColor(context);
        secondary = ThemeEngine.secondaryTextColor(context);
    }

    private static String name(View view) {
        int id = view.getId();
        if ((id >>> 24) != 0x7f) return "";
        String cached = NAMES.get(id);
        if (cached != null) return cached;
        try {
            String value = view.getResources().getResourceEntryName(id);
            NAMES.put(id, value);
            return value;
        } catch (Resources.NotFoundException ignored) { return ""; }
    }

    private static boolean child(ViewGroup group, String id) {
        for (int i = 0; i < group.getChildCount(); i++) {
            if (id.equals(name(group.getChildAt(i)))) return true;
        }
        return false;
    }

    // Both the sheet and its nested list are ku8 -> qb_. Only the outer pair
    // directly owns h0g. Do not search through unrelated pages or read user text.
    private static boolean commentSheet(ViewGroup sheet) {
        if (sheet.getId() != 0x7f0a2d2e || !sheet.isShown() || sheet.getAlpha() == 0f) return false;
        for (int i = 0; i < sheet.getChildCount(); i++) {
            View child = sheet.getChildAt(i);
            if (child.getId() != 0x7f0a4a85 || !(child instanceof ViewGroup)
                    || child.getVisibility() != View.VISIBLE) continue;
            ViewGroup column = (ViewGroup) child;
            for (int j = 0; j < column.getChildCount(); j++) {
                if (column.getChildAt(j).getId() == 0x7f0a18b1) return true;
            }
        }
        return false;
    }

    // Require a visible feed header and two staggered columns with actual text below thumbnails.
    // Avoid three-column profile grids, linear chat lists and the vertical player.
    private static boolean communityGrid(ViewGroup grid) {
        int width = grid.getWidth();
        if (width <= 0 || grid.getChildCount() < 3 || grid.getHeight() < width
                || width < grid.getRootView().getWidth() * .9f || !grid.isShown()) return false;
        int left = 0, right = 0, cards = 0;
        for (int i = 0; i < Math.min(10, grid.getChildCount()); i++) {
            View item = grid.getChildAt(i);
            if (!(item instanceof ViewGroup) || item.getVisibility() != View.VISIBLE) continue;
            if (item.getWidth() < width * .44f || item.getWidth() > width * .51f
                    || item.getHeight() < width * .36f) continue;
            if (item.getLeft() < width / 8) left++;
            else if (Math.abs(item.getLeft() - width / 2) < width / 10) right++;
            if (cards < 2 && cardText((ViewGroup) item, 0)) cards++;
        }
        if (left == 0 || right == 0 || cards < 2) return false;
        View header = grid.getRootView().findViewById(0x7f0a8624);
        View tabs = header == null ? null : header.findViewById(0x7f0a6d86);
        return tabs != null && tabs.isShown();
    }

    private static boolean cardText(ViewGroup group, int depth) {
        if (depth > 5) return false;
        for (int i = 0; i < Math.min(group.getChildCount(), 10); i++) {
            View child = group.getChildAt(i);
            if (child instanceof TextView && child.getVisibility() == View.VISIBLE) return true;
            if (child instanceof ViewGroup && cardText((ViewGroup) child, depth + 1)) return true;
        }
        return false;
    }

    // Each g91 row in pfo holds a padded wrapper around g94. The rounded caps are
    // separate from the text background. Match these three levels, including ID-less
    // strips, without changing the icon, toggle, preview pictures or other cells.
    private void preferenceEnds(ViewGroup row) {
        if (row.getId() != 0x7f0a1495 || !(row.getParent() instanceof ViewGroup)
                || ((View) row.getParent()).getId() != 0x7f0a45d0 || row.getWidth() == 0) return;
        for (int i = 0; i < row.getChildCount(); i++) {
            View wrapper = row.getChildAt(i);
            if (!(wrapper instanceof ViewGroup)) continue;
            View cell = wrapper.findViewById(0x7f0a1498);
            if (cell == null || cell.getParent() != wrapper || cell.getHeight() == 0
                    || cell.getWidth() < row.getWidth() * .8f) continue;
            int extra = row.getHeight() - cell.getHeight();
            if (extra <= 0 || extra > 20 * row.getResources().getDisplayMetrics().density) continue;
            tintBacking(row);
            tintBacking(wrapper);
            tintStrips(row, cell.getWidth(), extra);
            tintStrips((ViewGroup) wrapper, cell.getWidth(), extra);
            return;
        }
    }

    private void tintStrips(ViewGroup parent, int width, int extra) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View strip = parent.getChildAt(i);
            if (strip.getId() != View.NO_ID || strip.getWidth() < width * .9f
                    || strip.getHeight() <= 0 || strip.getHeight() > extra
                    || strip instanceof TextView || strip instanceof ImageView
                    || strip.isClickable() || strip instanceof ViewGroup) continue;
            tintBacking(strip);
        }
    }

    private void tintBacking(View view) {
        if (view.getBackground() == null) return;
        ColorStateList current = view.getBackgroundTintList();
        Saved state = CHANGES.get(view);
        boolean ours = state != null && state.fill != null && state.fill == current;
        if (ours && current.getDefaultColor() == surface) return;
        if (current != null && !ours && !neutral(current.getDefaultColor())) return;
        if (state == null) state = save(view);
        if (!ours) state.nativeFill = current;
        view.setBackgroundTintList(state.fill = ColorStateList.valueOf(surface));
    }

    private void visit(View view, Area area, int depth) {
        if (remaining-- <= 0 || depth > 64 || view.getVisibility() != View.VISIBLE || view.getAlpha() == 0f
                || view instanceof WebView || view instanceof Button) return;
        String id = name(view);
        String cls = view.getClass().getSimpleName();
        if (view instanceof EditText) {
            if ((area == Area.SEARCH && id.equals("k4b")) || (area == Area.COMMENTS && id.equals("gxs"))) {
                EditText search = (EditText) view;
                label(search, id, true);
                ColorStateList hint = search.getHintTextColors();
                Saved state = CHANGES.get(view);
                if (hint != null && (state == null || state.hint != hint
                        || hint.getDefaultColor() != secondary)) {
                    if (state == null) state = save(view);
                    if (hint != state.hint) state.nativeHint = hint;
                    search.setHintTextColor(state.hint = ColorStateList.valueOf(secondary));
                }
            }
            return;
        }
        if (cls.equals("TuxNavBar")) {
            ThemeNativeTargets.header(view);
            return;
        }
        if (cls.equals("TuxButton") || cls.endsWith("Button") || cls.equals("FixedRatioFrameLayout")
                || cls.contains("Avatar") || cls.contains("ComposeView") || cls.startsWith("Interact")
                || cls.equals("VerticalViewPager") || cls.equals("FeedSwipeRefreshLayout")
                || id.equals("video_seek_bar") || id.equals("x8d") || id.equals("h9s") || id.equals("qn7")
                || id.startsWith("chat_") || id.startsWith("message_bubble")) return;

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            if (area == Area.PREFS && id.equals("g91")) preferenceEnds(group);
            // Both the native preferences list and profile drawer use the same TUX text cell.
            if (area == Area.SCAN && communityGrid(group)) {
                area = Area.GRID;
                plane(group);
            } else if (commentSheet(group)) {
                area = Area.COMMENTS;
            } else if (id.equals("pfo") && (child(group, "g91") || child(group, "theme_cell_container"))) {
                area = Area.PREFS;
            } else if (cls.equals("03NF") && group.getParent() instanceof ViewGroup
                    && child((ViewGroup) group.getParent(), "video_language_cell")) {
                // This host also paints an unnamed wrapper between each row and its g94 cell.
                area = Area.CELL;
            } else if ((id.equals("g94") || cls.equals("ConstraintLayout"))
                    && child(group, "title_tv") && (child(group, "tux_textCell_accessory")
                    || (id.equals("g94") && child(group, "subtitle_tv")))) {
                area = Area.CELL;
            } else if (id.equals("v_i") && (area == Area.PROFILE
                    || (group.getParent() instanceof View && name((View) group.getParent()).equals("x7s")))) {
                area = Area.BIO;
            } else if (area == Area.PROFILE && id.equals("text_navigation")) {
                area = Area.BIO;
            } else if (id.equals("l6f") && child(group, "na8") && child(group, "n9d")) {
                area = Area.INBOX;
            } else if (id.equals("y1t") && cls.equals("MultiSelectConstraintLayout")) {
                area = Area.INBOX;
            } else if ((id.equals("co8") && child(group, "top_status") && child(group, "l93"))
                    || (id.equals("lxw") && child(group, "lxs") && child(group, "ly0"))) {
                area = Area.SEARCH;
            } else if (id.equals("share_panel") || id.equals("share_sheet") || cls.endsWith("SharePanel")) {
                area = Area.SHARE;
            }
        }

        // Flat and rounded end caps are separate Views, not children of the text cells.
        if ((id.equals("eqm") || id.equals("eqt")) && view.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view.getParent();
            if (child(parent, "knc") || child(parent, "wiv")) fill(view, true);
        }
        if (area != Area.SCAN && area != Area.PROFILE) {
            // Exact neutral planes verified on the Galaxy. TUX can paint these white even
            // with no ColorDrawable, so an optional background tint alone is insufficient.
            if ((area == Area.INBOX && (id.equals("v_status_bar") || id.equals("ey0")
                    || id.equals("na8") || id.equals("na6")))
                    || (area == Area.SEARCH && id.equals("lxs"))
                    || (area == Area.CELL && id.equals("g94"))
                    || (area == Area.COMMENTS && (view.getId() == 0x7f0a4a85 || id.equals("h0e")
                            || id.equals("h0d") || id.equals("yl5") || id.equals("h0g")
                            || id.equals("ku9") || id.equals("w6a") || id.equals("hdk")
                            || id.equals("kah") || id.equals("niv") || id.equals("gxr")
                            || id.equals("nf5") || id.equals("gxq")))
                    || (area == Area.PREFS && (id.equals("text_container") || id.equals("theme_cell_container")))) {
                plane(view);
            }
            if (area == Area.COMMENTS && id.equals("oyb")) fill(view, true);
            if (area == Area.DIALOG && view instanceof TextView && view.getParent() instanceof ViewGroup) {
                View parent = (View) view.getParent();
                if (parent.getWidth() > view.getRootView().getWidth() * .7f) plane(parent);
            }
            if (view instanceof TextView) {
                boolean commentLabel = area == Area.COMMENTS && (id.equals("yl4")
                        || (id.equals("title") && view.getParent() instanceof View
                        && ((View) view.getParent()).getId() == 0x7f0a1abb)); // hdk -> author
                label((TextView) view, id, commentLabel);
            } else if (view instanceof ImageView && cls.equals("TuxIconView") && isControl(area, id)) {
                icon((ImageView) view, area == Area.SHARE || (area == Area.COMMENTS && (id.equals("e9k") || id.equals("n7u"))));
            } else if (view instanceof ViewGroup && !(area == Area.COMMENTS
                    && (view.getId() == 0x7f0a39f4 || view.getId() == 0x7f0a1823))) {
                // n8l and gwm are transparent siblings over the header, including the close icon.
                // An opaque background on either hides the heading underneath.
                fill(view, area == Area.CELL || area == Area.PREFS || area == Area.COMMENTS
                        || area == Area.DIALOG || area == Area.SHARE || (area == Area.SEARCH && id.equals("lxs")));
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            // Topmost panels first. Hidden pages can retain thousands of feed descendants.
            for (int i = group.getChildCount() - 1; i >= 0 && remaining > 0; i--) {
                visit(group.getChildAt(i), area, depth + 1);
            }
        }
    }

    private static boolean isControl(Area area, String id) {
        if (area == Area.COMMENTS) return id.equals("n7u") || id.equals("e9k") || id.equals("o_8")
                || id.equals("o4t") || id.equals("nxq") || id.equals("n7l");
        if (area == Area.SHARE || area == Area.DIALOG) return true;
        if (area == Area.SEARCH) return id.equals("ly2") || id.equals("lxo") || id.equals("e9l");
        if (area == Area.INBOX) return id.equals("hso") || id.equals("mua") || id.equals("ipx") || id.equals("nxc");
        return area == Area.CELL || area == Area.BIO || area == Area.SIDEBAR;
    }

    private static boolean neutral(int value) {
        int r = Color.red(value), g = Color.green(value), b = Color.blue(value);
        return Color.alpha(value) >= 45 && Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) <= 48;
    }

    private static int brightness(int value) {
        return (54 * Color.red(value) + 183 * Color.green(value) + 19 * Color.blue(value)) >> 8;
    }

    private boolean unreadable(int nativeColor) {
        return neutral(nativeColor) && Math.abs(brightness(nativeColor) - brightness(surface))
                * Color.alpha(nativeColor) < 105 * 255;
    }

    private void label(TextView view, String id, boolean force) {
        Saved saved = CHANGES.get(view);
        ColorStateList colors = view.getTextColors();
        boolean ours = saved != null && saved.label == colors;
        if (!force && !ours && !unreadable(view.getCurrentTextColor())) return;
        boolean detail = id.equals("subtitle_tv") || id.equals("osy") || id.equals("va8")
                || id.equals("ou_") || id.equals("pg1") || id.equals("na_") || id.equals("lxz")
                || id.equals("ly3") || id.equals("l6d") || id.equals("t0y");
        int wanted = detail ? secondary : text;
        if (ours && colors.getDefaultColor() == wanted) return;
        if (saved == null) saved = save(view);
        if (!ours) saved.nativeLabel = colors;
        saved.label = new ColorStateList(new int[][] { {-android.R.attr.state_enabled}, {} },
                new int[] { secondary, wanted });
        view.setTextColor(saved.label);
    }

    private void icon(ImageView view, boolean force) {
        ColorStateList tint = view.getImageTintList();
        Saved saved = CHANGES.get(view);
        boolean ours = saved != null && saved.icon != null && saved.icon == tint;
        if (!force && !ours && tint != null && !unreadable(tint.getDefaultColor())) return;
        if (saved == null) saved = save(view);
        if (saved.filter == null || saved.filterColor != text) {
            saved.filter = new android.graphics.PorterDuffColorFilter(text, android.graphics.PorterDuff.Mode.SRC_IN);
            saved.filterColor = text;
        }
        if (view.getColorFilter() != saved.filter) {
            if (view.getColorFilter() != saved.appliedFilter) saved.nativeFilter = view.getColorFilter();
            view.setColorFilter(saved.filter);
            saved.appliedFilter = view.getColorFilter();
        }
        if (ours && tint.getDefaultColor() == text) return;
        if (!ours) saved.nativeIcon = tint;
        view.setImageTintList(saved.icon = ColorStateList.valueOf(text));
    }

    private void plane(View view) {
        Saved state = CHANGES.get(view);
        Drawable current = view.getBackground();
        int color = surface | 0xff000000;
        if (state != null && state.plane != null && current == state.plane
                && state.plane.getColor() == color && view.getBackgroundTintList() == null) return;
        if (state == null) state = save(view);
        if (state.plane == null || state.plane != current) {
            state.nativePlane = current;
            if (state.fill == null || view.getBackgroundTintList() != state.fill) {
                state.nativeFill = view.getBackgroundTintList();
            }
            state.fill = null;
        }
        int left = view.getPaddingLeft(), top = view.getPaddingTop();
        int right = view.getPaddingRight(), bottom = view.getPaddingBottom();
        if (view.getBackgroundTintList() != null) view.setBackgroundTintList(null);
        view.setBackground(state.plane = new ColorDrawable(color));
        if (view.getPaddingLeft() != left || view.getPaddingRight() != right
                || view.getPaddingTop() != top || view.getPaddingBottom() != bottom) {
            view.setPadding(left, top, right, bottom);
        }
    }

    private void fill(View view, boolean shapes) {
        Drawable drawable = view.getBackground();
        if (drawable == null) return;
        ColorStateList tint = view.getBackgroundTintList();
        Saved saved = CHANGES.get(view);
        boolean ours = saved != null && saved.fill != null && saved.fill == tint;
        if (ours && tint.getDefaultColor() == surface) return;
        if (!ours) {
            if (shapes && drawable instanceof RippleDrawable && ((RippleDrawable) drawable).getNumberOfLayers() > 0)
                drawable = ((RippleDrawable) drawable).getDrawable(0);
            int current;
            if (tint != null) current = tint.getDefaultColor();
            else if (drawable instanceof ColorDrawable) current = ((ColorDrawable) drawable).getColor();
            else if (shapes && Build.VERSION.SDK_INT >= 24 && drawable instanceof GradientDrawable) {
                ColorStateList color = ((GradientDrawable) drawable).getColor();
                if (color == null) return;
                current = color.getDefaultColor();
            } else return;
            if (!neutral(current) || Color.alpha(current) < 210 || Math.abs(brightness(current) - brightness(surface)) < 110) return;
        }
        if (saved == null) saved = save(view);
        if (!ours) saved.nativeFill = tint;
        view.setBackgroundTintList(saved.fill = ColorStateList.valueOf(surface));
    }

    private static Saved save(View view) {
        Saved saved = new Saved();
        CHANGES.put(view, saved);
        return saved;
    }

    // Restore only the values that the panel still owns after a native rebind.
    private static final class Saved {
        ColorStateList nativeLabel, label, nativeIcon, icon, nativeFill, fill;
        android.graphics.ColorFilter filter, appliedFilter, nativeFilter;
        int filterColor;
        ColorStateList nativeHint, hint;
        ColorDrawable plane;
        Drawable nativePlane;
        void restore(View view) {
            if (plane != null && view.getBackground() == plane && view.getBackgroundTintList() == null) {
                view.setBackground(nativePlane);
                view.setBackgroundTintList(nativeFill);
            }
            if (hint != null && ((EditText) view).getHintTextColors() == hint) {
                ((EditText) view).setHintTextColor(nativeHint);
            }
            if (label != null && ((TextView) view).getTextColors() == label) ((TextView) view).setTextColor(nativeLabel);
            if (appliedFilter != null && ((ImageView) view).getColorFilter() == appliedFilter) {
                ((ImageView) view).setColorFilter(nativeFilter);
            }
            if (icon != null && ((ImageView) view).getImageTintList() == icon) ((ImageView) view).setImageTintList(nativeIcon);
            if (fill != null && view.getBackgroundTintList() == fill) view.setBackgroundTintList(nativeFill);
        }
    }
}
