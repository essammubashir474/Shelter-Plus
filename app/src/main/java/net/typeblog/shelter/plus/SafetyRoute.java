package net.typeblog.shelter.plus;

import android.app.Activity;
import android.app.Application;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;

import net.typeblog.shelter.util.AuthenticationUtility;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

// The quiet way from the personal side into the work profile, for the duress code and panic apps.
//
// Shelter's usual way in (DummyActivity) is an ordinary activity of the work profile. When the work
// profile has a lock of its own and that lock is closed, Android shows the work PIN screen before
// it starts such an activity: right in front of whoever made the owner type the duress code. An
// activity marked "show when locked" is started without that screen as long as the profile's
// storage is unlocked (on the Android versions that have this rule). So the response goes to
// ui/SafetyRespondActivity, which is marked that way and shows nothing.
//
// Android only forwards an intent into the work profile if the work profile allows it (a
// cross-profile intent filter). Shelter rebuilds all of its filters from scratch whenever it starts
// in the work profile (Utility.enforceWorkProfilePolicies), which removes this one. So the work
// side adds it again: when its process starts, shortly after any of its screens closed (that is
// where the rebuild happens), on its alarms and, while the watcher runs, every few minutes.
public final class SafetyRoute {
    private SafetyRoute() {
    }

    public static final String ACTION = "net.typeblog.shelter.action.SAFETY_RESPOND";
    public static final String EXTRA_RESPONSE = "response";
    public static final String EXTRA_REASON = "reason";

    private static final long EVERY = 5 * 60_000L;

    private static volatile Context sApp = null;
    private static volatile long sAddedAt = 0;
    private static Handler sHandler = null;

    // ---- personal side ----

    // Hand the response (freeze | lock | wipe) to the work profile without anything on the
    // screen. False if the quiet way is not open: then nothing was started.
    static boolean send(Context context, String response, String reason) {
        // Signing without a key would start a new key exchange, which the other side refuses here
        if (!AuthenticationUtility.hasKey()) return false;
        Intent intent = new Intent(ACTION);
        try {
            // Throws if the work profile has not opened the way (yet); signs the request
            Utility.transferIntentToProfile(context, intent);
        } catch (RuntimeException e) {
            DebugLog.d("Safety: the quiet way into the work profile is not open");
            return false;
        }
        intent.putExtra(EXTRA_RESPONSE, response);
        intent.putExtra(EXTRA_REASON, reason);
        // Its own task, no animation: nothing to see
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not use the quiet way into the work profile", e);
            return false;
        }
    }

    // ---- work profile ----

    private static synchronized Handler handler() {
        if (sHandler == null) {
            HandlerThread thread = new HandlerThread("SafetyRoute");
            thread.start();
            sHandler = new Handler(thread.getLooper());
        }
        return sHandler;
    }

    // Runs in the background: one call to the system, which ignores a filter it has already
    private static final Runnable ADD = () -> {
        Context app = sApp;
        if (app == null) return;
        try {
            if (!Utility.isProfileOwner(app)) return;
            Plus.dpm(app).addCrossProfileIntentFilter(Plus.admin(app), new IntentFilter(ACTION),
                    DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);
            sAddedAt = SystemClock.elapsedRealtime();
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not open the quiet way into the work profile", e);
        }
    };

    // Open the way again after a moment, once Shelter's own rebuild of the filters is over.
    // Several calls in a row lead to one.
    static void ensureSoon(Context context, long delay) {
        sApp = context.getApplicationContext();
        Handler h = handler();
        h.removeCallbacks(ADD);
        h.postDelayed(ADD, Math.max(0, delay));
    }

    // The watcher's tick: now and then, in case a rebuild happened without a screen of Shelter
    static void nowAndThen(Context context) {
        if (sAddedAt != 0 && SystemClock.elapsedRealtime() - sAddedAt < EVERY) return;
        sAddedAt = SystemClock.elapsedRealtime();
        ensureSoon(context, 0);
    }

    // Once per process in the work profile (SafetyInit)
    static void onProcessStart(Application app) {
        // After a restart Shelter's boot handling rebuilds the filters as well: wait for it
        ensureSoon(app, 3000);
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityDestroyed(Activity activity) {
                // DummyActivity rebuilds the filters every time it runs
                ensureSoon(activity, 1500);
            }

            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
            }

            @Override
            public void onActivityResumed(Activity activity) {
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivityStopped(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }
        });
    }
}
