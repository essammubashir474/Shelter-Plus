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
    // The main screen asked once per screen: back from the home screen or the recent apps,
    // even an hour later, Shelter showed everything without asking. Now, when none of Shelter's
    // screens was on view for longer than the grace period, the screen that comes back is
    // covered and asks first. Not after a system screen Shelter opened itself (a permission, a
    // file picker: MainActivity.isOperationInProgress()), and not for a rotation.
    private static int sShown = 0;
    // When the last of Shelter's screens left the view (elapsed time); 1 until one was shown, so
    // a page opened from outside (a notification, a tile) in a new process asks too
    private static long sAwaySince = 1;
    private static boolean sPrompting = false;

    public static void install(Application app) {
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(Activity activity) {
                if (!guarded(activity)) return;
                sShown++;
                if (sShown != 1) return;
                long away = sAwaySince == 0 ? 0 : SystemClock.elapsedRealtime() - sAwaySince;
                sAwaySince = 0;
                if (away > GRACE_PERIOD && isShelterLocked() && !recentlyUnlocked() && !sPrompting
                        && !net.typeblog.shelter.ui.MainActivity.isOperationInProgress()
                        && !net.typeblog.shelter.ui.MainActivity.asksItself(activity)) {
                    relock(activity);
                }
            }

            @Override
            public void onActivityStopped(Activity activity) {
                if (!guarded(activity)) return;
                if (--sShown <= 0) {
                    sShown = 0;
                    sAwaySince = SystemClock.elapsedRealtime();
                }
            }

            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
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
            }
        });
    }

    // The screens that show what Shelter holds: the main screen and the settings pages
    private static boolean guarded(Activity activity) {
        return activity instanceof net.typeblog.shelter.ui.MainActivity
                || activity instanceof net.typeblog.shelter.ui.SettingsActivity;
    }

    // Cover the screen and ask; nobody passing: every screen of Shelter closes (the decoy
    // calculator opens instead if it is set)
    private static void relock(Activity activity) {
        DebugLog.d("App lock: Shelter was away, asking again");
        final View content = activity.getWindow().getDecorView();
        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        content.setVisibility(View.INVISIBLE);
        authenticate(activity, activity.getString(R.string.app_lock_title),
                () -> content.setVisibility(View.VISIBLE),
                () -> {
                    if (LocalStorageManager.getInstance().getBoolean(net.typeblog.shelter.ui.LookPage.PREF_DECOY, false)) {
                        activity.startActivity(new android.content.Intent(activity,
                                net.typeblog.shelter.ui.CalculatorActivity.class));
                    }
                    activity.finishAffinity();
                });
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
        sPrompting = true;
        prompt(activity, title, () -> {
            sPrompting = false;
            onSuccess.run();
        }, () -> {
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
