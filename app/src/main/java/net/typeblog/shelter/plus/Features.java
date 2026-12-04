package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;

import java.util.Set;

// The feature groups of Shelter Plus 2.1 and later, each in its own class so they can grow side
// by side. Shelter's core (PlusCommands, Api, Watch, PlusReceiver) asks every group in turn.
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
    };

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

    static boolean isDangerous(String method) {
        for (FeatureGroup g : GROUPS) if (g.dangerousCommands().contains(method)) return true;
        return false;
    }

    static boolean wakesApps(String method) {
        for (FeatureGroup g : GROUPS) if (g.wakingCommands().contains(method)) return true;
        return false;
    }

    static boolean wantsWatcher() {
        for (FeatureGroup g : GROUPS) if (g.wantsWatcher()) return true;
        return false;
    }

    static void onTick(Context context, long now) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.onTick(context, now);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + g.getClass().getSimpleName() + " tick failed", e);
            }
        }
    }

    static void onScreenChanged(Context context, Set<String> onScreen) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.onScreenChanged(context, onScreen);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + g.getClass().getSimpleName() + " screen change failed", e);
            }
        }
    }

    static void onAppLeft(Context context, String pkg) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.onAppLeft(context, pkg);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + g.getClass().getSimpleName() + " app-left failed", e);
            }
        }
    }

    static void onReschedule(Context context) {
        for (FeatureGroup g : GROUPS) {
            try {
                g.onReschedule(context);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + g.getClass().getSimpleName() + " reschedule failed", e);
            }
        }
    }

    static boolean onAlarm(Context context, String action, Intent intent) {
        for (FeatureGroup g : GROUPS) {
            try {
                if (g.onAlarm(context, action, intent)) return true;
            } catch (RuntimeException e) {
                DebugLog.e("Plus: " + g.getClass().getSimpleName() + " alarm failed", e);
                return true;
            }
        }
        return false;
    }
}
