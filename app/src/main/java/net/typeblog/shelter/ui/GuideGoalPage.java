package net.typeblog.shelter.ui;

import android.content.Context;
import android.os.Bundle;
import android.os.PowerManager;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatGuide;

import java.util.ArrayList;
import java.util.Arrays;

// Set-up by goal (idea 94): what is the profile for? Each goal is a short list of steps, each
// with what is done already and one tap to do the rest. Choosing a goal also switches on what
// needs no choice of the user's ("strict start" for untrusted apps and privacy).
public class GuideGoalPage extends PlusPage {
    static final String[] GOALS = {"second", "untrusted", "kids", "work", "privacy"};

    @Override
    protected int getTitle() {
        return R.string.guide_goal;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_help;
    }

    static int goalTitle(String goal) {
        switch (goal) {
            case "second":
                return R.string.guide_goal_second;
            case "untrusted":
                return R.string.guide_goal_untrusted;
            case "kids":
                return R.string.guide_goal_kids;
            case "work":
                return R.string.guide_goal_work;
            default:
                return R.string.guide_goal_privacy;
        }
    }

    private static int goalDesc(String goal) {
        switch (goal) {
            case "second":
                return R.string.guide_goal_second_desc;
            case "untrusted":
                return R.string.guide_goal_untrusted_desc;
            case "kids":
                return R.string.guide_goal_kids_desc;
            case "work":
                return R.string.guide_goal_work_desc;
            default:
                return R.string.guide_goal_privacy_desc;
        }
    }

    static String[] steps(String goal) {
        switch (goal) {
            case "second":
                return new String[]{"dual", "codes", "keyboard", "passwords", "notify", "battery"};
            case "untrusted":
                return new String[]{"apps", "quarantine", "strict", "usage", "trackers"};
            case "kids":
                return new String[]{"apps", "kids", "limits", "lock"};
            case "work":
                return new String[]{"apps", "lock", "modes", "notify", "keyboard", "passwords"};
            case "privacy":
                return new String[]{"filter", "strict", "permissions", "keyboard", "trackers", "self"};
            default:
                return new String[0];
        }
    }

    // 1 done, 0 to do, -1 nothing to tick (worth a look whenever)
    static int done(Context context, String step, Bundle s) {
        switch (step) {
            case "dual":
            case "apps":
                return s.getInt("apps") > 0 ? 1 : 0;
            case "codes":
                return net.typeblog.shelter.plus.CodeRelay.enabled() ? 1 : 0;
            case "keyboard":
                return s.getString("keyboard", "").isEmpty() ? 0 : 1;
            case "passwords":
                return s.getString("passwords", "").isEmpty() ? 0 : 1;
            case "notify":
                return s.getBoolean("relay") || s.getInt("muted") > 0 ? 1 : 0;
            case "battery": {
                PowerManager pm = context.getSystemService(PowerManager.class);
                return pm == null || pm.isIgnoringBatteryOptimizations(context.getPackageName()) ? 1 : 0;
            }
            case "quarantine":
                return s.getInt("quarantined") > 0 ? 1 : 0;
            case "strict":
                return s.getBoolean("strictStart") ? 1 : 0;
            case "usage":
                return s.getBoolean("usageAccess") ? 1 : 0;
            case "kids":
                return s.getBoolean("kidsMode") ? 1 : 0;
            case "limits":
                return s.getInt("limits") > 0 ? 1 : 0;
            case "lock":
                return s.getInt("separateLock", -1) < 0 ? -1 : s.getInt("separateLock");
            case "modes":
                return s.getInt("modes") > 0 ? 1 : 0;
            case "filter":
                return s.getBoolean("filter") ? 1 : 0;
            case "permissions":
                return s.getInt("deniedGroups") > 0 ? 1 : 0;
            default:
                return -1;
        }
    }

    // Steps done, steps that can be ticked
    static int[] progress(Context context, String goal, Bundle s) {
        int done = 0, total = 0;
        for (String step : steps(goal)) {
            int d = done(context, step, s);
            if (d < 0) continue;
            total++;
            if (d == 1) done++;
        }
        return new int[]{done, total};
    }

    private static int stepTitle(String step) {
        switch (step) {
            case "dual":
                return R.string.guide_step_dual;
            case "apps":
                return R.string.guide_step_apps;
            case "codes":
                return R.string.guide_step_codes;
            case "keyboard":
                return R.string.guide_step_keyboard;
            case "passwords":
                return R.string.guide_step_passwords;
            case "notify":
                return R.string.guide_step_notify;
            case "battery":
                return R.string.guide_step_battery;
            case "quarantine":
                return R.string.guide_step_quarantine;
            case "strict":
                return R.string.guide_step_strict;
            case "usage":
                return R.string.guide_step_usage;
            case "trackers":
                return R.string.guide_step_trackers;
            case "kids":
                return R.string.guide_step_kids;
            case "limits":
                return R.string.guide_step_limits;
            case "lock":
                return R.string.guide_step_lock;
            case "modes":
                return R.string.guide_step_modes;
            case "filter":
                return R.string.guide_step_filter;
            case "permissions":
                return R.string.guide_step_permissions;
            default:
                return R.string.guide_step_self;
        }
    }

    private static int stepDesc(String step) {
        switch (step) {
            case "dual":
                return R.string.guide_step_dual_desc;
            case "apps":
                return R.string.guide_step_apps_desc;
            case "codes":
                return R.string.guide_step_codes_desc;
            case "keyboard":
                return R.string.guide_step_keyboard_desc;
            case "passwords":
                return R.string.guide_step_passwords_desc;
            case "notify":
                return R.string.guide_step_notify_desc;
            case "battery":
                return R.string.guide_step_battery_desc;
            case "quarantine":
                return R.string.guide_step_quarantine_desc;
            case "strict":
                return R.string.guide_step_strict_desc;
            case "usage":
                return R.string.guide_step_usage_desc;
            case "trackers":
                return R.string.guide_step_trackers_desc;
            case "kids":
                return R.string.guide_step_kids_desc;
            case "limits":
                return R.string.guide_step_limits_desc;
            case "lock":
                return R.string.guide_step_lock_desc;
            case "modes":
                return R.string.guide_step_modes_desc;
            case "filter":
                return R.string.guide_step_filter_desc;
            case "permissions":
                return R.string.guide_step_permissions_desc;
            default:
                return R.string.guide_step_self_desc;
        }
    }

    private static int stepIcon(String step) {
        switch (step) {
            case "dual":
                return R.drawable.ic_p_dual;
            case "apps":
                return R.drawable.ic_p_apps;
            case "codes":
                return R.drawable.ic_p_sms;
            case "keyboard":
                return R.drawable.ic_p_tune;
            case "passwords":
                return R.drawable.ic_p_lock;
            case "notify":
                return R.drawable.ic_p_notifications;
            case "battery":
                return R.drawable.ic_p_battery;
            case "quarantine":
            case "strict":
                return R.drawable.ic_p_quarantine;
            case "usage":
                return R.drawable.ic_p_stats;
            case "trackers":
            case "filter":
                return R.drawable.ic_p_dns;
            case "kids":
                return R.drawable.ic_p_kids;
            case "limits":
                return R.drawable.ic_p_focus;
            case "lock":
                return R.drawable.ic_p_lock;
            case "modes":
                return R.drawable.ic_p_modes;
            case "permissions":
                return R.drawable.ic_p_privacy;
            default:
                return R.drawable.ic_p_help;
        }
    }

    private SettingsActivity activity() {
        return (SettingsActivity) requireActivity();
    }

    private void run(String step) {
        switch (step) {
            case "dual":
            case "codes":
                activity().openPage(new DualPage());
                break;
            case "apps":
                activity().openPage(new AppsPage());
                break;
            case "keyboard":
                GuideUi.openWorkScreen(this, "keyboard", null);
                break;
            case "passwords":
                GuideUi.openWorkScreen(this, "passwords", null);
                break;
            case "notify":
                activity().openPage(new NotificationsPage());
                break;
            case "battery":
                activity().openPage(new BatteryGuidePage());
                break;
            case "quarantine":
            case "strict":
            case "permissions":
                activity().openPage(new QuarantinePage());
                break;
            case "usage":
                requestWorkAccess("usage", R.string.access_usage_close, this::refresh);
                break;
            case "trackers":
                activity().openPage(new TrackersPage());
                break;
            case "kids":
            case "modes":
                activity().openPage(new ModesPage());
                break;
            case "limits":
                activity().openPage(new FocusPage());
                break;
            case "lock":
                GuideUi.openWorkScreen(this, "lock", null);
                break;
            case "filter":
                activity().openPage(new WorkSettingsFragments.NetworkFragment());
                break;
            default:
                activity().openPage(new GuideSelfPage());
                break;
        }
    }

    private void chooseGoal(String current) {
        String[] labels = new String[GOALS.length];
        for (int i = 0; i < GOALS.length; i++) labels[i] = getString(goalTitle(GOALS[i]));
        chooseOne(getString(R.string.guide_goal_choose), labels, Arrays.asList(GOALS).indexOf(current), which -> {
            Bundle r = work(FeatGuide.GOAL_SET, args("goal", GOALS[which]));
            if (r == null || !r.getBoolean("ok")) return;
            ArrayList<String> applied = r.getStringArrayList("applied");
            if (applied != null && applied.contains("strictStart")) {
                message(getString(goalTitle(GOALS[which])), getString(R.string.guide_goal_strict_on));
            }
            refresh();
        });
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.guide_goal_intro));
        Bundle s = workQuiet(FeatGuide.GOAL, null);
        if (s == null || !s.getBoolean("ok")) {
            text(screen, getString(R.string.work_profile_unreachable));
            return;
        }
        String goal = s.getString("goal", "");
        PreferenceCategory yours = section(screen, R.string.guide_goal_yours);
        if (goal.isEmpty()) {
            item(yours, getString(R.string.guide_goal_choose), getString(R.string.guide_goal_choose_desc),
                    R.drawable.ic_p_sparkle, () -> chooseGoal(goal));
            // The goals at a glance
            for (String g : GOALS) {
                item(yours, getString(goalTitle(g)), getString(goalDesc(g)), 0, () -> {
                    Bundle r = work(FeatGuide.GOAL_SET, args("goal", g));
                    if (r == null || !r.getBoolean("ok")) return;
                    ArrayList<String> applied = r.getStringArrayList("applied");
                    if (applied != null && applied.contains("strictStart")) {
                        message(getString(goalTitle(g)), getString(R.string.guide_goal_strict_on));
                    }
                    refresh();
                });
            }
            return;
        }
        int[] p = progress(requireContext(), goal, s);
        item(yours, getString(goalTitle(goal)), getString(goalDesc(goal)) + "\n"
                        + (p[1] == 0 ? getString(R.string.guide_goal_change)
                        : getString(R.string.guide_goal_done_of, p[0], p[1])), R.drawable.ic_p_sparkle,
                () -> chooseGoal(goal));

        PreferenceCategory steps = section(screen, R.string.guide_goal_steps);
        int n = 0;
        boolean anyDot = false;
        for (String step : steps(goal)) {
            n++;
            int d = done(requireContext(), step, s);
            if (d != 1 && d != 0) anyDot = true;
            String mark = d == 1 ? "✔  " : d == 0 ? n + ".  " : "•  ";
            String summary = getString(stepDesc(step));
            if ("keyboard".equals(step) && d == 1) {
                summary = getString(R.string.guide_step_keyboard_now, s.getString("keyboardLabel", ""));
            }
            item(steps, mark + getString(stepTitle(step)), summary, stepIcon(step), () -> run(step));
        }
        // Explains the dot: only when a step shows one
        if (anyDot) text(steps, getString(R.string.guide_goal_hint));
    }
}
