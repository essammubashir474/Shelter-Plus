package net.typeblog.shelter.util;

import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.RequiresApi;

import net.typeblog.shelter.R;

// Asks for the fingerprint, face or screen lock of the phone before Shelter shows its contents
// or opens a work app. This is the phone's own check; Shelter never sees or stores anything.
public class AppLock {
    public static final String PREF_LOCK_SHELTER = "lock_shelter";
    public static final String PREF_LOCK_LAUNCH = "lock_launch";

    // After a successful check, do not ask again for this long
    private static final long GRACE_PERIOD = 60 * 1000;
    private static volatile long sLastUnlock = 0;

    public static boolean isShelterLocked() {
        return LocalStorageManager.getInstance().getBoolean(PREF_LOCK_SHELTER, false);
    }

    public static boolean isLaunchLocked() {
        return LocalStorageManager.getInstance().getBoolean(PREF_LOCK_LAUNCH, false);
    }

    // The owner is here without a check, for example right after they set up the work profile
    // (Android's own screens take over a minute; asking then, twice, only got in the way)
    public static void ownerPresent() {
        sLastUnlock = SystemClock.elapsedRealtime();
    }

    // On the elapsed clock: setting the phone's date back must not skip the lock
    public static boolean recentlyUnlocked() {
        return sLastUnlock > 0 && SystemClock.elapsedRealtime() - sLastUnlock < GRACE_PERIOD;
    }

    // ---- asking again when Shelter comes back ----
    // The main screen asks once, when it opens; back from the home screen or the recent apps,
    // even an hour later, Shelter showed everything without asking. Now, while the lock is on,
    // Shelter closes its own screens when none of them was in front for the grace period, or
    // when the phone's screen goes off: the next opening is a new main screen, which asks
    // (MainActivity.init()). Closed screens take their dialogs and menus with them, and while the
    // lock is on Shelter's windows stay out of screenshots and of the recent apps' pictures. Not
    // while a system screen Shelter opened itself is up (a permission, a file picker): its answer
    // must find Shelter's screen still there.

    // Shelter's screens in front: the guarded ones and the set-up wizard
    private static int sShown = 0;
    // When the last of them left (elapsed time); 0 while one is shown
    private static long sAwaySince = 0;
    private static final android.os.Handler sHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final Runnable sCloseAway = AppLock::closeIfAway;
    private static final java.util.Set<Activity> sGuarded =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    public static void install(Application app) {
        try {
            androidx.core.content.ContextCompat.registerReceiver(app, new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context context, android.content.Intent intent) {
                    // The phone was put away: close at once (once Shelter's screens have stopped)
                    sHandler.removeCallbacks(sCloseAway);
                    sHandler.post(sCloseAway);
                }
            }, new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_OFF),
                    androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        } catch (RuntimeException e) {
            DebugLog.e("App lock: could not watch the screen going off", e);
        }
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
                if (!guarded(activity)) return;
                sGuarded.add(activity);
                secure(activity);
            }

            @Override
            public void onActivityStarted(Activity activity) {
                if (!counted(activity)) return;
                if (sShown++ == 0) {
                    sHandler.removeCallbacks(sCloseAway);
                    // Back after the grace period without the close having run (the process was
                    // held still meanwhile): the same, now
                    long away = sAwaySince == 0 ? 0 : SystemClock.elapsedRealtime() - sAwaySince;
                    sAwaySince = 0;
                    if (away > GRACE_PERIOD && dueToClose()) sHandler.post(sCloseAway);
                }
                if (guarded(activity)) secure(activity);
            }

            @Override
            public void onActivityStopped(Activity activity) {
                if (!counted(activity)) return;
                if (--sShown <= 0) {
                    sShown = 0;
                    sAwaySince = SystemClock.elapsedRealtime();
                    sHandler.removeCallbacks(sCloseAway);
                    sHandler.postDelayed(sCloseAway, GRACE_PERIOD);
                }
            }

            @Override
            public void onActivityResumed(Activity activity) {
            }

            @Override
            public void onActivityPaused(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
                sGuarded.remove(activity);
            }
        });
    }

    // The screens that show what Shelter holds: the main screen and the settings pages
    private static boolean guarded(Activity activity) {
        return activity instanceof net.typeblog.shelter.ui.MainActivity
                || activity instanceof net.typeblog.shelter.ui.SettingsActivity;
    }

    // The screens whose time in front is not time away
    private static boolean counted(Activity activity) {
        return guarded(activity) || activity instanceof net.typeblog.shelter.ui.SetupWizardActivity;
    }

    private static boolean dueToClose() {
        return isShelterLocked() && LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_HAS_SETUP)
                && !sGuarded.isEmpty();
    }

    // While the lock is on: no screenshots, no picture in the recent apps
    private static void secure(Activity activity) {
        if (isShelterLocked()) activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    private static void closeIfAway() {
        if (!dueToClose()) return;
        boolean screenOff = false;
        try {
            android.os.PowerManager power = (android.os.PowerManager) sAnyContext().getSystemService(Context.POWER_SERVICE);
            screenOff = power != null && !power.isInteractive();
        } catch (RuntimeException e) {
            // Treat as on
        }
        // Still in front (and the screen on): nothing to do
        if (sShown > 0 && !screenOff) return;
        // A system screen Shelter opened is up: its answer must find Shelter's screen. Look again
        // later (the operation runs out after a few minutes by itself)
        if (net.typeblog.shelter.ui.MainActivity.isOperationInProgress()) {
            sHandler.removeCallbacks(sCloseAway);
            sHandler.postDelayed(sCloseAway, GRACE_PERIOD);
            return;
        }
        // With the screen off a shown screen stops a moment later; close once it has
        if (sShown > 0) {
            sHandler.removeCallbacks(sCloseAway);
            sHandler.postDelayed(sCloseAway, 1000);
            return;
        }
        DebugLog.d("App lock: Shelter was away, closing its screens (the next opening asks)");
        sLastUnlock = 0;
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (!a.isFinishing()) a.finish();
        }
    }

    private static Context sAnyContext() {
        for (Activity a : sGuarded) return a.getApplicationContext();
        throw new IllegalStateException("no screen");
    }

    // Without a screen lock there is nothing to check against
    public static boolean isAvailable(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false;
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return keyguard != null && keyguard.isDeviceSecure();
    }

    // Runs onSuccess after the user has proven who they are (or right away if the check is not
    // possible on this phone any more, e.g. the screen lock was removed), onFailure otherwise
    public static void authenticate(Activity activity, String title, Runnable onSuccess, Runnable onFailure) {
        // (isAvailable() is false before Android 9 as well; said here again so that lint sees it)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !isAvailable(activity)) {
            onSuccess.run();
            return;
        }
        prompt(activity, title, onSuccess, onFailure);
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private static void prompt(Activity activity, String title, Runnable onSuccess, Runnable onFailure) {
        try {
            BiometricPrompt.Builder builder = new BiometricPrompt.Builder(activity)
                    .setTitle(title)
                    .setSubtitle(activity.getString(R.string.app_lock_subtitle));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
                        | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setDeviceCredentialAllowed(true);
            } else {
                builder.setNegativeButton(activity.getString(android.R.string.cancel),
                        activity.getMainExecutor(), (dialog, which) -> onFailure.run());
            }

            builder.build().authenticate(new CancellationSignal(), activity.getMainExecutor(),
                    new BiometricPrompt.AuthenticationCallback() {
                        // Fingerprints or faces not recognised in this attempt (Shelter Plus,
                        // intruder alert). A wrong PIN typed here is reported by Android itself
                        // as a failed unlock, which the work profile notes.
                        private int mFailures = 0;

                        @Override
                        public void onAuthenticationFailed() {
                            mFailures++;
                        }

                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            sLastUnlock = SystemClock.elapsedRealtime();
                            // The owner: a wet finger before does not count, and they hear about
                            // what happened meanwhile
                            net.typeblog.shelter.plus.SafetyMain.onOwner(activity);
                            onSuccess.run();
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, CharSequence errString) {
                            DebugLog.d("App lock: not unlocked (" + errorCode + ": " + errString + ")");
                            // Gave up after wrong fingerprints, or locked out for too many
                            boolean lockout = errorCode == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT
                                    || errorCode == BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT;
                            if (mFailures > 0 || lockout) {
                                net.typeblog.shelter.plus.SafetyMain.recordIntruder(activity, "lock", Math.max(1, mFailures));
                            }
                            onFailure.run();
                        }
                    });
        } catch (RuntimeException e) {
            // Never lock the user out of their own app because the prompt could not be shown
            DebugLog.e("App lock: could not show the prompt", e);
            onSuccess.run();
        }
    }
}
