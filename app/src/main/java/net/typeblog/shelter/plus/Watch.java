package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import net.typeblog.shelter.services.AutomationService;
import net.typeblog.shelter.services.BlockVpnService;
import net.typeblog.shelter.util.DebugLog;

import java.util.HashSet;
import java.util.Set;

// What the work profile's watcher (AutomationService) does for Shelter Plus: it reports which app
// is on screen and ticks every few seconds while the screen is on, ticks the feature groups about
// once a minute otherwise, and passes installs and removals on. The exact timing is written down
// in FeatureGroup.java.
public final class Watch {
    private Watch() {
    }

    private static Set<String> sOnScreen = new HashSet<>();
    private static Set<String> sBlocked = new HashSet<>();
    private static long sLastLimitCheck = 0, sLastCalendarCheck = 0, sLastState = 0;
    // When the feature groups last had a tick (fast or slow)
    private static long sLastGroupTick = 0;

    // The slow tick of the feature groups, and how recent a tick may be for it to skip one
    public static final long SLOW_TICK = 60_000L;
    private static final long SLOW_TICK_SKIP = 55_000L;

    // Does any Plus feature need the watcher running?
    public static boolean wanted() {
        return !Plus.getSet(Quarantine.PREF_INCOGNITO).isEmpty()
                || !Plus.getSet(Quarantine.PREF_FG_NET).isEmpty()
                || !Focus.limits().isEmpty()
                || !Plus.store().getString(Focus.PREF_CAL_MODE, "").isEmpty()
                || Shake.enabled()
                || Rules.anyInWork()
                || watchesNewApps()
                || Features.wantsWatcher()
                || Features.wantsForeground();
    }

    // The titles of the settings behind wanted(), for the watcher's notification: keep the two
    // in step
    public static java.util.List<Integer> reasons() {
        java.util.Set<Integer> r = new java.util.LinkedHashSet<>();
        if (Plus.store().getBoolean(Quarantine.PREF_STRICT, false)) r.add(net.typeblog.shelter.R.string.quarantine_strict);
        if (!Plus.getSet(Quarantine.PREF_DENIED_GROUPS).isEmpty()) r.add(net.typeblog.shelter.R.string.quarantine_switches);
        if (!Plus.getSet(Quarantine.PREF_INCOGNITO).isEmpty()) r.add(net.typeblog.shelter.R.string.watch_reason_incognito);
        if (!Plus.getSet(Quarantine.PREF_FG_NET).isEmpty()) r.add(net.typeblog.shelter.R.string.quarantine_fg_net_short);
        if (!Focus.limits().isEmpty()) r.add(net.typeblog.shelter.R.string.focus_limits);
        if (!Plus.store().getString(Focus.PREF_CAL_MODE, "").isEmpty()) r.add(net.typeblog.shelter.R.string.focus_calendar);
        if (Shake.enabled()) r.add(net.typeblog.shelter.R.string.look_shake);
        if (Rules.anyInWork()) r.add(net.typeblog.shelter.R.string.rules_title);
        Features.watcherReasons(r);
        return new java.util.ArrayList<>(r);
    }

    // "Strict start" or a profile-wide permission switch: new apps must be handled the moment
    // they are installed, before they are first opened
    public static boolean watchesNewApps() {
        return Plus.store().getBoolean(Quarantine.PREF_STRICT, false)
                || !Plus.getSet(Quarantine.PREF_DENIED_GROUPS).isEmpty();
    }

    // A work app was installed (called by the watcher service)
    public static void onPackageAdded(Context context) {
        if (!watchesNewApps()) return;
        try {
            Quarantine.handleNewApps(context);
        } catch (RuntimeException e) {
            DebugLog.e("Plus: could not handle a new app", e);
        }
    }

    // Does any Plus feature need to know which app is on screen?
    public static boolean wantsForeground() {
        return !Plus.getSet(Quarantine.PREF_INCOGNITO).isEmpty()
                || !Plus.getSet(Quarantine.PREF_FG_NET).isEmpty()
                || !Focus.limits().isEmpty()
                || !Plus.store().getString(Focus.PREF_CAL_MODE, "").isEmpty()
                || Features.wantsForeground();
    }

    // Does any feature group want the slow tick? (Then the watcher keeps one going.)
    public static boolean groupsWantTicks() {
        return Features.wantsWatcher() || Features.wantsForeground();
    }

    // ...also while the screen is off?
    public static boolean ticksWhileScreenOff() {
        return Features.wantsTicksWhileScreenOff();
    }

    public static void sync(Context context) {
        AutomationService.sync(context);
    }

    public static Set<String> onScreen() {
        return new HashSet<>(sOnScreen);
    }

    public static void onAppLeft(Context context, String pkg) {
        Quarantine.onAppLeft(context, pkg);
        Features.onAppLeft(context, pkg);
    }

    public static void onScreenChanged(Context context, Set<String> onScreen) {
        sOnScreen = new HashSet<>(onScreen);
        Set<String> blocked = Quarantine.backgroundBlocked(sOnScreen);
        if (!blocked.equals(sBlocked)) {
            sBlocked = blocked;
            BlockVpnService.apply(context);
        }
        Features.onScreenChanged(context, sOnScreen);
    }

    public static Set<String> currentlyBlocked() {
        Set<String> set = Quarantine.backgroundBlocked(sOnScreen);
        set.addAll(NetSchedule.blockedNow());
        return set;
    }

    // The fast look (every few seconds while the screen is on)
    public static void tick(Context context) {
        long now = System.currentTimeMillis();
        if (now - sLastLimitCheck > 30_000L) {
            sLastLimitCheck = now;
            Focus.checkLimits(context);
        }
        if (now - sLastCalendarCheck > 60_000L) {
            sLastCalendarCheck = now;
            Focus.checkCalendar(context);
        }
        sLastGroupTick = now;
        Features.onTick(context, now);
        // The work notification listener may have gone deaf (at most every 30 minutes)
        WorkNotificationService.rebindIfDeafNowAndThen(context);
        // Keep the widget in the personal profile roughly up to date
        if (now - sLastState > 5 * 60_000L && Link.available()) {
            sLastState = now;
            Link.stateChanged(context);
        }
    }

    // About once a minute while the watcher runs: the feature groups that want the watcher get a
    // tick, unless the fast look gave them one a moment ago (no usage access, nobody watching the
    // foreground, or the screen is off). Shelter's own features keep their timing.
    public static void slowTick(Context context) {
        long now = System.currentTimeMillis();
        // The clock may have been set back: then tick
        if (now - sLastGroupTick < SLOW_TICK_SKIP && now >= sLastGroupTick) return;
        sLastGroupTick = now;
        Features.onSlowTick(context, now);
        WorkNotificationService.rebindIfDeafNowAndThen(context);
    }

    // How long the watcher waits before it looks whether a slow tick is due: about a minute
    // after the last tick of either kind
    public static long slowTickDelay() {
        long since = System.currentTimeMillis() - sLastGroupTick;
        if (since < 0 || since >= SLOW_TICK) return SLOW_TICK;
        return Math.max(5_000L, SLOW_TICK - since);
    }

    // ---- installs and removals ----

    // The apps installed in this profile (frozen ones too) as the watcher knows them. Android
    // announces unfreezing as "added" and freezing as "removed": comparing with this tells a real
    // install from an app coming back. Main thread only. null while it is being read.
    private static Set<String> sInstalled = null;
    private static int sInstalledGeneration = 0;

    // The watcher started: learn which apps are installed, on a thread of its own (the list can
    // be long), so that the next "added" can be told apart from an unfreeze
    public static void startPackageWatch(Context context) {
        final Context app = context.getApplicationContext();
        final int generation = ++sInstalledGeneration;
        sInstalled = null;
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Set<String> installed = new HashSet<>();
            try {
                for (ApplicationInfo info : app.getPackageManager()
                        .getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
                    if ((info.flags & ApplicationInfo.FLAG_INSTALLED) != 0) installed.add(info.packageName);
                }
            } catch (RuntimeException e) {
                DebugLog.e("Plus: could not list the installed apps", e);
                return;
            }
            main.post(() -> {
                if (generation == sInstalledGeneration) sInstalled = installed;
            });
        }, "Shelter installed apps").start();
    }

    // The watcher stopped
    public static void stopPackageWatch() {
        sInstalledGeneration++;
        sInstalled = null;
    }

    // Installed recently? Only used while the list above is still being read.
    private static boolean freshInstall(Context context, String pkg) {
        try {
            return System.currentTimeMillis() - context.getPackageManager()
                    .getPackageInfo(pkg, 0).firstInstallTime < 5 * 60_000L;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // Still installed for this profile (an app that was only frozen)?
    private static boolean stillInstalled(Context context, String pkg) {
        try {
            ApplicationInfo info = context.getPackageManager()
                    .getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return (info.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // The watcher's package receiver (ACTION_PACKAGE_ADDED / ACTION_PACKAGE_REMOVED), after
    // Shelter's own handling: tells the feature groups about real installs, updates and removals
    public static void onPackageBroadcast(Context context, Intent intent) {
        try {
            String action = intent.getAction();
            String pkg = intent.getData() == null ? null : intent.getData().getSchemeSpecificPart();
            if (action == null || pkg == null || pkg.isEmpty()) return;
            if (context.getPackageName().equals(pkg)) return;
            boolean replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false);
            if (Intent.ACTION_PACKAGE_ADDED.equals(action)) {
                boolean known = sInstalled != null ? sInstalled.contains(pkg) : !freshInstall(context, pkg);
                if (sInstalled != null) sInstalled.add(pkg);
                if (replacing) {
                    Features.onPackageAdded(context, pkg, true);
                } else if (!known) {
                    Features.onPackageAdded(context, pkg, false);
                }
                // Otherwise an app was unfrozen: nothing new
            } else if (Intent.ACTION_PACKAGE_REMOVED.equals(action)) {
                // An update removes the old version first; "added" follows
                if (replacing) return;
                // Freezing an app is announced as "removed" too
                if (stillInstalled(context, pkg)) return;
                if (sInstalled != null) sInstalled.remove(pkg);
                Features.onPackageRemoved(context, pkg);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Plus: could not pass an install or removal on", e);
        }
    }
}
