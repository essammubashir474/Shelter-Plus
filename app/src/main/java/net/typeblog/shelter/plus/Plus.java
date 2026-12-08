package net.typeblog.shelter.plus;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import net.typeblog.shelter.receivers.ShelterDeviceAdminReceiver;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Small helpers shared by the Shelter Plus features
public final class Plus {
    private Plus() {
    }

    // Once per process: components that only make sense in one of the two profiles
    public static void init(Context context) {
        try {
            boolean work = net.typeblog.shelter.util.Utility.isProfileOwner(context);
            setComponent(context, CodeRelayService.class, !work);
            setComponent(context, WorkNotificationService.class, work);
        } catch (RuntimeException e) {
            DebugLog.e("Plus: could not set up its components", e);
        }
        // The first start of a version that lists copied built-in apps: from now on a copied
        // one is new (builtInCopiedEarlier()). Set here, before any copy can happen.
        if (store().getLong(PREF_BUILT_IN_SINCE, 0) == 0) {
            store().setLong(PREF_BUILT_IN_SINCE, System.currentTimeMillis());
        }
    }

    private static void setComponent(Context context, Class<?> cls, boolean enabled) {
        PackageManager pm = context.getPackageManager();
        ComponentName c = new ComponentName(context, cls);
        int want = enabled ? PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        if (pm.getComponentEnabledSetting(c) != want) {
            pm.setComponentEnabledSetting(c, want, PackageManager.DONT_KILL_APP);
        }
    }

    public static LocalStorageManager store() {
        return LocalStorageManager.getInstance();
    }

    public static DevicePolicyManager dpm(Context context) {
        return context.getSystemService(DevicePolicyManager.class);
    }

    public static ComponentName admin(Context context) {
        return new ComponentName(context.getApplicationContext(), ShelterDeviceAdminReceiver.class);
    }

    // ---- string sets stored as JSON arrays ----

    public static Set<String> getSet(String key) {
        Set<String> set = new HashSet<>();
        String raw = store().getString(key, null);
        if (raw == null || raw.isEmpty()) return set;
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) set.add(array.getString(i));
        } catch (JSONException e) {
            DebugLog.e("Broken list in " + key, e);
        }
        return set;
    }

    public static void putSet(String key, Collection<String> values) {
        JSONArray array = new JSONArray();
        for (String v : values) array.put(v);
        store().setString(key, array.toString());
    }

    public static JSONObject getObject(String key) {
        String raw = store().getString(key, null);
        if (raw == null || raw.isEmpty()) return new JSONObject();
        try {
            return new JSONObject(raw);
        } catch (JSONException e) {
            DebugLog.e("Broken data in " + key, e);
            return new JSONObject();
        }
    }

    public static void putObject(String key, JSONObject object) {
        store().setString(key, object.toString());
    }

    public static JSONArray getArray(String key) {
        String raw = store().getString(key, null);
        if (raw == null || raw.isEmpty()) return new JSONArray();
        try {
            return new JSONArray(raw);
        } catch (JSONException e) {
            DebugLog.e("Broken data in " + key, e);
            return new JSONArray();
        }
    }

    public static void putArray(String key, JSONArray array) {
        store().setString(key, array.toString());
    }

    public static String[] toArray(Collection<String> values) {
        return values.toArray(new String[0]);
    }

    public static Set<String> setOf(String[] values) {
        Set<String> set = new HashSet<>();
        if (values != null) for (String v : values) if (v != null) set.add(v);
        return set;
    }

    // ---- apps of this profile ----

    // Apps a person put into this profile: not part of the system image, updated system apps,
    // and built-in apps copied into it later (cameLater()). Shelter itself is left out.
    public static List<ApplicationInfo> userApps(Context context) {
        PackageManager pm = context.getPackageManager();
        List<ApplicationInfo> result = new ArrayList<>();
        // One list with each app's first install time in this profile (cameLater: no call per app)
        long start = Build.VERSION.SDK_INT >= 33 ? profileStart(context) : 0;
        Set<String> launchable = null;
        for (android.content.pm.PackageInfo pkg : pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES
                | PackageManager.MATCH_DISABLED_COMPONENTS)) {
            ApplicationInfo info = pkg.applicationInfo;
            if (info == null) continue;
            if (info.packageName.equals(context.getPackageName())) continue;
            if (CRITICAL.contains(info.packageName)) continue;
            if (!isInstalledForUser(info)) continue;
            boolean system = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (info.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            if (system) {
                // A built-in app counts only if the user copied it here (copiedBuiltIn())
                if (start <= 0 || !cameAfterProfile(context, pkg.firstInstallTime)) continue;
                if (launchable == null) launchable = launchablePackages(pm);
                // (An empty set means Android could not be asked: then they stay listed)
                if (!launchable.isEmpty() && !launchable.contains(info.packageName)
                        && !isFrozen(context, info.packageName)) continue;
            }
            result.add(info);
        }
        return result;
    }

    // Every app of this profile a person could see: what userApps() lists and every other app
    // with an icon (also the ones the work profile came with, and before Android 13 built-in
    // apps the user copied). Shelter itself and the apps every other app needs are left out.
    public static List<String> visibleApps(Context context) {
        Set<String> out = new java.util.LinkedHashSet<>();
        for (ApplicationInfo info : userApps(context)) out.add(info.packageName);
        for (String pkg : launchablePackages(context.getPackageManager())) {
            if (pkg.equals(context.getPackageName()) || CRITICAL.contains(pkg)) continue;
            out.add(pkg);
        }
        return new ArrayList<>(out);
    }

    // The apps of this profile with an icon to open (not frozen ones: Android hides those)
    private static Set<String> launchablePackages(PackageManager pm) {
        Set<String> pkgs = new HashSet<>();
        try {
            // Also apps switched off for a while: switching one off and on is not a new copy
            for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                    PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS)) {
                if (r.activityInfo != null) pkgs.add(r.activityInfo.packageName);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Plus: could not list the apps with an icon", e);
        }
        return pkgs;
    }

    // A built-in app (part of the phone's system, never updated) that the user copied into this
    // profile: Clock, Calculator, the phone's own camera. It came after the profile: since
    // Android 13 Android notes for each profile when an app first came into it, and the apps a
    // new work profile has came together with Shelter (seconds before it). Copying takes longer
    // than a minute after the set-up. Only apps the Work tab shows count: with an icon to open,
    // or frozen. Before Android 13 there is no time per profile, and such apps are not counted.
    public static boolean copiedBuiltIn(Context context, String pkg) {
        if (Build.VERSION.SDK_INT < 33) return false;
        try {
            PackageManager pm = context.getPackageManager();
            long first = pm.getPackageInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES).firstInstallTime;
            if (!cameAfterProfile(context, first)) return false;
            return isFrozen(context, pkg) || pm.getLaunchIntentForPackage(pkg) != null;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    // True when an app with this first install time (PackageInfo.firstInstallTime, per profile
    // since Android 13) came into this profile more than a minute after Shelter did
    public static boolean cameAfterProfile(Context context, long firstInstallTime) {
        if (Build.VERSION.SDK_INT < 33) return false;
        long start = profileStart(context);
        return start > 0 && firstInstallTime > start + COPIED_AFTER_MS;
    }

    private static final long COPIED_AFTER_MS = 60_000;

    // Since 2.1.1 userApps() also lists built-in apps the user copied (copiedBuiltIn()). One
    // copied before then was there all along: the features that act on new apps (strict start,
    // the template for new apps) must leave it alone instead of treating it as just added.
    private static final String PREF_BUILT_IN_SINCE = "plus_state_built_in_since";

    public static boolean builtInCopiedEarlier(Context context, String pkg) {
        try {
            android.content.pm.PackageInfo info = context.getPackageManager().getPackageInfo(pkg,
                    PackageManager.MATCH_UNINSTALLED_PACKAGES);
            ApplicationInfo app = info.applicationInfo;
            boolean builtIn = app != null && (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (app.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            if (!builtIn) return false;
            long since = store().getLong(PREF_BUILT_IN_SINCE, 0);
            if (since == 0) {
                // The first look of this version: what is there now came before it
                since = System.currentTimeMillis();
                store().setLong(PREF_BUILT_IN_SINCE, since);
            }
            return info.firstInstallTime < since;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }
    private static long sProfileStart = -1;

    // When Shelter itself came into this profile: when the work profile was set up
    private static long profileStart(Context context) {
        if (sProfileStart < 0) {
            try {
                sProfileStart = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).firstInstallTime;
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                sProfileStart = 0;
            }
        }
        return sProfileStart;
    }

    // Apps that come with a new work profile (updated system apps, so userApps() lists them):
    // Android Device Policy, the Play Store and the profile's set-up app. The user did not put
    // them there.
    public static final String DEVICE_POLICY = "com.google.android.apps.work.clouddpc";
    private static final Set<String> PROFILE_INFRA = new HashSet<>(java.util.Arrays.asList(
            DEVICE_POLICY, "com.android.vending", "com.android.managedprovisioning"));

    // The apps a person added to this profile, for counting them ("2 work apps", "No work apps
    // yet", the goal's "put the apps into the work profile"): userApps() without the apps that
    // come with every work profile. Features that look after every app (trackers, quarantine)
    // keep using userApps().
    public static List<ApplicationInfo> addedApps(Context context) {
        List<ApplicationInfo> result = new ArrayList<>();
        for (ApplicationInfo info : userApps(context)) {
            if (!PROFILE_INFRA.contains(info.packageName)) result.add(info);
        }
        return result;
    }

    // True for the apps that come with every work profile (see addedApps()): pages that count
    // "work apps" leave them out, so every page shows the same number as the Plus tab
    public static boolean comesWithProfile(String pkg) {
        return PROFILE_INFRA.contains(pkg);
    }

    // The rule of addedApps() for an entry of the work profile's app list as the personal side
    // gets it (the Work tab). What Shelter remembers of that list for the widget and the work
    // folders uses it, so they show the apps the Plus tab counts: also an app that came with
    // the phone, was updated and is in the work profile (Chrome, Gmail, YouTube).
    public static boolean isAdded(net.typeblog.shelter.util.ApplicationInfoWrapper app) {
        String pkg = app.getPackageName();
        if (CRITICAL.contains(pkg) || PROFILE_INFRA.contains(pkg)) return false;
        return !app.isSystem() || (app.isUpdatedSystem() && app.isInstalled())
                || (app.isCopiedBuiltIn() && app.isInstalled());
    }

    // Freezing these breaks every other app silently; Plus features never offer them
    private static final Set<String> CRITICAL = new HashSet<>(java.util.Arrays.asList(
            "com.google.android.gms", "com.google.android.gsf", "com.google.android.webview",
            "com.android.webview"));

    private static boolean isInstalledForUser(ApplicationInfo info) {
        return (info.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
    }

    public static String label(Context context, String pkg) {
        try {
            PackageManager pm = context.getPackageManager();
            return net.typeblog.shelter.util.AppLocales.label(pm,
                    pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    public static boolean isFrozen(Context context, String pkg) {
        try {
            return dpm(context).isApplicationHidden(admin(context), pkg);
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static boolean isPaused(Context context, String pkg) {
        try {
            return dpm(context).isPackageSuspended(admin(context), pkg);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    // Freeze or unfreeze in this (work) profile, counting it for the statistics.
    // Returns the packages whose state actually changed.
    public static List<String> setFrozen(Context context, Collection<String> packages, boolean frozen) {
        return setFrozen(context, packages, frozen, false);
    }

    // secret: done by an emergency feature (border or repair-shop mode, panic, the emergency
    // code): its apps_frozen / apps_unfrozen event goes only to the chosen apps, like the
    // emergency events themselves (the pair would tell every app what happened)
    public static List<String> setFrozen(Context context, Collection<String> packages, boolean frozen, boolean secret) {
        List<String> changed = new ArrayList<>();
        DevicePolicyManager dpm = dpm(context);
        ComponentName admin = admin(context);
        for (String pkg : packages) {
            if (pkg == null || pkg.equals(context.getPackageName())) continue;
            try {
                if (dpm.isApplicationHidden(admin, pkg) == frozen) continue;
                if (dpm.setApplicationHidden(admin, pkg, frozen)) changed.add(pkg);
            } catch (RuntimeException e) {
                DebugLog.e("Could not " + (frozen ? "freeze " : "unfreeze ") + pkg, e);
            }
        }
        if (!changed.isEmpty()) Stats.count(frozen ? Stats.FREEZES : Stats.UNFREEZES, changed.size());
        Api.workFrozen(changed, frozen, secret);
        return changed;
    }

    public static List<String> setPaused(Context context, Collection<String> packages, boolean paused) {
        List<String> changed = new ArrayList<>();
        if (packages.isEmpty()) return changed;
        try {
            String[] failed = dpm(context).setPackagesSuspended(admin(context), toArray(packages), paused);
            Set<String> failedSet = setOf(failed);
            for (String pkg : packages) if (!failedSet.contains(pkg)) changed.add(pkg);
        } catch (RuntimeException e) {
            DebugLog.e("Could not " + (paused ? "pause" : "resume") + " apps", e);
        }
        return changed;
    }

    // ---- alarms (work profile and main profile alike) ----

    public static PendingIntent alarmIntent(Context context, String action, String data, int code) {
        Intent intent = new Intent(context, PlusReceiver.class).setAction(action);
        if (data != null) intent.setData(android.net.Uri.parse("plus://" + action + "/" + android.net.Uri.encode(data)));
        return PendingIntent.getBroadcast(context, code, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static void setAlarm(Context context, long at, PendingIntent pi) {
        AlarmManager am = context.getSystemService(AlarmManager.class);
        if (am == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    public static void cancelAlarm(Context context, PendingIntent pi) {
        AlarmManager am = context.getSystemService(AlarmManager.class);
        if (am != null) am.cancel(pi);
    }

    // The next time a minute of the day comes round, from now
    public static long nextTimeOfDay(int minuteOfDay) {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        setTimeOfDay(cal, minuteOfDay);
        if (cal.getTimeInMillis() <= System.currentTimeMillis()) {
            // Tomorrow by the calendar, not 24 hours later (summer time); set again in case today
            // the time fell into the hour the clock skipped and was moved
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1);
            setTimeOfDay(cal, minuteOfDay);
        }
        return cal.getTimeInMillis();
    }

    // Keeps the day, sets the time of day
    public static void setTimeOfDay(java.util.Calendar cal, int minuteOfDay) {
        cal.set(java.util.Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        cal.set(java.util.Calendar.MINUTE, minuteOfDay % 60);
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
    }

    public static long startOfToday() {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
        cal.set(java.util.Calendar.MINUTE, 0);
        cal.set(java.util.Calendar.SECOND, 0);
        cal.set(java.util.Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    public static String today() {
        java.util.Calendar cal = java.util.Calendar.getInstance();
        return cal.get(java.util.Calendar.YEAR) + "-" + (cal.get(java.util.Calendar.MONTH) + 1) + "-"
                + cal.get(java.util.Calendar.DAY_OF_MONTH);
    }
}
