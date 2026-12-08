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
    // even an hour later, Shelter showed everything without asking. Now, while the lock is on and
    // can ask (a screen lock, Android 9 or later), a return after more than the grace period
    // away, or after the screen went off, closes the settings windows and makes the main screen
    // ask again before it shows anything (askAgain()). It is decided when Shelter comes back, on the elapsed
    // clock, so a timer the sleeping phone held back cannot let it through; a timer also closes
    // Shelter's screens while it is away, which takes their dialogs with them. Not after leaving
    // for a system screen Shelter opened a moment before (a permission, a file picker, an
    // installer) and is still waiting for: its answer must find Shelter's screen still there.
    // While the lock is on, Shelter's windows stay out of screenshots and the recent apps' pictures.

    // Shelter's screens in front: the guarded ones and the set-up wizard
    private static int sShown = 0;
    // When the last of them left (elapsed time); 0 while one is shown
    private static long sAwaySince = 0;
    private static boolean sScreenWentOff = false;
    private static boolean sAwayForOperation = false;
    // A check passed in this process (MainActivity.init()): a settings page brought back by
    // Android in a new process has had none
    private static volatile boolean sPassed = false;
    private static Context sApp = null;
    private static final android.os.Handler sHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private static final Runnable sCloseAway = AppLock::closeWhileAway;
    private static final java.util.Set<Activity> sGuarded =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    public static void install(Application app) {
        sApp = app;
        try {
            androidx.core.content.ContextCompat.registerReceiver(app, new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context context, android.content.Intent intent) {
                    // The phone was put away: the next return asks, and the screens close now if
                    // none is in front any more (otherwise when the last one stops). A check
                    // passed before does not count any more: someone else may pick the phone up
                    // (with Smart Lock, or a lock screen that waits, it opens without a PIN).
                    sScreenWentOff = true;
                    forget();
                    if (sShown == 0) {
                        sHandler.removeCallbacks(sCloseAway);
                        sHandler.post(sCloseAway);
                    }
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
                    long away = sAwaySince == 0 ? 0 : SystemClock.elapsedRealtime() - sAwaySince;
                    boolean screenOff = sScreenWentOff;
                    boolean forOperation = sAwayForOperation && net.typeblog.shelter.ui.MainActivity.operationPending();
                    sAwaySince = 0;
                    sScreenWentOff = false;
                    sAwayForOperation = false;
                    if ((screenOff || away > GRACE_PERIOD) && !forOperation && dueToClose()) {
                        // The screens left open must not show: the main screen asks again
                        askAgain(activity);
                        if (activity.isFinishing()) return;
                    }
                }
                if (guarded(activity)) secure(activity);
            }

            @Override
            public void onActivityStopped(Activity activity) {
                if (!counted(activity)) return;
                if (--sShown <= 0) {
                    sShown = 0;
                    sHandler.removeCallbacks(sCloseAway);
                    if (!holdsContent()) {
                        // Only a main screen that is still asking: nothing to hide. On Android 10
                        // the question is a screen of its own, which stopped Shelter: a minute
                        // spent on the PIN closed Shelter behind it, and the PIN had to be typed
                        // twice. The clock starts once it has passed (markPassed()).
                        sAwaySince = 0;
                        sAwayForOperation = false;
                        return;
                    }
                    sAwaySince = SystemClock.elapsedRealtime();
                    // Left for a system screen Shelter opened a moment ago and is waiting for
                    sAwayForOperation = net.typeblog.shelter.ui.MainActivity.operationPendingWithin(30_000);
                    if (sScreenWentOff || !interactive()) sHandler.post(sCloseAway);
                    else sHandler.postDelayed(sCloseAway, GRACE_PERIOD);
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

    // Closing only helps when the next opening really asks: without a screen lock (or before
    // Android 9) the check lets everyone through, and closing would only lose the page
    private static boolean dueToClose() {
        return isShelterLocked() && sApp != null && isAvailable(sApp)
                && LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_HAS_SETUP)
                && holdsContent();
    }

    // A screen of Shelter's that shows, or showed, what Shelter holds: not a main screen that is
    // still asking (it has loaded nothing)
    private static boolean holdsContent() {
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (a.isFinishing() || a.isDestroyed()) continue;
            if (a instanceof net.typeblog.shelter.ui.MainActivity
                    && ((net.typeblog.shelter.ui.MainActivity) a).holdsNothing()) continue;
            return true;
        }
        return false;
    }

    private static boolean interactive() {
        try {
            android.os.PowerManager power = sApp == null ? null
                    : (android.os.PowerManager) sApp.getSystemService(Context.POWER_SERVICE);
            return power == null || power.isInteractive();
        } catch (RuntimeException e) {
            return true;
        }
    }

    // While the lock is on: no screenshots, no picture in the recent apps
    private static void secure(Activity activity) {
        if (isShelterLocked()) activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    // The lock was just switched on: the screens already open get the flag too
    public static void secureOpenScreens() {
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (!a.isFinishing() && !a.isDestroyed()) secure(a);
        }
    }

    // A check passed in this process (MainActivity.init(), main thread). The screen shows what
    // Shelter holds from now on: time away counts from here, not from before the question.
    public static void markPassed() {
        sPassed = true;
        sScreenWentOff = false;
        sAwayForOperation = false;
        sHandler.removeCallbacks(sCloseAway);
        if (sShown > 0) {
            sAwaySince = 0;
        } else {
            // Passed while not in front (Android 10's own PIN screen was): normally back at once
            sAwaySince = SystemClock.elapsedRealtime();
            sHandler.postDelayed(sCloseAway, GRACE_PERIOD);
        }
    }

    public static boolean passedHere() {
        return sPassed;
    }

    // Away: close Shelter's screens (they take their dialogs with them); the next opening asks
    private static void closeWhileAway() {
        if (sShown > 0 || !dueToClose()) return;
        if (sAwayForOperation && net.typeblog.shelter.ui.MainActivity.operationPending()) {
            // Waiting for a system screen Shelter opened: look again later
            sHandler.postDelayed(sCloseAway, GRACE_PERIOD);
            return;
        }
        DebugLog.d("App lock: Shelter was away, closing its screens (the next opening asks)");
        forget();
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            // Not a main screen that is still asking (Android 10's PIN screen in front of it):
            // its answer would find nothing, and the PIN would have to be typed again
            if (a instanceof net.typeblog.shelter.ui.MainActivity
                    && ((net.typeblog.shelter.ui.MainActivity) a).holdsNothing()) continue;
            if (!a.isFinishing()) a.finish();
        }
    }

    // The dialogs and menus of a screen that is about to be rebuilt (MainActivity.relock()):
    // out of sight at once. Until the rebuild has run (seconds behind a see-through screen of
    // Shelter's on Android 10 and 11) they still showed what they held. Android has no list of
    // an app's windows for apps; when this one cannot be read, the rebuild still takes them away.
    public static void hideDialogsOf(Activity activity) {
        try {
            Class<?> global = Class.forName("android.view.WindowManagerGlobal");
            Object instance = global.getMethod("getInstance").invoke(null);
            java.lang.reflect.Field field = global.getDeclaredField("mViews");
            field.setAccessible(true);
            Object list = field.get(instance);
            if (!(list instanceof java.util.List)) return;
            View own = activity.getWindow().peekDecorView();
            int hidden = 0;
            for (Object o : new java.util.ArrayList<>((java.util.List<?>) list)) {
                if (!(o instanceof View) || o == own) continue;
                View root = (View) o;
                if (ownerOf(root) != activity) continue;
                root.setVisibility(View.INVISIBLE);
                if (root instanceof android.view.ViewGroup) {
                    // A window's root gets the touches whatever it looks like; its children
                    // only while they are visible
                    android.view.ViewGroup group = (android.view.ViewGroup) root;
                    for (int i = 0; i < group.getChildCount(); i++) group.getChildAt(i).setVisibility(View.INVISIBLE);
                }
                hidden++;
            }
            if (hidden > 0) DebugLog.d("App lock: hid " + hidden + " dialog(s) of the screen being rebuilt");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            DebugLog.d("App lock: could not reach the dialogs (" + e + ")");
        }
    }

    private static Activity ownerOf(View root) {
        Context c = root.getContext();
        if (root instanceof android.view.ViewGroup && ((android.view.ViewGroup) root).getChildCount() > 0) {
            // A window's own root may carry a context of its own; its content carries the screen's
            c = ((android.view.ViewGroup) root).getChildAt(0).getContext();
        }
        for (int i = 0; i < 20 && c != null; i++) {
            if (c instanceof Activity) return (Activity) c;
            if (!(c instanceof android.content.ContextWrapper)) return null;
            c = ((android.content.ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    // Back after being away, but the screens are still there. The settings windows close; the
    // main screen is rebuilt in place and asks (MainActivity.relock()), in its own task: a new
    // task made Android take the question away at once (the screens changing over counted as
    // leaving the app), and Shelter closed instead of asking. A main screen that has not passed
    // the check yet (opened anew) asks by itself.
    private static void askAgain(Activity started) {
        forget();
        net.typeblog.shelter.ui.MainActivity main = null;
        for (Activity a : new java.util.ArrayList<>(sGuarded)) {
            if (a instanceof net.typeblog.shelter.ui.MainActivity && !a.isFinishing() && !a.isDestroyed()) {
                main = (net.typeblog.shelter.ui.MainActivity) a;
            }
        }
        try {
            if (main == null) {
                // Only a settings window is left (the main screen closed in the background)
                DebugLog.d("App lock: back after being away, a new main screen asks");
                started.startActivity(new android.content.Intent(started, net.typeblog.shelter.ui.MainScreenActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION));
            }
            for (Activity a : new java.util.ArrayList<>(sGuarded)) {
                if (a != main && !a.isFinishing()) a.finish();
            }
            if (main != null && main.unlockedHere()) {
                DebugLog.d("App lock: back after being away, the main screen asks again");
                main.relock();
            }
        } catch (RuntimeException e) {
            DebugLog.e("App lock: could not ask again", e);
            // Never leave the screens showing without the check
            for (Activity a : new java.util.ArrayList<>(sGuarded)) {
                if (!a.isFinishing()) a.finish();
            }
        }
    }

    private static void forget() {
        sLastUnlock = 0;
        sPassed = false;
    }

    // Without a screen lock there is nothing to check against
    public static boolean isAvailable(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false;
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        if (keyguard == null || !keyguard.isDeviceSecure()) return false;
        // Android 9's prompt takes only a fingerprint, never the PIN: without one set up it can
        // only fail, and the lock kept the owner out of Shelter for good
        return Build.VERSION.SDK_INT != Build.VERSION_CODES.P || fingerprintReady(context);
    }

    @SuppressWarnings("deprecation")
    @android.annotation.SuppressLint("MissingPermission")
    private static boolean fingerprintReady(Context context) {
        try {
            android.hardware.fingerprint.FingerprintManager fingerprints =
                    context.getSystemService(android.hardware.fingerprint.FingerprintManager.class);
            return fingerprints != null && fingerprints.isHardwareDetected() && fingerprints.hasEnrolledFingerprints();
        } catch (RuntimeException e) {
            // Could not tell: the prompt itself lets the owner through if it cannot work (prompt())
            return true;
        }
    }

    // Runs onSuccess after the user has proven who they are (or right away if the check is not
    // possible on this phone any more, e.g. the screen lock was removed), onFailure otherwise
    public static void authenticate(Activity activity, String title, Runnable onSuccess, Runnable onFailure) {
        authenticate(activity, title, onSuccess, onFailure, onFailure);
    }

    // onInterrupted: the question was taken away by Android, not by the person (another prompt
    // took its place, or one of Android's own screens came up)
    public static void authenticate(Activity activity, String title, Runnable onSuccess, Runnable onFailure,
                                    Runnable onInterrupted) {
        // (isAvailable() is false before Android 9 as well; said here again so that lint sees it)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || !isAvailable(activity)) {
            onSuccess.run();
            return;
        }
        prompt(activity, title, onSuccess, onFailure, onInterrupted);
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private static void prompt(Activity activity, String title, Runnable onSuccess, Runnable onFailure,
                               Runnable onInterrupted) {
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
                            if (errorCode == BiometricPrompt.BIOMETRIC_ERROR_CANCELED && mFailures == 0) {
                                onInterrupted.run();
                            } else if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P && mFailures == 0
                                    && (errorCode == BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS
                                    || errorCode == BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT)) {
                                // Android 9 without a usable fingerprint: the check cannot be made
                                // (no PIN there). Never lock the owner out of their own app.
                                DebugLog.d("App lock: Android 9 cannot check without a fingerprint, letting through");
                                onSuccess.run();
                            } else {
                                onFailure.run();
                            }
                        }
                    });
        } catch (RuntimeException e) {
            // Never lock the user out of their own app because the prompt could not be shown
            DebugLog.e("App lock: could not show the prompt", e);
            onSuccess.run();
        }
    }
}
