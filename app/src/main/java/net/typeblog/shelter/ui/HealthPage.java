package net.typeblog.shelter.ui;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.text.TextUtils;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.CodeRelay;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.ShizukuHelper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;

// Health check (feature 79) and the phone report (84)
public class HealthPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_health;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_health;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_health;
    }

    // The checks; the Android 17 section too while it reports something to look at
    @Override
    protected int[] openSections() {
        return mA17Reports ? new int[]{R.string.health_checks, R.string.guide_a17_section}
                : new int[]{R.string.health_checks};
    }

    // Back from a system screen a fix opened (usage access, notification access, battery):
    // check again, so the fixed row and the count show it without "Check again"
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

    private final StringBuilder mReport = new StringBuilder();
    private int mProblems = 0;
    private boolean mA17Reports = false;
    private PreferenceCategory mA17 = null;

    // A result row, added once all checks are done: what needs a fix comes first
    private static final class Result {
        final PreferenceCategory cat;
        final int mark;
        final String title;
        final CharSequence summary;
        // The longer explanation (long press, the section's (i)), or null
        final CharSequence details;
        final Runnable action;

        Result(PreferenceCategory cat, int mark, String title, CharSequence summary, CharSequence details,
               Runnable action) {
            this.cat = cat;
            this.mark = mark;
            this.title = title;
            this.summary = summary;
            this.details = details;
            this.action = action;
        }
    }

    private final List<Result> mResults = new ArrayList<>();

    private void check(PreferenceCategory cat, boolean ok, String title, String detail, Runnable fix) {
        check(cat, ok, title, detail, null, fix);
    }

    // fix: what a tap on a row that needs a fix does. Every check that can fail has one; a
    // check without one is shown as good to know (MARK_INFO), not as something to fix.
    private void check(PreferenceCategory cat, boolean ok, String title, String detail, CharSequence details,
                       Runnable fix) {
        mReport.append(ok ? "OK   " : fix != null ? "FIX  " : "INFO ").append(title).append('\n');
        if (!ok && fix == null) {
            mResults.add(new Result(cat, MARK_INFO, title, detail, details, null));
            return;
        }
        if (!ok) {
            mProblems++;
            if (cat == mA17) mA17Reports = true;
        }
        // The state in words first ("Needs a fix"), as the symbol says it; where that is not
        // translated yet, the old wording with its hint
        CharSequence summary;
        if (ok) {
            summary = detail;
        } else if (ShortText.translated(requireContext(), R.string.plus_needs_fix)) {
            summary = TextUtils.concat(getString(R.string.plus_needs_fix), " · ", detail);
        } else {
            summary = detail + "\n" + getString(R.string.health_tap_to_fix);
        }
        mResults.add(new Result(cat, ok ? MARK_OK : MARK_WARN, title, summary, details, ok ? null : fix));
    }

    // The rows of the checks, those that need a fix first
    private void addResults() {
        for (int pass = 0; pass < 2; pass++) {
            for (Result r : mResults) {
                if ((r.mark == MARK_WARN) != (pass == 0)) continue;
                androidx.preference.Preference row = mark(item(r.cat, r.title, r.summary, 0, r.action), r.mark);
                if (r.details != null) details(row, r.details);
            }
        }
        mResults.clear();
    }

    // Shizuku is not running: open the Shizuku app to start it, or the guide when it is not
    // installed
    private void startShizuku() {
        Intent launch = requireContext().getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if (launch != null) {
            expectReturn();
            try {
                startActivity(launch);
                return;
            } catch (RuntimeException e) {
                DebugLog.e("Could not open Shizuku", e);
            }
        }
        longMessage(getString(R.string.help_shizuku), getText(R.string.help_shizuku_text));
    }

    // The settings page, pointing at "Copy work screenshots"
    private void openScreenshotSetting() {
        SettingsFragment settings = new SettingsFragment();
        Bundle args = new Bundle();
        args.putInt(SearchPage.ARG_HIGHLIGHT, R.string.settings_screenshot_sync);
        settings.setArguments(args);
        ((SettingsActivity) requireActivity()).openPage(settings);
    }

    // What a passed check says when the feature it is for is off. Where that is not translated
    // yet, the row's old text.
    private String notNeeded(int oldText) {
        return getString(ShortText.pickRes(requireContext(), R.string.health_not_needed, oldText));
    }

    // What a passed check says when its feature is on and fine: a statement of what is fine
    // ("Allowed, for …"), not the hint the row shows when it needs a fix. Where that is not
    // translated yet, the row's old text.
    private String fine(int okText, int oldText) {
        return getString(ShortText.pickRes(requireContext(), okText, oldText));
    }

    // "Everything looks good", or how many things need a fix
    private CharSequence result() {
        if (mProblems == 0) return getString(R.string.health_all_good);
        return getResources().getQuantityString(ShortText.translated(requireContext(), R.string.health_lead)
                ? R.plurals.health_status_problems : R.plurals.health_problems, mProblems, mProblems);
    }

    @Override
    protected void build(PreferenceScreen screen) {
        mReport.setLength(0);
        mProblems = 0;
        mA17Reports = false;
        mResults.clear();
        mReport.append(CrashReport.deviceInfo(requireContext())).append("\n\n");
        PreferenceCategory checks = section(screen, R.string.health_checks);

        // The work profile itself
        Bundle status = workQuiet(ServiceCommands.GET_STATUS, null);
        boolean reachable = status != null && status.getBoolean("ok");
        boolean profileOk = reachable && status.getBoolean("profileOwner");
        String profileText = getString(profileOk ? R.string.health_profile_ok : R.string.health_profile_bad);
        check(checks, profileOk, getString(R.string.health_profile),
                profileText, () -> message(getString(R.string.health_profile), profileText));
        Bundle policies = workQuiet(ServiceCommands.GET_POLICIES, null);
        boolean restartNeeded = policies != null && !policies.getBoolean("ok")
                && String.valueOf(policies.getString("error")).contains("Restart");
        check(checks, !restartNeeded, getString(R.string.health_restart),
                restartNeeded ? getString(R.string.health_restart_desc)
                        : fine(R.string.health_restart_ok, R.string.health_restart_desc),
                () -> message(getString(R.string.health_restart), getString(R.string.health_restart_fix)));

        // Shizuku
        boolean shizukuWanted = SettingsManager.getInstance().getShizukuCloneEnabled();
        boolean shizukuRunning = ShizukuHelper.isAvailable();
        if (shizukuRunning) {
            check(checks, true, getString(R.string.health_shizuku), getString(R.string.health_shizuku_ok), null);
        } else if (!shizukuWanted) {
            // Not running and nothing asks for it: fine, but "Running." would not be true
            check(checks, true, getString(R.string.health_shizuku), notNeeded(R.string.health_shizuku_ok), null);
        } else {
            boolean shortText = ShortText.translated(requireContext(), R.string.health_shizuku_off_short)
                    || !ShortText.translated(requireContext(), R.string.health_shizuku_off);
            check(checks, false, getString(R.string.health_shizuku),
                    getString(shortText ? R.string.health_shizuku_off_short : R.string.health_shizuku_off),
                    shortText ? getText(R.string.health_shizuku_off) : null, this::startShizuku);
        }

        // Accesses inside the work profile
        Bundle focus = workQuiet(PlusCommands.F_GET, null);
        boolean usage = focus != null && focus.getBoolean("usageAccess");
        check(checks, usage, getString(R.string.health_usage),
                usage ? fine(R.string.health_usage_ok, R.string.health_usage_desc) : getString(R.string.health_usage_desc),
                () -> requestWorkAccess("usage", R.string.access_usage_close, this::refresh));
        Bundle notif = workQuiet(PlusCommands.N_GET, null);
        boolean listenerWanted = notif != null && (notif.getBoolean("relay")
                || (notif.getStringArray("muted") != null && notif.getStringArray("muted").length > 0));
        boolean listener = notif != null && notif.getBoolean("access");
        // A check for a feature that is off passes, and says so: "Needed for …, which you use"
        // or "Needs … on in Settings" beside a green tick is not true for someone who uses none
        // of it. A check for a feature that is on and fine says what is fine (fine()); the
        // "Needed for …" / "Needs …" texts are for the row that needs a fix.
        check(checks, !listenerWanted || listener, getString(R.string.health_listener),
                !listenerWanted ? notNeeded(R.string.health_listener_desc)
                        : listener ? fine(R.string.health_listener_ok, R.string.health_listener_desc)
                        : getString(R.string.health_listener_desc),
                () -> requestWorkAccess("notification_listener", R.string.notif_access_explain, this::refresh));
        boolean relay = notif != null && notif.getBoolean("relay");
        boolean link = notif != null && notif.getBoolean("link");
        if (relay && !net.typeblog.shelter.services.ScreenshotSyncService.isSupported()) {
            // No link before Android 10: nothing to fix here, only to know
            check(checks, false, getString(R.string.health_link), getString(R.string.plus_needs_android, "10"), null);
        } else {
            check(checks, !relay || link, getString(R.string.health_link),
                    !relay ? notNeeded(R.string.health_link_desc)
                            : link ? fine(R.string.health_link_ok, R.string.health_link_desc)
                            : getString(R.string.health_link_desc),
                    this::openScreenshotSetting);
        }

        // The personal side
        boolean canNotify = Build.VERSION.SDK_INT < 33 || requireContext().checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        check(checks, canNotify, getString(R.string.health_notifications),
                canNotify ? fine(R.string.health_notifications_ok, R.string.health_notifications_desc)
                        : getString(R.string.health_notifications_desc),
                () -> ensureNotifications(this::refresh));
        boolean codeWanted = CodeRelay.enabled();
        boolean codeAccess = !codeWanted || CodeRelay.hasAccess(requireContext());
        check(checks, codeAccess, getString(R.string.health_codes),
                !codeWanted ? notNeeded(R.string.health_codes_desc)
                        : codeAccess ? fine(R.string.health_codes_ok, R.string.health_codes_desc)
                        : getString(R.string.health_codes_desc), () -> {
                    expectReturn();
                    startActivity(CodeRelay.accessSettings(requireContext()));
                });
        PowerManager pm = requireContext().getSystemService(PowerManager.class);
        boolean battery = pm == null || pm.isIgnoringBatteryOptimizations(requireContext().getPackageName());
        check(checks, battery, getString(R.string.health_battery),
                battery ? fine(R.string.health_battery_ok, R.string.health_battery_desc)
                        : getString(R.string.health_battery_desc), () ->
                ((SettingsActivity) requireActivity()).openPage(new BatteryGuidePage()));
        boolean screenshotSync = SettingsManager.getInstance().getScreenshotSyncEnabled();
        mReport.append("Screenshot sync: ").append(screenshotSync).append('\n');

        // Recent errors
        int errors = recentErrors();
        check(checks, errors == 0, getString(R.string.health_errors),
                errors == 0 ? getString(R.string.health_errors_none) : getResources().getQuantityString(R.plurals.health_errors_some, errors, errors),
                () -> ((SettingsActivity) requireActivity()).openPage(new ToolsFragment()));

        // What Android 17 changed (idea 95): only on Android 17 and later
        if (reachable && Build.VERSION.SDK_INT >= 37) {
            mA17 = section(screen, R.string.guide_a17_section);
            buildAndroid17(mA17);
        } else {
            mA17 = null;
        }
        addResults();

        // On top: what the page does, the result with its picture (all good, something to fix,
        // or no line to the work profile), and checking again
        // (where the lead is not translated yet, the card's translated description). With
        // something to fix, the lead also says how.
        CharSequence lead = ShortText.pick(requireContext(), R.string.health_lead, R.string.hub_health_desc);
        if (reachable && mProblems > 0) lead = TextUtils.concat(lead, " ", getText(R.string.health_problems_desc));
        hero(screen, lead, null)
                .art(!reachable ? R.drawable.art_no_connection
                        : mProblems == 0 ? R.drawable.art_health_all_good : R.drawable.art_health_problems)
                .status(!reachable ? ShortText.pick(requireContext(), R.string.plus_work_unreachable_short,
                                R.string.health_profile_bad) : result(), !reachable ? HeroPreference.TONE_ALERT
                        : mProblems == 0 ? HeroPreference.TONE_GOOD : HeroPreference.TONE_WARN)
                .button(getString(R.string.health_recheck), this::refresh);

        PreferenceCategory share = section(screen, R.string.health_report);
        item(share, R.string.health_share, R.string.health_share_desc, R.string.health_share_desc_short, R.drawable.ic_p_bug, () ->
                startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, "Shelter Plus phone report")
                        .putExtra(Intent.EXTRA_TEXT, mReport.toString()), getString(R.string.health_share))));
        item(share, R.string.health_report_issue, R.string.health_report_issue_desc, R.string.health_report_issue_desc_short,
                R.drawable.ic_p_link, () -> {
            Uri uri = AboutLinks.newReport(requireContext());
            expectReturn();
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (RuntimeException e) {
                message(getString(R.string.health_report_issue), uri.toString());
            }
        });
    }

    // ---- Android 17 (API level 37) ----

    // Good to know (no fix needed): marked with an (i), added with the checks
    private void info(PreferenceCategory cat, String title, String detail, Runnable action) {
        mReport.append("INFO ").append(title).append('\n');
        mResults.add(new Result(cat, MARK_INFO, title, detail, null, action));
    }

    // Only called on Android 17 and later
    private void buildAndroid17(PreferenceCategory cat) {
        Bundle a = workQuiet(net.typeblog.shelter.plus.FeatGuide.ANDROID_17, null);
        if (a == null || !a.getBoolean("ok")) return;
        // Local network: apps that asked for it and do not have it lose the home network
        ArrayList<String> lan = a.getStringArrayList("localNetworkApps");
        ArrayList<String> lanLabels = a.getStringArrayList("localNetworkLabels");
        ArrayList<String> missing = a.getStringArrayList("localNetworkMissing");
        if (lan == null || lan.isEmpty()) {
            check(cat, true, getString(R.string.guide_a17_lan), getString(R.string.guide_a17_lan_none), null);
        } else if (missing == null || missing.isEmpty()) {
            check(cat, true, getString(R.string.guide_a17_lan), getResources().getQuantityString(R.plurals.guide_a17_lan_ok, lan.size(), lan.size()), null);
        } else {
            List<String> names = new ArrayList<>();
            for (String p : missing) {
                int i = lan.indexOf(p);
                names.add(i >= 0 && lanLabels != null && i < lanLabels.size() ? lanLabels.get(i) : p);
            }
            String first = missing.get(0);
            check(cat, false, getString(R.string.guide_a17_lan), getString(R.string.guide_a17_lan_missing, ShortText.join(requireContext(), names)),
                    () -> GuideUi.openWorkScreen(this, "apps", first));
        }
        // Localhost between the profiles
        info(cat, getString(R.string.guide_a17_localhost), getString(R.string.guide_a17_localhost_desc),
                () -> ((SettingsActivity) requireActivity()).openPage(new FilesPage()));
        // Certificates added to the work profile
        int certs = a.getInt("caCerts");
        if (certs > 0) {
            mA17Reports = true;
            info(cat, getString(R.string.guide_a17_certs), getResources().getQuantityString(R.plurals.guide_a17_certs_some, certs, certs), null);
        } else {
            check(cat, true, getString(R.string.guide_a17_certs), getString(R.string.guide_a17_certs_none), null);
        }
        // Android's own app lock
        info(cat, getString(R.string.guide_a17_app_lock), getString(net.typeblog.shelter.util.AppLock.isLaunchLocked()
                ? R.string.guide_a17_app_lock_on : R.string.guide_a17_app_lock_off), null);
        int targets = a.getInt("appsTargeting17");
        if (targets > 0) {
            mA17Reports = true;
            info(cat, getString(R.string.guide_a17_targets), getResources().getQuantityString(R.plurals.guide_a17_targets_some, targets, targets), null);
        }
    }

    private int recentErrors() {
        File log = DebugLog.getFile();
        if (log == null) return 0;
        List<String> tail = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new FileReader(log))) {
            String line;
            while ((line = r.readLine()) != null) {
                tail.add(line);
                if (tail.size() > 300) tail.remove(0);
            }
        } catch (Exception e) {
            return 0;
        }
        long dayAgo = System.currentTimeMillis() - 24 * 3600 * 1000L;
        java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("MM-dd HH:mm:ss.SSS", java.util.Locale.US);
        int count = 0;
        java.util.Calendar now = java.util.Calendar.getInstance();
        for (String l : tail) {
            if (!(l.contains("failed") || l.contains("Exception"))) continue;
            if (l.length() < 18 || !Character.isDigit(l.charAt(0))) continue;
            // Offline, or GitHub did not answer: the check for a new version comes again by itself
            if (l.contains("] Update") && l.contains("check failed")) continue;
            // Android had closed the other half of Shelter: a new line comes by itself
            if (l.contains("DeadObjectException") || l.contains("the personal side has closed")) continue;
            try {
                java.util.Calendar c = java.util.Calendar.getInstance();
                c.setTime(fmt.parse(l.substring(0, 18)));
                c.set(java.util.Calendar.YEAR, now.get(java.util.Calendar.YEAR));
                if (c.getTimeInMillis() > dayAgo) count++;
            } catch (Exception e) {
                // Not a timestamped line
            }
        }
        return count;
    }

}
