package app.morphe.extension.tiktok.plus;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class BlueToolsTest {
    static final class OldPanel {
        public Object LJII() { return "old"; }
    }
    static final class CurrentPanel {
        public Object getCurrentAweme() { return "new"; }
        public Object LJII() { throw new AssertionError(); }
    }

    @Test public void gettersResolveTheCorrectActivePostWithoutOpeningAnAccount() {
        assertEquals("new", BlueTools.panelAweme(new CurrentPanel()));
        assertEquals("old", BlueTools.panelAweme(new OldPanel()));
        assertNull(BlueTools.panelAweme(null));
        assertNull(BlueTools.panelAweme(new Object()));
        assertEquals("", BlueTools.account());
        assertEquals("", BlueTools.handle());
    }

    @Test public void runtimePreferenceCannotActivateAnUnselectedPatch() {
        Context c = RuntimeEnvironment.getApplication();
        BlueTools.installSearch();
        BlueTools.installComments();
        BlueTools.boot(c);
        assertFalse(BlueTools.enabled("comments"));
        assertFalse(BlueTools.enabled("search"));
        BlueTools.preferences(c).edit().putBoolean("series", true).putBoolean("search", true).apply();
        BlueTools.refresh();
        assertTrue(BlueTools.enabled("search"));
        assertFalse(BlueTools.enabled("series"));
        assertFalse(BlueTools.enabled("comments"));
        assertFalse(BlueTools.enabled("unknown"));
        BlueTools.preferences(c).edit().clear().apply();
        BlueTools.refresh();
        assertFalse(BlueTools.enabled("search"));
    }

    @Test public void multipleCallsKeepOneMovableShortcutAndHideRestoresTheRoot() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(a) {
            @Override public boolean hasWindowFocus() { return true; }
        };
        root.layout(0, 0, 1080, a.getResources().getDisplayMetrics().heightPixels);
        ToolMenu.update(a, root);
        ToolMenu.update(a, root);
        assertEquals(1, root.getChildCount());
        View child = root.getChildAt(0);
        assertEquals("BlueIT tools", child.getContentDescription());
        assertTrue(child.isClickable());
        BlueTools.preferences(a).edit().putBoolean("hide", true).apply();
        ToolMenu.update(a, root);
        assertEquals(0, root.getChildCount());
    }
}
