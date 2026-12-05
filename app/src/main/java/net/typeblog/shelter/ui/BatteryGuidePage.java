package net.typeblog.shelter.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatGuide;
import net.typeblog.shelter.plus.Features;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Battery settings per phone maker, so the system does not stop work apps (feature 39)
public class BatteryGuidePage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.notif_battery;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_notifications;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_battery;
    }

    // The overnight test is open while it runs or has results
    private boolean mTestStarted = false;

    @Override
    protected int[] openSections() {
        return mTestStarted ? new int[]{R.string.battery_open, R.string.guide_kt_section}
                : new int[]{R.string.battery_open};
    }

    private void openOptimization() {
        expectReturn();
        try {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (RuntimeException e) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
    }

    // Back from the phone's settings: the state on top is up to date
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

    static int brandText() {
        String m = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        if (m.contains("honor") || m.contains("huawei")) return R.string.battery_honor;
        if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")) return R.string.battery_xiaomi;
        if (m.contains("samsung")) return R.string.battery_samsung;
        if (m.contains("oppo") || m.contains("realme") || m.contains("oneplus")) return R.string.battery_oppo;
        if (m.contains("vivo") || m.contains("iqoo")) return R.string.battery_vivo;
        if (m.contains("google")) return R.string.battery_pixel;
        return R.string.battery_other;
    }

    // The phone maker as people write it ("On your Samsung phone", not "On your samsung"):
    // the makers brandText() knows, else the maker's name with a capital first letter
    static String brandName() {
        String m = (Build.MANUFACTURER + " " + Build.BRAND).toLowerCase(Locale.ROOT);
        if (m.contains("honor")) return "Honor";
        if (m.contains("huawei")) return "Huawei";
        if (m.contains("xiaomi") || m.contains("redmi") || m.contains("poco")) return "Xiaomi";
        if (m.contains("samsung")) return "Samsung";
        if (m.contains("oneplus")) return "OnePlus";
        if (m.contains("realme")) return "realme";
        if (m.contains("oppo")) return "OPPO";
        if (m.contains("vivo") || m.contains("iqoo")) return "vivo";
        if (m.contains("google")) return "Google Pixel";
        String maker = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        if (maker.isEmpty()) return "Android";
        return maker.substring(0, 1).toUpperCase(Locale.ROOT) + maker.substring(1);
    }

    @Override
    protected void build(PreferenceScreen screen) {
        HeroPreference hero = hero(screen, R.string.battery_lead, R.string.battery_intro);
        PowerManager pm = requireContext().getSystemService(PowerManager.class);
        if (pm == null || pm.isIgnoringBatteryOptimizations(requireContext().getPackageName())) {
            hero.status(getString(R.string.battery_status_ok), HeroPreference.TONE_GOOD);
        } else {
            hero.status(getString(R.string.battery_status_bad), HeroPreference.TONE_WARN)
                    .button(getString(R.string.battery_hero_fix), this::openOptimization);
        }
        // What to change on this phone: titled in code, so it is never folded away
        PreferenceCategory yours = section(screen, getString(R.string.battery_your_phone, brandName()));
        text(yours, getString(brandText())).getExtras().putBoolean(EXTRA_KEEP, true);
        PreferenceCategory open = section(screen, R.string.battery_open);
        item(open, R.string.battery_open_optimization, R.string.battery_open_optimization_desc, R.drawable.ic_p_battery,
                this::openOptimization);
        item(open, R.string.battery_open_app_info, R.string.battery_open_app_info_desc, R.drawable.ic_p_settings, () -> {
            expectReturn();
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + requireContext().getPackageName())));
        });
        // Opens the Work tab, where each work app's Manage page is
        item(open, R.string.battery_open_work_apps, R.string.battery_open_work_apps_desc,
                R.string.battery_open_work_apps_desc_short, R.drawable.ic_p_work, () -> FirstRun.openTab(requireActivity(), 1));
        // The same list of apps, as the work profile itself has it
        retitle(item(open, R.string.guide_kt_work_battery, R.string.guide_kt_work_battery_desc, R.drawable.ic_p_battery,
                () -> GuideUi.openWorkScreen(this, "battery", null)), R.string.guide_kt_work_battery_short);

        buildTest(section(screen, R.string.guide_kt_section));
    }

    // ---- "Is my phone killing work apps?" (idea 98) ----

    private void buildTest(PreferenceCategory cat) {
        Bundle mine = Features.handleMain(requireContext(), FeatGuide.MAIN_KT_RESULT, new Bundle());
        Bundle work = workQuiet(FeatGuide.KT_RESULT, null);
        boolean started = mine != null && mine.getBoolean("started");
        boolean running = started && mine.getBoolean("running");
        mTestStarted = started;
        note(cat, getString(R.string.guide_kt_intro));
        if (running) {
            long[] planned = mine.getLongArray("planned");
            long until = planned == null || planned.length == 0 ? 0 : planned[planned.length - 1];
            item(cat, getString(R.string.guide_kt_running, GuideUi.clock(requireContext(), until)),
                    getString(R.string.guide_kt_running_desc), R.drawable.ic_p_schedule, null);
            item(cat, R.string.guide_kt_stop, 0, R.drawable.ic_p_pause, () -> {
                Features.handleMain(requireContext(), FeatGuide.MAIN_KT_STOP, new Bundle());
                workQuiet(FeatGuide.KT_STOP, null);
                refresh();
            });
        } else {
            item(cat, R.string.guide_kt_start, R.string.guide_kt_start_desc, R.drawable.ic_p_play, () ->
                    confirm(getString(R.string.guide_kt_start), getString(R.string.guide_kt_start_confirm),
                            getString(R.string.guide_kt_start_yes), () -> ensureNotifications(this::startTest)));
        }
        if (!started) return;
        Bundle personalResult = mine;
        boolean haveWork = work != null && work.getBoolean("ok") && work.getBoolean("started");
        result(cat, getString(R.string.guide_kt_personal), personalResult, R.drawable.ic_p_home);
        if (haveWork) {
            result(cat, getString(R.string.guide_kt_work), work, R.drawable.ic_p_work);
        } else {
            item(cat, getString(R.string.guide_kt_work), getString(R.string.guide_kt_work_none), R.drawable.ic_p_work, null);
        }
        // Work apps worse off than personal ones: the work profile needs its own battery settings
        if (haveWork && work.getInt("due") > 0 && personalResult.getInt("due") > 0
                && work.getInt("missed") + work.getInt("late") > personalResult.getInt("missed") + personalResult.getInt("late")) {
            // A finding to act on: stays on screen
            text(cat, getString(R.string.guide_kt_work_worse)).getExtras().putBoolean(EXTRA_KEEP, true);
        }
        if (haveWork && work.getInt("missed") + work.getInt("late") + personalResult.getInt("missed") + personalResult.getInt("late") > 0) {
            // What to change, as a row of its own (not glued to the heading with a line break)
            item(cat, getString(R.string.guide_kt_fix, brandName()), getString(brandText()),
                    R.drawable.ic_p_tune, null).getExtras().putBoolean(EXTRA_KEEP, true);
        }
    }

    private void startTest() {
        Bundle a = args("hours", 8, "interval", 30);
        Bundle mine = Features.handleMain(requireContext(), FeatGuide.MAIN_KT_START, a);
        Bundle work = work(FeatGuide.KT_START, a);
        if (mine != null && mine.getBoolean("ok") && work != null && work.getBoolean("ok")) {
            toast(getString(R.string.guide_kt_started, GuideUi.clock(requireContext(), mine.getLong("until"))));
        }
        refresh();
    }

    private void result(PreferenceCategory cat, String side, Bundle r, int icon) {
        int due = r.getInt("due"), ran = r.getInt("ranCount"), late = r.getInt("late"), missed = r.getInt("missed");
        int off = r.getInt("phoneOff"), maxLate = r.getInt("maxLateMinutes");
        String verdict;
        int state = 0;
        if (due == 0) {
            verdict = getString(R.string.guide_kt_none_due);
        } else if (missed > 0) {
            verdict = getResources().getQuantityString(R.plurals.guide_kt_missed, due, missed, due);
            state = MARK_WARN;
        } else if (late > 0) {
            verdict = getResources().getQuantityString(R.plurals.guide_kt_late, due, late, due, maxLate);
            state = MARK_WARN;
        } else if (ran == 0) {
            // Nothing ran and nothing is missed: the checks due are still within their 10 minutes,
            // or fell into a restart of the phone. "All 0 checks ran on time" would say nothing.
            boolean waiting = due - off > 0 || r.getBoolean("running");
            verdict = getString(waiting ? R.string.guide_kt_none_ran : R.string.guide_kt_none_counts);
        } else {
            verdict = getResources().getQuantityString(R.plurals.guide_kt_fine, ran, ran, maxLate);
            state = MARK_OK;
        }
        List<String> detail = new ArrayList<>();
        // "0 of 1 check ran, 0 min late on average" says nothing the verdict does not
        if (ran > 0) {
            detail.add(getResources().getQuantityString(R.plurals.guide_kt_detail, due, ran, due,
                    r.getInt("averageLateMinutes")));
        }
        if (off > 0) detail.add(getResources().getQuantityString(R.plurals.guide_kt_off, off, off));
        if (!r.getBoolean("exact", true)) detail.add(getString(R.string.guide_kt_inexact));
        // The side as the title, the verdict (in words, next to its mark) as the summary; the
        // numbers behind it on a long press and the section's (i)
        Preference row = item(cat, side, verdict, icon, null);
        if (!detail.isEmpty()) details(row, String.join("\n\n", detail));
        if (state != 0) mark(row, state);
    }
}
