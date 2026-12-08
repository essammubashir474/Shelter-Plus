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

    public static boolean recentlyUnlocked() {
        return System.currentTimeMillis() - sLastUnlock < GRACE_PERIOD;
    }

    // ---- asking again when Shelter comes back ----
    // The main screen asked once per screen: back from the home screen or the recent apps, even
    // an hour later, Shelter showed everything without asking. Now Shelter asks again when none
    // of its screens was in front for longer than the grace period, or the phone's screen went
    // off meanwhile. Until the check passes, every screen of Shelter stays covered: also one
    // opened on top of it meanwhile, or rebuilt (dark mode, a fold). While the lock is on, its
    // windows are kept out of screenshots and of the pictures in the recent apps. It does not ask
    // after a system screen Shelter opened itself a moment before (a permission, a file picker),
    // nor for a rotation, and it asks only on a screen that is really in front (not one that only
    // shows behind a work app being opened).

    // Shelter's screens in front: the guarded ones and the set-up wizard (which never asks)
    private static int sShown = 0;
    // When the last of them left (elapsed time); 1 until one was shown, so that a page opened
    // from outside (a notification, a tile) in a new process asks too; 0 while one is shown
    private static long sAwaySince = 1;
    private static boolean sScreenOffWhileAway = false;
    private static boolean sAwayForOperation = false;
    // The check is due: guarded screens stay covered until it passes
    private static boolean sLocked = false;
    // The prompt showing now: each authenticate() gets a new number, older answers are ignored
    private static int sPromptSeq = 0;
    private static boolean sPrompting = false;
    private static Activity sResumed = null;
    private static final java.util.Set<Activity> sGuarded =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    public static void install(Application app) {
        try {
            androidx.core.content.ContextCompat.registerReceiver(app, new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context context, android.content.Intent intent) {
                    // Shelter's screens stop with the screen: the next time they show is a return
                    sScreenOffWhileAway = true;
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
                    long away = sAwaySince == 0 ? 0 : SystemClock.elapsedRealtime() - sAwaySince;
                    boolean screenOff = sScreenOffWhileAway;
                    boolean forOperation = sAwayForOperation;
                    sAwaySince = 0;
                    sScreenOffWhileAway = false;
                    sAwayForOperation = false;
                    if (isShelterLocked() && hasSetup() && !recentlyUnlocked()
                            && (screenOff || (away > GRACE_PERIOD && !forOperation))
                            && !net.typeblog.shelter.ui.MainActivity.asksItself(activity)) {
                        DebugLog.d("App lock: Shelter was away, asking again");
                        sLocked = true;
                    }
                }
                if (!guarded(activity)) return;
                secure(activity);
                if (sLocked) cover(activity);
            }

            @Override
            public void onActivityResumed(Activity activity) {
                if (!guarded(activity)) return;
                sResumed = activity;
                if (sLocked) {
                    cover(activity);
                    if (!sPrompting) ask(activity);
                }
            }

            @Override
            public void onActivityPaused(Activity activity) {
                if (sResumed == activity) sResumed = null;
            }

            @Override
            public void onActivityStopped(Activity activity) {
                if (!counted(activity)) return;
                if (--sShown <= 0) {
                    sShown = 0;
                    sAwaySince = SystemClock.elapsedRealtime();
                    // Left for a system screen Shelter opened a moment ago: coming back from it
                    // is not a return (unless the screen goes off meanwhile)
                    sAwayForOperation = net.typeblog.shelter.ui.MainActivity.operationStartedWithin(30_000);
                }
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
                sGuarded.remove(activity);
                if (sResumed == activity) sResumed = null;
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

    private static boolean hasSetup() {
        return LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_HAS_SETUP);
    }

    // While the lock is on: no screenshots, no picture in the recent apps
    private static void secure(Activity activity) {
        if (isShelterLocked()) activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    // The content goes; the window stays (Android makes the window itself visible again on its own)
    private static void cover(Activity activity) {
        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        View content = activity.findViewById(android.R.id.content);
        if (content != null) content.setVisibility(View.INVISIBLE);
    }

    private static void uncover(Activity activity) {
        View content = activity.findViewById(android.R.id.content);
        if (content != null) content.setVisibility(View.VISIBLE);
    }

    private static void ask(Activity activity) {
        authenticate(activity, activity.getString(R.string.app_lock_title), () -> {
            // unlocked() shows every screen again
        }, () -> {
            if (activity.isFinishing() || activity.isDestroyed()) {
                // Rebuilt meanwhile: ask on the screen that replaced it
                Activity now = sResumed;
                if (sLocked && now != null && now != activity && !sPrompting) ask(now);
                return;
            }
            // Another screen came over it (the prompt was cancelled): asked again when it is back
            if (sResumed != activity) return;
            closeAll(activity);
        });
    }

    // Nobody passed: every screen of Shelter closes (the decoy calculator opens instead if set)
    private static void closeAll(Activity activity) {
        if (LocalStorageManager.getInstance().getBoolean(net.typeblog.shelter.ui.LookPage.PREF_DECOY, false)) {
            activity.startActivity(new android.content.Intent(activity, net.typeblog.shelter.ui.CalculatorActivity.class));
        }
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (!a.isFinishing()) a.finish();
        }
    }

    // A check passed (any of them): every covered screen shows again
    private static void unlocked() {
        sLocked = false;
        for (Activity a : new java.util.ArrayList<>(sGuarded)) uncover(a);
    }

    // Without a screen lock there is nothing to check against
    public static boolean isAvailable(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false;
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return keyguard != null && keyguard.isDeviceSecure();
    }

    // Runs onSuccess after the user has proven who they are (or right away if the check is not
    // possible on this phone any more, e.g. the screen lock was removed), onFailure otherwise.
    // When a newer check replaces this one before it ends, this one's onFailure does not run.
    public static void authenticate(Activity activity, String title, Runnable onSuccess, Runnable onFailure) {
        // (isAvailable() is false before Android 9 as well; said here again so that lint sees it)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !isAvailable(activity)) {
            unlocked();
            onSuccess.run();
            return;
        }
        final int id = ++sPromptSeq;
        sPrompting = true;
        prompt(activity, title, () -> {
            if (id == sPromptSeq) sPrompting = false;
            unlocked();
            onSuccess.run();
        }, () -> {
            if (id != sPromptSeq) return;
            sPrompting = false;
            onFailure.run();
        });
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
                            sLastUnlock = System.currentTimeMillis();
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
