package net.typeblog.shelter.ui;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;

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

    private final StringBuilder mReport = new StringBuilder();
    private int mProblems = 0;

    private void check(PreferenceCategory cat, boolean ok, String title, String detail, Runnable fix) {
        mReport.append(ok ? "OK   " : "FIX  ").append(title).append('\n');
        if (!ok) mProblems++;
        item(cat, (ok ? "✔  " : "⚠  ") + title, ok ? detail : detail + (fix != null ? "\n" + getString(R.string.health_tap_to_fix) : ""),
                0, ok ? null : fix);
    }

    @Override
    protected void build(PreferenceScreen screen) {
        mReport.setLength(0);
        mProblems = 0;
        mReport.append(CrashReport.deviceInfo(requireContext())).append("\n\n");
        PreferenceCategory summary = section(screen, R.string.health_summary);
        PreferenceCategory checks = section(screen, R.string.health_checks);

        // The work profile itself
        Bundle status = workQuiet(ServiceCommands.GET_STATUS, null);
        boolean reachable = status != null && status.getBoolean("ok");
        check(checks, reachable && status.getBoolean("profileOwner"), getString(R.string.health_profile),
                getString(reachable ? R.string.health_profile_ok : R.string.health_profile_bad), null);
        Bundle policies = workQuiet(ServiceCommands.GET_POLICIES, null);
        boolean restartNeeded = policies != null && !policies.getBoolean("ok")
                && String.valueOf(policies.getString("error")).contains("Restart");
        check(checks, !restartNeeded, getString(R.string.health_restart), getString(R.string.health_restart_desc), null);

        // Shizuku
        boolean shizukuWanted = SettingsManager.getInstance().getShizukuCloneEnabled();
        boolean shizukuRunning = ShizukuHelper.isAvailable();
        check(checks, !shizukuWanted || shizukuRunning, getString(R.string.health_shizuku),
                getString(shizukuRunning ? R.string.health_shizuku_ok : R.string.health_shizuku_off), null);

        // Accesses inside the work profile
        Bundle focus = workQuiet(PlusCommands.F_GET, null);
        boolean usage = focus != null && focus.getBoolean("usageAccess");
        check(checks, usage, getString(R.string.health_usage), getString(R.string.health_usage_desc),
                () -> requestWorkAccess("usage", R.string.access_usage_close, this::refresh));
        Bundle notif = workQuiet(PlusCommands.N_GET, null);
        boolean listenerWanted = notif != null && (notif.getBoolean("relay")
                || (notif.getStringArray("muted") != null && notif.getStringArray("muted").length > 0));
        boolean listener = notif != null && notif.getBoolean("access");
        check(checks, !listenerWanted || listener, getString(R.string.health_listener), getString(R.string.health_listener_desc),
                () -> requestWorkAccess("notification_listener", R.string.notif_access_explain, this::refresh));
        boolean relay = notif != null && notif.getBoolean("relay");
        check(checks, !relay || notif.getBoolean("link"), getString(R.string.health_link), getString(R.string.health_link_desc), null);

        // The personal side
        boolean canNotify = Build.VERSION.SDK_INT < 33 || requireContext().checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        check(checks, canNotify, getString(R.string.health_notifications), getString(R.string.health_notifications_desc),
                () -> ensureNotifications(this::refresh));
        boolean codeWanted = CodeRelay.enabled();
        check(checks, !codeWanted || CodeRelay.hasAccess(requireContext()), getString(R.string.health_codes),
                getString(R.string.health_codes_desc), () -> {
                    expectReturn();
                    startActivity(CodeRelay.accessSettings(requireContext()));
                });
        PowerManager pm = requireContext().getSystemService(PowerManager.class);
        boolean battery = pm == null || pm.isIgnoringBatteryOptimizations(requireContext().getPackageName());
        check(checks, battery, getString(R.string.health_battery), getString(R.string.health_battery_desc), () ->
                ((SettingsActivity) requireActivity()).openPage(new BatteryGuidePage()));
        boolean screenshotSync = SettingsManager.getInstance().getScreenshotSyncEnabled();
        mReport.append("Screenshot sync: ").append(screenshotSync).append('\n');

        // Recent errors
        int errors = recentErrors();
        check(checks, errors == 0, getString(R.string.health_errors),
                errors == 0 ? getString(R.string.health_errors_none) : getResources().getQuantityString(R.plurals.health_errors_some, errors, errors),
                () -> ((SettingsActivity) requireActivity()).openPage(new ToolsFragment()));

        // What Android 17 changed (idea 95)
        if (reachable) buildAndroid17(section(screen, R.string.guide_a17_section));

        // A picture of the result: all good, something to fix, or no line to the work profile
        summary.addPreference(new ArtPreference(requireContext(), !reachable ? R.drawable.art_no_connection
                : mProblems == 0 ? R.drawable.art_health_all_good : R.drawable.art_health_problems, 128));
        if (mProblems == 0) {
            item(summary, getString(R.string.health_all_good), getString(R.string.health_all_good_desc), R.drawable.ic_p_health, null);
        } else {
            item(summary, getResources().getQuantityString(R.plurals.health_problems, mProblems, mProblems),
                    getString(R.string.health_problems_desc), R.drawable.ic_p_health, null);
        }
        item(summary, R.string.health_recheck, 0, R.drawable.ic_p_update, this::refresh);

        PreferenceCategory share = section(screen, R.string.health_report);
        item(share, R.string.health_share, R.string.health_share_desc, R.drawable.ic_p_sharing, () ->
                startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, "Shelter Plus phone report")
                        .putExtra(Intent.EXTRA_TEXT, mReport.toString()), getString(R.string.health_share))));
        item(share, R.string.health_report_issue, R.string.health_report_issue_desc, R.drawable.ic_p_link, () -> {
            String body = "**What happened**\n\n\n**What I expected**\n\n\n**Phone**\n" + CrashReport.deviceInfo(requireContext());
            Uri uri = Uri.parse("https://github.com/" + net.typeblog.shelter.plus.Updater.REPO + "/issues/new").buildUpon()
                    .appendQueryParameter("body", body).build();
            expectReturn();
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri));
            } catch (RuntimeException e) {
                message(getString(R.string.health_report_issue), uri.toString());
            }
        });
    }

    // ---- Android 17 (API level 37) ----

    private void info(PreferenceCategory cat, String title, String detail, Runnable action) {
        mReport.append("INFO ").append(title).append('\n');
        item(cat, "ℹ  " + title, detail, 0, action);
    }

    private void buildAndroid17(PreferenceCategory cat) {
        int sdk = Build.VERSION.SDK_INT;
        if (sdk < 37) {
            text(cat, getString(R.string.guide_a17_not_yet, Build.VERSION.RELEASE));
            return;
        }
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
            check(cat, false, getString(R.string.guide_a17_lan), getString(R.string.guide_a17_lan_missing, String.join(", ", names)),
                    () -> GuideUi.openWorkScreen(this, "apps", first));
        }
        // Localhost between the profiles
        info(cat, getString(R.string.guide_a17_localhost), getString(R.string.guide_a17_localhost_desc),
                () -> ((SettingsActivity) requireActivity()).openPage(new FilesPage()));
        // Certificates added to the work profile
        int certs = a.getInt("caCerts");
        if (certs > 0) {
            info(cat, getString(R.string.guide_a17_certs), getResources().getQuantityString(R.plurals.guide_a17_certs_some, certs, certs), null);
        } else {
            check(cat, true, getString(R.string.guide_a17_certs), getString(R.string.guide_a17_certs_none), null);
        }
        // Android's own app lock
        info(cat, getString(R.string.guide_a17_app_lock), getString(net.typeblog.shelter.util.AppLock.isLaunchLocked()
                ? R.string.guide_a17_app_lock_on : R.string.guide_a17_app_lock_off), null);
        int targets = a.getInt("appsTargeting17");
        if (targets > 0) {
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
