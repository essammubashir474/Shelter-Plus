package net.typeblog.shelter.plus;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

// "Is my phone killing work apps?" (idea 98): small timed checks, every half hour through the
// night, in both profiles at once. Each one notes how late it ran. A check that never runs means
// the phone stopped Shelter; one that runs much later means the phone held it back. The same
// code runs in each profile with its own storage, so the two can be compared.
final class GuideKillTest {
    private GuideKillTest() {
    }

    static final String ACTION = "net.typeblog.shelter.plus.GUIDE.KILLTEST";
    // Run-time state: not part of a settings backup
    private static final String P_START = "guide_kt_start";
    private static final String P_INTERVAL = "guide_kt_interval";   // minutes
    private static final String P_COUNT = "guide_kt_count";
    private static final String P_FIRED = "guide_kt_fired";         // index -> when it ran
    private static final String P_OFF = "guide_kt_off";             // indexes due while the phone was off
    private static final String P_EXACT = "guide_kt_exact";
    private static final String P_STOPPED = "guide_kt_stopped";
    private static final String P_BOOTS = "guide_kt_boots";         // the phone's start count seen last
    private static final String P_BOOTED_AT = "guide_kt_booted_at"; // when the phone started, seen last
    private static final int ID_DONE = 0x5e6150;

    private static PendingIntent intent(Context context, int i) {
        return Plus.alarmIntent(context, ACTION, String.valueOf(i), 0);
    }

    private static long planned(int i) {
        return Plus.store().getLong(P_START, 0) + (i + 1) * Plus.store().getInt(P_INTERVAL, 30) * 60_000L;
    }

    private static boolean exactAllowed(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        AlarmManager am = context.getSystemService(AlarmManager.class);
        return am != null && am.canScheduleExactAlarms();
    }

    static Bundle start(Context context, int hours, int interval) {
        if (hours < 1 || hours > 12) return PlusCommands.error("hours must be between 1 and 12");
        if (interval < 15 || interval > 120) return PlusCommands.error("interval must be between 15 and 120 minutes");
        cancelAll(context);
        int count = Math.max(1, hours * 60 / interval);
        long now = System.currentTimeMillis();
        Plus.store().setLong(P_START, now);
        Plus.store().setInt(P_INTERVAL, interval);
        Plus.store().setInt(P_COUNT, count);
        Plus.store().setString(P_FIRED, "{}");
        Plus.store().setString(P_OFF, "[]");
        Plus.store().setBoolean(P_EXACT, exactAllowed(context));
        Plus.store().remove(P_STOPPED);
        // To tell a restart from an update later (see reschedule)
        Plus.store().setInt(P_BOOTS, bootCount(context));
        Plus.store().setLong(P_BOOTED_AT, now - SystemClock.elapsedRealtime());
        for (int i = 0; i < count; i++) Plus.setAlarm(context, planned(i), intent(context, i));
        DebugLog.d("Kill test: " + count + " checks every " + interval + " min");
        Bundle r = PlusCommands.ok();
        r.putInt("count", count);
        r.putLong("until", planned(count - 1));
        return r;
    }

    private static void cancelAll(Context context) {
        int count = Plus.store().getInt(P_COUNT, 0);
        for (int i = 0; i < count; i++) Plus.cancelAlarm(context, intent(context, i));
    }

    static Bundle stop(Context context) {
        if (Plus.store().getLong(P_START, 0) == 0) return PlusCommands.error("No test has run yet");
        cancelAll(context);
        Plus.store().setLong(P_STOPPED, System.currentTimeMillis());
        return PlusCommands.ok();
    }

    static void onAlarm(Context context, String data) {
        int i;
        try {
            i = Integer.parseInt(data);
        } catch (NumberFormatException | NullPointerException e) {
            return;
        }
        int count = Plus.store().getInt(P_COUNT, 0);
        if (i < 0 || i >= count || Plus.store().getLong(P_STOPPED, 0) > 0) return;
        JSONObject fired = Plus.getObject(P_FIRED);
        try {
            fired.put(String.valueOf(i), System.currentTimeMillis());
        } catch (JSONException e) {
            return;
        }
        Plus.putObject(P_FIRED, fired);
        if (i == count - 1 && !Utility.isProfileOwner(context)) {
            // The personal side says when the night is over; the work side's results are read
            // when the page is opened
            Intent open = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
            PendingIntent tap = open == null ? null : PendingIntent.getActivity(context, ID_DONE, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            PlusNotify.post(context, ID_DONE, context.getString(R.string.guide_kt_done_title),
                    context.getString(R.string.guide_kt_done_desc), tap);
            Bundle event = new Bundle();
            Bundle result = result(context);
            event.putInt("missed", result.getInt("missed"));
            event.putInt("late", result.getInt("late"));
            Api.emit(context, "guide_killtest_done", event);
        }
    }

    // How often the phone has started, or -1 if Android does not tell
    private static int bootCount(Context context) {
        try {
            return android.provider.Settings.Global.getInt(context.getContentResolver(),
                    android.provider.Settings.Global.BOOT_COUNT, -1);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    // After a restart the alarms are gone: set the ones still to come, and note the ones that
    // fell into the time the phone was off (those do not count against the phone).
    // Shelter only starts again once the phone (or the work profile) is unlocked after a restart,
    // so checks due between the restart and that unlock count as "phone off" too.
    static void reschedule(Context context) {
        int count = Plus.store().getInt(P_COUNT, 0);
        if (count == 0 || Plus.store().getLong(P_STOPPED, 0) > 0) return;
        long now = System.currentTimeMillis();
        long bootedAt = now - SystemClock.elapsedRealtime();
        // Did the phone restart since the test started or since the last time this ran? (This
        // also runs after an update or a clock change; checks missed then do count.)
        int boots = bootCount(context);
        int knownBoots = Plus.store().getInt(P_BOOTS, -1);
        long knownBootedAt = Plus.store().getLong(P_BOOTED_AT, 0);
        boolean restarted = boots >= 0 && knownBoots >= 0 ? boots != knownBoots
                : Math.abs(bootedAt - knownBootedAt) > 5 * 60_000L;
        Plus.store().setInt(P_BOOTS, boots);
        Plus.store().setLong(P_BOOTED_AT, bootedAt);
        long offUntil = restarted ? now : bootedAt;
        JSONObject fired = Plus.getObject(P_FIRED);
        JSONArray off = Plus.getArray(P_OFF);
        for (int i = 0; i < count; i++) {
            long at = planned(i);
            if (at > now) {
                Plus.setAlarm(context, at, intent(context, i));
            } else if (!fired.has(String.valueOf(i)) && at < offUntil && !contains(off, i)) {
                off.put(i);
            }
        }
        Plus.putArray(P_OFF, off);
    }

    private static boolean contains(JSONArray a, int i) {
        for (int k = 0; k < a.length(); k++) if (a.optInt(k, -1) == i) return true;
        return false;
    }

    static Bundle result(Context context) {
        Bundle r = PlusCommands.ok();
        long start = Plus.store().getLong(P_START, 0);
        int count = Plus.store().getInt(P_COUNT, 0);
        r.putBoolean("started", start > 0 && count > 0);
        if (start == 0 || count == 0) return r;
        int interval = Plus.store().getInt(P_INTERVAL, 30);
        boolean exact = Plus.store().getBoolean(P_EXACT, true);
        long stopped = Plus.store().getLong(P_STOPPED, 0);
        long now = System.currentTimeMillis();
        JSONObject fired = Plus.getObject(P_FIRED);
        JSONArray off = Plus.getArray(P_OFF);
        // Exact alarms should run within a few minutes; inexact ones may be batched by Android
        long lateAfter = (exact ? 5 : 20) * 60_000L;
        long[] plannedAt = new long[count], ranAt = new long[count];
        int due = 0, ran = 0, late = 0, missed = 0, phoneOff = 0;
        long maxLate = 0, sumLate = 0;
        for (int i = 0; i < count; i++) {
            plannedAt[i] = planned(i);
            ranAt[i] = fired.optLong(String.valueOf(i), 0);
            if (plannedAt[i] > now || (stopped > 0 && plannedAt[i] > stopped)) continue;
            due++;
            if (ranAt[i] > 0) {
                ran++;
                long delay = Math.max(0, ranAt[i] - plannedAt[i]);
                sumLate += delay;
                maxLate = Math.max(maxLate, delay);
                if (delay > lateAfter) late++;
            } else if (contains(off, i)) {
                phoneOff++;
            } else if (now - plannedAt[i] > 10 * 60_000L) {
                missed++;
            }
        }
        r.putLong("start", start);
        r.putInt("interval", interval);
        r.putInt("count", count);
        r.putLongArray("planned", plannedAt);
        r.putLongArray("ran", ranAt);
        r.putBoolean("exact", exact);
        r.putLong("stopped", stopped);
        r.putBoolean("running", stopped == 0 && count > 0 && now < plannedAt[count - 1] + 10 * 60_000L);
        r.putInt("due", due);
        r.putInt("ranCount", ran);
        r.putInt("late", late);
        r.putInt("missed", missed);
        r.putInt("phoneOff", phoneOff);
        r.putInt("maxLateMinutes", (int) (maxLate / 60_000L));
        r.putInt("averageLateMinutes", ran == 0 ? 0 : (int) (sumLate / ran / 60_000L));
        return r;
    }
}
