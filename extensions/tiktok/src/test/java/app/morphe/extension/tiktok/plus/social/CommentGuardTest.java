package app.morphe.extension.tiktok.plus.social;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class CommentGuardTest {
    private Activity activity;
    private FrameLayout root, panel, toolbar, collapsed;
    private Button send;
    private EditText editor;
    private Map<String, Integer> ids, previous;

    private <T extends View> T add(FrameLayout parent, String name, T child) {
        child.setId(ids.computeIfAbsent(name, key -> View.generateViewId()));
        parent.addView(child, new FrameLayout.LayoutParams(300, 240));
        return child;
    }

    private FrameLayout group(FrameLayout parent, String name) {
        return add(parent, name, new FrameLayout(activity));
    }

    @SuppressWarnings("unchecked")
    @Before public void setup() throws Exception {
        // The test APK has no TikTok resources. Seed the normal ID lookup cache.
        Field field = SocialTools.class.getDeclaredField("IDS");
        field.setAccessible(true);
        ids = (Map<String, Integer>) field.get(null);
        previous = new HashMap<>(ids);
        ids.clear();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        root = new FrameLayout(activity);
        collapsed = group(group(root, "ku8"), "kah");
        add(root, "fgb", new Button(activity)); // unrelated action with the same ID
        panel = group(group(root, "hdd"), "k99");
        editor = add(group(panel, "gxq"), "gxs", new EditText(activity));
        toolbar = group(group(panel, "ykk"), "yki");
        send = add(toolbar, "fgb", new Button(activity));
        activity.setContentView(root);
        layoutRoot();
        SocialTools.useAccount(activity, "301");
    }

    private void layoutRoot() {
        root.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 320, 480);
    }

    @After public void cleanup() {
        SocialTools.disable();
        ids.clear();
        ids.putAll(previous);
    }

    private SocialTools.Session scan() {
        SocialTools.Session screen = new SocialTools.Session(root, false, true, "998");
        screen.scan(activity);
        screen.finish();
        return screen;
    }

    private static GuardBadge badge(SocialTools.Session screen, int kind) {
        for (GuardBadge badge : screen.retained) if (badge.kind == kind) return badge;
        return null;
    }

    @Test public void visibleComposerProtectsOnlyItsOwnUnlabelledButton() {
        SocialTools.Session screen = scan();
        assertEquals(2, screen.retained.size());
        assertSame(panel, badge(screen, GuardBadge.IDENTITY).target);
        GuardBadge confirm = badge(screen, GuardBadge.CONFIRM);
        assertSame(send, confirm.target);
        send.setEnabled(false);
        confirm.onPreDraw();
        screen = scan();
        assertSame(confirm, badge(screen, GuardBadge.CONFIRM));
        assertSame(root, confirm.getParent());
        assertEquals(View.INVISIBLE, confirm.getVisibility());
        assertSame(panel, badge(screen, GuardBadge.IDENTITY).target);
    }

    @Test public void disabledSendIsMeasuredAndCoveredOnFirstEnabledDrawWithoutRescan() {
        int[] clicks = {0};
        send.setOnClickListener(v -> clicks[0]++);
        send.setEnabled(false);
        GuardBadge confirm = badge(scan(), GuardBadge.CONFIRM);
        layoutRoot();
        assertFalse(send.isEnabled());
        assertEquals(View.INVISIBLE, confirm.getVisibility());
        android.graphics.Rect visible = new android.graphics.Rect();
        assertTrue(send.getGlobalVisibleRect(visible));
        assertEquals(visible.width(), confirm.getWidth());
        assertEquals(visible.height(), confirm.getHeight());
        send.setEnabled(true);
        confirm.onPreDraw();
        assertEquals(View.VISIBLE, confirm.getVisibility());
        assertEquals(0, clicks[0]);
    }

    @Test public void staleReleaseEndsOnDisableWindowFocusLossOrDetach() throws Exception {
        GuardBadge confirm = badge(scan(), GuardBadge.CONFIRM);
        Field deadline = GuardBadge.class.getDeclaredField("releaseAt");
        deadline.setAccessible(true);
        deadline.setLong(confirm, Long.MAX_VALUE);
        send.setEnabled(false);
        confirm.onPreDraw();
        send.setEnabled(true);
        confirm.onPreDraw();
        assertEquals(View.VISIBLE, confirm.getVisibility());

        deadline.setLong(confirm, Long.MAX_VALUE);
        confirm.onWindowFocusChanged(false);
        assertEquals(0L, deadline.getLong(confirm));

        deadline.setLong(confirm, Long.MAX_VALUE);
        toolbar.removeView(send);
        assertEquals(0L, deadline.getLong(confirm));
        assertEquals(View.INVISIBLE, confirm.getVisibility());
    }

    @Test public void focusedEditorWinsOverAnEarlierHiddenPanel() {
        FrameLayout hidden = new FrameLayout(activity);
        hidden.setId(ids.get("hdd"));
        group(hidden, "k99");
        hidden.setVisibility(View.GONE);
        root.addView(hidden, 0);
        layoutRoot();
        editor.setFocusableInTouchMode(true);
        assertTrue(editor.requestFocus());
        assertSame(hidden, root.findViewById(ids.get("hdd")));
        SocialTools.Session screen = scan();
        assertSame(panel, badge(screen, GuardBadge.IDENTITY).target);
        assertSame(send, badge(screen, GuardBadge.CONFIRM).target);
    }

    @Test public void incompleteComposerDoesNotCaptureOtherControls() {
        editor.setVisibility(View.GONE);
        SocialTools.Session screen = scan();
        assertNull(badge(screen, GuardBadge.CONFIRM));
        assertSame(collapsed, badge(screen, GuardBadge.IDENTITY).target);
        editor.setVisibility(View.VISIBLE);
        toolbar.setVisibility(View.GONE);
        assertNull(badge(scan(), GuardBadge.CONFIRM));
    }

    @Test public void disablingCommentConfirmationPreservesIdentityOnly() {
        activity.getSharedPreferences("blueit_account_guard_v1", Context.MODE_PRIVATE).edit()
                .putBoolean(ShareLedger.key("302") + ".comment", false).apply();
        SocialTools.useAccount(activity, "302");
        SocialTools.Session screen = scan();
        assertEquals(1, screen.retained.size());
        assertSame(panel, badge(screen, GuardBadge.IDENTITY).target);
    }
}
