package net.typeblog.shelter.ui;

import android.os.Bundle;
import android.text.TextUtils;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatGuide;

// Regions, set-up and trust (FeatGuide): set-up by goal, country packs, phone checks, sharing
// that keeps working, and what Shelter itself does
public class GuidePage extends PlusPage {
    // The translation guide (Weblate is not set up yet; the guide says how to help meanwhile)
    static final String TRANSLATE_URL =
            "https://github.com/essammubashir474/Shelter-Plus/blob/honor-android17-fixes/docs/TRANSLATING.md";

    @Override
    protected int getTitle() {
        return R.string.hub_guide;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_guide;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_sparkle;
    }

    @Override
    protected int[] openSections() {
        return new int[]{R.string.guide_goal_section, R.string.guide_phone_section};
    }

    private SettingsActivity activity() {
        return (SettingsActivity) requireActivity();
    }

    // Back from the goal's checklist: its progress is shown up to date
    private boolean mAway = false;

    @Override
    public void onPause() {
        super.onPause();
        mAway = true;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mAway) {
            mAway = false;
            refresh();
        }
    }

    @Override
    protected void build(PreferenceScreen screen) {
        HeroPreference hero = hero(screen, R.string.guide_lead, R.string.guide_intro);
        hero.art(R.drawable.art_pip_think);

        // ---- set-up by goal ----
        PreferenceCategory goal = section(screen, R.string.guide_goal_section);
        Bundle status = workQuiet(FeatGuide.GOAL, null);
        String current = status != null && status.getBoolean("ok") ? status.getString("goal", "") : "";
        String summary;
        Runnable openGoal = () -> activity().openPage(new GuideGoalPage());
        if (current.isEmpty()) {
            summary = getString(R.string.guide_goal_none);
            hero.status(getString(R.string.guide_status_none), HeroPreference.TONE_NORMAL)
                    .button(getString(R.string.guide_hero_choose), openGoal);
        } else {
            int[] progress = GuideGoalPage.progress(requireContext(), current, status);
            // No step to tick ("0 of 0 steps done"): just the goal
            summary = progress[1] == 0 ? getString(GuideGoalPage.goalTitle(current))
                    : getResources().getQuantityString(R.plurals.guide_goal_progress, progress[1],
                    getString(GuideGoalPage.goalTitle(current)), progress[0], progress[1]);
            CharSequence name = GuideGoalPage.goalTile(requireContext(), current);
            hero.status(progress[1] == 0 ? name
                            : TextUtils.concat(name, " · ", getString(R.string.plus_step_left, progress[0], progress[1])),
                    progress[1] > 0 && progress[0] >= progress[1] ? HeroPreference.TONE_GOOD : HeroPreference.TONE_NORMAL)
                    .button(getString(R.string.guide_hero_continue), openGoal);
            if (progress[1] > 0) hero.progress(progress[0], progress[1]);
        }
        item(goal, getString(R.string.guide_goal), summary, R.drawable.ic_p_sparkle, openGoal);

        // ---- country packs ----
        PreferenceCategory packs = section(screen, R.string.guide_packs_section);
        item(packs, R.string.guide_packs, R.string.guide_packs_desc, R.string.guide_packs_desc_short,
                R.drawable.ic_p_language, () -> activity().openPage(new GuidePacksPage()));

        // ---- the phone ----
        PreferenceCategory phone = section(screen, R.string.guide_phone_section);
        item(phone, R.string.guide_kill, R.string.guide_kill_desc, R.drawable.ic_p_battery,
                () -> activity().openPage(new BatteryGuidePage()));
        // Straight to the Android 17 part of the health check
        item(phone, R.string.guide_a17, R.string.guide_a17_desc, R.drawable.ic_p_android,
                () -> openSection(activity(), HealthPage.class, R.string.guide_a17_section));
        item(phone, R.string.guide_settings, R.string.guide_settings_desc, R.drawable.ic_p_settings,
                () -> activity().openPage(new GuideSettingsPage()));

        // ---- sharing that keeps working ----
        buildKeeper(section(screen, R.string.guide_keep_section));

        // ---- trust ----
        PreferenceCategory trust = section(screen, R.string.guide_trust_section);
        item(trust, R.string.guide_self, R.string.guide_self_desc, R.drawable.ic_p_privacy,
                () -> activity().openPage(new GuideSelfPage()));
        item(trust, R.string.guide_report, R.string.guide_report_desc, R.string.guide_report_desc_short,
                R.drawable.ic_p_link, () -> GuideUi.reportApp(this));
        item(trust, R.string.guide_translate, R.string.guide_translate_desc, R.string.guide_translate_desc_short,
                R.drawable.ic_p_language, () -> GuideUi.openUrl(this, TRANSLATE_URL));
    }

    // "Keep sharing settings from breaking" (idea 100)
    private void buildKeeper(PreferenceCategory cat) {
        Bundle s = workQuiet(FeatGuide.KEEPER, null);
        if (s == null || !s.getBoolean("ok")) {
            text(cat, getString(R.string.work_profile_unreachable));
            return;
        }
        boolean on = s.getBoolean("on");
        retitle(toggle(cat, R.string.guide_keep, R.string.guide_keep_desc, R.string.guide_keep_desc_short,
                R.drawable.ic_p_sharing, on, value -> {
                    Bundle r = work(FeatGuide.KEEPER, args("on", value));
                    if (r == null || !r.getBoolean("ok")) return false;
                    getListView().post(this::refresh);
                    return true;
                }), R.string.guide_keep_short);
        if (!on) return;
        int calendar = length(s.getStringArray("calendar")), connected = length(s.getStringArray("connected")),
                widgets = length(s.getStringArray("widgets"));
        // Only what is there: "calendar for 0" or "0 connected apps" says nothing
        java.util.List<String> parts = new java.util.ArrayList<>();
        if (s.getBoolean("calendarAll")) parts.add(getString(R.string.guide_keep_calendar_all));
        else if (calendar > 0) parts.add(getResources().getQuantityString(R.plurals.guide_keep_kept_calendar, calendar, calendar));
        if (connected > 0) parts.add(getResources().getQuantityString(R.plurals.guide_keep_kept_connected, connected, connected));
        if (widgets > 0) parts.add(getResources().getQuantityString(R.plurals.guide_keep_kept_widgets, widgets, widgets));
        String kept = parts.isEmpty() ? getString(R.string.guide_keep_kept_nothing)
                : getString(R.string.guide_keep_kept, String.join(" · ", parts));
        long last = s.getLong("lastCheck");
        // Two whole sentences, two rows (not glued together with a line break)
        text(cat, kept);
        text(cat, getString(R.string.guide_keep_last, last == 0
                ? getString(R.string.guide_never) : GuideUi.time(requireContext(), last)));
        item(cat, R.string.guide_keep_check, R.string.guide_keep_check_desc, R.drawable.ic_p_update, () -> {
            Bundle r = work(FeatGuide.KEEPER_CHECK, null);
            if (r == null || !r.getBoolean("ok")) return;
            String[] restored = r.getStringArray("restored");
            message(getString(R.string.guide_keep_check), restored == null || restored.length == 0
                    ? getString(R.string.guide_keep_all_fine) : String.join("\n", restored));
            refresh();
        });
        item(cat, R.string.guide_keep_remember, R.string.guide_keep_remember_desc, R.drawable.ic_p_history, () ->
                confirm(getString(R.string.guide_keep_remember), getString(R.string.guide_keep_remember_confirm),
                        getString(R.string.guide_keep_remember_yes), () -> {
                            work(FeatGuide.KEEPER_REMEMBER, null);
                            refresh();
                        }));
        // What only the user can switch back on
        if (s.getInt("calendarSwitch", -1) == 0) {
            retitle(item(cat, R.string.guide_keep_calendar_off, R.string.guide_keep_calendar_off_desc,
                    R.drawable.ic_p_settings, () -> GuideUi.openWorkScreen(this, "workProfile", null)),
                    R.string.guide_keep_calendar_off_short);
        }
        java.util.ArrayList<String> notConnected = s.getStringArrayList("notConnected");
        if (notConnected != null) {
            for (String pkg : notConnected) {
                item(cat, getString(R.string.guide_keep_not_connected, net.typeblog.shelter.plus.Plus.label(requireContext(), pkg)),
                        getString(R.string.guide_keep_not_connected_desc), R.drawable.ic_p_link,
                        () -> GuideUi.openWorkScreen(this, "connected", pkg));
            }
        }
        long[] times = s.getLongArray("logTimes");
        String[] texts = s.getStringArray("logTexts");
        if (times != null && texts != null && times.length > 0) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < times.length && i < 5; i++) {
                b.append(GuideUi.time(requireContext(), times[i])).append('\n').append(texts[i]).append("\n\n");
            }
            item(cat, getString(R.string.guide_keep_log),
                    getResources().getQuantityString(R.plurals.guide_keep_log_desc, times.length, times.length),
                    R.drawable.ic_p_history, () -> message(getString(R.string.guide_keep_log), b.toString().trim()));
        }
    }

    private static int length(String[] a) {
        return a == null ? 0 : a.length;
    }
}
