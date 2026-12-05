package net.typeblog.shelter.plus;

import android.app.Notification;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Work profile: the notification digest. Notifications of the chosen work apps are snoozed (the
// system keeps them, untouched, buttons and all) until the next delivery time, when Android brings
// them all back at once and Shelter adds a short summary. Needs Android 8 (snoozing) and
// Shelter's notification access in the work profile.
public final class NotifyDigest {
    private NotifyDigest() {
    }

    static final String PREF_ON = "plus_digest_on";
    static final String PREF_ALL = "plus_digest_all";
    static final String PREF_APPS = "plus_digest_apps";
    static final String PREF_TIMES = "plus_digest_times";     // minutes of the day, JSON array
    // Held right now: key -> {p: package, l: label, r: when it comes back, c: counted}. Not
    // "plus_" on purpose: it is state, not a setting, and stays out of backups.
    static final String PREF_HELD = "fn_digest_held";
    static final String ACTION = "net.typeblog.shelter.plus.NOTIFY.DIGEST";
    static final int[] DEFAULT_TIMES = {12 * 60, 17 * 60};
    static final int MAX_TIMES = 6;

    // How far a notification that comes back may be from its delivery time
    private static final long SLACK = 3 * 60_000L;

    static final int HELD = 1, RETURNED = 2, PASS = 0;

    public static boolean supported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O;
    }

    static boolean on() {
        return Plus.store().getBoolean(PREF_ON, false);
    }

    static boolean appIncluded(String pkg) {
        return Plus.store().getBoolean(PREF_ALL, false) || Plus.getSet(PREF_APPS).contains(pkg);
    }

    // The delivery times, sorted, without duplicates
    static int[] times() {
        JSONArray a = Plus.getArray(PREF_TIMES);
        if (a.length() == 0 && !Plus.store().contains(PREF_TIMES)) return DEFAULT_TIMES.clone();
        List<Integer> list = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            int m = a.optInt(i, -1);
            if (m >= 0 && m < 24 * 60 && !list.contains(m)) list.add(m);
        }
        int[] out = new int[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = list.get(i);
        Arrays.sort(out);
        return out;
    }

    static void setTimes(int[] minutes) {
        JSONArray a = new JSONArray();
        for (int m : minutes) if (m >= 0 && m < 24 * 60) a.put(m);
        Plus.putArray(PREF_TIMES, a);
    }

    // The next delivery after "now", or 0 if there is none
    static long next(long now) {
        long best = 0;
        for (int m : times()) {
            long at = nextAfter(m, now);
            if (best == 0 || at < best) best = at;
        }
        return best;
    }

    private static long nextAfter(int minuteOfDay, long now) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTimeInMillis(now);
        Plus.setTimeOfDay(cal, minuteOfDay);
        if (cal.getTimeInMillis() <= now) {
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1);
            Plus.setTimeOfDay(cal, minuteOfDay);
        }
        return cal.getTimeInMillis();
    }

    // Kinds of notification that must never wait: calls, alarms, timers, directions...
    private static boolean urgent(Notification n) {
        if (n.fullScreenIntent != null) return true;
        if ((n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_FOREGROUND_SERVICE)) != 0) return true;
        String c = n.category;
        return Notification.CATEGORY_CALL.equals(c) || Notification.CATEGORY_ALARM.equals(c)
                || Notification.CATEGORY_NAVIGATION.equals(c) || Notification.CATEGORY_TRANSPORT.equals(c)
                || Notification.CATEGORY_PROGRESS.equals(c) || Notification.CATEGORY_SERVICE.equals(c)
                || Notification.CATEGORY_SYSTEM.equals(c) || Notification.CATEGORY_REMINDER.equals(c)
                || Notification.CATEGORY_EVENT.equals(c);
    }

    // The listener asks for every new work notification (not group summaries). Returns HELD if it
    // was snoozed, RETURNED if it is one of ours coming back at its delivery time, else PASS.
    static synchronized int check(NotificationListenerService service, StatusBarNotification sbn,
                                  String label, String title, String body) {
        if (!supported()) return PASS;
        String key = sbn.getKey();
        long now = System.currentTimeMillis();
        JSONObject held = Plus.getObject(PREF_HELD);
        JSONObject mine = held.optJSONObject(key);
        if (mine != null && !mine.optBoolean("b")) {
            long back = mine.optLong("r");
            if (now >= back - SLACK) {
                // Back at its delivery time: let it through, once. The note stays a while (marked
                // as back) so the summary, which may run a moment later, still counts it.
                try {
                    mine.put("b", true);
                } catch (org.json.JSONException e) {
                    held.remove(key);
                }
                Plus.putObject(PREF_HELD, held);
                return RETURNED;
            }
            // Brought back early (by the system or a reboot): hold it again until its time
            return snooze(service, key, back - now) ? HELD : PASS;
        }
        if (!on() || !appIncluded(sbn.getPackageName())) return PASS;
        Notification n = sbn.getNotification();
        if (urgent(n)) return PASS;
        String word = FeatNotify.breaksThrough(n, title, body);
        if (word != null) {
            FeatNotify.brokeThrough(sbn.getPackageName(), label);
            return PASS;
        }
        long back = next(now);
        if (back == 0) return PASS;
        if (!snooze(service, key, back - now)) return PASS;
        try {
            held.put(key, new JSONObject().put("p", sbn.getPackageName()).put("l", label).put("r", back));
        } catch (org.json.JSONException e) {
            // Without the note it comes back as a new notification, which is still fine
        }
        prune(held, now);
        Plus.putObject(PREF_HELD, held);
        return HELD;
    }

    private static boolean snooze(NotificationListenerService service, String key, long ms) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false;
        try {
            service.snoozeNotification(key, Math.max(ms, 1000L));
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Digest: could not hold a notification", e);
            return false;
        }
    }

    // Notes of notifications that never came back (the app took them away meanwhile), and a
    // limit on how many are kept
    private static void prune(JSONObject held, long now) {
        List<String> drop = new ArrayList<>();
        Iterator<String> keys = held.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            JSONObject o = held.optJSONObject(k);
            if (o == null || o.optLong("r") < now - 30 * 60_000L) drop.add(k);
        }
        for (String k : drop) held.remove(k);
        if (held.length() > 400) {
            // Far too many: forget the oldest notes (the notifications still come back)
            List<String> all = new ArrayList<>();
            Iterator<String> it = held.keys();
            while (it.hasNext()) all.add(it.next());
            for (int i = 0; i < all.size() - 400; i++) held.remove(all.get(i));
        }
    }

    // How many notifications wait right now, per app label
    static Bundle heldCounts() {
        Bundle counts = new Bundle();
        JSONObject held = Plus.getObject(PREF_HELD);
        long now = System.currentTimeMillis();
        Iterator<String> keys = held.keys();
        while (keys.hasNext()) {
            JSONObject o = held.optJSONObject(keys.next());
            if (o == null || o.optBoolean("b") || o.optLong("r") < now - SLACK) continue;
            String l = o.optString("l", o.optString("p"));
            counts.putInt(l, counts.getInt(l) + 1);
        }
        return counts;
    }

    // ---- delivery ----

    // The summary comes a little after the delivery time: Android brings the held notifications
    // back at that very moment, and while one is on its way back it is neither snoozed nor shown,
    // so a summary at the same moment would leave it out (deliver counts only those still there)
    private static final long SUMMARY_AFTER = 15_000L;

    static void schedule(Context context) {
        android.app.PendingIntent pi = Plus.alarmIntent(context, ACTION, null, 0x5e1d);
        // Counted from a moment ago: a delivery time that has just passed still gets its summary
        long at = next(System.currentTimeMillis() - SUMMARY_AFTER);
        // Also while switched off, as long as notifications are still held: their summary
        if ((on() || Plus.getObject(PREF_HELD).length() > 0) && at > 0) {
            Plus.setAlarm(context, at + SUMMARY_AFTER, pi);
        } else {
            Plus.cancelAlarm(context, pi);
        }
    }

    // The alarm at a delivery time: the held notifications come back by themselves; Shelter adds
    // one quiet summary of what they are
    static synchronized void deliver(Context context) {
        long now = System.currentTimeMillis();
        JSONObject held = Plus.getObject(PREF_HELD);
        // An app may take a held notification away while it waits (Shelter is not told): count
        // only the ones Android still has, shown or still snoozed. null: cannot tell, count all.
        java.util.Set<String> present = WorkNotificationService.presentKeys();
        Map<String, Integer> byApp = new LinkedHashMap<>();
        int total = 0;
        Iterator<String> keys = held.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            JSONObject o = held.optJSONObject(key);
            if (o == null || o.optBoolean("c")) continue;
            long back = o.optLong("r");
            // Due now, or due earlier and not summed up yet (the phone was off at that time)
            if (back > now + 10 * 60_000L) continue;
            try {
                o.put("c", true);
            } catch (org.json.JSONException e) {
                // Counted twice at worst
            }
            if (present != null && !present.contains(key)) continue;
            String l = o.optString("l", o.optString("p"));
            Integer before = byApp.get(l);
            byApp.put(l, before == null ? 1 : before + 1);
            total++;
        }
        prune(held, now);
        Plus.putObject(PREF_HELD, held);
        schedule(context);
        if (total == 0) return;
        DebugLog.d("Digest: " + total + " work notifications delivered");
        StringBuilder lines = new StringBuilder();
        for (Map.Entry<String, Integer> e : byApp.entrySet()) {
            if (lines.length() > 0) lines.append('\n');
            lines.append(context.getString(R.string.fn_digest_line, e.getKey(), e.getValue()));
        }
        PlusNotify.post(context, ID_SUMMARY,
                context.getResources().getQuantityString(R.plurals.fn_digest_title, total, total), lines.toString(), null);
        Bundle event = new Bundle();
        event.putInt("count", total);
        event.putString("apps", String.join(",", byApp.keySet()));
        Api.workEvent("notify_digest", event);
    }

    static final int ID_SUMMARY = 0x5e1a00;
}
