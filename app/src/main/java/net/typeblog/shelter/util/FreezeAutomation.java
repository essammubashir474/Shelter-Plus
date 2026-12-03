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
    private static final String PREF_TIMED_PREFIX = "auto_timed_";          // + package = time to freeze at

    public static final int SCOPE_LIST = 0;      // the apps marked for Auto Freeze
    public static final int SCOPE_ALL_USER = 1;  // every app the user installed into the profile

    public static final String ACTION_TIMED = "net.typeblog.shelter.automation.TIMED";
    public static final String ACTION_SCHEDULE_FREEZE = "net.typeblog.shelter.automation.SCHEDULE_FREEZE";
    public static final String ACTION_SCHEDULE_UNFREEZE = "net.typeblog.shelter.automation.SCHEDULE_UNFREEZE";
    public static final String ACTION_SCREEN_OFF = "net.typeblog.shelter.automation.SCREEN_OFF";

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

    // Returns how many apps changed state
    public static int setFrozen(Context context, String[] packages, boolean frozen) {
        if (packages == null) return 0;
        DevicePolicyManager dpm = context.getSystemService(DevicePolicyManager.class);
        ComponentName admin = admin(context);
        int count = 0;
        for (String pkg : packages) {
            if (pkg == null || pkg.isEmpty() || pkg.equals(context.getPackageName())) continue;
            try {
                if (dpm.isApplicationHidden(admin, pkg) == frozen) continue;
                if (dpm.setApplicationHidden(admin, pkg, frozen)) count++;
            } catch (RuntimeException e) {
                // Not installed (any more), or not ours to change
            }
        }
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

    private static void armDaily(Context context, String pref, String action) {
        int minute = storage().getInt(pref, -1);
        PendingIntent pending = pending(context, action, null);
        if (minute < 0) {
            cancelAlarm(context, pending);
        } else {
            setAlarm(context, nextTimeOfDay(minute), pending);
        }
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
                if (!entry.getKey().startsWith(PREF_TIMED_PREFIX) || !(entry.getValue() instanceof Long)) continue;
                String pkg = entry.getKey().substring(PREF_TIMED_PREFIX.length());
                long time = (Long) entry.getValue();
                if (time <= now) {
                    // Its time passed while nothing was running (phone off, for example)
                    storage().remove(entry.getKey());
                    setFrozen(context, new String[]{pkg}, true);
                } else {
                    setAlarm(context, time, pending(context, ACTION_TIMED, pkg));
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
        if (!storage().contains(PREF_TIMED_PREFIX + pkg)) return;
        storage().remove(PREF_TIMED_PREFIX + pkg);
        cancelAlarm(context, pending(context, ACTION_TIMED, pkg));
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
            case ACTION_SCHEDULE_FREEZE: {
                int count = setFrozen(context, scopePackages(context), true);
                DebugLog.d("Automation: scheduled freeze, " + count + " apps frozen");
                armDaily(context, PREF_SCHEDULE_FREEZE, ACTION_SCHEDULE_FREEZE);
                break;
            }
            case ACTION_SCHEDULE_UNFREEZE: {
                int count = setFrozen(context, scopePackages(context), false);
                DebugLog.d("Automation: scheduled unfreeze, " + count + " apps unfrozen");
                armDaily(context, PREF_SCHEDULE_UNFREEZE, ACTION_SCHEDULE_UNFREEZE);
                break;
            }
            case ACTION_SCREEN_OFF: {
                int count = setFrozen(context, scopePackages(context), true);
                DebugLog.d("Automation: the screen has been off long enough, " + count + " apps frozen");
                break;
            }
        }
    }

    public static void onBoot(Context context, boolean isBoot) {
        if (isBoot && storage().getBoolean(PREF_ON_BOOT, false)) {
            int count = setFrozen(context, scopePackages(context), true);
            DebugLog.d("Automation: freeze after restart, " + count + " apps frozen");
        }
        apply(context);
    }
}
