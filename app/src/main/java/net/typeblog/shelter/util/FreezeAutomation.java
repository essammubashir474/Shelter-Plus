package net.typeblog.shelter.util;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;

import net.typeblog.shelter.receivers.AutomationReceiver;
import net.typeblog.shelter.receivers.ShelterDeviceAdminReceiver;
import net.typeblog.shelter.services.AutomationService;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;

// Freezing that happens by itself: after a set time, at a time of day, after a reboot, or when
// the screen has been off for a while. All of it runs inside the work profile, because only the
// Shelter there can freeze anything and it has to work while the main Shelter is not running.
// The settings are pushed over from the main profile (ServiceCommands.SET_AUTOMATION).
public class FreezeAutomation {
    // Preferences (work profile side)
    public static final String PREF_LIST = "auto_freeze_list";              // synced from the main profile
    public static final String PREF_SCOPE = "auto_scope";                   // SCOPE_*
    public static final String PREF_ON_BOOT = "auto_freeze_on_boot";
    public static final String PREF_SCHEDULE_FREEZE = "auto_schedule_freeze";     // minute of day, -1 = off
    public static final String PREF_SCHEDULE_UNFREEZE = "auto_schedule_unfreeze"; // minute of day, -1 = off
    public static final String PREF_SCREEN_OFF_MINUTES = "auto_screen_off_minutes"; // -1 = off
    public static final String PREF_CLOSE_MINUTES = "auto_close_minutes";   // after leaving the app; -1 = off
    private static final String PREF_TIMED_PREFIX = "auto_timed_";          // + package = time to freeze at
    private static final String PREF_CLOSED_PREFIX = "auto_closed_";        // + package = time to freeze at
    private static final String PREF_RULE_PREFIX = "auto_rule_";            // + package = RULE_* or minutes
    // The settings above kept for single apps, forgotten when the app is uninstalled
    // (plus/AppLeftovers)
    public static final String[] APP_PREFIXES = {PREF_TIMED_PREFIX, PREF_CLOSED_PREFIX, PREF_RULE_PREFIX};

    // Per-app rule: follow the general settings, never freeze by itself, or freeze this many
    // minutes after the app was left (whatever the general settings say)
    public static final int RULE_DEFAULT = -1;
    public static final int RULE_NEVER = -2;

    public static final int SCOPE_LIST = 0;      // the apps marked for Auto Freeze
    public static final int SCOPE_ALL_USER = 1;  // every app the user installed into the profile

    public static final String ACTION_TIMED = "net.typeblog.shelter.automation.TIMED";
    public static final String ACTION_SCHEDULE_FREEZE = "net.typeblog.shelter.automation.SCHEDULE_FREEZE";
    public static final String ACTION_SCHEDULE_UNFREEZE = "net.typeblog.shelter.automation.SCHEDULE_UNFREEZE";
    public static final String ACTION_SCREEN_OFF = "net.typeblog.shelter.automation.SCREEN_OFF";
    public static final String ACTION_CLOSED = "net.typeblog.shelter.automation.CLOSED";

    private static LocalStorageManager storage() {
        return LocalStorageManager.getInstance();
    }

    private static ComponentName admin(Context context) {
        return new ComponentName(context.getApplicationContext(), ShelterDeviceAdminReceiver.class);
    }

    // ---- what to freeze ----
    public static String[] scopePackages(Context context) {
        if (storage().getInt(PREF_SCOPE, SCOPE_LIST) == SCOPE_ALL_USER) {
            return allUserApps(context);
        }
        return storage().getStringList(PREF_LIST);
    }

    public static String[] allUserApps(Context context) {
        List<String> result = new ArrayList<>();
        PackageManager pm = context.getPackageManager();
        String keyboard = null;
        try {
            String ime = android.provider.Settings.Secure.getString(context.getContentResolver(),
                    android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            if (ime != null && ime.contains("/")) keyboard = ime.substring(0, ime.indexOf('/'));
        } catch (RuntimeException e) {
            // Unknown; nothing to exclude
        }
        for (ApplicationInfo info : pm.getInstalledApplications(
                PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS)) {
            if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            if ((info.flags & ApplicationInfo.FLAG_INSTALLED) == 0) continue;
            if (info.packageName.equals(context.getPackageName())) continue;
            // Freezing the keyboard in use would leave every work app without one
            if (info.packageName.equals(keyboard)) continue;
            result.add(info.packageName);
        }
        return result.toArray(new String[0]);
    }

    // ---- per-app rules ----
    public static int getRule(String pkg) {
        return storage().getInt(PREF_RULE_PREFIX + pkg, RULE_DEFAULT);
    }

    public static void setRule(Context context, String pkg, int rule) {
        if (rule == RULE_DEFAULT) {
            storage().remove(PREF_RULE_PREFIX + pkg);
        } else {
            storage().setInt(PREF_RULE_PREFIX + pkg, rule);
        }
        if (rule == RULE_NEVER) cancelClosed(context, pkg);
        apply(context);
    }

    private static List<String> packagesWithOwnDelay() {
        List<String> result = new ArrayList<>();
        for (Map.Entry<String, ?> entry : storage().getAll().entrySet()) {
            if (!entry.getKey().startsWith(PREF_RULE_PREFIX) || !(entry.getValue() instanceof Integer)) continue;
            if ((Integer) entry.getValue() >= 0) result.add(entry.getKey().substring(PREF_RULE_PREFIX.length()));
        }
        return result;
    }

    // What the automation freezes by itself: the scope, minus the apps marked "never"
    public static String[] autoPackages(Context context) {
        List<String> result = new ArrayList<>();
        for (String pkg : scopePackages(context)) {
            if (getRule(pkg) != RULE_NEVER) result.add(pkg);
        }
        return result.toArray(new String[0]);
    }

    // Whether one of the four triggers is on that freeze by themselves (settings: getSettings())
    public static boolean anyTrigger(Bundle settings) {
        return settings.getBoolean(PREF_ON_BOOT, false)
                || settings.getInt(PREF_SCHEDULE_FREEZE, -1) >= 0
                || settings.getInt(PREF_SCREEN_OFF_MINUTES, -1) >= 0
                || settings.getInt(PREF_CLOSE_MINUTES, -1) >= 0;
    }

    // The one rule for "something freezes by itself", so that the Plus tab card and the top card
    // of the page never disagree: apps are on the list (count: autoPackages) and something sets
    // them off. That is one of the four triggers here, or the classic "Auto Freeze when the screen
    // locks" switch, which only the personal profile keeps.
    public static boolean freezesByItself(int count, boolean anyTrigger, boolean screenLockSwitch) {
        return count > 0 && (anyTrigger || screenLockSwitch);
    }

    // Minutes after which the app is frozen once it has been left; -1 = not at all
    public static int closeDelay(Context context, String pkg) {
        int rule = getRule(pkg);
        if (rule == RULE_NEVER) return -1;
        if (rule >= 0) return rule;
        int general = storage().getInt(PREF_CLOSE_MINUTES, -1);
        if (general < 0) return -1;
        for (String candidate : scopePackages(context)) {
            if (candidate.equals(pkg)) return general;
        }
        return -1;
    }

    // Does anything need the watcher that notices apps being left?
    public static boolean watchesClosing() {
        return closesAll() || anyAppRule();
    }

    // "Freeze after leaving an app" on the page Auto Freeze and rules
    public static boolean closesAll() {
        return storage().getInt(PREF_CLOSE_MINUTES, -1) >= 0;
    }

    // A single app has a time of its own after which it is frozen (its Manage page, "Wall the app
    // off", the template for new apps)
    public static boolean anyAppRule() {
        return !packagesWithOwnDelay().isEmpty();
    }

    // Returns how many apps changed state
    public static int setFrozen(Context context, String[] packages, boolean frozen) {
        if (packages == null) return 0;
        DevicePolicyManager dpm = context.getSystemService(DevicePolicyManager.class);
        ComponentName admin = admin(context);
        int count = 0;
        java.util.List<String> changed = new java.util.ArrayList<>();
        for (String pkg : packages) {
            if (pkg == null || pkg.isEmpty() || pkg.equals(context.getPackageName())) continue;
            try {
                if (dpm.isApplicationHidden(admin, pkg) == frozen) continue;
                if (dpm.setApplicationHidden(admin, pkg, frozen)) {
                    count++;
                    changed.add(pkg);
                }
            } catch (RuntimeException e) {
                // Not installed (any more), or not ours to change
            }
        }
        net.typeblog.shelter.plus.Api.workFrozen(changed, frozen);
        // "Your stats": counted here, once, for every caller (none of them counts)
        net.typeblog.shelter.plus.Stats.frozen(frozen, count);
        return count;
    }

    // ---- settings ----
    public static Bundle getSettings() {
        Bundle bundle = new Bundle();
        bundle.putInt(PREF_SCOPE, storage().getInt(PREF_SCOPE, SCOPE_LIST));
        bundle.putBoolean(PREF_ON_BOOT, storage().getBoolean(PREF_ON_BOOT, false));
        bundle.putInt(PREF_SCHEDULE_FREEZE, storage().getInt(PREF_SCHEDULE_FREEZE, -1));
        bundle.putInt(PREF_SCHEDULE_UNFREEZE, storage().getInt(PREF_SCHEDULE_UNFREEZE, -1));
        bundle.putInt(PREF_SCREEN_OFF_MINUTES, storage().getInt(PREF_SCREEN_OFF_MINUTES, -1));
        bundle.putInt(PREF_CLOSE_MINUTES, storage().getInt(PREF_CLOSE_MINUTES, -1));
        bundle.putStringArray(PREF_LIST, storage().getStringList(PREF_LIST));
        return bundle;
    }

    // Store whatever the bundle contains, then bring alarms and the watcher in line
    public static void setSettings(Context context, Bundle args) {
        if (args.containsKey(PREF_SCOPE)) storage().setInt(PREF_SCOPE, args.getInt(PREF_SCOPE));
        if (args.containsKey(PREF_ON_BOOT)) storage().setBoolean(PREF_ON_BOOT, args.getBoolean(PREF_ON_BOOT));
        if (args.containsKey(PREF_SCHEDULE_FREEZE))
            storage().setInt(PREF_SCHEDULE_FREEZE, args.getInt(PREF_SCHEDULE_FREEZE));
        if (args.containsKey(PREF_SCHEDULE_UNFREEZE))
            storage().setInt(PREF_SCHEDULE_UNFREEZE, args.getInt(PREF_SCHEDULE_UNFREEZE));
        if (args.containsKey(PREF_SCREEN_OFF_MINUTES))
            storage().setInt(PREF_SCREEN_OFF_MINUTES, args.getInt(PREF_SCREEN_OFF_MINUTES));
        if (args.containsKey(PREF_CLOSE_MINUTES))
            storage().setInt(PREF_CLOSE_MINUTES, args.getInt(PREF_CLOSE_MINUTES));
        if (args.containsKey(PREF_LIST)) {
            String[] list = args.getStringArray(PREF_LIST);
            storage().setStringList(PREF_LIST, list == null ? new String[0] : list);
        }
        apply(context);
    }

    // ---- alarms ----
    private static PendingIntent pending(Context context, String action, String pkg) {
        Intent intent = new Intent(context, AutomationReceiver.class).setAction(action);
        // The data makes the alarms of different apps different PendingIntents
        if (pkg != null) intent.setData(Uri.fromParts("package", pkg, null));
        return PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void setAlarm(Context context, long time, PendingIntent pending) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        // On time where the system lets us; otherwise it may run several minutes late
        boolean exact = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S
                || alarms.canScheduleExactAlarms();
        if (exact) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending);
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending);
        }
    }

    private static void cancelAlarm(Context context, PendingIntent pending) {
        context.getSystemService(AlarmManager.class).cancel(pending);
    }

    private static long nextTimeOfDay(int minuteOfDay) {
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        calendar.set(Calendar.MINUTE, minuteOfDay % 60);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        if (calendar.getTimeInMillis() <= System.currentTimeMillis() + 1000) {
            calendar.add(Calendar.DAY_OF_YEAR, 1);
        }
        return calendar.getTimeInMillis();
    }

    // When a daily time was last armed for (momentary state, never exported: "plus_state_")
    private static String armedKey(String pref) {
        return "plus_state_armed_" + pref;
    }

    // How late Android may deliver an alarm that is not exact (up to an hour on Android 12)
    private static final long LATE_MS = 2 * 60 * 60 * 1000L;

    private static void armDaily(Context context, String pref, String action) {
        int minute = storage().getInt(pref, -1);
        PendingIntent pending = pending(context, action, null);
        if (minute < 0) {
            cancelAlarm(context, pending);
            storage().remove(armedKey(pref));
            return;
        }
        // Settings are applied again whenever the Auto Freeze page opens. When today's time has
        // just passed but Android has not delivered its alarm yet (it may come late), arming
        // "the next time" would move it to tomorrow and today's run would never happen. Keep it:
        // an alarm in the past runs at once.
        long armed = storage().getLong(armedKey(pref), 0);
        long now = System.currentTimeMillis();
        long next = armed > 0 && armed <= now && now - armed < LATE_MS && minuteOfDay(armed) == minute
                ? armed : nextTimeOfDay(minute);
        storage().setLong(armedKey(pref), next);
        setAlarm(context, next, pending);
    }

    // When the bedtime freeze comes next, or -1 when there is none
    public static long nextScheduledFreeze() {
        int minute = storage().getInt(PREF_SCHEDULE_FREEZE, -1);
        return minute < 0 ? -1 : nextTimeOfDay(minute);
    }

    // After a daily time ran: arm the next day's
    private static void armNextDaily(Context context, String pref, String action) {
        storage().remove(armedKey(pref));
        armDaily(context, pref, action);
    }

    private static int minuteOfDay(long time) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(time);
        return calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE);
    }

    // Bring every alarm and the screen watcher in line with the stored settings. Safe to call
    // any number of times; called when settings change, when Shelter starts in the profile and
    // after a reboot (alarms do not survive one).
    public static void apply(Context context) {
        try {
            armDaily(context, PREF_SCHEDULE_FREEZE, ACTION_SCHEDULE_FREEZE);
            armDaily(context, PREF_SCHEDULE_UNFREEZE, ACTION_SCHEDULE_UNFREEZE);

            long now = System.currentTimeMillis();
            for (Map.Entry<String, ?> entry : storage().getAll().entrySet()) {
                boolean timed = entry.getKey().startsWith(PREF_TIMED_PREFIX);
                boolean closed = entry.getKey().startsWith(PREF_CLOSED_PREFIX);
                if ((!timed && !closed) || !(entry.getValue() instanceof Long)) continue;
                String pkg = entry.getKey().substring(
                        (timed ? PREF_TIMED_PREFIX : PREF_CLOSED_PREFIX).length());
                long time = (Long) entry.getValue();
                if (closed && closeDelay(context, pkg) < 0) {
                    // The rule that asked for this is gone
                    cancelClosed(context, pkg);
                } else if (time <= now) {
                    // Its time passed while nothing was running (phone off, for example)
                    storage().remove(entry.getKey());
                    setFrozen(context, new String[]{pkg}, true);
                } else {
                    setAlarm(context, time, pending(context, timed ? ACTION_TIMED : ACTION_CLOSED, pkg));
                }
            }

            AutomationService.sync(context);
        } catch (RuntimeException e) {
            DebugLog.e("Could not set up the freeze automation", e);
        }
    }

    // Unfreeze an app now and freeze it again after the given time
    public static void timedUnfreeze(Context context, String pkg, int minutes) {
        setFrozen(context, new String[]{pkg}, false);
        long time = System.currentTimeMillis() + minutes * 60_000L;
        storage().setLong(PREF_TIMED_PREFIX + pkg, time);
        setAlarm(context, time, pending(context, ACTION_TIMED, pkg));
        DebugLog.d("Automation: " + pkg + " is unfrozen for " + minutes + " minutes");
    }

    // The app was frozen or removed by other means; forget its timer
    public static void cancelTimed(Context context, String pkg) {
        cancelClosed(context, pkg);
        if (!storage().contains(PREF_TIMED_PREFIX + pkg)) return;
        storage().remove(PREF_TIMED_PREFIX + pkg);
        cancelAlarm(context, pending(context, ACTION_TIMED, pkg));
    }

    // ---- "freeze when the app has been left" (driven by AutomationService) ----
    // The app is no longer on screen: freeze it after its delay, unless it comes back
    public static void onAppLeft(Context context, String pkg) {
        int minutes = closeDelay(context, pkg);
        if (minutes < 0 || storage().contains(PREF_CLOSED_PREFIX + pkg)) return;
        // An app that is unfrozen "for N minutes" keeps that promise
        if (storage().contains(PREF_TIMED_PREFIX + pkg)) return;
        // "Right away" still leaves a moment: a share sheet or a permission question briefly
        // covers the app without the app having been left
        long time = System.currentTimeMillis() + Math.max(minutes * 60_000L, 10_000L);
        storage().setLong(PREF_CLOSED_PREFIX + pkg, time);
        setAlarm(context, time, pending(context, ACTION_CLOSED, pkg));
        DebugLog.d("Automation: " + pkg + " was left, freezing in "
                + (minutes == 0 ? "a moment" : minutes + " min"));
    }

    // The app is on screen again
    public static void onAppOpened(Context context, String pkg) {
        cancelClosed(context, pkg);
    }

    public static void cancelClosed(Context context, String pkg) {
        if (!storage().contains(PREF_CLOSED_PREFIX + pkg)) return;
        storage().remove(PREF_CLOSED_PREFIX + pkg);
        cancelAlarm(context, pending(context, ACTION_CLOSED, pkg));
    }

    public static void armScreenOff(Context context) {
        int minutes = storage().getInt(PREF_SCREEN_OFF_MINUTES, -1);
        if (minutes < 0) return;
        setAlarm(context, System.currentTimeMillis() + minutes * 60_000L, pending(context, ACTION_SCREEN_OFF, null));
    }

    public static void cancelScreenOff(Context context) {
        cancelAlarm(context, pending(context, ACTION_SCREEN_OFF, null));
    }

    // ---- events ----
    public static void onAlarm(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        switch (action) {
            case ACTION_TIMED: {
                String pkg = intent.getData() == null ? null : intent.getData().getSchemeSpecificPart();
                if (pkg == null) return;
                storage().remove(PREF_TIMED_PREFIX + pkg);
                int count = setFrozen(context, new String[]{pkg}, true);
                DebugLog.d("Automation: time is up for " + pkg + " (frozen: " + (count > 0) + ")");
                break;
            }
            case ACTION_CLOSED: {
                String pkg = intent.getData() == null ? null : intent.getData().getSchemeSpecificPart();
                if (pkg == null) return;
                storage().remove(PREF_CLOSED_PREFIX + pkg);
                // The watcher cancels this when the app is opened again; if the watcher was not
                // running at that moment, look for ourselves before freezing an app in use
                if (AutomationService.isOnScreen(context, pkg)) {
                    DebugLog.d("Automation: " + pkg + " is in use again, not freezing it");
                    return;
                }
                int count = setFrozen(context, new String[]{pkg}, true);
                DebugLog.d("Automation: " + pkg + " was left long enough (frozen: " + (count > 0) + ")");
                break;
            }
            case ACTION_SCHEDULE_FREEZE: {
                // "Skip tonight" from the Focus page: this freeze was the one to skip
                long skipAt = storage().getLong(net.typeblog.shelter.plus.Focus.S_BEDTIME_SKIP_AT, 0);
                if (skipAt > 0 && Math.abs(System.currentTimeMillis() - skipAt) < net.typeblog.shelter.plus.Focus.SKIP_WINDOW_MS) {
                    storage().remove(net.typeblog.shelter.plus.Focus.S_BEDTIME_SKIP_AT);
                    DebugLog.d("Automation: scheduled freeze skipped for today");
                    armNextDaily(context, PREF_SCHEDULE_FREEZE, ACTION_SCHEDULE_FREEZE);
                    break;
                }
                int count = setFrozen(context, autoPackages(context), true);
                DebugLog.d("Automation: scheduled freeze, " + count + " apps frozen");
                armNextDaily(context, PREF_SCHEDULE_FREEZE, ACTION_SCHEDULE_FREEZE);
                break;
            }
            case ACTION_SCHEDULE_UNFREEZE: {
                int count = setFrozen(context, scopePackages(context), false);
                DebugLog.d("Automation: scheduled unfreeze, " + count + " apps unfrozen");
                armNextDaily(context, PREF_SCHEDULE_UNFREEZE, ACTION_SCHEDULE_UNFREEZE);
                break;
            }
            case ACTION_SCREEN_OFF: {
                int count = setFrozen(context, autoPackages(context), true);
                DebugLog.d("Automation: the screen has been off long enough, " + count + " apps frozen");
                break;
            }
        }
    }

    public static void onBoot(Context context, boolean isBoot) {
        net.typeblog.shelter.plus.PlusReceiver.rescheduleAll(context);
        if (isBoot && storage().getBoolean(PREF_ON_BOOT, false)) {
            int count = setFrozen(context, autoPackages(context), true);
            DebugLog.d("Automation: freeze after restart, " + count + " apps frozen");
        }
        apply(context);
    }
}
