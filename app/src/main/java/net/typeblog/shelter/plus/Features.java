package net.typeblog.shelter.plus;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import net.typeblog.shelter.util.DebugLog;

import java.util.HashSet;
import java.util.Set;

// The feature groups of Shelter Plus 2.1 and later, each in its own class so they can grow side
// by side. Shelter's core (PlusCommands, Api, Watch, PlusReceiver, Link, ...) asks every group in
// turn. What each hook means, and when it is called, is written down in FeatureGroup.java.
public final class Features {
    private Features() {
    }

    static final FeatureGroup[] GROUPS = {
            new FeatLock(),       // locking and unlocking the profile
            new FeatSafety(),     // when someone else holds your phone
            new FeatExposure(),   // who can see into the profile
            new FeatNotify(),     // notifications and calls
            new FeatNet(),        // network
            new FeatAppCare(),    // apps, updates and battery
            new FeatLife(),       // contacts, files, two numbers, families
            new FeatAuto(),       // automation, home screen, power users
            new FeatGuide(),      // regions, set-up and trust
            new FeatKeyboard(),   // Samsung Keyboard: its clipboard lists of the two profiles
    };

    private static String name(FeatureGroup g) {
        return g.getClass().getSimpleName();
    }

    // ---- commands ----

    static Bundle handleWork(Context context, String method, Bundle args) {
        for (FeatureGroup g : GROUPS) {
            Bundle r = g.handleWork(context, method, args);
            if (r != null) return r;
        }
        return null;
    }

    public static Bundle handleMain(Context context, String method, Bundle args) {
        for (FeatureGroup g : GROUPS) {
            Bundle r = g.handleMain(context, method, args);
            if (r != null) return r;
        }
        return null;
    }

    // Does any group find this request dangerous? A group that fails to answer counts as "yes".
    static boolean isDangerous(String method, Bundle args) {
        Bundle a = args == null ? new Bundle() : args;
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.isDangerous(method, a)) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " could not tell whether " + method + " is dangerous", e);
                return true;
            }
        }
        return false;
    }

    // Does any group say this request wakes work apps? A group that fails to answer counts as "yes".
    static boolean wakesApps(String method, Bundle args) {
        Bundle a = args == null ? new Bundle() : args;
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.wakesApps(method, a)) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " could not tell whether " + method + " wakes apps", e);
                return true;
            }
        }
        return false;
    }

    // Personal side: may only the owner send this command while a kids mode is on (a group's
    // kidsOwnerCommands)? A group that fails to answer counts as "yes": the owner is then asked.
    public static boolean isKidsOwnerCommand(String method) {
        if (method == null) return false;
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.kidsOwnerCommands().contains(method)) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " kids owner commands failed", e);
                return true;
            }
        }
        return false;
    }

    // Argument names every group wants kept as text
    static Set<String> textArgs() {
        Set<String> all = new HashSet<>();
        for (FeatureGroup g : GROUPS) {
            try {
                all.addAll(g.textArgs());
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " text arguments failed", e);
            }
        }
        return all;
    }

    // Personal side: is this a command CommandActivity should run on a thread of its own?
    public static boolean isSlowCommand(String method) {
        if (method == null) return false;
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.slowCommands().contains(method)) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " slow commands failed", e);
            }
        }
        return false;
    }

    // ---- the work profile's watcher ----

    static boolean wantsWatcher() {
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.wantsWatcher()) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " wantsWatcher failed", e);
            }
        }
        return false;
    }

    // The titles of the settings behind wantsWatcher() and wantsForeground()
    static void watcherReasons(java.util.Set<Integer> titles) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.watcherReasons(titles);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " watcherReasons failed", e);
            }
        }
    }

    static boolean wantsForeground() {
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.wantsForeground()) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " wantsForeground failed", e);
            }
        }
        return false;
    }

    static boolean wantsTicksWhileScreenOff() {
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.wantsTicksWhileScreenOff()) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " wantsTicksWhileScreenOff failed", e);
            }
        }
        return false;
    }

    // The fast look (every few seconds): every group
    static void onTick(Context context, long now) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.onTick(context, now);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " tick failed", e);
            }
        }
    }

    // The slow tick (about once a minute): only the groups that asked for the watcher
    static void onSlowTick(Context context, long now) {
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.wantsWatcher() || g.wantsForeground()) g.onTick(context, now);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " slow tick failed", e);
            }
        }
    }

    static void onScreenChanged(Context context, Set<String> onScreen) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.onScreenChanged(context, onScreen);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " screen change failed", e);
            }
        }
    }

    static void onAppLeft(Context context, String pkg) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.onAppLeft(context, pkg);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " app-left failed", e);
            }
        }
    }

    static void onPackageAdded(Context context, String pkg, boolean replacing) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.onPackageAdded(context, pkg, replacing);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " could not handle the new app " + pkg, e);
            }
        }
    }

    static void onPackageRemoved(Context context, String pkg) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.onPackageRemoved(context, pkg);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " could not handle the removed app " + pkg, e);
            }
        }
    }

    // The groups' settings for single apps of this side (FeatureGroup.appSettings)
    static Set<String> appSettings(Context context) {
        Set<String> out = new HashSet<>();
        for (FeatureGroup g : GROUPS) {
            try {
                out.addAll(g.appSettings(context));
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " could not name its settings for single apps", e);
            }
        }
        return out;
    }

    // ---- alarms and starts ----

    static void onReschedule(Context context) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.onReschedule(context);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " reschedule failed", e);
            }
        }
    }

    static boolean onAlarm(Context context, String action, Intent intent) {
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.onAlarm(context, action, intent)) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " alarm failed", e);
                return true;
            }
        }
        return false;
    }

    // Is this a PlusReceiver action whose onAlarm runs on a thread of its own?
    static boolean isAsyncAlarm(String action) {
        if (action == null) return false;
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.asyncAlarms().contains(action)) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " async alarms failed", e);
            }
        }
        return false;
    }

    // Called once per process by ShelterApplication, once the profile's storage is unlocked
    public static void onProcessStart(Context context) {
        // Shelter's own: once, forget the settings of apps uninstalled before it listened (in the
        // background; returns at once when that is done)
        try {
            AppLeftovers.sweepSoon(context);
        } catch (RuntimeException e) {
            DebugLog.e("Plus: could not look for settings of uninstalled apps", e);
        }
        // Once: refusals strict start made before they stopped counting as a rule's
        try {
            Quarantine.keepOldStrictRefusals(context);
        } catch (RuntimeException e) {
            DebugLog.e("Plus: could not keep strict start's refusals", e);
        }
        for (FeatureGroup g : GROUPS) {
            try {
                g.onProcessStart(context);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " process start failed", e);
            }
        }
    }

    // ---- the work profile's policies ----

    // Set while the groups are putting their policies back on this thread: if one of them makes
    // Shelter enforce its policies again, the groups are not asked a second time (no endless loop)
    private static final ThreadLocal<Boolean> sEnforcing = new ThreadLocal<>();

    public static void onPoliciesEnforced(Context context) {
        if (Boolean.TRUE.equals(sEnforcing.get())) return;
        sEnforcing.set(true);
        try {
            for (FeatureGroup g : GROUPS) {
                try {
                    g.onPoliciesEnforced(context);
                } catch (RuntimeException e) {
                    DebugLog.e("Plus: " + name(g) + " could not put its policies back", e);
                }
            }
        } finally {
            sEnforcing.remove();
        }
    }

    // ---- the link from the work profile ----

    // Personal side: a kind the core does not know. True if a group took it.
    static boolean onLinkEvent(Context context, String kind, Bundle data) {
        Bundle d = data == null ? new Bundle() : data;
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.handleLinkEvent(context, kind, d)) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " could not handle the link event " + kind, e);
            }
        }
        return false;
    }

    // ---- work notifications ----

    // True if a group took the notification over
    static boolean onNotificationPosted(Context context, StatusBarNotification sbn,
                                        NotificationListenerService service) {
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.onNotificationPosted(context, sbn, service)) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " could not handle a notification", e);
            }
        }
        return false;
    }

    static void onNotificationRemoved(Context context, StatusBarNotification sbn,
                                      NotificationListenerService service) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.onNotificationRemoved(context, sbn, service);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " could not handle a removed notification", e);
            }
        }
    }

    // ---- Shelter's main screen ----

    private static final long MAIN_OPENED_EVERY = 60_000L;
    private static long sLastMainOpened = -1;

    // Personal side, main thread: at most once a minute
    public static void onMainOpened(Activity activity) {
        long now = SystemClock.elapsedRealtime();
        if (sLastMainOpened >= 0 && now - sLastMainOpened < MAIN_OPENED_EVERY) return;
        sLastMainOpened = now;
        for (FeatureGroup g : GROUPS) {
            try {
                g.onMainOpened(activity);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + name(g) + " could not handle the main screen opening", e);
            }
        }
    }
}
