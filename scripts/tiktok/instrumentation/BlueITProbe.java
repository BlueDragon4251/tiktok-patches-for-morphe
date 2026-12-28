package dev.blueit.smoke;

import android.app.Activity;
import android.app.Fragment;
import android.app.FragmentManager;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.preference.Preference;
import android.preference.PreferenceFragment;
import android.preference.PreferenceScreen;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** CI only. No account, external requests, preference changes, or data export. */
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

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        profile = args.getString("profile", "all");
        start();
    }

    @Override public void onStart() {
        try {
            boolean all = "all".equals(profile);
            require(all || "default".equals(profile));
            Intent intent = new Intent("blueit_service_settings")
                    .setClassName(getTargetContext(), ACTIVITY)
                    .putExtra("blueit_service", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity = startActivitySync(intent);
            require(activity != null && ACTIVITY.equals(activity.getClass().getName()));
            stage = "master";
            inspect(() -> {
                PreferenceFragment root = current();
                require(hasHeading(root.getView(), "BlueIT Service"));
                require(find(root, "Feature Gate Lab") != null);
                require((find(root, "Diagnostics") != null) == all);
            });
            stage = "flags";
            checkFlags(activity.getClassLoader(), all);
            int count = all ? SECTIONS.length : SECTIONS.length - 1;
            for (int i = 0; i < count; i++) {
                String title = SECTIONS[i];
                stage = "section_" + i;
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
            stage = "return";
            inspect(() -> require(hasHeading(current().getView(), "BlueIT Service")));
            report.putString("sections", Integer.toString(count));
            report.putString("probe", "PASS");
            finish(Activity.RESULT_OK, report);
        } catch (Throwable failure) {
            // Only emit our own labels. Exception messages may contain runtime data.
            report.putString("probe", "FAIL");
            report.putString("stage", stage);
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
        waitForIdleSync();
        SystemClock.sleep(350);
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
}
