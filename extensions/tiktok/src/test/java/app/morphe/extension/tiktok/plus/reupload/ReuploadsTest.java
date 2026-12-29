package app.morphe.extension.tiktok.plus.reupload;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public class ReuploadsTest {
    @Rule public TemporaryFolder cache = new TemporaryFolder();

    private static int[] image(int seed, int brightness) {
        Random random = new Random(seed);
        int[] pixels = new int[VideoPattern.GRID * VideoPattern.GRID];
        for (int i = 0; i < pixels.length; i++) {
            int y = random.nextInt(160) + 40 + brightness;
            pixels[i] = 0xff000000 | y * 0x010101;
        }
        return pixels;
    }

    private static VideoPattern clip(int duration, int brightness) {
        VideoPattern clip = new VideoPattern(duration);
        int[] times = {400, 1300, 2200, 3100, 4150};
        for (int i = 0; i < times.length; i++) {
            assertEquals(i, clip.slot(times[i]));
            clip.frames[i] = VideoPattern.sample(image(i, brightness), times[i]);
            assertNotNull(clip.frames[i]);
        }
        return clip;
    }

    @Test public void rejectsFlatTransparentAndStaticContent() {
        int[] plain = new int[144];
        Arrays.fill(plain, 0xff808080);
        assertNull(VideoPattern.sample(plain, 1000));
        int[] translucent = image(123, 8);
        translucent[78] = 0;
        assertNull(VideoPattern.sample(translucent, 1000));
        VideoPattern same = clip(8800, 0);
        for (int i = 1; i < 5; i++) same.frames[i] = VideoPattern.sample(image(0, 0), same.frames[i].ms);
        assertFalse(same.moving());
        assertEquals(VideoPattern.NONE, same.compare(same));
    }

    @Test public void highConfidenceRequiresTemporalAndDurationAgreement() {
        VideoPattern original = clip(8800, 0);
        VideoPattern second = clip(8800, 25);
        assertEquals(VideoPattern.STRONG, original.compare(second));
        assertEquals(VideoPattern.POSSIBLE, original.compare(clip(8950, 0)));
        assertEquals(VideoPattern.NONE, original.compare(clip(9100, 0)));
        second.frames[4] = null;
        assertEquals(VideoPattern.POSSIBLE, original.compare(second));
        second.frames[3] = null;
        second.frames[2] = null;
        assertEquals(VideoPattern.NONE, original.compare(second));
        second = original.snapshot();
        second.frames[4] = VideoPattern.sample(image(451, 0), 4150);
        assertEquals(VideoPattern.NONE, original.compare(second));
    }

    @Test public void skipsShortClipsAndNeverAdvancesOnAnIntroAlone() {
        assertEquals(-1, new VideoPattern(3900).slot(700));
        VideoPattern longVideo = new VideoPattern(120000);
        assertEquals(-1, longVideo.slot(9000));
        assertEquals(4, longVideo.slot(10200));
        assertEquals(-1, longVideo.slot(11300));
        System.arraycopy(clip(8800, 0).frames, 0, longVideo.frames, 0, 4);
        longVideo.frames[4] = VideoPattern.sample(image(4, 0), 10200);
        assertEquals(VideoPattern.POSSIBLE, longVideo.compare(longVideo));
    }

    @Test public void persistsOnlyPatternsScopedToKnownAccountAndDifferentVideo() throws Exception {
        File folder = cache.newFolder();
        ReuploadHistory db = new ReuploadHistory(folder);
        VideoPattern pattern = clip(8800, 0);
        assertEquals(0, db.remember("", "clip", pattern, 5));
        assertEquals(0, db.remember("known-account", "-1", pattern, 6));
        assertEquals(0, folder.listFiles().length);
        assertEquals(0, db.remember("known-account", "source-video", pattern, 10));
        assertEquals(0, db.remember("known-account", "source-video", pattern, 11));
        assertEquals(0, db.remember("other-account", "later-video", pattern, 12));
        File file = folder.listFiles()[0];
        String binary = new String(Files.readAllBytes(file.toPath()), StandardCharsets.ISO_8859_1);
        assertFalse(binary.contains("known-account"));
        assertFalse(binary.contains("source-video"));
        assertTrue(file.length() < 400);
        db = new ReuploadHistory(folder);
        assertEquals(VideoPattern.STRONG, db.remember("known-account", "later-video", pattern, 13));
        assertEquals(0, db.remember("known-account", "another", pattern, 13 + ReuploadHistory.RETAIN));
        db.clear();
        assertEquals(0, folder.listFiles().length);
        assertEquals(0, new ReuploadHistory(folder).remember("known-account", "after", pattern, 123));
    }

    @Test public void neverAcceptsSecureWindowsOrOtherRoots() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        assertFalse(Reuploads.allowed(a, new View(a)));
        a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        assertFalse(Reuploads.allowed(a, a.getWindow().getDecorView()));
    }

    private static final class VerticalViewPager extends FrameLayout {
        int calls;
        VerticalViewPager(Context c) { super(c); }
        @Override public boolean canScrollVertically(int direction) { return direction == 1; }
        @Override public boolean performAccessibilityAction(int action, Bundle args) {
            assertEquals(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, action);
            calls++;
            return true;
        }
    }

    @Test public void advancesOnlyMatchingFeedPagerAndRenderer() {
        Context c = RuntimeEnvironment.getApplication();
        VerticalViewPager pager = new VerticalViewPager(c);
        FrameLayout cell = new FrameLayout(c);
        pager.addView(cell);
        TextureView player = new TextureView(c);
        cell.addView(player);
        assertFalse(Reuploads.advance(player));
        pager.setId(0x7f0a9b0f);
        assertFalse(Reuploads.advance(player));
        cell.setId(0x7f0a9a4f);
        assertFalse(Reuploads.advance(cell));
        assertEquals(0, pager.calls);
        assertTrue(Reuploads.advance(player));
        assertEquals(1, pager.calls);
        cell.setId(0x7f0a9ab7);
        assertFalse(Reuploads.advance(player));
        pager.setId(0x7f0a9b7e);
        assertTrue(Reuploads.advance(player));
        assertEquals(2, pager.calls);
    }
}
