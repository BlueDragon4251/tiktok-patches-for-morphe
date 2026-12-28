package dev.blueit.smoke;

import android.app.Activity;
import android.app.Application;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import android.app.Fragment;
import android.app.FragmentManager;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.SystemClock;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Disposable CI emulator only. No logins, remote actions, or user content. */
@SuppressWarnings("deprecation")
public final class BlueITProbe extends Instrumentation {
    private static final String ACTIVITY =
            "com.bytedance.ies.ugc.aweme.commercialize.compliance.personalization.AdPersonalizationActivity";
    private static final String SETTINGS = "app.morphe.extension.tiktok.settings.";
    private static final String FRAGMENT = SETTINGS + "preference.BlueITPreferenceFragment";
    private static final String[] FLAGS = {
        "feedFilter", "seenVideoFilter", "advancedFeedFilter", "featureGateRecorder",
        "feedNavigation", "commentTranslation", "hideCommentQuickReactions",
        "copyCommentsWithoutUsername", "download", "advancedDownloads",
        "originalPhotoModeDownloader", "simSpoof", "captchaPopupSuppression",
        "promotionalBanners", "automaticClearDisplay", "themeEngine", "gestureRemapper",
        "longPressSpeedLock", "disableLongPressQuickShare", "nonPersonalizedSearch",
        "liveSearch", "seekbarThumbnail", "stopVideoLooping", "resumeVideoAfterScroll",
        "externalBrowser", "alwaysShowPublishDate", "diagnostics"
    };
    private static final List<String> OPT_IN = Arrays.asList(
            "automaticClearDisplay", "themeEngine", "diagnostics");
    private static final String[] SECTIONS = {
        "Feed filter", "Feed navigation", "Interface", "Comments and translation",
        "Downloads", "Bypass regional restriction", "App behavior", "Diagnostics"
    };
    private final Bundle report = new Bundle();
    private String profile;
    private String stage = "launch";
    private Activity activity;

    private void mark(String next) {
        stage = next;
        Bundle marker = new Bundle();
        marker.putString("phase", next);
        sendStatus(1, marker);
    }

    private static String detail(Throwable error) {
        Throwable cause = error.getCause() == null ? error : error.getCause();
        for (StackTraceElement frame : error.getStackTrace()) {
            if (frame.getClassName().startsWith("dev.blueit.smoke.")) {
                return cause.getClass().getSimpleName() + "_" + frame.getLineNumber();
            }
        }
        return cause.getClass().getSimpleName();
    }

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        profile = args.getString("profile", "all");
        start();
    }

    // Some hosts wrap Instrumentation. Observe the actual Activity lifecycle instead of
    // waiting without a deadline for startActivitySync's internal idle callback.
    private void startSettings(Intent intent) throws Exception {
        CountDownLatch resumed = new CountDownLatch(1);
        Application app = (Application) getTargetContext().getApplicationContext();
        Application.ActivityLifecycleCallbacks events = new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity a) {
                if (ACTIVITY.equals(a.getClass().getName())) {
                    activity = a;
                    resumed.countDown();
                }
            }
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
            @Override public void onActivityDestroyed(Activity a) {}
        };
        app.registerActivityLifecycleCallbacks(events);
        try {
            app.startActivity(intent);
            mark("await_resume");
            require(resumed.await(25, TimeUnit.SECONDS));
        } finally {
            app.unregisterActivityLifecycleCallbacks(events);
        }
    }

    @Override public void onStart() {
        try {
            boolean all = "all".equals(profile);
            require(all || "default".equals(profile));
            mark("launch");
            Intent intent = new Intent("blueit_service_settings")
                    .setClassName(getTargetContext(), ACTIVITY)
                    .putExtra("blueit_service", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startSettings(intent);
            mark("created");
            require(activity != null && ACTIVITY.equals(activity.getClass().getName()));
            mark("master");
            inspect(() -> {
                PreferenceFragment root = current();
                require(hasHeading(root.getView(), "BlueIT Service"));
                require(find(root, "Feature Gate Lab") != null);
                require((find(root, "Diagnostics") != null) == all);
            });
            mark("flags");
            checkFlags(activity.getClassLoader(), all);
            int count = all ? SECTIONS.length : SECTIONS.length - 1;
            for (int i = 0; i < count; i++) {
                String title = SECTIONS[i];
                mark("section_" + i);
                inspect(() -> {
                    Preference row = find(current(), title);
                    require(row != null && row.isEnabled() && row.getOnPreferenceClickListener() != null);
                    require(row.getOnPreferenceClickListener().onPreferenceClick(row));
                });
                inspect(() -> {
                    PreferenceFragment child = current();
                    require(hasHeading(child.getView(), title));
                    require(child.getPreferenceScreen().getPreferenceCount() > 2);
                    require(activity.getFragmentManager().popBackStackImmediate());
                });
            }
            mark("return");
            inspect(() -> require(hasHeading(current().getView(), "BlueIT Service")));
            report.putString("sections", Integer.toString(count));
            mark("functions");
            runOnMainSync(activity::finish);
            SystemClock.sleep(350);
            new Functions(getTargetContext()).run(report);
            report.putString("probe", "PASS");
            finish(Activity.RESULT_OK, report);
        } catch (Throwable failure) {
            // Only emit our own labels. Exception messages may contain runtime data.
            report.putString("probe", "FAIL");
            report.putString("stage", stage);
            if (!"functions".equals(stage)) {
                // A failed screen must not prevent independent code checks or turn the run green.
                try {
                    mark("functions_after_ui_error");
                    new Functions(getTargetContext()).run(report);
                } catch (Throwable ignored) {
                    report.putString("fallback", "FAIL");
                }
            }
            finish(Activity.RESULT_CANCELED, report);
        }
    }

    // The target activity must have called SettingsStatus.load() itself.
    // Never set the flags or call any enable method from the test.
    private void checkFlags(ClassLoader loader, boolean all) throws ReflectiveOperationException {
        Class<?> status = Class.forName(SETTINGS + "SettingsStatus", false, loader);
        List<String> incorrect = new ArrayList<>();
        for (String id : FLAGS) {
            try {
                Field field = status.getField(id + "Enabled");
                boolean expected = all || !OPT_IN.contains(id);
                if (field.getType() != boolean.class || !Modifier.isStatic(field.getModifiers())
                        || field.getBoolean(null) != expected) incorrect.add(id);
            } catch (NoSuchFieldException | IllegalAccessException e) {
                incorrect.add(id);
            }
        }
        report.putString("flags", (FLAGS.length - incorrect.size()) + "/" + FLAGS.length);
        if (!incorrect.isEmpty()) report.putString("mismatch", String.join(",", incorrect));
        require(incorrect.isEmpty());
    }

    private void inspect(Runnable check) throws Throwable {
        SystemClock.sleep(550);
        final Throwable[] error = new Throwable[1];
        runOnMainSync(() -> {
            try { check.run(); } catch (Throwable failure) { error[0] = failure; }
        });
        if (error[0] != null) throw error[0];
    }

    private PreferenceFragment current() {
        FragmentManager manager = activity.getFragmentManager();
        manager.executePendingTransactions();
        for (Fragment fragment : manager.getFragments()) {
            if (fragment != null && FRAGMENT.equals(fragment.getClass().getName())
                    && fragment.isResumed() && fragment.isVisible()) {
                PreferenceFragment screen = (PreferenceFragment) fragment;
                require(screen.getPreferenceScreen() != null);
                return screen;
            }
        }
        throw new AssertionError();
    }

    private static Preference find(PreferenceFragment fragment, String title) {
        PreferenceScreen screen = fragment.getPreferenceScreen();
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            Preference row = screen.getPreference(i);
            if (title.equals(row.getTitle())) return row;
        }
        return null;
    }

    private static boolean hasHeading(View view, String title) {
        if (view instanceof TextView && view.isShown()
                && title.contentEquals(((TextView) view).getText())) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++)
                if (hasHeading(group.getChildAt(i), title)) return true;
        }
        return false;
    }

    private static void require(boolean valid) {
        if (!valid) throw new AssertionError();
    }

    /** Calls real extension code with synthetic inputs. These are not end-to-end hook tests. */
    static final class Functions {
        private static final String BASE = "app.morphe.extension.tiktok.";
        private static final String CONTROL = "featurecontrols.FeatureControls";
        private static final String GESTURE = "interaction.gesture.GestureRemapper";
        private static final String FILES = "download.DownloadFilenameFormatter";
        private static final String SPEED = "speed.PlaybackSpeedPatch";
        private static final String OFFLINE = "offline.CustomOfflineVideosLimitPatch";
        private final Context context;
        private final Map<Object, Object> originals = new LinkedHashMap<>();
        private final List<String> passed = new ArrayList<>(), failed = new ArrayList<>();

        Functions(Context context) { this.context = context; }

        private interface Test { void run() throws Exception; }

        private void check(String name, Test test) {
            boolean ok = true;
            try {
                test.run();
            } catch (Exception | AssertionError | LinkageError error) {
                name += "_" + detail(error);
                ok = false;
            } finally {
                for (Map.Entry<Object, Object> entry : originals.entrySet()) {
                    try { save(entry.getKey(), entry.getValue()); }
                    catch (Exception | AssertionError | LinkageError error) { ok = false; }
                }
                originals.clear();
            }
            (ok ? passed : failed).add(name);
        }

        private Class<?> type(String name) throws Exception {
            return Class.forName(BASE + name, true, context.getClassLoader());
        }

        private Object call(String owner, String method, Object... args) throws Exception {
            Class<?>[] params = new Class<?>[args.length];
            for (int i = 0; i < args.length; i++) {
                Object value = args[i];
                params[i] = value instanceof Boolean ? boolean.class : value instanceof Integer ? int.class
                        : value instanceof Float ? float.class : value instanceof List ? List.class
                        : value instanceof MotionEvent ? MotionEvent.class : value.getClass();
            }
            return type(owner).getMethod(method, params).invoke(null, args);
        }

        private static Object read(Object setting) throws Exception {
            return setting.getClass().getMethod("get").invoke(setting);
        }

        private static void save(Object setting, Object value) throws Exception {
            setting.getClass().getMethod("save", Object.class).invoke(setting, value);
            require(value.equals(read(setting)));
        }

        private Object set(String key, Object value) throws Exception {
            String owner = key.equals("BLOCKED_KEYWORDS") ? "settings.AdvancedFeedSettings" : "settings.Settings";
            Object setting = type(owner).getField(key).get(null);
            if (!originals.containsKey(setting)) originals.put(setting, read(setting));
            save(setting, value);
            return setting;
        }

        void run(Bundle report) {
            check("preferences", () -> {
                SharedPreferences prefs = context.getSharedPreferences("morphe_prefs", Context.MODE_PRIVATE);
                for (String value : new String[]{"probe_{media_id}", "fixture_{index}"}) {
                    set("DOWNLOAD_COMMENT_MEDIA_FILENAME_TEMPLATE", value);
                    require(prefs.edit().commit());
                    require(value.equals(prefs.getString("download_comment_media_filename_template", null)));
                }
            });
            check("share_query", () -> {
                String base = "https://example.invalid/video/42", url = base + "?token=a&other=b";
                for (boolean active : new boolean[]{false, true}) {
                    set("SANITIZE_SHARING_LINKS", active);
                    require((active ? base : url).equals(call("share.ShareUrlSanitizer", "stripAllQueryParams", url)));
                    require(base.equals(call("share.ShareUrlSanitizer", "stripAllQueryParams", base)));
                }
            });
            check("copy_comment", () -> {
                for (boolean active : new boolean[]{false, true}) {
                    set("COPY_COMMENTS_WITHOUT_USERNAME", active);
                    require((active ? "Sample" : "@A: Sample").equals(call("comment.CommentCopySanitizer",
                            "sanitizeCopiedCommentText", "@A: Sample", "Sample")));
                }
            });
            check("comment_filename", () -> {
                set("DOWNLOAD_COMMENT_MEDIA_FILENAME_TEMPLATE", "media_{media_id}_{index}");
                require("media_test_42_1.gif".equals(call(FILES, "formatCommentMediaName", ".GIF", "test/42")));
            });
            check("video_filename", () -> rename("VIDEO", "mp4"));
            check("photo_filename", () -> rename("PHOTO", "jpg"));
            check("offline_limit", () -> {
                set("CUSTOM_OFFLINE_VIDEOS", false);
                require(call(OFFLINE, "getCustomOfflineVideoLimitOrOriginal", 100).equals(100));
                set("CUSTOM_OFFLINE_VIDEOS", true);
                set("CUSTOM_OFFLINE_VIDEO_LIMIT", 7);
                require(call(OFFLINE, "getCustomOfflineVideoLimit").equals(201));
                set("CUSTOM_OFFLINE_VIDEO_LIMIT", 900);
                require(call(OFFLINE, "getCustomOfflineVideoLimit").equals(500));
                set("CUSTOM_OFFLINE_VIDEO_LIMIT", 321);
                List<Integer> expected = Arrays.asList(100, 200, 321);
                require(expected.equals(call(OFFLINE, "getOfflineVideoOptions", Arrays.asList(100, 200))));
                require(expected.equals(call(OFFLINE, "getOfflineVideoOptions", expected)));
            });
            check("feed_bounds", () -> {
                for (String key : new String[]{"MIN_MAX_VIEWS", "MIN_MAX_LIKES"}) {
                    Object setting = set(key, "25-80");
                    Method parser = type("Utils").getMethod("parseMinMax", setting.getClass());
                    require(Arrays.equals((long[]) parser.invoke(null, setting), new long[]{25, 80}));
                    set(key, "80-25");
                    require(Arrays.equals((long[]) parser.invoke(null, setting), new long[]{0, Long.MAX_VALUE}));
                    require(("0-" + Long.MAX_VALUE).equals(read(setting)));
                }
            });
            check("feed_keywords", this::feed);
            check("playback_speed", () -> {
                Object old = read(type("settings.Settings").getField("REMEMBERED_SPEED").get(null));
                try {
                    for (float speed : new float[]{0.75f, 1.5f}) {
                        call(SPEED, "rememberPlaybackSpeed", speed);
                        require(call(SPEED, "getPlaybackSpeed").equals(speed));
                        require(read(type("settings.Settings").getField("REMEMBERED_SPEED").get(null)).equals(speed));
                    }
                } finally { call(SPEED, "rememberPlaybackSpeed", old); }
            });
            check("stop_loop", () -> {
                for (boolean active : new boolean[]{false, true}) {
                    set("STOP_VIDEO_LOOPING", active);
                    require(call("interaction.StopVideoLoopingPatch", "overrideLooping", true).equals(!active));
                }
            });
            check("seekbar", () -> {
                for (boolean active : new boolean[]{false, true}) {
                    set("SHOW_SEEKBAR", active);
                    require(call("seekbar.SeekbarPatch", "overrideSeekbarShowType", 4).equals(active ? 0 : 4));
                    require(call("seekbar.SeekbarPatch", "overrideSeekbarShowType", 2).equals(2));
                }
            });
            check("seek_preview", () -> {
                for (boolean active : new boolean[]{false, true}) {
                    set("SHOW_SEEKBAR_THUMBNAIL", active);
                    require(call("seekbar.SeekbarPatch", "overrideThumbnailGate",
                            "seekbar_show_thumbnail_when_drag", 0).equals(active ? 1 : 0));
                    require(call("seekbar.SeekbarPatch", "overrideThumbnailGate", "unrelated", 0).equals(0));
                }
            });
            check("gestures", () -> {
                set("GESTURE_SINGLE_TAP_ACTION", "play_pause");
                require(call(GESTURE, "singleTapAction").equals(2));
                set("GESTURE_SINGLE_TAP_ACTION", "none");
                require(call(GESTURE, "singleTapAction").equals(1));
                set("GESTURE_LONG_PRESS_ACTION", "speed_2x");
                require(call(GESTURE, "longPressAction").equals(2));
                set("GESTURE_DOUBLE_TAP_LEFT_ACTION", "seek_back_10");
                set("GESTURE_DOUBLE_TAP_RIGHT_ACTION", "seek_forward_10");
                int width = Resources.getSystem().getDisplayMetrics().widthPixels;
                require(width > 1);
                for (int x : new int[]{0, width - 1}) {
                    MotionEvent event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, 20, 0);
                    try { require(call(GESTURE, "doubleTapAction", event).equals(x == 0 ? 6 : 9)); }
                    finally { event.recycle(); }
                }
            });
            check("speed_lock", () -> {
                set("ENABLE_LONG_PRESS_SPEED_LOCK", false);
                require(call(CONTROL, "overrideLongPressSpeedUpLockDistance", 0).equals(0));
                set("ENABLE_LONG_PRESS_SPEED_LOCK", true);
                require(call(CONTROL, "overrideLongPressSpeedUpLockDistance", 0).equals(140));
                require(call(CONTROL, "overrideLongPressSpeedUpLockDistance", 70).equals(70));
            });
            check("quick_share", () -> {
                set("GESTURE_LONG_PRESS_ACTION", "default");
                for (boolean active : new boolean[]{false, true}) {
                    set("DISABLE_LONG_PRESS_QUICK_SHARE", active);
                    require(call(CONTROL, "overrideLongPressQuickShare", true).equals(!active));
                    require(call(CONTROL, "overrideLongPressQuickShare", 2).equals(active ? 0 : 2));
                }
            });
            check("promotions", () -> {
                Object token = new Object();
                set("HIDE_HOMEPAGE_COIN", false);
                require(call(CONTROL, "filterNormalPendant", token) == token);
                set("HIDE_HOMEPAGE_COIN", true);
                require(call(CONTROL, "filterNormalPendant", token) == null);
            });
            check("comment_reactions", () -> toggle("HIDE_COMMENT_QUICK_REACTIONS", "overrideHideQuickCommentEmoji"));
            check("live_search", () -> toggle("ENABLE_LIVE_SEARCH", "enableLiveSearch"));
            check("search_mode", () -> toggle("ENABLE_NON_PERSONALIZED_SEARCH", "enableNonPersonalizedSearch"));

            check("publish_date_gate", () -> {
                for (boolean active : new boolean[]{false, true}) {
                    set("ALWAYS_SHOW_PUBLISH_DATE", active);
                    require(call("publishdate.AlwaysShowPublishDatePatch",
                            "showPostTimeForMainFeeds", true).equals(!active));
                    require(call("publishdate.AlwaysShowPublishDatePatch",
                            "showPostTimeForMainFeeds", false).equals(false));
                }
            });
            check("resume_policy", () -> {
                for (boolean active : new boolean[]{false, true}) {
                    set("RESUME_VIDEO_AFTER_SCROLL", active);
                    require(call("interaction.ResumeVideoAfterScrollPatch",
                            "shouldResumeVideoAfterScroll").equals(active));
                }
            });
            check("remember_clear", () -> {
                String owner = "cleardisplay.RememberClearDisplayPatch";
                set("AUTOMATIC_CLEAR_DISPLAY", false);
                set("CLEAR_DISPLAY", false);
                for (boolean state : new boolean[]{true, false}) {
                    call(owner, "rememberClearDisplayState", state);
                    require(call(owner, "getClearDisplayState").equals(state));
                }
            });
            check("automatic_clear_policy", () -> {
                boolean installed = type("settings.SettingsStatus")
                        .getField("automaticClearDisplayEnabled").getBoolean(null);
                String owner = "cleardisplay.AutomaticClearDisplayController";
                set("CLEAR_DISPLAY", true);
                for (boolean active : new boolean[]{false, true}) {
                    set("AUTOMATIC_CLEAR_DISPLAY", active);
                    require(call(owner, "isEnabled").equals(installed && active));
                    require(call(owner, "shouldRestoreRememberedState").equals(!(installed && active)));
                    require(call("cleardisplay.RememberClearDisplayPatch",
                            "getClearDisplayState").equals(!(installed && active)));
                }
            });
            check("tab_selection", () -> {
                String owner = "navigation.BottomNavigationTabOptions";
                Object keys = call(owner, "parseEnabledKeys", "INBOX,INBOX");
                require(keys instanceof java.util.Set && ((java.util.Set<?>) keys).size() == 3);
                require(((java.util.Set<?>) keys).containsAll(Arrays.asList("HOME", "PROFILE", "INBOX")));
                Object observed = call(owner, "parseObservedKeys", "INBOX,INBOX");
                require(java.util.Collections.singleton("INBOX").equals(observed));
            });
            check("gate_passthrough", () -> {
                String owner = "featuregatelab.FeatureGateLabRuntime";
                require(call(owner, "isInstalled").equals(true));
                for (int value : new int[]{0, 42}) {
                    require(call(owner, "overrideInt", "blueit_fixture_unknown", value).equals(value));
                }
            });
            check("native_feed_getter", this::nativeFeed);
            check("native_video_quality", this::nativeQuality);
            check("seen_threshold", this::seenThreshold);

            report.putString("functions", passed.size() + "/" + (passed.size() + failed.size()));
            report.putString("functionChecks", String.join(",", passed));
            if (!failed.isEmpty()) report.putString("functionFailures", String.join(",", failed));
            require(failed.isEmpty() && !passed.isEmpty());
        }

        private void toggle(String key, String method) throws Exception {
            for (boolean active : new boolean[]{false, true}) {
                set(key, active);
                require(call(CONTROL, method, false).equals(active));
                require(call(CONTROL, method, true).equals(true));
            }
        }

        public static final class Media {
            public String getAid() { return "42"; }
            public Media getAuthor() { return this; }
            public String getUniqueId() { return "test/creator"; }
        }

        private void rename(String kind, String extension) throws Exception {
            set("DOWNLOAD_" + kind + "_FILENAME_TEMPLATE", kind + "_{creator}_{video_id}_{index}");
            Method rename = type(FILES).getMethod("renameDownloadedMedia", String.class, Object.class);
            File dir = Files.createTempDirectory(context.getCacheDir().toPath(), "probe-").toFile();
            File input = new File(dir, "in." + extension);
            File occupied = new File(dir, kind + "_test_creator_42_1." + extension);
            File expected = new File(dir, kind + "_test_creator_42_2." + extension);
            try {
                require(occupied.createNewFile());
                try (FileOutputStream stream = new FileOutputStream(input)) { stream.write(42); }
                require(expected.getAbsolutePath().equals(rename.invoke(null, input.getAbsolutePath(), new Media())));
                require(expected.length() == 1 && !input.exists() && occupied.isFile() && occupied.length() == 0);
            } finally {
                File[] files = dir.listFiles();
                if (files != null) for (File file : files) require(file.delete());
                require(dir.delete());
            }
        }

        // Run the patched TikTok getter itself. No network, player or UI actions.
        private void nativeFeed() throws Exception {
            String prefix = "com.ss.android.ugc.aweme.feed.model.";
            Class<?> item = context.getClassLoader().loadClass(prefix + "Aweme");
            Class<?> list = context.getClassLoader().loadClass(prefix + "FeedItemList");
            Method getter = list.getMethod("getItems");
            Object drop = item.getConstructor().newInstance(), keep = item.getConstructor().newInstance();
            try { item.getMethod("setDesc", String.class).invoke(drop, "A BLUEITFIXTURE sample"); }
            catch (NoSuchMethodException missing) { item.getField("desc").set(drop, "A BLUEITFIXTURE sample"); }
            Object batch = list.getConstructor().newInstance();
            List<Object> items = new ArrayList<>(Arrays.asList(drop, keep));
            list.getField("items").set(batch, items);
            set("REMOVE_ADS", false);
            set("BLOCKED_KEYWORDS", "no_match_314159");
            type("feedfilter.ForYouFeedGuard").getMethod("markAndFilter", list).invoke(null, batch);
            require(items.size() == 2);
            set("BLOCKED_KEYWORDS", "blueitfixture");
            List<?> result = (List<?>) getter.invoke(batch);
            require(result.size() == 1 && result.get(0) == keep);
        }

        private Object stream(Field slot, int resolution) throws Exception {
            Object url = slot.getType().getConstructor().newInstance();
            List<String> urls = new ArrayList<>();
            urls.add("https://example.invalid/fixture/" + resolution + "p/video.mp4");
            try { url.getClass().getMethod("setUrlList", List.class).invoke(url, urls); }
            catch (NoSuchMethodException absent) { url.getClass().getField("urlList").set(url, urls); }
            require(urls.equals(url.getClass().getMethod("getUrlList").invoke(url)));
            return url;
        }

        private void nativeQuality() throws Exception {
            String prefix = "com.ss.android.ugc.aweme.feed.model.";
            Class<?> item = context.getClassLoader().loadClass(prefix + "Aweme");
            Class<?> video = context.getClassLoader().loadClass(prefix + "Video");
            Field target = video.getField("downloadNoWatermarkAddr");
            Field variant = video.getField("h264PlayAddr");
            set("DOWNLOAD_VIDEO_SOURCE", "auto");
            for (String quality : new String[]{"highest", "720"}) {
                Object post = item.getConstructor().newInstance();
                Object clip = video.getConstructor().newInstance();
                // h264PlayAddr is a VideoUrlModel, while the result slot accepts its UrlModel base.
                Object low = stream(variant, 720), high = stream(variant, 1080);
                set("DOWNLOAD_VIDEO_QUALITY", quality);
                boolean highest = "highest".equals(quality);
                target.set(clip, highest ? low : high);
                variant.set(clip, highest ? high : low);
                try { item.getMethod("setVideo", video).invoke(post, clip); }
                catch (NoSuchMethodException absent) { item.getField("video").set(post, clip); }
                require(target.get(clip) == (highest ? low : high));
                require(item.getMethod("getVideo").invoke(post) == clip);
                require(target.get(clip) == (highest ? high : low));
            }
        }

        private void seenThreshold() throws Exception {
            // Use one synthetic ID in the disposable emulator. Never clear pre-existing history.
            String id = "blueit-fixture-" + java.util.UUID.randomUUID();
            String owner = "seen.SeenVideoHistory";
            Method progress = type(owner).getMethod("onPlayProgressChange", String.class, long.class, long.class);
            set("HIDE_SEEN_VIDEOS", true);
            progress.invoke(null, id, 999L, 10000L);
            progress.invoke(null, id + "-next", 0L, 10000L);
            require(call(owner, "shouldHide", id).equals(false));
            progress.invoke(null, id, 1000L, 10000L);
            require(call(owner, "shouldHide", id).equals(false));
            progress.invoke(null, id + "-next", 0L, 10000L);
            require(call(owner, "shouldHide", id).equals(true));
            set("HIDE_SEEN_VIDEOS", false);
            require(call(owner, "shouldHide", id).equals(false));
        }

        private void feed() throws Exception {
            String model = "com.ss.android.ugc.aweme.feed.model.";
            Class<?> item = context.getClassLoader().loadClass(model + "Aweme");
            Class<?> list = context.getClassLoader().loadClass(model + "FeedItemList");
            Object drop = item.getConstructor().newInstance(), keep = item.getConstructor().newInstance();
            try { item.getMethod("setDesc", String.class).invoke(drop, "A BLUEITFIXTURE sample"); }
            catch (NoSuchMethodException missing) { item.getField("desc").set(drop, "A BLUEITFIXTURE sample"); }
            Object batch = list.getConstructor().newInstance();
            List<Object> items = new ArrayList<>(Arrays.asList(drop, keep));
            list.getField("items").set(batch, items);
            Method filter = type("feedfilter.AdvancedFeedFilter").getMethod("filter", list);
            set("BLOCKED_KEYWORDS", "");
            filter.invoke(null, batch);
            require(items.size() == 2);
            set("BLOCKED_KEYWORDS", "blueitfixture");
            filter.invoke(null, batch);
            require(items.size() == 1 && items.get(0) == keep);
        }
    }
}
