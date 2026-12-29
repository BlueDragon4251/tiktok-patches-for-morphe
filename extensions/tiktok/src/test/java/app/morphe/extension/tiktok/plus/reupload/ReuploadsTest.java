package app.morphe.extension.tiktok.plus.reupload;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.PixelCopy;
import android.view.SurfaceView;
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

    @Test public void statusDistinguishesSamplingFromAnActualComparison() {
        VideoPattern empty = new VideoPattern(8800);
        assertTrue(Reuploads.describe(empty, false, false, false, 0).contains("surface"));
        assertTrue(Reuploads.describe(empty, true, true, false, 0).contains("0/5"));
        assertTrue(Reuploads.describe(new VideoPattern(1000), false, false, false, 0).contains("length"));
        VideoPattern full = clip(8800, 0);
        assertTrue(Reuploads.describe(full, true, true, false, 0).contains("Checking"));
        assertTrue(Reuploads.describe(full, true, true, true, 0).contains("No match"));
        assertTrue(Reuploads.describe(full, true, true, true, VideoPattern.POSSIBLE).contains("Similar"));
        assertTrue(Reuploads.describe(full, true, true, true, VideoPattern.STRONG).contains("High-confidence"));
        Reuploads.disable();
        assertTrue(Reuploads.status().contains("Waiting for playback"));
    }

    private static FrameLayout add(FrameLayout parent, int id) {
        FrameLayout child = new FrameLayout(parent.getContext());
        child.setId(id);
        parent.addView(child);
        return child;
    }

    @Test public void foregroundDetailTakesPriorityAndAnOpenProfileBlocksCapture() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(a);
        a.setContentView(root);
        add(root, 0x7f0a9a2c);
        FrameLayout player = add(root, 0x7f0a6dd0);
        FrameLayout feed = add(player, 0x7f0a69fc);
        add(player, 0x7f0a0dae);
        add(player, 0x7f0a71f8);
        FrameLayout profile = add(root, 0x7f0a64fe);
        add(profile, 0x7f0a5249);
        int exact = View.MeasureSpec.EXACTLY;
        root.measure(View.MeasureSpec.makeMeasureSpec(300, exact), View.MeasureSpec.makeMeasureSpec(500, exact));
        root.layout(0, 0, 300, 500);
        assertSame(feed, Reuploads.detailFeed(root));
        assertTrue(Reuploads.profileCovers(feed));
        profile.setVisibility(View.GONE);
        assertFalse(Reuploads.profileCovers(feed));
        player.setVisibility(View.INVISIBLE);
        assertNull(Reuploads.detailFeed(root));
    }

    @Test public void distinguishesReadbackFailuresFromRejectedVideoFrames() {
        assertTrue(Reuploads.copyError(PixelCopy.ERROR_SOURCE_NO_DATA).contains("queued"));
        assertTrue(Reuploads.copyError(PixelCopy.ERROR_SOURCE_INVALID).contains("protected"));
        assertTrue(Reuploads.copyError(PixelCopy.ERROR_TIMEOUT).contains("timed out"));
        assertTrue(Reuploads.copyError(PixelCopy.ERROR_DESTINATION_INVALID).contains("destination"));
        int[] empty = new int[144];
        assertTrue(VideoPattern.inspect(empty, 500).reason.contains("Empty"));
        Arrays.fill(empty, 0xff101010);
        assertTrue(VideoPattern.inspect(empty, 500).reason.contains("contrast"));
        empty[78] = 0;
        assertTrue(VideoPattern.inspect(empty, 500).reason.contains("Transparent"));
        empty[78] = 0xffffffff;
        assertTrue(VideoPattern.inspect(empty, 500).reason.contains("detail"));
        assertNull(VideoPattern.inspect(image(5, 0), 500).reason);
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

    private static final class VideoViewCellRootView extends FrameLayout {
        VideoViewCellRootView(Context c) { super(c); }
    }

    private static void layout(FrameLayout root) {
        int exact = View.MeasureSpec.EXACTLY;
        root.measure(View.MeasureSpec.makeMeasureSpec(200, exact), View.MeasureSpec.makeMeasureSpec(250, exact));
        root.layout(0, 0, 200, 250);
    }

    @Test public void emptySurfaceCanYieldOnlyToTheSameRevalidatedPlayerOnce() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(a);
        a.setContentView(root);
        VerticalViewPager pager = new VerticalViewPager(a);
        pager.setId(0x7f0a9b0f);
        add(root, 0x7f0a9a2c).addView(pager);
        VideoViewCellRootView cell = new VideoViewCellRootView(a);
        cell.setId(0x7f0a9a4f);
        pager.addView(cell);
        add(cell, 0x7f0a8843).addView(new SurfaceView(a)); // outside player
        FrameLayout player = add(cell, 0x7f0a5c76);
        SurfaceView first = new SurfaceView(a), second = new SurfaceView(a);
        player.addView(first);
        add(player, 123).addView(second);
        layout(root);
        Reuploads.Sources before = Reuploads.sources(root);
        assertNotNull(before);
        assertEquals(2, before.count);
        assertSame(first, before.first);
        Reuploads.Sources fresh = Reuploads.sources(root);
        int empty = PixelCopy.ERROR_SOURCE_NO_DATA;
        assertSame(second, before.alternative(fresh, first, empty, false, false));
        assertTrue(fresh.contains(cell, player, second));
        assertFalse(fresh.contains(root, player, second));
        assertFalse(fresh.contains(cell, root, second));
        for (int result : new int[]{PixelCopy.SUCCESS, PixelCopy.ERROR_SOURCE_INVALID,
                PixelCopy.ERROR_UNKNOWN, PixelCopy.ERROR_TIMEOUT, PixelCopy.ERROR_DESTINATION_INVALID}) {
            assertNull(before.alternative(fresh, first, result, false, false));
        }
        assertNull(before.alternative(fresh, first, empty, true, false));
        assertNull(before.alternative(fresh, first, empty, false, true));
        assertNull(before.alternative(fresh, second, empty, false, false));
        assertNull(before.alternative(null, first, empty, false, false));
        second.setVisibility(View.INVISIBLE);
        assertNull(before.alternative(Reuploads.sources(root), first, empty, false, false));
        player.addView(new SurfaceView(a));
        layout(root);
        assertNull(before.alternative(Reuploads.sources(root), first, empty, false, false));
        second.setVisibility(View.VISIBLE);
        layout(root);
        Reuploads.Sources ambiguous = Reuploads.sources(root);
        assertEquals(3, ambiguous.count);
        assertNull(ambiguous.alternative(ambiguous, first, empty, false, false));
        player.removeViewAt(2);
        second.setVisibility(View.GONE);
        player.addView(new TextureView(a));
        layout(root);
        Reuploads.Sources mixed = Reuploads.sources(root);
        assertEquals(2, mixed.count);
        assertNull(mixed.alternative(mixed, first, empty, false, false));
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
