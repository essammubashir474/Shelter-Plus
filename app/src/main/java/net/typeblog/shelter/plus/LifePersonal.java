package net.typeblog.shelter.plus;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.ShizukuHelper;
import net.typeblog.shelter.util.Utility;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

// Limits and bedtime for personal apps (idea 69). The profile owner cannot pause apps of the
// personal profile, so this goes through Shizuku ("pm suspend" with the shell's rights), on the
// personal side. Time used is read from the personal profile's own usage log (usage access).
//
// No watcher runs here: after each look an alarm is set for the earliest moment a limit could be
// reached (if the app were used without a break), and Shelter looks again then.
public final class LifePersonal {
    private LifePersonal() {
    }

    static final String PREF_LIMITS = "life_p_limits";              // pkg -> minutes per day
    static final String PREF_LIMITED = "life_p_limited";            // paused by a limit today
    static final String PREF_LIMITED_DAY = "life_p_limited_day";
    static final String PREF_BONUS = "life_p_bonus";                // {day, pkg -> extra minutes}
    static final String PREF_BED_APPS = "life_p_bed_apps";
    static final String PREF_BED_FROM = "life_p_bed_from";          // minute of the day, -1 = off
    static final String PREF_BED_TO = "life_p_bed_to";
    static final String PREF_BED_PAUSED = "life_p_bed_paused";      // the apps paused by bedtime now
    static final String PREF_BED_SKIP_UNTIL = "life_p_bed_skip";    // bedtime skipped until then
    // Apps Shelter paused and must give back: written down before they are unpaused, crossed off
    // once Android really did it, so that none can stay paused with nothing left to free it
    static final String PREF_GIVE_BACK = "life_p_give_back";

    static final String ACTION_CHECK = "net.typeblog.shelter.plus.LIFE.P_CHECK";
    static final String ACTION_MIDNIGHT = "net.typeblog.shelter.plus.LIFE.P_MIDNIGHT";
    static final String ACTION_BED = "net.typeblog.shelter.plus.LIFE.P_BED";
    static final String ACTION_GIVE_BACK = "net.typeblog.shelter.plus.LIFE.P_GIVE_BACK";

    private static final int ID_NOTIFY = 0x5e1a00;                  // + hash
    // When Shizuku is not running: look again after this long (it may be started again later)
    private static final long RETRY = 15 * 60_000L;

    private static int user() {
        return android.os.Process.myUid() / 100000;
    }

    static Map<String, Integer> limits() {
        Map<String, Integer> map = new java.util.HashMap<>();
        JSONObject o = Plus.getObject(PREF_LIMITS);
        for (Iterator<String> it = o.keys(); it.hasNext(); ) {
            String pkg = it.next();
            if (o.optInt(pkg) > 0) map.put(pkg, o.optInt(pkg));
        }
        return map;
    }

    private static int bonus(String pkg) {
        JSONObject o = Plus.getObject(PREF_BONUS);
        if (!Plus.today().equals(o.optString("day"))) return 0;
        return o.optInt(pkg, 0);
    }

    // ---- Shizuku ----

    public static boolean shizukuReady() {
        return ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission();
    }

    interface Done {
        void done(boolean ok);
    }

    // Shizuku calls under way: asked, and not answered yet. An alarm waits for them
    // (onAlarmAndWait), so that Android does not stop Shelter before Shizuku has answered.
    private static final Object sRunningLock = new Object();
    private static int sRunning = 0;

    private static void callStarted() {
        synchronized (sRunningLock) {
            sRunning++;
        }
    }

    private static void callEnded() {
        synchronized (sRunningLock) {
            if (sRunning > 0) sRunning--;
            sRunningLock.notifyAll();
        }
    }

    // Not on the main thread: wait until no Shizuku call is under way, at most this long
    private static void awaitCalls(long timeout) {
        long end = SystemClock.elapsedRealtime() + timeout;
        synchronized (sRunningLock) {
            while (sRunning > 0) {
                long left = end - SystemClock.elapsedRealtime();
                if (left <= 0) {
                    DebugLog.d("Personal limits: Shizuku is slow, the alarm lets go");
                    return;
                }
                try {
                    sRunningLock.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    // Pause or unpause personal apps. Right after an alarm started Shelter, Shizuku hands over its
    // connection a moment later: wait a few seconds for it. done is called once, and the call
    // counts as under way until then.
    static void suspend(Context context, Collection<String> pkgs, boolean suspended, Done done) {
        if (pkgs.isEmpty()) {
            if (done != null) done.done(true);
            return;
        }
        callStarted();
        final boolean[] over = {false};
        final Done end = ok -> {
            if (over[0]) return;
            over[0] = true;
            try {
                if (done != null) done.done(ok);
            } finally {
                callEnded();
            }
        };
        final String[] list = pkgs.toArray(new String[0]);
        final int user = user();
        Runnable run = () -> {
            try {
                ShizukuHelper.runInShell((suspended ? "suspend " : "unsuspend ") + list.length + " personal app(s)",
                        shell -> shell.setPackagesSuspended(list, user, suspended), (ok, output) -> {
                            if (!ok) DebugLog.d("Personal limits: " + output);
                            end.done(ok);
                        });
            } catch (RuntimeException e) {
                DebugLog.e("Personal limits: could not ask Shizuku", e);
                end.done(false);
            }
        };
        if (ShizukuHelper.isAvailable()) {
            if (ShizukuHelper.hasPermission()) run.run();
            else end.done(false);
            return;
        }
        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] finished = {false};
        final Shizuku.OnBinderReceivedListener[] listener = new Shizuku.OnBinderReceivedListener[1];
        listener[0] = () -> handler.post(() -> {
            if (finished[0]) return;
            finished[0] = true;
            removeListener(listener[0]);
            if (ShizukuHelper.hasPermission()) run.run();
            else end.done(false);
        });
        try {
            Shizuku.addBinderReceivedListenerSticky(listener[0]);
        } catch (Throwable e) {
            finished[0] = true;
            end.done(false);
            return;
        }
        handler.postDelayed(() -> {
            if (finished[0]) return;
            finished[0] = true;
            removeListener(listener[0]);
            DebugLog.d("Personal limits: Shizuku is not running");
            end.done(false);
        }, 8000);
    }

    private static void removeListener(Shizuku.OnBinderReceivedListener l) {
        try {
            Shizuku.removeBinderReceivedListener(l);
        } catch (Throwable e) {
            // Gone with Shizuku
        }
    }

    // ---- giving apps back ----

    // Apps a limit or bedtime holds right now
    private static Set<String> held() {
        Set<String> held = Plus.getSet(PREF_LIMITED);
        if (Plus.store().getBoolean(PREF_BED_PAUSED, false)) held.addAll(Plus.getSet(PREF_BED_APPS));
        return held;
    }

    // Unpause apps Shelter paused. They are written down first, and an alarm is set before Shizuku
    // is asked: if Shizuku is not running, or Shelter is stopped on the way, the alarm tries again.
    static void giveBack(Context context, Collection<String> pkgs) {
        if (pkgs.isEmpty()) return;
        final Set<String> these = new HashSet<>(pkgs);
        Set<String> owed = Plus.getSet(PREF_GIVE_BACK);
        owed.addAll(these);
        Plus.putSet(PREF_GIVE_BACK, owed);
        final android.app.PendingIntent retry = Plus.alarmIntent(context, ACTION_GIVE_BACK, null, 0);
        Plus.setAlarm(context, System.currentTimeMillis() + RETRY, retry);
        suspend(context, these, false, ok -> {
            if (!ok) return; // the alarm tries again
            Set<String> left = Plus.getSet(PREF_GIVE_BACK);
            left.removeAll(these);
            Plus.putSet(PREF_GIVE_BACK, left);
            if (left.isEmpty()) Plus.cancelAlarm(context, retry);
        });
    }

    // The alarm: try again with what is still owed. Apps a limit or bedtime holds again by now stay
    // paused (they are that one's to give back), and apps that are gone are crossed off.
    private static void giveBackOwed(Context context) {
        Set<String> owed = Plus.getSet(PREF_GIVE_BACK);
        if (owed.isEmpty()) return;
        owed.removeAll(held());
        android.content.pm.PackageManager pm = context.getPackageManager();
        for (String pkg : new ArrayList<>(owed)) {
            try {
                pm.getApplicationInfo(pkg, 0);
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                owed.remove(pkg);
            }
        }
        Plus.putSet(PREF_GIVE_BACK, owed);
        if (owed.isEmpty()) {
            Plus.cancelAlarm(context, Plus.alarmIntent(context, ACTION_GIVE_BACK, null, 0));
            return;
        }
        giveBack(context, owed);
    }

    // Apps about to be paused (again) are not owed any more
    private static void notOwed(Collection<String> pkgs) {
        Set<String> owed = Plus.getSet(PREF_GIVE_BACK);
        if (owed.removeAll(pkgs)) Plus.putSet(PREF_GIVE_BACK, owed);
    }

    // ---- limits ----

    private static Bundle needsShizuku(Context context) {
        return shizukuReady() ? null : PlusCommands.error(context.getString(R.string.life_p_needs_shizuku));
    }

    // Apps that are never paused: Shelter, Shizuku, Settings, the phone and messages apps and the
    // home screen. Pausing them could leave the phone without a way to call or to undo this.
    public static Set<String> protectedApps(Context context) {
        Set<String> set = new HashSet<>(java.util.Arrays.asList(context.getPackageName(), "android",
                "moe.shizuku.privileged.api", "com.android.settings", "com.android.systemui",
                "com.google.android.gms", "com.android.phone"));
        try {
            android.telecom.TelecomManager telecom = context.getSystemService(android.telecom.TelecomManager.class);
            if (telecom != null && telecom.getDefaultDialerPackage() != null) set.add(telecom.getDefaultDialerPackage());
        } catch (RuntimeException e) {
            // No phone
        }
        try {
            String sms = android.provider.Telephony.Sms.getDefaultSmsPackage(context);
            if (sms != null) set.add(sms);
        } catch (RuntimeException e) {
            // No messages app
        }
        try {
            android.content.pm.ResolveInfo home = context.getPackageManager().resolveActivity(
                    new android.content.Intent(android.content.Intent.ACTION_MAIN)
                            .addCategory(android.content.Intent.CATEGORY_HOME),
                    android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            if (home != null && home.activityInfo != null) set.add(home.activityInfo.packageName);
        } catch (RuntimeException e) {
            // Unknown
        }
        return set;
    }

    // Personal apps that are never switched off (disabled) by a swipe, the menu or a mode: without
    // them the phone is hard to use, or Shelter could not switch them on again after a restart.
    // Google Play services may be switched off: some people want exactly that.
    public static Set<String> neverOff(Context context) {
        Set<String> set = protectedApps(context);
        set.remove("com.google.android.gms");
        return set;
    }

    static Bundle setLimit(Context context, String pkg, int minutes) {
        if (pkg == null || pkg.isEmpty()) return PlusCommands.error("Missing argument: package");
        if (minutes > 0 && protectedApps(context).contains(pkg)) {
            return PlusCommands.error(context.getString(R.string.life_p_protected));
        }
        Bundle refused = needsShizuku(context);
        if (refused != null) return refused;
        JSONObject o = Plus.getObject(PREF_LIMITS);
        try {
            if (minutes <= 0) o.remove(pkg);
            else o.put(pkg, minutes);
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }
        Plus.putObject(PREF_LIMITS, o);
        if (minutes <= 0) release(context, pkg);
        check(context);
        return PlusCommands.ok();
    }

    // Gives back an app paused by its limit (unless bedtime holds it right now)
    private static void release(Context context, String pkg) {
        Set<String> limited = Plus.getSet(PREF_LIMITED);
        if (!limited.remove(pkg)) return;
        Plus.putSet(PREF_LIMITED, limited);
        cancelLimitNotes(context, java.util.Collections.singletonList(pkg));
        boolean bed =Plus.store().getBoolean(PREF_BED_PAUSED, false) && Plus.getSet(PREF_BED_APPS).contains(pkg);
        if (bed) return;
        giveBack(context, java.util.Collections.singletonList(pkg));
    }

    // Every personal app Shelter paused comes back now (limits and bedtime start again tomorrow)
    static Bundle releaseAll(Context context) {
        Bundle refused = needsShizuku(context);
        if (refused != null) return refused;
        Set<String> all = held();
        all.addAll(Plus.getSet(PREF_GIVE_BACK));
        // Today's limits count as used up: give them a full extra day's worth
        JSONObject o = new JSONObject();
        try {
            o.put("day", Plus.today());
            for (String pkg : limits().keySet()) o.put(pkg, 24 * 60);
        } catch (JSONException e) {
            // Cannot happen
        }
        Plus.putObject(PREF_BONUS, o);
        cancelLimitNotes(context, Plus.getSet(PREF_LIMITED));
        Plus.putSet(PREF_LIMITED, new HashSet<>());
        // Skip the rest of tonight's bedtime
        if (inBedtime()) {
            Plus.store().setLong(PREF_BED_SKIP_UNTIL, Plus.nextTimeOfDay(Plus.store().getInt(PREF_BED_TO, 0)));
        }
        Plus.store().setBoolean(PREF_BED_PAUSED, false);
        giveBack(context, all);
        Bundle r = PlusCommands.ok();
        r.putInt("count", all.size());
        return r;
    }

    static Bundle grantMore(Context context, String pkg, int minutes) {
        if (pkg == null || pkg.isEmpty()) return PlusCommands.error("Missing argument: package");
        if (minutes <= 0 || minutes > 24 * 60) return PlusCommands.error("Missing argument: minutes");
        Bundle refused = needsShizuku(context);
        if (refused != null) return refused;
        JSONObject o = Plus.getObject(PREF_BONUS);
        try {
            if (!Plus.today().equals(o.optString("day"))) {
                o = new JSONObject();
                o.put("day", Plus.today());
            }
            o.put(pkg, o.optInt(pkg, 0) + minutes);
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }
        Plus.putObject(PREF_BONUS, o);
        PlusNotify.cancel(context, ID_NOTIFY + pkg.hashCode());
        release(context, pkg);
        check(context);
        return PlusCommands.ok();
    }

    // A new day: everything paused by a limit comes back. Returns true if that is under way.
    private static boolean releaseIfNewDay(Context context) {
        Set<String> limited = Plus.getSet(PREF_LIMITED);
        if (limited.isEmpty()) return false;
        if (Plus.today().equals(Plus.store().getString(PREF_LIMITED_DAY, ""))) return false;
        Set<String> back = new HashSet<>(limited);
        // Bedtime holds its own apps; they come back when it ends
        if (Plus.store().getBoolean(PREF_BED_PAUSED, false)) back.removeAll(Plus.getSet(PREF_BED_APPS));
        Plus.putSet(PREF_LIMITED, new HashSet<>());
        cancelLimitNotes(context, limited);
        DebugLog.d("Personal limits: a new day, " + back.size() + " app(s) back");
        giveBack(context, back);
        return true;
    }

    // The "limit reached" notifications stay after a tap (PlusNotify.postKept): take them away
    // when their limit no longer holds the app
    private static void cancelLimitNotes(Context context, java.util.Collection<String> pkgs) {
        for (String pkg : pkgs) PlusNotify.cancel(context, ID_NOTIFY + pkg.hashCode());
    }

    // Look at the time used today; pause what reached its limit; set the next look
    static void check(Context context) {
        releaseIfNewDay(context);
        Map<String, Integer> limits = limits();
        android.app.PendingIntent next = Plus.alarmIntent(context, ACTION_CHECK, null, 0);
        Plus.cancelAlarm(context, next);
        scheduleMidnight(context);
        if (limits.isEmpty()) return;
        if (!Utility.checkUsageStatsPermission(context)) {
            DebugLog.d("Personal limits: no usage access in the personal profile");
            return;
        }
        Map<String, Long> usage = Focus.usageToday(context);
        Set<String> limited = Plus.getSet(PREF_LIMITED);
        List<String> reached = new ArrayList<>();
        long soonest = Long.MAX_VALUE;
        for (Map.Entry<String, Integer> e : limits.entrySet()) {
            String pkg = e.getKey();
            if (limited.contains(pkg)) continue;
            long allowed = (e.getValue() + bonus(pkg)) * 60_000L;
            Long used = usage.get(pkg);
            long u = used == null ? 0 : used;
            if (u >= allowed) reached.add(pkg);
            else soonest = Math.min(soonest, allowed - u);
        }
        // The next look: at the earliest moment one of them could reach its limit, at least a
        // minute away
        long nextAt = soonest == Long.MAX_VALUE ? Long.MAX_VALUE
                : System.currentTimeMillis() + Math.max(60_000L, Math.min(soonest, 60 * 60_000L));
        if (!reached.isEmpty()) {
            // Set before Shizuku is asked: if pausing does not happen (Shizuku not running, or
            // Shelter stopped on the way), that look tries again
            nextAt = Math.min(nextAt, System.currentTimeMillis() + RETRY);
            notOwed(reached);
            suspend(context, reached, true, ok -> {
                if (!ok) return;
                Set<String> now = Plus.getSet(PREF_LIMITED);
                now.addAll(reached);
                Plus.putSet(PREF_LIMITED, now);
                Plus.store().setString(PREF_LIMITED_DAY, Plus.today());
                for (String pkg : reached) {
                    Bundle ev = new Bundle();
                    ev.putString("package", pkg);
                    ev.putString("label", Plus.label(context, pkg));
                    Api.emit(context, "personal_limit_reached", ev);
                    // Kept after a tap: a cancelled or refused request can be asked again from it
                    PlusNotify.postKept(context, ID_NOTIFY + pkg.hashCode(),
                            context.getString(R.string.limit_reached_title, Plus.label(context, pkg)),
                            context.getString(R.string.life_p_reached_desc) + "\n" + context.getString(R.string.life_more_tap),
                            Focus.askForMore(context, pkg, false));
                }
                DebugLog.d("Personal limits: paused " + reached);
            });
        }
        if (nextAt != Long.MAX_VALUE) Plus.setAlarm(context, nextAt, next);
    }

    private static void scheduleMidnight(Context context) {
        android.app.PendingIntent pi = Plus.alarmIntent(context, ACTION_MIDNIGHT, null, 0);
        Plus.cancelAlarm(context, pi);
        Set<String> limited = Plus.getSet(PREF_LIMITED);
        if (!limits().isEmpty() || !limited.isEmpty()) {
            // Apps of an earlier day still paused (Shizuku was not running): try again soon
            boolean pending = !limited.isEmpty() && !Plus.today().equals(Plus.store().getString(PREF_LIMITED_DAY, ""));
            Plus.setAlarm(context, pending ? System.currentTimeMillis() + RETRY : Plus.nextTimeOfDay(0) + 5000, pi);
        }
    }

    // ---- bedtime ----

    static Bundle setBedtime(Context context, String[] pkgs, int from, int to) {
        if (from >= 24 * 60 || to >= 24 * 60 || (from >= 0 && to < 0)) return PlusCommands.error("Invalid time");
        Bundle refused = needsShizuku(context);
        if (refused != null) return refused;
        Set<String> old = Plus.getSet(PREF_BED_APPS);
        boolean wasPaused = Plus.store().getBoolean(PREF_BED_PAUSED, false);
        // Apps given that are never paused (protectedApps): left out, and named in the answer
        Set<String> leftOut = new java.util.TreeSet<>();
        Set<String> set = null;
        if (pkgs != null) {
            set = Plus.setOf(pkgs);
            Set<String> never = protectedApps(context);
            for (String p : set) if (never.contains(p)) leftOut.add(p);
            set.removeAll(leftOut);
            if (set.isEmpty() && !leftOut.isEmpty()) {
                // Every app given is one that is never paused: change nothing
                Bundle r = PlusCommands.error(context.getString(R.string.life_p_bed_all_protected));
                r.putStringArray("leftOut", leftOut.toArray(new String[0]));
                return r;
            }
        }
        if (set != null) Plus.putSet(PREF_BED_APPS, set);
        Plus.store().setInt(PREF_BED_FROM, from);
        Plus.store().setInt(PREF_BED_TO, from < 0 ? -1 : to);
        Plus.store().setLong(PREF_BED_SKIP_UNTIL, 0);
        if (wasPaused) {
            // Apps bedtime holds now and the new settings do not: back right away
            Set<String> back = new HashSet<>(old);
            if (inBedtime()) back.removeAll(Plus.getSet(PREF_BED_APPS));
            back.removeAll(Plus.getSet(PREF_LIMITED));
            Plus.store().setBoolean(PREF_BED_PAUSED, false);
            giveBack(context, back);
        }
        // Pauses the (new) list again if it is bedtime now
        applyBedtime(context);
        Bundle r = PlusCommands.ok();
        r.putStringArray("leftOut", leftOut.toArray(new String[0]));
        return r;
    }

    static boolean inBedtime() {
        int from = Plus.store().getInt(PREF_BED_FROM, -1), to = Plus.store().getInt(PREF_BED_TO, -1);
        if (from < 0 || to < 0 || from == to) return false;
        if (System.currentTimeMillis() < Plus.store().getLong(PREF_BED_SKIP_UNTIL, 0)) return false;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        int m = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE);
        return from < to ? (m >= from && m < to) : (m >= from || m < to);
    }

    // Bring the apps in line with the time of day, and set the alarm for the next change
    static void applyBedtime(Context context) {
        android.app.PendingIntent pi = Plus.alarmIntent(context, ACTION_BED, null, 0);
        Plus.cancelAlarm(context, pi);
        int from = Plus.store().getInt(PREF_BED_FROM, -1), to = Plus.store().getInt(PREF_BED_TO, -1);
        Set<String> apps = Plus.getSet(PREF_BED_APPS);
        boolean want = inBedtime() && !apps.isEmpty();
        boolean paused = Plus.store().getBoolean(PREF_BED_PAUSED, false);
        long next = Long.MAX_VALUE;
        if (from >= 0 && to >= 0 && from != to && !apps.isEmpty()) {
            next = Math.min(Plus.nextTimeOfDay(from), Plus.nextTimeOfDay(to)) + 1000;
        }
        if (want && !paused) {
            // The alarm is set before Shizuku is asked: if pausing does not happen (Shizuku not
            // running, or Shelter stopped on the way), it tries again in a while
            next = Math.min(next, System.currentTimeMillis() + RETRY);
            notOwed(apps);
            suspend(context, apps, true, ok -> {
                if (!ok) return;
                Plus.store().setBoolean(PREF_BED_PAUSED, true);
                DebugLog.d("Personal bedtime: " + apps.size() + " app(s) paused");
            });
        } else if (!want && paused) {
            Set<String> back = new HashSet<>(apps);
            back.removeAll(Plus.getSet(PREF_LIMITED));
            Plus.store().setBoolean(PREF_BED_PAUSED, false);
            DebugLog.d("Personal bedtime over: " + back.size() + " app(s) back");
            giveBack(context, back);
        }
        if (next != Long.MAX_VALUE) Plus.setAlarm(context, next, pi);
    }

    // ---- state ----

    static Bundle get(Context context) {
        Bundle r = PlusCommands.ok();
        Bundle limits = new Bundle();
        for (Map.Entry<String, Integer> e : limits().entrySet()) limits.putInt(e.getKey(), e.getValue());
        r.putBundle("limits", limits);
        r.putStringArray("limitedToday", Plus.toArray(Plus.getSet(PREF_LIMITED)));
        r.putStringArray("bedtimeApps", Plus.toArray(Plus.getSet(PREF_BED_APPS)));
        r.putInt("bedtimeFrom", Plus.store().getInt(PREF_BED_FROM, -1));
        r.putInt("bedtimeTo", Plus.store().getInt(PREF_BED_TO, -1));
        r.putBoolean("bedtimeNow", Plus.store().getBoolean(PREF_BED_PAUSED, false));
        // Still paused although Shelter means to give them back (Shizuku was not running)
        r.putStringArray("givingBack", Plus.toArray(Plus.getSet(PREF_GIVE_BACK)));
        r.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
        r.putBoolean("shizuku", ShizukuHelper.isAvailable());
        r.putBoolean("shizukuAllowed", shizukuReady());
        Bundle usage = new Bundle();
        if (Utility.checkUsageStatsPermission(context) && !limits().isEmpty()) {
            Map<String, Long> today = Focus.usageToday(context);
            for (String pkg : limits().keySet()) {
                Long ms = today.get(pkg);
                usage.putLong(pkg, ms == null ? 0 : ms);
            }
        }
        r.putBundle("usageToday", usage);
        return r;
    }

    // After a reboot, an update or a clock change
    static void reschedule(Context context) {
        if (!limits().isEmpty() || !Plus.getSet(PREF_LIMITED).isEmpty()) check(context);
        if (Plus.store().getInt(PREF_BED_FROM, -1) >= 0 || Plus.store().getBoolean(PREF_BED_PAUSED, false)) {
            applyBedtime(context);
        }
        giveBackOwed(context);
    }

    // An alarm PlusReceiver holds open (FeatLife.asyncAlarms), on a thread of its own: handle it on
    // the main thread as always, then wait (at most timeout ms in all) until Shizuku has answered
    // what it asked. Returns whether the action is one of these alarms.
    static boolean onAlarmAndWait(Context context, String action, long timeout) {
        long end = SystemClock.elapsedRealtime() + timeout;
        final boolean[] handled = {true};
        final CountDownLatch ran = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                handled[0] = onAlarm(context, action);
            } catch (RuntimeException e) {
                DebugLog.e("Personal limits: " + action + " failed", e);
            } finally {
                ran.countDown();
            }
        });
        try {
            if (!ran.await(timeout, TimeUnit.MILLISECONDS)) return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        }
        awaitCalls(end - SystemClock.elapsedRealtime());
        return handled[0];
    }

    static boolean onAlarm(Context context, String action) {
        switch (action) {
            case ACTION_GIVE_BACK:
                giveBackOwed(context);
                return true;
            case ACTION_CHECK:
                check(context);
                return true;
            case ACTION_MIDNIGHT:
                // A new day: check() gives back what yesterday's limits paused
                check(context);
                return true;
            case ACTION_BED:
                applyBedtime(context);
                return true;
            default:
                return false;
        }
    }
}
