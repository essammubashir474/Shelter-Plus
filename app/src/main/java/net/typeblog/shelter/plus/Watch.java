package net.typeblog.shelter.plus;

import android.content.Context;

import net.typeblog.shelter.services.AutomationService;
import net.typeblog.shelter.services.BlockVpnService;

import java.util.HashSet;
import java.util.Set;

// What the work profile's watcher (AutomationService) does for Shelter Plus: it reports which app
// is on screen and ticks every few seconds while the screen is on.
public final class Watch {
    private Watch() {
    }

    private static Set<String> sOnScreen = new HashSet<>();
    private static Set<String> sBlocked = new HashSet<>();
    private static long sLastLimitCheck = 0, sLastCalendarCheck = 0, sLastState = 0;

    // Does any Plus feature need the watcher running?
    public static boolean wanted() {
        return !Plus.getSet(Quarantine.PREF_INCOGNITO).isEmpty()
                || !Plus.getSet(Quarantine.PREF_FG_NET).isEmpty()
                || !Focus.limits().isEmpty()
                || !Plus.store().getString(Focus.PREF_CAL_MODE, "").isEmpty()
                || Shake.enabled()
                || Rules.anyInWork()
                || watchesNewApps()
                || Features.wantsWatcher();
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
            net.typeblog.shelter.util.DebugLog.e("Plus: could not handle a new app", e);
        }
    }

    // Does any Plus feature need to know which app is on screen?
    public static boolean wantsForeground() {
        return !Plus.getSet(Quarantine.PREF_INCOGNITO).isEmpty()
                || !Plus.getSet(Quarantine.PREF_FG_NET).isEmpty()
                || !Focus.limits().isEmpty()
                || !Plus.store().getString(Focus.PREF_CAL_MODE, "").isEmpty();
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
        Features.onTick(context, now);
        // Keep the widget in the personal profile roughly up to date
        if (now - sLastState > 5 * 60_000L && Link.available()) {
            sLastState = now;
            Link.stateChanged(context);
        }
    }
}
