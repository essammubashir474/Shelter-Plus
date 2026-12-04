package net.typeblog.shelter.ui;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.util.SettingsManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Work notifications (features 34-39)
public class NotificationsPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_notifications;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_notifications;
    }

    private String mSearch = "";

    @Override
    protected void build(PreferenceScreen screen) {
        Bundle n = work(PlusCommands.N_GET, null);
        if (n == null || !n.getBoolean("ok")) {
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        List<App> apps = workApps();
        text(screen, getString(R.string.notif_intro));

        if (!n.getBoolean("access")) {
            PreferenceCategory access = section(screen, R.string.notif_access);
            item(access, R.string.notif_access_give, R.string.notif_access_desc, R.drawable.ic_p_privacy,
                    () -> requestWorkAccess("notification_listener", R.string.notif_access_explain, this::refresh));
        }

        // ---- watch ----
        PreferenceCategory watch = section(screen, R.string.notif_watch);
        toggle(watch, R.string.notif_relay, R.string.notif_relay_desc, R.drawable.ic_p_watch, n.getBoolean("relay"), value -> {
            Bundle r = work(PlusCommands.N_SET, args("key", "relay", "value", value));
            if (value) ensureNotifications(null);
            if (value && !SettingsManager.getInstance().getScreenshotSyncEnabled()) {
                message(getString(R.string.notif_relay), getString(R.string.notif_relay_needs_sync));
            }
            return r != null && r.getBoolean("ok");
        });
        if (n.getBoolean("relay") && !n.getBoolean("link")) text(watch, getString(R.string.notif_relay_no_link));

        // ---- muted ----
        PreferenceCategory mute = section(screen, R.string.notif_mute);
        Set<String> muted = new HashSet<>(Arrays.asList(n.getStringArray("muted") == null ? new String[0] : n.getStringArray("muted")));
        item(mute, getString(R.string.notif_mute_apps), labels(apps, muted, 4), R.drawable.ic_p_notifications, () ->
                pickWorkApps(getString(R.string.notif_mute_apps), muted, chosen -> {
                    for (String p : chosen) if (!muted.contains(p)) work(PlusCommands.N_MUTE, args("package", p, "on", true));
                    for (String p : muted) if (!chosen.contains(p)) work(PlusCommands.N_MUTE, args("package", p, "on", false));
                    refresh();
                }));
        text(mute, getString(R.string.notif_mute_desc));

        // ---- history ----
        PreferenceCategory hist = section(screen, R.string.notif_history);
        toggle(hist, R.string.notif_history_keep, R.string.notif_history_keep_desc, R.drawable.ic_p_history,
                n.getBoolean("history"), value -> {
                    Bundle r = work(PlusCommands.N_SET, args("key", "history", "value", value));
                    return r != null && r.getBoolean("ok");
                });
        item(hist, getString(R.string.notif_search), mSearch.isEmpty() ? getString(R.string.notif_search_desc)
                : getString(R.string.notif_search_for, mSearch), R.drawable.ic_p_search, () ->
                input(getString(R.string.notif_search), getString(R.string.notif_search_hint), mSearch, false, t -> {
                    mSearch = t;
                    refresh();
                }));
        int shown = 0;
        try {
            JSONArray items = new JSONArray(n.getString("items", "[]"));
            DateFormat df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
            for (int i = 0; i < items.length() && shown < 60; i++) {
                JSONObject o = items.getJSONObject(i);
                String title = o.optString("t"), body = o.optString("b"), label = o.optString("l");
                if (!mSearch.isEmpty()) {
                    String all = (label + " " + title + " " + body).toLowerCase();
                    if (!all.contains(mSearch.toLowerCase())) continue;
                }
                item(hist, label + ": " + title, body + "\n" + df.format(new Date(o.optLong("w"))), 0, null);
                shown++;
            }
        } catch (Exception e) {
            // Broken history shows as empty
        }
        if (shown == 0) text(hist, getString(n.getBoolean("access") ? R.string.notif_history_empty : R.string.notif_history_no_access));
        else item(hist, R.string.notif_history_clear, 0, R.drawable.ic_p_delete, () -> {
            work(PlusCommands.N_CLEAR, null);
            refresh();
        });

        // ---- help ----
        PreferenceCategory help = section(screen, R.string.notif_help);
        item(help, R.string.notif_battery, R.string.notif_battery_desc, R.drawable.ic_p_battery,
                () -> ((SettingsActivity) requireActivity()).openPage(new BatteryGuidePage()));
        item(help, R.string.notif_settings, R.string.notif_settings_desc, R.drawable.ic_p_settings, () -> {
            expectReturn();
            String self = requireContext().getPackageName();
            try {
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, self)
                        // Android 7 knows this screen only by these older names
                        .putExtra("app_package", self)
                        .putExtra("app_uid", requireContext().getApplicationInfo().uid));
            } catch (RuntimeException e) {
                // No such screen on this phone: the app's own page has the notification switches
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:" + self)));
                } catch (RuntimeException e2) {
                    // Nothing to open
                }
            }
        });
    }
}
