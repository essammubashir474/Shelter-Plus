package net.typeblog.shelter.plus;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// "Keep sharing settings from breaking" (idea 100). Work profile only. Once a day it compares
// what the profile shares with the personal side (calendar, connected apps, widgets) with what
// the user had when they switched this on (and changed since in Shelter's own controls), and sets
// again what the system has dropped. What only the user can give (the calendar switch, the
// consent of a connected app) is reported.
final class GuideKeeper {
    private GuideKeeper() {
    }

    static final String ACTION = "net.typeblog.shelter.plus.GUIDE.KEEPER";
    static final String PREF_ON = "plus_guide_keep_on";
    private static final String PREF_KEEP = "plus_guide_keep";   // what to keep
    private static final String P_LOG = "guide_keep_log";         // what was put back, newest first
    private static final String P_LAST = "guide_keep_last";       // when the last check ran
    private static final int ID_RESTORED = 0x5e6160;
    private static final int CHECK_AT = 4 * 60 + 30;               // 04:30

    static boolean on() {
        return Plus.store().getBoolean(PREF_ON, false);
    }

    // ---- what is shared now ----

    private static JSONArray array(Set<String> set) {
        return set == null ? new JSONArray() : new JSONArray(new ArrayList<>(set));
    }

    private static Set<String> set(JSONArray a) {
        Set<String> s = new HashSet<>();
        if (a != null) for (int i = 0; i < a.length(); i++) s.add(a.optString(i));
        return s;
    }

    static JSONObject current(Context context) {
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        JSONObject o = new JSONObject();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    Set<String> calendar = dpm.getCrossProfileCalendarPackages(admin);
                    // null means every personal app may see the work calendar
                    o.put("calendarAll", calendar == null);
                    o.put("calendar", array(calendar));
                } catch (RuntimeException e) {
                    DebugLog.e("Keeper: could not read calendar sharing", e);
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    o.put("connected", array(dpm.getCrossProfilePackages(admin)));
                } catch (RuntimeException e) {
                    DebugLog.e("Keeper: could not read connected apps", e);
                }
            }
            try {
                List<String> widgets = dpm.getCrossProfileWidgetProviders(admin);
                o.put("widgets", widgets == null ? new JSONArray() : new JSONArray(widgets));
            } catch (RuntimeException e) {
                DebugLog.e("Keeper: could not read widget providers", e);
            }
        } catch (JSONException e) {
            // Cannot happen with these keys
        }
        return o;
    }

    // ---- commands ----

    static Bundle set(Context context, boolean on) {
        Plus.store().setBoolean(PREF_ON, on);
        // On: keep what is shared now. Off: forget it, so that an old list can never be put back
        if (on) Plus.putObject(PREF_KEEP, current(context));
        else Plus.store().remove(PREF_KEEP);
        schedule(context);
        return status(context);
    }

    private static JSONArray toggled(JSONArray list, String pkg, boolean on) {
        Set<String> s = set(list);
        if (on) s.add(pkg);
        else s.remove(pkg);
        return array(s);
    }

    // The user changed sharing on purpose in Shelter (FeatGuide.sharingChangedByUser): keep the
    // new choice. Only the part that changed is taken over, so that something the system dropped
    // earlier is still put back.
    static void userChanged(Context context, String kind, String pkg, boolean on) {
        if (!on() || kind == null) return;
        JSONObject keep = Plus.getObject(PREF_KEEP);
        if (keep.length() == 0) return;
        JSONObject now = current(context);
        try {
            switch (kind) {
                case FeatGuide.SHARING_CALENDAR:
                    if (!now.has("calendar")) return;
                    if (pkg == null || keep.optBoolean("calendarAll") || now.optBoolean("calendarAll")) {
                        // From "every app" to a list (or back): the whole new state is the choice
                        keep.put("calendarAll", now.optBoolean("calendarAll"));
                        keep.put("calendar", now.optJSONArray("calendar"));
                    } else {
                        keep.put("calendar", toggled(keep.optJSONArray("calendar"), pkg, on));
                    }
                    break;
                case FeatGuide.SHARING_CONNECTED:
                    if (pkg != null) keep.put("connected", toggled(keep.optJSONArray("connected"), pkg, on));
                    else if (now.has("connected")) keep.put("connected", now.optJSONArray("connected"));
                    break;
                case FeatGuide.SHARING_WIDGETS:
                    if (pkg != null) keep.put("widgets", toggled(keep.optJSONArray("widgets"), pkg, on));
                    else if (now.has("widgets")) keep.put("widgets", now.optJSONArray("widgets"));
                    break;
                default:
                    return;
            }
        } catch (JSONException e) {
            return;
        }
        Plus.putObject(PREF_KEEP, keep);
        DebugLog.d("Keeper: kept the user's change of " + kind + (pkg == null ? "" : " (" + pkg + ")"));
    }

    // Keep what is shared now (after the user changed it on purpose)
    static Bundle remember(Context context) {
        Plus.putObject(PREF_KEEP, current(context));
        return status(context);
    }

    static Bundle status(Context context) {
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", on());
        JSONObject keep = Plus.getObject(PREF_KEEP);
        JSONObject now = current(context);
        r.putBoolean("calendarAll", keep.optBoolean("calendarAll"));
        r.putStringArray("calendar", Plus.toArray(set(keep.optJSONArray("calendar"))));
        r.putStringArray("connected", Plus.toArray(set(keep.optJSONArray("connected"))));
        r.putStringArray("widgets", Plus.toArray(set(keep.optJSONArray("widgets"))));
        r.putStringArray("calendarNow", Plus.toArray(set(now.optJSONArray("calendar"))));
        r.putBoolean("calendarAllNow", now.optBoolean("calendarAll"));
        r.putStringArray("connectedNow", Plus.toArray(set(now.optJSONArray("connected"))));
        r.putStringArray("widgetsNow", Plus.toArray(set(now.optJSONArray("widgets"))));
        putUserSide(context, r, set(now.optJSONArray("connected")));
        r.putLong("lastCheck", Plus.store().getLong(P_LAST, 0));
        JSONArray log = Plus.getArray(P_LOG);
        long[] times = new long[log.length()];
        String[] texts = new String[log.length()];
        for (int i = 0; i < log.length(); i++) {
            JSONObject e = log.optJSONObject(i);
            times[i] = e == null ? 0 : e.optLong("time");
            texts[i] = e == null ? "" : e.optString("text");
        }
        r.putLongArray("logTimes", times);
        r.putStringArray("logTexts", texts);
        return r;
    }

    // What only the user can switch: the work profile's "show work calendar events" switch, and
    // the consent of each connected app
    private static void putUserSide(Context context, Bundle r, Set<String> connected) {
        int calendarSwitch = -1;
        try {
            calendarSwitch = android.provider.Settings.Secure.getInt(context.getContentResolver(),
                    "cross_profile_calendar_enabled", 1);
        } catch (RuntimeException e) {
            // Not readable on this Android version
        }
        r.putInt("calendarSwitch", calendarSwitch);   // 1 on, 0 off, -1 unknown
        ArrayList<String> notConnected = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.app.AppOpsManager ops = context.getSystemService(android.app.AppOpsManager.class);
            PackageManager pm = context.getPackageManager();
            for (String pkg : connected) {
                try {
                    int uid = pm.getPackageUid(pkg, 0);
                    int mode = ops.unsafeCheckOpNoThrow("android:interact_across_profiles", uid, pkg);
                    if (mode != android.app.AppOpsManager.MODE_ALLOWED) notConnected.add(pkg);
                } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                    // Not installed here, or Android does not tell; nothing to report
                }
            }
        }
        r.putStringArrayList("notConnected", notConnected);
    }

    private static boolean installedHere(PackageManager pm, String pkg) {
        try {
            pm.getApplicationInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // Put back what was dropped. Returns what was put back (as text for the log).
    static Bundle check(Context context) {
        // Switched off: nothing is kept, so nothing may be put back
        if (!on()) return PlusCommands.error("The sharing keeper is off");
        Plus.store().setLong(P_LAST, System.currentTimeMillis());
        JSONObject keep = Plus.getObject(PREF_KEEP);
        if (keep.length() == 0) return status(context);
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        PackageManager pm = context.getPackageManager();
        JSONObject now = current(context);
        List<String> restored = new ArrayList<>();

        // Calendar: personal apps that may show the work calendar
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && now.has("calendar")) {
            try {
                if (keep.optBoolean("calendarAll") && !now.optBoolean("calendarAll")) {
                    dpm.setCrossProfileCalendarPackages(admin, null);
                    restored.add(context.getString(R.string.guide_keep_restored_calendar_all));
                } else if (!keep.optBoolean("calendarAll") && !now.optBoolean("calendarAll")) {
                    Set<String> want = set(keep.optJSONArray("calendar"));
                    Set<String> have = set(now.optJSONArray("calendar"));
                    Set<String> missing = new HashSet<>(want);
                    missing.removeAll(have);
                    if (!missing.isEmpty()) {
                        have.addAll(missing);
                        dpm.setCrossProfileCalendarPackages(admin, have);
                        for (String p : missing) restored.add(context.getString(R.string.guide_keep_restored_calendar, p));
                    }
                }
            } catch (RuntimeException e) {
                DebugLog.e("Keeper: could not set calendar sharing", e);
            }
        }
        // Connected apps: the profile's allow-list (the user's consent is their own)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && now.has("connected")) {
            try {
                Set<String> have = set(now.optJSONArray("connected"));
                Set<String> missing = new HashSet<>();
                for (String p : set(keep.optJSONArray("connected"))) {
                    if (!have.contains(p) && installedHere(pm, p)) missing.add(p);
                }
                if (!missing.isEmpty()) {
                    have.addAll(missing);
                    dpm.setCrossProfilePackages(admin, have);
                    for (String p : missing) restored.add(context.getString(R.string.guide_keep_restored_connected, Plus.label(context, p)));
                }
            } catch (RuntimeException e) {
                DebugLog.e("Keeper: could not set connected apps", e);
            }
        }
        // Widgets of work apps on the personal home screen
        if (now.has("widgets")) {
            Set<String> have = set(now.optJSONArray("widgets"));
            for (String p : set(keep.optJSONArray("widgets"))) {
                if (have.contains(p) || !installedHere(pm, p)) continue;
                try {
                    if (dpm.addCrossProfileWidgetProvider(admin, p)) {
                        restored.add(context.getString(R.string.guide_keep_restored_widget, Plus.label(context, p)));
                    }
                } catch (RuntimeException e) {
                    DebugLog.e("Keeper: could not allow widgets of " + p, e);
                }
            }
        }

        if (!restored.isEmpty()) {
            DebugLog.d("Keeper: put back " + restored);
            JSONArray log = Plus.getArray(P_LOG);
            JSONArray next = new JSONArray();
            try {
                JSONObject entry = new JSONObject();
                entry.put("time", System.currentTimeMillis());
                entry.put("text", String.join("\n", restored));
                next.put(entry);
            } catch (JSONException e) {
                // Cannot happen
            }
            for (int i = 0; i < log.length() && next.length() < 30; i++) next.put(log.opt(i));
            Plus.putArray(P_LOG, next);
            PlusNotify.post(context, ID_RESTORED, context.getString(R.string.guide_keep_notify_title),
                    String.join("\n", restored) + "\n" + context.getString(R.string.guide_keep_notify_hint), null);
            Bundle event = new Bundle();
            event.putStringArray("restored", restored.toArray(new String[0]));
            event.putInt("count", restored.size());
            Api.workEvent("guide_sharing_restored", event);
        }
        Bundle r = status(context);
        r.putStringArray("restored", restored.toArray(new String[0]));
        r.putInt("count", restored.size());
        return r;
    }

    static void schedule(Context context) {
        android.app.PendingIntent pi = Plus.alarmIntent(context, ACTION, null, 0);
        Plus.cancelAlarm(context, pi);
        if (!on()) return;
        android.app.AlarmManager am = context.getSystemService(android.app.AlarmManager.class);
        // Once a day, at night; it does not need to be exact
        if (am != null) am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, Plus.nextTimeOfDay(CHECK_AT), pi);
    }

    static void onAlarm(Context context) {
        if (!on()) return;
        try {
            check(context);
        } finally {
            schedule(context);
        }
    }
}
