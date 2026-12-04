package net.typeblog.shelter.plus;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.AutomationService;
import net.typeblog.shelter.util.DebugLog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// The update window (work profile): frozen apps never get updates, because app stores skip apps
// that are hidden. Once a night, on Wi-Fi and while charging, the frozen apps are woken for a
// while so the stores can update them, then frozen again. When a store actually updates is up
// to the store; Shelter only opens the window.
final class AppCareWindow {
    private AppCareWindow() {
    }

    // Settings (kept in backups)
    static final String PREF_ON = "plus_appcare_uw_on";
    static final String PREF_START = "plus_appcare_uw_start";        // minute of the day
    static final String PREF_MINUTES = "plus_appcare_uw_minutes";
    static final String PREF_WIFI = "plus_appcare_uw_wifi";
    static final String PREF_CHARGING = "plus_appcare_uw_charging";
    static final String PREF_QUIET = "plus_appcare_uw_quiet";        // pause them while awake
    static final String PREF_SKIP = "plus_appcare_uw_skip";          // never woken for updates
    // State (not in backups)
    static final String PREF_WOKEN = "appcare_uw_woken";             // to freeze again
    static final String PREF_PAUSED = "appcare_uw_paused";           // to resume again
    static final String PREF_UNTIL = "appcare_uw_until";             // 0 = closed
    static final String PREF_FIRST_TRY = "appcare_uw_first_try";     // tonight's first look
    static final String PREF_LAST = "appcare_uw_last";               // what happened last time
    static final String PREF_LAST_AT = "appcare_uw_last_at";

    static final String ACTION_DAILY = "net.typeblog.shelter.plus.APPCARE.UW_DAILY";
    static final String ACTION_RETRY = "net.typeblog.shelter.plus.APPCARE.UW_RETRY";
    static final String ACTION_CLOSE = "net.typeblog.shelter.plus.APPCARE.UW_CLOSE";

    static final int DEFAULT_START = 3 * 60;
    static final int DEFAULT_MINUTES = 120;
    // If Wi-Fi or charging is missing at the start, look again every 15 minutes for 3 hours
    private static final long RETRY_EVERY = 15 * 60_000L;
    private static final long RETRY_FOR = 3 * 60 * 60_000L;
    private static final int ID_NOTIFY = 0x5e1a01;

    // What the last run did, for the page
    static final String LAST_OPENED = "opened";
    static final String LAST_CLOSED = "closed";
    static final String LAST_SKIPPED_WIFI = "skipped_wifi";
    static final String LAST_SKIPPED_CHARGING = "skipped_charging";
    static final String LAST_NOTHING = "nothing_frozen";
    static final String LAST_SKIPPED_LATE = "skipped_restart";   // the phone was off past the 3 hours

    static boolean on() {
        return Plus.store().getBoolean(PREF_ON, false);
    }

    static boolean isOpen() {
        return Plus.store().getLong(PREF_UNTIL, 0) > 0;
    }

    // ---- commands ----

    static Bundle get(Context context) {
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", on());
        r.putInt("start", Plus.store().getInt(PREF_START, DEFAULT_START));
        r.putInt("minutes", Plus.store().getInt(PREF_MINUTES, DEFAULT_MINUTES));
        r.putBoolean("wifi", Plus.store().getBoolean(PREF_WIFI, true));
        r.putBoolean("charging", Plus.store().getBoolean(PREF_CHARGING, true));
        r.putBoolean("quiet", Plus.store().getBoolean(PREF_QUIET, false));
        r.putStringArray("skipPackages", Plus.toArray(Plus.getSet(PREF_SKIP)));
        r.putBoolean("open", isOpen());
        r.putLong("until", Plus.store().getLong(PREF_UNTIL, 0));
        r.putInt("awake", Plus.getSet(PREF_WOKEN).size());
        r.putString("last", Plus.store().getString(PREF_LAST, ""));
        r.putLong("lastAt", Plus.store().getLong(PREF_LAST_AT, 0));
        r.putInt("frozenNow", frozenApps(context).size());
        r.putLong("nextAt", on() ? Plus.nextTimeOfDay(Plus.store().getInt(PREF_START, DEFAULT_START)) : 0);
        return r;
    }

    // Only the arguments given are changed
    static Bundle set(Context context, Bundle args) {
        if (args.containsKey("start")) {
            int start = args.getInt("start", -1);
            if (start < 0 || start >= 24 * 60) return PlusCommands.error("start must be a minute of the day (0-1439)");
            Plus.store().setInt(PREF_START, start);
        }
        if (args.containsKey("minutes")) {
            int minutes = args.getInt("minutes", -1);
            if (minutes < 15 || minutes > 6 * 60) return PlusCommands.error("minutes must be between 15 and 360");
            Plus.store().setInt(PREF_MINUTES, minutes);
        }
        if (args.containsKey("wifi")) Plus.store().setBoolean(PREF_WIFI, args.getBoolean("wifi"));
        if (args.containsKey("charging")) Plus.store().setBoolean(PREF_CHARGING, args.getBoolean("charging"));
        if (args.containsKey("quiet")) Plus.store().setBoolean(PREF_QUIET, args.getBoolean("quiet"));
        if (args.containsKey("skipPackages")) {
            String[] skip = args.getStringArray("skipPackages");
            Plus.putSet(PREF_SKIP, Plus.setOf(skip));
        }
        if (args.containsKey("on")) Plus.store().setBoolean(PREF_ON, args.getBoolean("on"));
        schedule(context);
        return get(context);
    }

    // ---- alarms ----

    static void schedule(Context context) {
        PendingIntent daily = Plus.alarmIntent(context, ACTION_DAILY, null, 0);
        Plus.cancelAlarm(context, daily);
        if (on()) {
            Plus.setAlarm(context, Plus.nextTimeOfDay(Plus.store().getInt(PREF_START, DEFAULT_START)), daily);
            // Tonight's window was waiting for Wi-Fi or charging when the phone restarted (or
            // Shelter was updated): the retry alarm is gone, so look again in a minute
            long first = Plus.store().getLong(PREF_FIRST_TRY, 0);
            long now = System.currentTimeMillis();
            if (first > 0 && !isOpen()) {
                if (first > now) {
                    // The clock was set back: the 3 hours start again
                    first = now;
                    Plus.store().setLong(PREF_FIRST_TRY, now);
                }
                if (now - first < RETRY_FOR) {
                    Plus.setAlarm(context, now + 60_000L, Plus.alarmIntent(context, ACTION_RETRY, null, 0));
                } else {
                    // Too late for tonight
                    Plus.cancelAlarm(context, Plus.alarmIntent(context, ACTION_RETRY, null, 0));
                    Plus.store().setLong(PREF_FIRST_TRY, 0);
                    remember(LAST_SKIPPED_LATE);
                }
            }
        } else {
            Plus.cancelAlarm(context, Plus.alarmIntent(context, ACTION_RETRY, null, 0));
            Plus.store().setLong(PREF_FIRST_TRY, 0);
        }
        // An open window must close, even after a restart
        long until = Plus.store().getLong(PREF_UNTIL, 0);
        if (until > 0) {
            Plus.setAlarm(context, Math.max(until, System.currentTimeMillis() + 5000),
                    Plus.alarmIntent(context, ACTION_CLOSE, null, 0));
        } else if (!Plus.getSet(PREF_WOKEN).isEmpty() || !Plus.getSet(PREF_PAUSED).isEmpty()) {
            // Closed half-way (the phone was switched off): finish closing
            close(context, false);
        }
    }

    static void onDaily(Context context) {
        // Tomorrow's
        schedule(context);
        if (!on()) return;
        Plus.store().setLong(PREF_FIRST_TRY, System.currentTimeMillis());
        tryOpen(context);
    }

    static void onRetry(Context context) {
        if (!on()) return;
        // A retry that outlived its night (tonight's look ended already): nothing to do
        if (Plus.store().getLong(PREF_FIRST_TRY, 0) <= 0) return;
        tryOpen(context);
    }

    private static void tryOpen(Context context) {
        if (isOpen()) return;
        long now = System.currentTimeMillis();
        String missing = null;
        if (Plus.store().getBoolean(PREF_WIFI, true) && !onUnmeteredNetwork(context)) missing = LAST_SKIPPED_WIFI;
        else if (Plus.store().getBoolean(PREF_CHARGING, true) && !charging(context)) missing = LAST_SKIPPED_CHARGING;
        if (missing == null) {
            Plus.store().setLong(PREF_FIRST_TRY, 0);
            open(context, Plus.store().getInt(PREF_MINUTES, DEFAULT_MINUTES), false);
            return;
        }
        long first = Plus.store().getLong(PREF_FIRST_TRY, 0);
        if (first <= 0 || first > now) first = now;
        if (now - first < RETRY_FOR) {
            DebugLog.d("Update window: " + missing + ", looking again in 15 minutes");
            Plus.setAlarm(context, now + RETRY_EVERY, Plus.alarmIntent(context, ACTION_RETRY, null, 0));
        } else {
            DebugLog.d("Update window: " + missing + " all night, skipped");
            Plus.store().setLong(PREF_FIRST_TRY, 0);
            remember(missing);
        }
    }

    private static void remember(String what) {
        Plus.store().setString(PREF_LAST, what);
        Plus.store().setLong(PREF_LAST_AT, System.currentTimeMillis());
    }

    // ---- opening and closing ----

    // Frozen apps that may be woken: every frozen app the user put into the profile, minus the
    // ones to leave alone
    static List<String> frozenApps(Context context) {
        Set<String> skip = Plus.getSet(PREF_SKIP);
        List<String> result = new ArrayList<>();
        for (ApplicationInfo info : Plus.userApps(context)) {
            if (skip.contains(info.packageName)) continue;
            if (Plus.isFrozen(context, info.packageName)) result.add(info.packageName);
        }
        return result;
    }

    static Bundle open(Context context, int minutes, boolean manual) {
        if (minutes < 5 || minutes > 6 * 60) return PlusCommands.error("minutes must be between 5 and 360");
        long until = System.currentTimeMillis() + minutes * 60_000L;
        Set<String> woken = Plus.getSet(PREF_WOKEN);
        Set<String> paused = Plus.getSet(PREF_PAUSED);
        List<String> frozen = frozenApps(context);
        if (frozen.isEmpty() && woken.isEmpty()) {
            remember(LAST_NOTHING);
            return PlusCommands.error(context.getString(R.string.appcare_uw_nothing));
        }
        List<String> changed = Plus.setFrozen(context, frozen, false);
        woken.addAll(changed);
        Plus.putSet(PREF_WOKEN, woken);
        if (Plus.store().getBoolean(PREF_QUIET, false) && !changed.isEmpty()) {
            // Silent while awake: paused apps cannot be opened and show no notifications. Apps
            // that were paused already (a time limit) are left as they are.
            List<String> toPause = new ArrayList<>();
            for (String p : changed) if (!Plus.isPaused(context, p)) toPause.add(p);
            paused.addAll(Plus.setPaused(context, toPause, true));
            Plus.putSet(PREF_PAUSED, paused);
        }
        Plus.store().setLong(PREF_UNTIL, until);
        Plus.setAlarm(context, until, Plus.alarmIntent(context, ACTION_CLOSE, null, 0));
        // Opened (by hand, too): tonight's wait for Wi-Fi or charging is over
        Plus.store().setLong(PREF_FIRST_TRY, 0);
        Plus.cancelAlarm(context, Plus.alarmIntent(context, ACTION_RETRY, null, 0));
        remember(LAST_OPENED);
        DebugLog.d("Update window: woke " + changed.size() + " app(s) until " + until + (manual ? " (by hand)" : ""));

        String time = android.text.format.DateFormat.getTimeFormat(context).format(new java.util.Date(until));
        PlusNotify.postWithAction(context, ID_NOTIFY,
                context.getString(R.string.appcare_uw_notify_title),
                context.getResources().getQuantityString(R.plurals.appcare_uw_notify_text, woken.size(),
                        woken.size(), time),
                context.getString(R.string.appcare_uw_close_now),
                Plus.alarmIntent(context, ACTION_CLOSE, "now", 1), minutes * 60_000L);

        Bundle ev = new Bundle();
        ev.putInt("count", woken.size());
        ev.putLong("until", until);
        ev.putBoolean("manual", manual);
        Api.workEvent("update_window_opened", ev);

        Bundle r = PlusCommands.ok();
        r.putInt("count", woken.size());
        r.putLong("until", until);
        return r;
    }

    // Freeze again what the window woke. An app that is on screen right now is left until later.
    static Bundle close(Context context, boolean force) {
        Set<String> woken = Plus.getSet(PREF_WOKEN);
        Set<String> paused = Plus.getSet(PREF_PAUSED);
        if (woken.isEmpty() && paused.isEmpty()) {
            // Nothing open (an old alarm, or closed twice)
            Plus.store().setLong(PREF_UNTIL, 0);
            PlusNotify.cancel(context, ID_NOTIFY);
            Bundle r = PlusCommands.ok();
            r.putInt("count", 0);
            r.putInt("stillAwake", 0);
            return r;
        }
        Set<String> busy = new HashSet<>();
        if (!force) {
            for (String p : woken) {
                try {
                    if (Watch.onScreen().contains(p) || AutomationService.isOnScreen(context, p)) busy.add(p);
                } catch (RuntimeException e) {
                    // Not known: freeze it
                }
            }
        }
        List<String> resume = new ArrayList<>(paused);
        resume.removeAll(busy);
        List<String> freeze = new ArrayList<>(woken);
        freeze.removeAll(busy);
        // Resume first, so that nothing is left paused and frozen at once
        Plus.setPaused(context, resume, false);
        List<String> frozen = Plus.setFrozen(context, freeze, true);
        Set<String> leftPaused = new HashSet<>(paused);
        leftPaused.removeAll(resume);
        Plus.putSet(PREF_PAUSED, leftPaused);
        Plus.putSet(PREF_WOKEN, busy);
        if (busy.isEmpty()) {
            Plus.store().setLong(PREF_UNTIL, 0);
            Plus.cancelAlarm(context, Plus.alarmIntent(context, ACTION_CLOSE, null, 0));
            PlusNotify.cancel(context, ID_NOTIFY);
            remember(LAST_CLOSED);
        } else {
            // Someone is using one of them: look again in 10 minutes
            long later = System.currentTimeMillis() + 10 * 60_000L;
            Plus.store().setLong(PREF_UNTIL, later);
            Plus.setAlarm(context, later, Plus.alarmIntent(context, ACTION_CLOSE, null, 0));
            DebugLog.d("Update window: " + busy.size() + " app(s) in use, freezing them later");
        }
        Plus.cancelAlarm(context, Plus.alarmIntent(context, ACTION_RETRY, null, 0));
        Bundle ev = new Bundle();
        ev.putInt("count", frozen.size());
        ev.putInt("stillAwake", busy.size());
        Api.workEvent("update_window_closed", ev);
        Bundle r = PlusCommands.ok();
        r.putInt("count", frozen.size());
        r.putInt("stillAwake", busy.size());
        return r;
    }

    // ---- conditions ----

    static boolean charging(Context context) {
        Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null) return false;
        int plugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        return plugged != 0;
    }

    // Wi-Fi or another network that is not metered
    static boolean onUnmeteredNetwork(Context context) {
        try {
            ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
            if (cm == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false;
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
        } catch (RuntimeException e) {
            return false;
        }
    }
}
