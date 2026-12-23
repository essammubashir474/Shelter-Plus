package net.typeblog.shelter.plus;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.TrafficStats;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;

import net.typeblog.shelter.util.Utility;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;

// "What Shelter Plus itself does" (idea 96), for one profile: the permissions Shelter holds here,
// how much it sent and received, and, if the user wants, a history of when that grew. Android
// counts the traffic of Shelter's own app id, so this sees every connection Shelter makes (the
// update check, the filter's lookups), not only the ones Shelter's code remembers to log.
final class GuideSelf {
    private GuideSelf() {
    }

    static final String ACTION_HISTORY = "net.typeblog.shelter.plus.GUIDE.HISTORY";
    static final String PREF_HISTORY_ON = "plus_guide_history_on";
    private static final String P_HISTORY = "guide_history";      // entries, newest first
    private static final String P_LAST = "guide_history_last";    // the last reading
    private static final long EVERY = 3 * 3600_000L;
    private static final int MAX_ENTRIES = 120;

    static Bundle info(Context context) {
        Bundle r = PlusCommands.ok();
        boolean work = Utility.isProfileOwner(context);
        r.putBoolean("work", work);
        // Permissions as this profile sees them
        ArrayList<String> perms = new ArrayList<>();
        boolean[] granted = new boolean[0];
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), PackageManager.GET_PERMISSIONS);
            if (info.requestedPermissions != null) {
                granted = new boolean[info.requestedPermissions.length];
                for (int i = 0; i < info.requestedPermissions.length; i++) {
                    perms.add(info.requestedPermissions[i]);
                    granted[i] = info.requestedPermissionsFlags != null
                            && (info.requestedPermissionsFlags[i] & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0;
                    // Special access is switched in Settings, not granted like a permission
                    Boolean special = specialAccess(context, info.requestedPermissions[i]);
                    if (special != null) granted[i] = special;
                }
            }
        } catch (PackageManager.NameNotFoundException e) {
            // Cannot happen for Shelter itself
        }
        r.putStringArrayList("permissions", perms);
        r.putBooleanArray("granted", granted);
        // Traffic since the phone started
        long tx = TrafficStats.getUidTxBytes(Process.myUid());
        long rx = TrafficStats.getUidRxBytes(Process.myUid());
        r.putLong("sent", tx);
        r.putLong("received", rx);
        r.putLong("since", System.currentTimeMillis() - SystemClock.elapsedRealtime());
        if (work) {
            Bundle log = DnsFilter.logBundle();
            r.putBoolean("filterOn", Plus.store().getBoolean(DnsFilter.PREF_ON, false));
            r.putBoolean("filterRunning", log.getBoolean("running"));
            r.putLong("filterForwarded", log.getLong("allowedCount"));
            r.putLong("filterBlocked", log.getLong("blockedCount"));
        } else {
            // Also one that got no answer: it went online
            r.putLong("lastUpdateCheck", Math.max(Plus.store().getLong(Updater.PREF_LAST_CHECK, 0),
                    Plus.store().getLong(Updater.PREF_ONLINE, 0)));
            r.putBoolean("autoUpdate", Plus.store().getBoolean(Updater.PREF_AUTO, false));
        }
        // The history, after a fresh reading
        boolean on = Plus.store().getBoolean(PREF_HISTORY_ON, false);
        r.putBoolean("historyOn", on);
        if (on) sample(context);
        JSONArray h = Plus.getArray(P_HISTORY);
        long[] from = new long[h.length()], to = new long[h.length()], sent = new long[h.length()], received = new long[h.length()];
        String[] why = new String[h.length()];
        for (int i = 0; i < h.length(); i++) {
            JSONObject e = h.optJSONObject(i);
            if (e == null) continue;
            from[i] = e.optLong("from");
            to[i] = e.optLong("to");
            sent[i] = e.optLong("tx");
            received[i] = e.optLong("rx");
            why[i] = e.optString("why");
        }
        r.putLongArray("historyFrom", from);
        r.putLongArray("historyTo", to);
        r.putLongArray("historySent", sent);
        r.putLongArray("historyReceived", received);
        r.putStringArray("historyWhy", why);
        return r;
    }

    // Whether Shelter has a special access the user switches in Settings ("Install unknown apps",
    // "Display over other apps", usage access, "All files access"), or null for other permissions
    private static Boolean specialAccess(Context context, String permission) {
        try {
            switch (permission) {
                case "android.permission.REQUEST_INSTALL_PACKAGES":
                    return android.os.Build.VERSION.SDK_INT >= 26 ? context.getPackageManager().canRequestPackageInstalls() : null;
                case "android.permission.SYSTEM_ALERT_WINDOW":
                    return android.provider.Settings.canDrawOverlays(context);
                case "android.permission.PACKAGE_USAGE_STATS":
                    return Utility.checkUsageStatsPermission(context);
                case "android.permission.MANAGE_EXTERNAL_STORAGE":
                    return android.os.Build.VERSION.SDK_INT >= 30 ? android.os.Environment.isExternalStorageManager() : null;
                default:
                    return null;
            }
        } catch (RuntimeException e) {
            return null;
        }
    }

    static Bundle setHistory(Context context, boolean on) {
        Plus.store().setBoolean(PREF_HISTORY_ON, on);
        if (on) {
            Plus.store().remove(P_LAST);
            sample(context);
        } else {
            Plus.store().remove(P_HISTORY);
            Plus.store().remove(P_LAST);
        }
        schedule(context);
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", on);
        return r;
    }

    // Take a reading; if Shelter's counters grew since the last one, note when and by how much
    static void sample(Context context) {
        long tx = TrafficStats.getUidTxBytes(Process.myUid());
        long rx = TrafficStats.getUidRxBytes(Process.myUid());
        if (tx < 0 || rx < 0) return;   // this phone does not count per app
        long now = System.currentTimeMillis();
        long bootedAt = now - SystemClock.elapsedRealtime();
        JSONObject last = Plus.getObject(P_LAST);
        long from, dtx, drx;
        boolean sameBoot = last.has("boot") && Math.abs(last.optLong("boot") - bootedAt) < 60_000L
                && tx >= last.optLong("tx") && rx >= last.optLong("rx");
        if (sameBoot) {
            from = last.optLong("time");
            dtx = tx - last.optLong("tx");
            drx = rx - last.optLong("rx");
        } else if (last.has("boot")) {
            // The phone restarted: the counters started again from nothing
            from = bootedAt;
            dtx = tx;
            drx = rx;
        } else {
            // The first reading only sets the starting point
            from = now;
            dtx = 0;
            drx = 0;
        }
        try {
            JSONObject next = new JSONObject();
            next.put("time", now);
            next.put("boot", bootedAt);
            next.put("tx", tx);
            next.put("rx", rx);
            Plus.putObject(P_LAST, next);
            if (dtx + drx <= 0) return;
            JSONObject entry = new JSONObject();
            entry.put("from", from);
            entry.put("to", now);
            entry.put("tx", dtx);
            entry.put("rx", drx);
            entry.put("why", reason(context, from, now));
            JSONArray h = Plus.getArray(P_HISTORY);
            JSONArray out = new JSONArray();
            out.put(entry);
            for (int i = 0; i < h.length() && out.length() < MAX_ENTRIES; i++) out.put(h.opt(i));
            Plus.putArray(P_HISTORY, out);
        } catch (JSONException e) {
            // Cannot happen with these keys
        }
    }

    // What Shelter knows went online in that time: "update" (the update check ran),
    // "filter" (the ad filter forwarded lookups), or "" (nothing Shelter knows of)
    private static String reason(Context context, long from, long to) {
        ArrayList<String> why = new ArrayList<>();
        long check = Plus.store().getLong(Updater.PREF_LAST_CHECK, 0);
        // A check GitHub did not answer, and the download of an update, went online too
        long online = Plus.store().getLong(Updater.PREF_ONLINE, 0);
        if (check > from && check <= to || online > from && online <= to) why.add("update");
        if (Utility.isProfileOwner(context) && Plus.store().getBoolean(DnsFilter.PREF_ON, false)) why.add("filter");
        return String.join(",", why);
    }

    static void schedule(Context context) {
        PendingIntent pi = Plus.alarmIntent(context, ACTION_HISTORY, null, 0);
        AlarmManager am = context.getSystemService(AlarmManager.class);
        if (am == null) return;
        am.cancel(pi);
        if (!Plus.store().getBoolean(PREF_HISTORY_ON, false)) return;
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + EVERY, pi);
    }

    static void onAlarm(Context context) {
        if (!Plus.store().getBoolean(PREF_HISTORY_ON, false)) return;
        try {
            sample(context);
        } finally {
            schedule(context);
        }
    }
}
