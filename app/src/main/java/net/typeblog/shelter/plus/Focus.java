package net.typeblog.shelter.plus;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Bundle;
import android.provider.CalendarContract;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.Utility;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Screen time inside the work profile: daily limits, focus sessions, "unfreeze with friction",
// skipping bedtime, finding unused apps, the weekly report and the calendar rule.
public final class Focus {
    private Focus() {
    }

    static final String PREF_LIMITS = "plus_limits";                 // pkg -> minutes per day
    static final String PREF_LIMITED = "plus_limited_today";          // paused by a limit today
    static final String PREF_LIMITED_DAY = "plus_limited_day";        // the day (Plus.today()) of that
    static final String PREF_FOCUS_UNTIL = "plus_focus_until";
    static final String PREF_FOCUS_FROZEN = "plus_focus_frozen";
    static final String PREF_FOCUS_START = "plus_focus_start";
    static final String PREF_FRICTION = "plus_friction";
    public static final String PREF_BEDTIME_SKIP = "plus_bedtime_skip"; // date (Plus.today()) to skip (up to 2.1.0)
    // The bedtime freeze to skip: its moment (FreezeAutomation.nextScheduledFreeze()). A date was
    // wrong for a bedtime after midnight, or for an alarm that came after midnight.
    public static final String S_BEDTIME_SKIP_AT = "plus_state_bedtime_skip_at";
    public static final long SKIP_WINDOW_MS = 3 * 60 * 60 * 1000L;

    public static boolean bedtimeSkipped() {
        long at = Plus.store().getLong(S_BEDTIME_SKIP_AT, 0);
        return at > 0 && System.currentTimeMillis() < at + SKIP_WINDOW_MS;
    }
    static final String PREF_WEEKLY = "plus_weekly_report";
    static final String PREF_CAL_MODE = "plus_calendar_mode";
    static final String PREF_CAL_PREVIOUS = "plus_calendar_previous";
    static final String PREF_CAL_ACTIVE = "plus_calendar_active";
    // What the switch at the start of an event changed, to put back exactly that at its end.
    // (Named after PREF_CAL_ACTIVE, so that backups leave them out like it.)
    static final String PREF_CAL_SWITCHED = "plus_calendar_active_switched";
    static final String PREF_CAL_WOKE = "plus_calendar_active_woke";
    static final String PREF_CAL_FROZE = "plus_calendar_active_froze";
    // When "During meetings" was switched off (named like the marks: the backup leaves them out)
    private static final String PREF_CAL_OFF_AT = "plus_calendar_active_off_at";
    static final String ACTION_MIDNIGHT = "net.typeblog.shelter.plus.MIDNIGHT";
    static final String ACTION_FOCUS_END = "net.typeblog.shelter.plus.FOCUS_END";
    static final String ACTION_WEEKLY = "net.typeblog.shelter.plus.WEEKLY";
    // Shelter Plus 2.1 (FeatLife): a number of opens a day instead of minutes, and extra time or
    // opens granted for today ("Ask for more time")
    static final String PREF_OPEN_LIMITS = "plus_open_limits";       // pkg -> opens per day
    static final String PREF_TODAY = "plus_limits_today";            // {day, opens, bonus, openBonus}
    // Coming back to an app within this time is still the same visit, not a new open
    private static final long REOPEN_GRACE = 60_000L;

    // ---- daily limits ----

    // Every app with a daily limit of any kind: minutes (value) or opens only (value 0). The
    // watcher runs and follows the screen while this is not empty.
    static Map<String, Integer> limits() {
        Map<String, Integer> map = minuteLimits();
        for (String pkg : openLimits().keySet()) if (!map.containsKey(pkg)) map.put(pkg, 0);
        return map;
    }

    // Apps with a limit in minutes per day
    static Map<String, Integer> minuteLimits() {
        return intMap(Plus.getObject(PREF_LIMITS));
    }

    // Apps with a limit in opens per day
    static Map<String, Integer> openLimits() {
        return intMap(Plus.getObject(PREF_OPEN_LIMITS));
    }

    private static Map<String, Integer> intMap(JSONObject o) {
        Map<String, Integer> map = new HashMap<>();
        for (Iterator<String> it = o.keys(); it.hasNext(); ) {
            String pkg = it.next();
            int value = o.optInt(pkg);
            if (value > 0) map.put(pkg, value);
        }
        return map;
    }

    static Bundle setLimit(Context context, String pkg, int minutes) {
        JSONObject o = Plus.getObject(PREF_LIMITS);
        try {
            if (minutes <= 0) o.remove(pkg);
            else o.put(pkg, minutes);
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }
        Plus.putObject(PREF_LIMITS, o);
        // Lifting a limit gives the app back right away
        if (minutes <= 0 && Plus.getSet(PREF_LIMITED).contains(pkg)) release(context, pkg);
        scheduleMidnight(context);
        Watch.sync(context);
        return PlusCommands.ok();
    }

    // Foreground time (ms) of each app today, counted from local midnight. It is worked out from
    // the usage log event by event: the daily totals Android keeps are not cut at local midnight
    // and would count part of yesterday evening. An app on screen right now counts up to now.
    static Map<String, Long> usageToday(Context context) {
        if (!Utility.checkUsageStatsPermission(context)) return new HashMap<>();
        try {
            return TodayUsage.read(context);
        } catch (RuntimeException e) {
            DebugLog.e("Focus: could not read today's usage", e);
            return new HashMap<>();
        }
    }

    // What the usage log has said so far today. Later calls only read what came since, like the
    // watcher does (AutomationService.track), so the check every half minute stays cheap.
    private static final class TodayUsage {
        // Event types added in Android 10 (UsageEvents.Event); older versions never send them
        private static final int ACTIVITY_STOPPED = 23, ACTIVITY_DESTROYED = 24,
                DEVICE_SHUTDOWN = 26, DEVICE_STARTUP = 27;
        // An event can reach the log a moment after its time: the last half minute is read again
        // at every call and only kept for good once it is older than that
        private static final long SETTLE = 30_000L;
        private static TodayUsage sToday = null;

        final long dayStart;
        long settledUntil, lastEvent;
        final Map<String, Long> totals = new HashMap<>();
        final Map<String, Set<String>> resumed = new HashMap<>(); // package -> activities on screen
        final Map<String, Long> since = new HashMap<>();          // package -> on screen since
        final Set<String> seen = new HashSet<>();                  // packages resumed or paused today

        TodayUsage(long dayStart) {
            this.dayStart = dayStart;
            settledUntil = dayStart;
            lastEvent = dayStart;
        }

        TodayUsage copy() {
            TodayUsage c = new TodayUsage(dayStart);
            c.settledUntil = settledUntil;
            c.lastEvent = lastEvent;
            c.totals.putAll(totals);
            for (Map.Entry<String, Set<String>> e : resumed.entrySet()) c.resumed.put(e.getKey(), new HashSet<>(e.getValue()));
            c.since.putAll(since);
            c.seen.addAll(seen);
            return c;
        }

        private static void add(Map<String, Long> map, String pkg, long ms) {
            if (ms <= 0) return;
            Long old = map.get(pkg);
            map.put(pkg, old == null ? ms : old + ms);
        }

        static synchronized Map<String, Long> read(Context context) {
            long start = Plus.startOfToday(), now = System.currentTimeMillis();
            // A new day, a new time zone, or the clock went back: start over
            if (sToday == null || sToday.dayStart != start || now < sToday.settledUntil) sToday = new TodayUsage(start);
            TodayUsage t = sToday;
            long settle = Math.max(t.settledUntil, now - SETTLE);
            UsageEvents events = context.getSystemService(UsageStatsManager.class).queryEvents(t.settledUntil, now);
            TodayUsage recent = null;
            UsageEvents.Event event = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                if (event.getTimeStamp() < settle) {
                    t.apply(event);
                } else {
                    // Events come in time order: everything settled is in by now
                    if (recent == null) recent = t.copy();
                    recent.apply(event);
                }
            }
            t.settledUntil = settle;
            if (recent == null) recent = t;
            Map<String, Long> result = new HashMap<>(recent.totals);
            for (Map.Entry<String, Long> e : recent.since.entrySet()) add(result, e.getKey(), now - e.getValue());
            return result;
        }

        private void closeAll(long at) {
            for (Map.Entry<String, Long> e : since.entrySet()) add(totals, e.getKey(), at - e.getValue());
            since.clear();
            resumed.clear();
        }

        void apply(UsageEvents.Event event) {
            int type = event.getEventType();
            long time = event.getTimeStamp();
            if (type == DEVICE_SHUTDOWN) {
                closeAll(time);
            } else if (type == DEVICE_STARTUP) {
                // Nothing stays on screen across a restart; without a shutdown event (the phone
                // died) the last thing seen before it is the best guess
                closeAll(lastEvent);
            }
            lastEvent = time;
            String pkg = event.getPackageName();
            if (pkg == null) return;
            String activity = event.getClassName() == null ? "" : event.getClassName();
            if (type == UsageEvents.Event.ACTIVITY_RESUMED) {
                Set<String> set = resumed.get(pkg);
                if (set == null) {
                    set = new HashSet<>();
                    resumed.put(pkg, set);
                }
                set.add(activity);
                if (!since.containsKey(pkg)) since.put(pkg, time);
                seen.add(pkg);
            } else if (type == UsageEvents.Event.ACTIVITY_PAUSED || type == ACTIVITY_STOPPED
                    || type == ACTIVITY_DESTROYED) {
                Set<String> set = resumed.get(pkg);
                if (set != null) {
                    set.remove(activity);
                    if (set.isEmpty()) {
                        resumed.remove(pkg);
                        Long from = since.remove(pkg);
                        if (from != null) add(totals, pkg, time - from);
                    }
                } else if (type == UsageEvents.Event.ACTIVITY_PAUSED && !seen.contains(pkg)) {
                    // The first word of the day about this app is that it left the screen: it
                    // was on screen since before midnight
                    add(totals, pkg, time - dayStart);
                }
                if (type == UsageEvents.Event.ACTIVITY_PAUSED) seen.add(pkg);
            }
        }
    }

    // Apps paused by a limit belong to the day they were paused on. The midnight alarm gives them
    // back, but alarms are lost while the work profile is paused or the phone is off: whoever
    // looks next on a later day does the same.
    static void releaseIfNewDay(Context context) {
        Set<String> limited = Plus.getSet(PREF_LIMITED);
        if (limited.isEmpty()) return;
        if (Plus.today().equals(Plus.store().getString(PREF_LIMITED_DAY, ""))) return;
        Plus.setPaused(context, limited, false);
        Plus.putSet(PREF_LIMITED, new HashSet<>());
        cancelLimitNotes(context, limited);
        DebugLog.d("Focus: limits of an earlier day, " + limited.size() + " app(s) are back");
    }

    static void checkLimits(Context context) {
        releaseIfNewDay(context);
        Map<String, Integer> limits = minuteLimits();
        if (limits.isEmpty()) return;
        Map<String, Long> usage = usageToday(context);
        Set<String> limited = Plus.getSet(PREF_LIMITED);
        for (Map.Entry<String, Integer> e : limits.entrySet()) {
            String pkg = e.getKey();
            if (limited.contains(pkg)) continue;
            Long used = usage.get(pkg);
            // Extra minutes a parent (or the owner) granted for today count on top
            if (used == null || used < (e.getValue() + todayCount("bonus", pkg)) * 60_000L) continue;
            if (!Plus.setPaused(context, Collections.singletonList(pkg), true).isEmpty()) {
                limited.add(pkg);
                Plus.store().setString(PREF_LIMITED_DAY, Plus.today());
                Stats.count(Stats.LIMITS_REACHED, 1);
                DebugLog.d("Focus: daily limit reached for " + pkg);
                Bundle ev = new Bundle();
                ev.putString("package", pkg);
                ev.putString("label", Plus.label(context, pkg));
                ev.putString("kind", "minutes");
                Api.workEvent("limit_reached", ev);
                // Kept after a tap: a cancelled or refused request can be asked again from it
                PlusNotify.postKept(context, PlusNotify.ID_LIMIT + pkg.hashCode(),
                        context.getString(R.string.limit_reached_title, Plus.label(context, pkg)),
                        context.getResources().getQuantityString(R.plurals.limit_reached_desc_n, e.getValue(), e.getValue()) + "\n"
                                + context.getString(R.string.life_more_tap),
                        askForMore(context, pkg, false));
            }
        }
        Plus.putSet(PREF_LIMITED, limited);
    }

    // The notification's tap: "Ask for more time" (a parent approves with the phone's lock)
    static android.app.PendingIntent askForMore(Context context, String pkg, boolean opens) {
        android.content.Intent intent = new android.content.Intent(context, net.typeblog.shelter.ui.MoreTimeActivity.class)
                .putExtra(net.typeblog.shelter.ui.MoreTimeActivity.EXTRA_PACKAGE, pkg)
                .putExtra(net.typeblog.shelter.ui.MoreTimeActivity.EXTRA_OPENS, opens)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        return android.app.PendingIntent.getActivity(context, pkg.hashCode() + (opens ? 1 : 0), intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
    }

    // ---- what happened today: opens counted, extra minutes and opens granted ----

    private static JSONObject today() {
        JSONObject o = Plus.getObject(PREF_TODAY);
        if (!Plus.today().equals(o.optString("day"))) {
            o = new JSONObject();
            try {
                o.put("day", Plus.today());
            } catch (JSONException e) {
                // Cannot happen for a plain string
            }
        }
        return o;
    }

    // part: "opens", "bonus" (minutes) or "openBonus"
    static int todayCount(String part, String pkg) {
        JSONObject p = today().optJSONObject(part);
        return p == null ? 0 : p.optInt(pkg, 0);
    }

    private static void setTodayCount(String part, String pkg, int value) {
        JSONObject o = today();
        try {
            JSONObject p = o.optJSONObject(part);
            if (p == null) p = new JSONObject();
            p.put(pkg, value);
            o.put(part, p);
        } catch (JSONException e) {
            DebugLog.e("Focus: could not count", e);
        }
        Plus.putObject(PREF_TODAY, o);
    }

    private static Bundle todayBundle(String part) {
        Bundle b = new Bundle();
        JSONObject p = today().optJSONObject(part);
        if (p == null) return b;
        for (Iterator<String> it = p.keys(); it.hasNext(); ) {
            String pkg = it.next();
            b.putInt(pkg, p.optInt(pkg));
        }
        return b;
    }

    // ---- opens per day ----

    static Bundle setOpenLimit(Context context, String pkg, int opens) {
        if (pkg == null || pkg.isEmpty()) return PlusCommands.error("Missing argument: package");
        JSONObject o = Plus.getObject(PREF_OPEN_LIMITS);
        try {
            if (opens <= 0) o.remove(pkg);
            else o.put(pkg, opens);
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }
        Plus.putObject(PREF_OPEN_LIMITS, o);
        // Lifting the limit gives the app back; a time limit that is also used up pauses it
        // again at the next check
        if (opens <= 0) release(context, pkg);
        scheduleMidnight(context);
        Watch.sync(context);
        return PlusCommands.ok();
    }

    private static Set<String> sLastOnScreen = new HashSet<>();
    private static final Map<String, Long> sLastLeft = new HashMap<>();

    // The watcher saw which work apps are on screen: an app that came onto the screen was opened
    static void onScreenChanged(Context context, Set<String> onScreen) {
        Map<String, Integer> limits = openLimits();
        Set<String> before = sLastOnScreen;
        sLastOnScreen = new HashSet<>(onScreen);
        if (limits.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (String pkg : onScreen) {
            if (before.contains(pkg)) continue;
            Integer allowed = limits.get(pkg);
            if (allowed == null) continue;
            Long left = sLastLeft.get(pkg);
            if (left != null && now - left < REOPEN_GRACE) continue;
            int max = allowed + todayCount("openBonus", pkg);
            int count = todayCount("opens", pkg) + 1;
            if (count > max) {
                // One open too many: not counted, the app is paused until tomorrow. The
                // notification counts the extra opens given today too.
                pauseForOpens(context, pkg, max);
                continue;
            }
            setTodayCount("opens", pkg, count);
            DebugLog.d("Focus: " + pkg + " opened " + count + " of " + max + " times today");
            if (count == max) {
                PlusNotify.post(context, PlusNotify.ID_LIMIT + pkg.hashCode(),
                        context.getString(R.string.life_opens_last_title, Plus.label(context, pkg)),
                        context.getString(R.string.life_opens_last_desc), null);
            }
        }
    }

    static void onAppLeft(String pkg) {
        if (openLimits().containsKey(pkg)) sLastLeft.put(pkg, System.currentTimeMillis());
    }

    private static void pauseForOpens(Context context, String pkg, int allowed) {
        Set<String> limited = Plus.getSet(PREF_LIMITED);
        if (limited.contains(pkg)) return;
        if (Plus.setPaused(context, Collections.singletonList(pkg), true).isEmpty()) return;
        limited.add(pkg);
        Plus.putSet(PREF_LIMITED, limited);
        Plus.store().setString(PREF_LIMITED_DAY, Plus.today());
        Stats.count(Stats.LIMITS_REACHED, 1);
        DebugLog.d("Focus: no opens left today for " + pkg);
        Bundle ev = new Bundle();
        ev.putString("package", pkg);
        ev.putString("label", Plus.label(context, pkg));
        ev.putString("kind", "opens");
        Api.workEvent("limit_reached", ev);
        PlusNotify.postKept(context, PlusNotify.ID_LIMIT + pkg.hashCode(),
                context.getString(R.string.life_opens_reached_title, Plus.label(context, pkg)),
                context.getResources().getQuantityString(R.plurals.life_opens_reached_desc, allowed, allowed) + "\n"
                        + context.getString(R.string.life_more_tap),
                askForMore(context, pkg, true));
    }

    // ---- more time for today ----

    // Extra minutes and/or opens for today; an app paused by its limit comes back right away
    static Bundle grantMore(Context context, String pkg, int minutes, int opens) {
        if (pkg == null || pkg.isEmpty()) return PlusCommands.error("Missing argument: package");
        if (minutes <= 0 && opens <= 0) return PlusCommands.error("Missing argument: minutes or opens");
        if (minutes > 24 * 60 || opens > 100) return PlusCommands.error("Too much at once");
        if (minutes > 0) setTodayCount("bonus", pkg, todayCount("bonus", pkg) + minutes);
        if (opens > 0) setTodayCount("openBonus", pkg, todayCount("openBonus", pkg) + opens);
        boolean back = release(context, pkg);
        DebugLog.d("Focus: " + minutes + " more minute(s), " + opens + " more open(s) for " + pkg);
        PlusNotify.cancel(context, PlusNotify.ID_LIMIT + pkg.hashCode());
        Bundle ev = new Bundle();
        ev.putString("package", pkg);
        ev.putInt("minutes", minutes);
        ev.putInt("opens", opens);
        Api.workEvent("more_time", ev);
        Bundle r = PlusCommands.ok();
        r.putBoolean("unpaused", back);
        r.putInt("bonusMinutes", todayCount("bonus", pkg));
        r.putInt("bonusOpens", todayCount("openBonus", pkg));
        return r;
    }

    // Gives back an app paused by a daily limit. Returns true if it was paused.
    private static boolean release(Context context, String pkg) {
        Set<String> limited = Plus.getSet(PREF_LIMITED);
        if (!limited.remove(pkg)) return false;
        Plus.setPaused(context, Collections.singletonList(pkg), false);
        Plus.putSet(PREF_LIMITED, limited);
        cancelLimitNotes(context, Collections.singletonList(pkg));
        return true;
    }

    // The "limit reached" notifications stay after a tap (PlusNotify.postKept): take them away
    // when their apps are back
    private static void cancelLimitNotes(Context context, java.util.Collection<String> pkgs) {
        for (String pkg : pkgs) PlusNotify.cancel(context, PlusNotify.ID_LIMIT + pkg.hashCode());
    }

    static void scheduleMidnight(Context context) {
        android.app.PendingIntent pi = Plus.alarmIntent(context, ACTION_MIDNIGHT, null, 0);
        Plus.cancelAlarm(context, pi);
        if (!limits().isEmpty() || !Plus.getSet(PREF_LIMITED).isEmpty()) {
            Plus.setAlarm(context, Plus.nextTimeOfDay(0) + 5000, pi);
        }
    }

    static void onMidnight(Context context) {
        Set<String> limited = Plus.getSet(PREF_LIMITED);
        if (!limited.isEmpty()) {
            Plus.setPaused(context, limited, false);
            cancelLimitNotes(context, limited);
            DebugLog.d("Focus: a new day, " + limited.size() + " app(s) are back");
        }
        Plus.putSet(PREF_LIMITED, new HashSet<>());
        scheduleMidnight(context);
    }

    // ---- focus sessions ----

    static Bundle startSession(Context context, int minutes, String[] apps) {
        if (minutes <= 0) return PlusCommands.error("Invalid time");
        Set<String> targets = apps != null && apps.length > 0 ? Plus.setOf(apps)
                : Plus.setOf(FreezeAutomation.autoPackages(context));
        if (targets.isEmpty()) return PlusCommands.error(context.getString(R.string.focus_nothing_to_freeze));
        // A session that is already running ends first and gives its apps back
        if (sessionUntil() > 0) endSession(context, false);
        List<String> frozen = Plus.setFrozen(context, targets, true);
        long until = System.currentTimeMillis() + minutes * 60_000L;
        Plus.putSet(PREF_FOCUS_FROZEN, frozen);
        Plus.store().setLong(PREF_FOCUS_UNTIL, until);
        Plus.store().setLong(PREF_FOCUS_START, System.currentTimeMillis());
        Plus.setAlarm(context, until, Plus.alarmIntent(context, ACTION_FOCUS_END, null, 0));
        Stats.count(Stats.FOCUS_SESSIONS, 1);
        DebugLog.d("Focus: session of " + minutes + " min, froze " + frozen.size() + " app(s)");
        Bundle result = PlusCommands.ok();
        result.putInt("frozen", frozen.size());
        result.putLong("until", until);
        PlusConditions.changed(context);
        return result;
    }

    static long sessionUntil() {
        long until = Plus.store().getLong(PREF_FOCUS_UNTIL, 0);
        return until > System.currentTimeMillis() ? until : 0;
    }

    static Bundle endSession(Context context, boolean finished) {
        Set<String> frozen = Plus.getSet(PREF_FOCUS_FROZEN);
        Plus.setFrozen(context, frozen, false);
        long start = Plus.store().getLong(PREF_FOCUS_START, 0);
        if (start > 0) Stats.count(Stats.FOCUS_MINUTES, (System.currentTimeMillis() - start) / 60_000L);
        Plus.store().setLong(PREF_FOCUS_UNTIL, 0);
        Plus.store().setLong(PREF_FOCUS_START, 0);
        Plus.putSet(PREF_FOCUS_FROZEN, new HashSet<>());
        Plus.cancelAlarm(context, Plus.alarmIntent(context, ACTION_FOCUS_END, null, 0));
        if (finished) {
            PlusNotify.post(context, PlusNotify.ID_FOCUS, context.getString(R.string.focus_done_title),
                    context.getResources().getQuantityString(R.plurals.focus_done_desc_n, frozen.size(), frozen.size()), null);
        }
        DebugLog.d("Focus: session ended, " + frozen.size() + " app(s) back");
        PlusConditions.changed(context);
        return PlusCommands.ok();
    }

    // ---- unused apps ----

    static Bundle unused(Context context, int days) {
        Bundle result = PlusCommands.ok();
        ArrayList<String> pkgs = new ArrayList<>();
        ArrayList<String> labels = new ArrayList<>();
        long[] lastUsed;
        if (!Utility.checkUsageStatsPermission(context)) {
            result.putBoolean("noAccess", true);
            return result;
        }
        UsageStatsManager usm = context.getSystemService(UsageStatsManager.class);
        long now = System.currentTimeMillis();
        Map<String, UsageStats> stats = usm.queryAndAggregateUsageStats(now - 365L * 24 * 3600 * 1000, now);
        long limit = now - days * 24L * 3600 * 1000;
        PackageManager pm = context.getPackageManager();
        List<long[]> times = new ArrayList<>();
        for (ApplicationInfo info : Plus.userApps(context)) {
            UsageStats s = stats.get(info.packageName);
            long last = s == null ? 0 : s.getLastTimeUsed();
            // (A keyboard is used every day without ever being opened)
            if (last < limit && !Utility.isInputMethod(context, info.packageName)) {
                pkgs.add(info.packageName);
                labels.add(net.typeblog.shelter.util.AppLocales.label(pm, info).toString());
                times.add(new long[]{last});
            }
        }
        lastUsed = new long[times.size()];
        for (int i = 0; i < times.size(); i++) lastUsed[i] = times.get(i)[0];
        result.putStringArrayList("packages", pkgs);
        result.putStringArrayList("labels", labels);
        result.putLongArray("lastUsed", lastUsed);
        return result;
    }

    // ---- usage over a period (statistics page, weekly report) ----

    static Bundle usage(Context context, int days) {
        Bundle result = PlusCommands.ok();
        if (!Utility.checkUsageStatsPermission(context)) {
            result.putBoolean("noAccess", true);
            return result;
        }
        long end = System.currentTimeMillis();
        // "Today" counts from local midnight, the same way as the limits
        Map<String, Long> today = days <= 1 ? usageToday(context) : null;
        Map<String, UsageStats> stats = today != null ? null : context.getSystemService(UsageStatsManager.class)
                .queryAndAggregateUsageStats(end - days * 24L * 3600 * 1000, end);
        PackageManager pm = context.getPackageManager();
        List<Object[]> rows = new ArrayList<>();
        for (ApplicationInfo info : Plus.userApps(context)) {
            long ms;
            if (today != null) {
                Long t = today.get(info.packageName);
                ms = t == null ? 0 : t;
            } else {
                UsageStats s = stats.get(info.packageName);
                ms = s == null ? 0 : s.getTotalTimeInForeground();
            }
            if (ms < 60_000L) continue;
            rows.add(new Object[]{info.packageName, net.typeblog.shelter.util.AppLocales.label(pm, info).toString(), ms});
        }
        rows.sort((a, b) -> Long.compare((Long) b[2], (Long) a[2]));
        ArrayList<String> pkgs = new ArrayList<>(), labels = new ArrayList<>();
        long[] ms = new long[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            pkgs.add((String) rows.get(i)[0]);
            labels.add((String) rows.get(i)[1]);
            ms[i] = (Long) rows.get(i)[2];
        }
        result.putStringArrayList("packages", pkgs);
        result.putStringArrayList("labels", labels);
        result.putLongArray("millis", ms);
        return result;
    }

    // ---- weekly report ----

    static void scheduleWeekly(Context context) {
        android.app.PendingIntent pi = Plus.alarmIntent(context, ACTION_WEEKLY, null, 0);
        Plus.cancelAlarm(context, pi);
        if (!Plus.store().getBoolean(PREF_WEEKLY, false)) return;
        // Sundays at 18:00
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 18);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        while (cal.get(Calendar.DAY_OF_WEEK) != Calendar.SUNDAY || cal.getTimeInMillis() <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
        }
        Plus.setAlarm(context, cal.getTimeInMillis(), pi);
    }

    static void onWeekly(Context context) {
        Bundle usage = usage(context, 7);
        long[] ms = usage.getLongArray("millis");
        ArrayList<String> labels = usage.getStringArrayList("labels");
        long total = 0;
        if (ms != null) for (long m : ms) total += m;
        List<String> top = new ArrayList<>();
        if (labels != null && ms != null) {
            for (int i = 0; i < Math.min(3, labels.size()); i++) {
                top.add(labels.get(i) + " " + (ms[i] / 3_600_000L) + "h" + ((ms[i] / 60_000L) % 60) + "m");
            }
        }
        // (a list the user reads: joined in the user's language)
        PlusNotify.post(context, PlusNotify.ID_WEEKLY, context.getString(R.string.weekly_title),
                context.getString(R.string.weekly_desc, total / 3_600_000L, (total / 60_000L) % 60,
                        top.isEmpty() ? "-" : net.typeblog.shelter.ui.ShortText.join(context, top)), null);
        scheduleWeekly(context);
    }

    // ---- calendar rule: a mode while an event of the work calendar is running ----

    static boolean inCalendarEvent(Context context) {
        if (context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR)
                != PackageManager.PERMISSION_GRANTED) return false;
        long now = System.currentTimeMillis();
        android.net.Uri.Builder uri = CalendarContract.Instances.CONTENT_URI.buildUpon();
        android.content.ContentUris.appendId(uri, now - 60_000L);
        android.content.ContentUris.appendId(uri, now + 60_000L);
        // Busy times copied from the personal calendar (FeatLife) are not work meetings
        long busyCalendar = LifeBusy.calendarId();
        try (Cursor c = context.getContentResolver().query(uri.build(),
                new String[]{CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
                        CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.AVAILABILITY,
                        CalendarContract.Instances.CALENDAR_ID},
                null, null, null)) {
            if (c == null) return false;
            while (c.moveToNext()) {
                if (c.getInt(2) != 0) continue; // all-day events do not count
                if (c.getInt(3) == CalendarContract.Events.AVAILABILITY_FREE) continue;
                if (busyCalendar >= 0 && c.getLong(4) == busyCalendar) continue;
                if (c.getLong(0) <= now && c.getLong(1) > now) return true;
            }
        } catch (RuntimeException e) {
            DebugLog.e("Focus: could not read the calendar", e);
        }
        return false;
    }

    // "During meetings" is on, with a mode that still exists. (Up to 2.1.1 deleting the mode left
    // its id here, and the work profile was watched for nothing.)
    static boolean calendarModeOn() {
        String id = Plus.store().getString(PREF_CAL_MODE, "");
        return !id.isEmpty() && Modes.find(id) != null;
    }

    static Bundle setCalendarMode(Context context, String modeId) {
        String id = modeId == null ? "" : modeId;
        if (!id.isEmpty()) {
            // Shelter reads the calendar of its own profile; as the profile owner it may allow itself
            try {
                Plus.dpm(context).setPermissionGrantState(Plus.admin(context), context.getPackageName(),
                        android.Manifest.permission.READ_CALENDAR,
                        android.app.admin.DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
            } catch (RuntimeException e) {
                DebugLog.e("Focus: could not allow calendar access", e);
            }
        }
        // Off and on again within a few minutes, in a meeting that is still running and with the
        // phone still in its mode: that meeting goes on counting. Otherwise (also when the mode was
        // deleted, or 2.1.1 left a meeting noted) it is forgotten: it would seem to end at the next
        // look, and that would switch modes for nothing.
        if (calendarModeOn()) {
            if (id.isEmpty()) Plus.store().setLong(PREF_CAL_OFF_AT, System.currentTimeMillis());
        } else {
            long off = System.currentTimeMillis() - Plus.store().getLong(PREF_CAL_OFF_AT, 0);
            if (id.isEmpty() || off < 0 || off > 10 * 60_000L
                    || !id.equals(Modes.current()) || !inCalendarEvent(context)) {
                Plus.store().setBoolean(PREF_CAL_ACTIVE, false);
                Plus.store().setBoolean(PREF_CAL_SWITCHED, false);
            }
        }
        // Stored last, so that the watcher does not look before this is decided
        Plus.store().setString(PREF_CAL_MODE, id);
        Watch.sync(context);
        return PlusCommands.ok();
    }

    static void checkCalendar(Context context) {
        String mode = Plus.store().getString(PREF_CAL_MODE, "");
        if (mode.isEmpty()) return;
        boolean active = Plus.store().getBoolean(PREF_CAL_ACTIVE, false);
        boolean busy = inCalendarEvent(context);
        if (busy && !active) {
            String current = Modes.current();
            Plus.store().setString(PREF_CAL_PREVIOUS, current);
            Plus.store().setBoolean(PREF_CAL_ACTIVE, true);
            Plus.store().setBoolean(PREF_CAL_SWITCHED, false);
            Modes.Mode target = Modes.find(mode);
            // The mode is gone, or already on: nothing to switch, nothing to put back later
            if (target == null || mode.equals(current)) return;
            // Only the owner may leave a kids mode
            if (Modes.kidsOn()) {
                DebugLog.d("Focus: a calendar event started, but a kids mode is on: no switch");
                return;
            }
            // Remember what the switch changes: the mode's apps that are frozen now, and the
            // apps of the other modes that are not
            Set<String> woke = new HashSet<>(), froze = new HashSet<>();
            for (Modes.Mode m : Modes.all()) {
                for (String pkg : m.apps) {
                    boolean frozen = Plus.isFrozen(context, pkg);
                    if (target.apps.contains(pkg)) {
                        if (frozen) woke.add(pkg);
                    } else if (!frozen) {
                        froze.add(pkg);
                    }
                }
            }
            Plus.putSet(PREF_CAL_WOKE, woke);
            Plus.putSet(PREF_CAL_FROZE, froze);
            Modes.apply(context, mode, true);
            Plus.store().setBoolean(PREF_CAL_SWITCHED, true);
            DebugLog.d("Focus: a calendar event started");
        } else if (!busy && active) {
            Plus.store().setBoolean(PREF_CAL_ACTIVE, false);
            // (true for an event that started before this was written down)
            if (!Plus.store().getBoolean(PREF_CAL_SWITCHED, true)) return;
            Plus.store().setBoolean(PREF_CAL_SWITCHED, false);
            // Someone switched modes during the event: leave their choice alone
            if (!mode.equals(Modes.current())) {
                DebugLog.d("Focus: the calendar event is over; the mode was changed meanwhile, so it stays");
                return;
            }
            String previous = Plus.store().getString(PREF_CAL_PREVIOUS, "");
            if (!previous.isEmpty() && Modes.find(previous) != null) {
                Modes.apply(context, previous, true);
            } else {
                // No mode was on before. Switching to "no mode" would unfreeze every app of every
                // mode: put back only what the event changed
                Modes.leave(context, Plus.getSet(PREF_CAL_WOKE), Plus.getSet(PREF_CAL_FROZE));
            }
            Plus.putSet(PREF_CAL_WOKE, Collections.emptySet());
            Plus.putSet(PREF_CAL_FROZE, Collections.emptySet());
            DebugLog.d("Focus: the calendar event is over");
        }
    }

    static Bundle get(Context context) {
        Bundle result = PlusCommands.ok();
        Bundle limits = new Bundle();
        for (Map.Entry<String, Integer> e : minuteLimits().entrySet()) limits.putInt(e.getKey(), e.getValue());
        result.putBundle("limits", limits);
        Bundle openLimits = new Bundle();
        for (Map.Entry<String, Integer> e : openLimits().entrySet()) openLimits.putInt(e.getKey(), e.getValue());
        result.putBundle("openLimits", openLimits);
        result.putBundle("opensToday", todayBundle("opens"));
        result.putBundle("bonusMinutes", todayBundle("bonus"));
        result.putBundle("bonusOpens", todayBundle("openBonus"));
        result.putStringArray("limitedToday", Plus.toArray(Plus.getSet(PREF_LIMITED)));
        result.putLong("focusUntil", sessionUntil());
        result.putStringArray("friction", Plus.toArray(Plus.getSet(PREF_FRICTION)));
        result.putBoolean("bedtimeSkipped", bedtimeSkipped());
        result.putBoolean("weekly", Plus.store().getBoolean(PREF_WEEKLY, false));
        result.putString("calendarMode", Plus.store().getString(PREF_CAL_MODE, ""));
        result.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
        Bundle usage = new Bundle();
        for (Map.Entry<String, Long> e : usageToday(context).entrySet()) usage.putLong(e.getKey(), e.getValue());
        result.putBundle("usageToday", usage);
        return result;
    }
}
