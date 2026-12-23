package net.typeblog.shelter.plus;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.UserManager;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.ShizukuHelper;
import net.typeblog.shelter.util.Utility;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// Feature group: Locking and unlocking the profile (ideas 1-8 of list 3).
// Commands of this group are named "plus.<name>" (work profile) or "main.<name>" (personal side).
//
// - Auto-lock: after N minutes without use (the system's own profile timeout), or when the user
//   leaves the work apps (the watcher, then lockNow()).
// - Stronger work lock: keep a lock of its own, PIN strength, no fingerprint / face, the PIN at
//   least every N hours.
// - Cold lock: lockNow() that also drops the key to the profile's storage.
// - Real pause: quiet mode through Shizuku, from the personal side (the work side is gone then).
// - Recovery code: an escrow token derived from a code only the user knows.
// - Fingerprint check, and plain-language texts for "blocked by your admin".
//
// Almost everything here acts on the work profile's own lock. While the profile shares the
// phone's lock ("one lock"), Android applies the same policies to the phone's lock screen, so
// they are only put in place while the profile has a lock of its own (see ready()).
//
// This group is the only code that sets the work profile's idle timeout (setMaximumTimeToLock)
// and PIN interval (setRequiredStrongAuthTimeout). Other parts that need them stricter for a
// while (border mode) ask through setBorderOverride() / clearBorderOverride().
public final class FeatLock extends FeatureGroup {
    // ---- commands, work profile ----
    public static final String STATUS = "plus.lockStatus";
    public static final String PREPARE = "plus.lockPrepare";
    public static final String LOCK_NOW = "plus.lockNow";
    public static final String IDLE = "plus.lockIdle";
    public static final String ON_LEAVE = "plus.lockOnLeave";
    public static final String HARDEN = "plus.lockHarden";
    public static final String STRONG = "plus.lockStrong";
    public static final String REC_SETUP = "plus.lockRecoverySetup";
    public static final String REC_REMOVE = "plus.lockRecoveryRemove";
    public static final String REC_CHECK = "plus.lockRecoveryCheck";
    public static final String RECOVER = "plus.lockRecover";
    public static final String BIO_CHECK = "plus.lockBiometricCheck";
    public static final String SUPPORT = "plus.lockSupport";
    public static final String SUPPORT_TEXT = "plus.lockSupportText";

    // ---- commands, personal profile ----
    public static final String M_PAUSE = "main.lockPause";
    public static final String M_RESUME = "main.lockResume";
    public static final String M_PAUSE_STATUS = "main.lockPauseStatus";
    public static final String M_PAUSE_SCHEDULE = "main.lockPauseSchedule";
    public static final String M_OPEN = "main.lockOpen";

    // Shelter's own lock screens inside the work profile (ui/LockRecoveryActivity). Reachable
    // from the personal side through a cross-profile filter this group keeps in place.
    public static final String ACTION_TOOLS = "net.typeblog.shelter.action.LOCK_TOOLS";

    // ---- settings, work profile ("plus_": they go into settings backups) ----
    static final String PREF_IDLE = "plus_lock_idle_minutes";          // 0 = off
    static final String PREF_LEAVE = "plus_lock_leave_minutes";        // -1 = off, 0 = right away
    static final String PREF_LEAVE_COLD = "plus_lock_leave_cold";
    static final String PREF_SEPARATE = "plus_lock_separate";
    static final String PREF_NO_BIO = "plus_lock_no_biometrics";
    static final String PREF_COMPLEXITY = "plus_lock_complexity";      // none, low, medium, high
    static final String PREF_PIN_HOURS = "plus_lock_pin_hours";        // 0 = Android's default
    static final String PREF_SUPPORT = "plus_lock_support";
    static final String PREF_SUPPORT_TEXT = "plus_lock_support_text";
    static final String PREF_SUPPORT_LONG = "plus_lock_support_long";
    // What this group put in place itself, so it never takes away what another part set
    // (STATE_IDLE and STATE_PIN: the timeouts now in place, own setting and override together)
    private static final String STATE_IDLE = "lockstate_idle";
    private static final String STATE_BIO = "lockstate_bio";
    private static final String STATE_PIN = "lockstate_pin";
    // Stricter timeouts asked for by border mode (setBorderOverride), in milliseconds, 0 = none.
    // "lockstate_" keeps them out of settings backups: they only describe the moment.
    private static final String STATE_BORDER_TIME = "lockstate_border_time";
    private static final String STATE_BORDER_STRONG = "lockstate_border_strong";
    private static final String STATE_SEPARATE = "lockstate_separate";
    private static final String STATE_COMPLEXITY = "lockstate_complexity";
    private static final String STATE_SUPPORT = "lockstate_support";
    // Recovery: deliberately not "plus_", so none of it ever goes into a settings backup
    private static final String PREF_REC_SALT = "lockrec_salt";
    private static final String PREF_REC_CHECK = "lockrec_check";
    private static final String PREF_REC_FAILS = "lockrec_fails";
    private static final String PREF_REC_WAIT = "lockrec_wait_until";

    // ---- settings, personal profile ----
    static final String PREF_PAUSE_AT = "plus_lock_pause_at";           // minute of day, -1 = off
    static final String PREF_RESUME_AT = "plus_lock_resume_at";
    private static final String PREF_WORK_USER = "lock_work_user";
    // A pause or resume started from an alarm or the notification that has not answered yet:
    // "pause", "resume" or empty, and how many tries it has had
    private static final String PREF_PAUSE_PENDING = "lock_pause_pending";
    private static final String PREF_PAUSE_TRIES = "lock_pause_tries";

    // ---- alarms and notifications ----
    static final String ACTION_LEAVE = "net.typeblog.shelter.plus.FeatLock.LEAVE";
    static final String ACTION_KEEP = "net.typeblog.shelter.plus.FeatLock.KEEP";
    static final String ACTION_PAUSE = "net.typeblog.shelter.plus.FeatLock.PAUSE";
    static final String ACTION_RESUME = "net.typeblog.shelter.plus.FeatLock.RESUME";
    static final String ACTION_RESUME_NOW = "net.typeblog.shelter.plus.FeatLock.RESUME_NOW";
    static final String ACTION_PAUSE_CHECK = "net.typeblog.shelter.plus.FeatLock.PAUSE_CHECK";
    private static final int CODE_LEAVE = 0x10c1, CODE_KEEP = 0x10c2, CODE_PAUSE = 0x10c3,
            CODE_RESUME = 0x10c4, CODE_RESUME_NOW = 0x10c5, CODE_PAUSE_CHECK = 0x10c6;
    static final int ID_PAUSED = 0x5e2100;
    static final int ID_PAUSE_FAILED = 0x5e2101;

    // ---- the group's contract ----

    @Override
    public Set<String> dangerousCommands() {
        // Can switch protections off (lockStrong), hand out the recovery code (setup), set a new
        // work PIN (recover), throw away the only way back in (remove), or put any text into
        // Android's own "blocked by your admin" messages (supportText)
        return new HashSet<>(Arrays.asList(STRONG, REC_SETUP, RECOVER, REC_REMOVE, SUPPORT_TEXT));
    }

    @Override
    public Set<String> wakingCommands() {
        // main.lockPauseSchedule wakes apps only with a resume time: see wakesApps()
        return Collections.singleton(M_RESUME);
    }

    @Override
    public boolean wakesApps(String method, Bundle args) {
        if (M_PAUSE_SCHEDULE.equals(method)) {
            // A daily resume time turns the work profile back on later, without anyone asking.
            // Setting or removing the pause time, or removing the resume time (-1), wakes
            // nothing. Anything that is not clearly -1 counts as a resume time.
            if (!args.containsKey("resumeAt")) return false;
            Integer resumeAt = integer(args, "resumeAt");
            return resumeAt == null || resumeAt >= 0;
        }
        return super.wakesApps(method, args);
    }

    // Names that are text wherever this group uses them ("pin", "code" and "text" are already
    // text in Shelter's core): a long text of digits only must not become a number
    private static final Set<String> TEXT_ARGS = Collections.singleton("longText");

    @Override
    public Set<String> textArgs() {
        return TEXT_ARGS;
    }

    // Pausing and resuming wait for Shizuku and its shell process. PlusReceiver runs these on a
    // thread of its own and holds the broadcast while onAlarm waits for the answer.
    private static final Set<String> ASYNC_ALARMS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            ACTION_PAUSE, ACTION_RESUME, ACTION_RESUME_NOW, ACTION_PAUSE_CHECK)));

    @Override
    public Set<String> asyncAlarms() {
        return ASYNC_ALARMS;
    }

    @Override
    public Bundle handleWork(Context context, String method, Bundle args) {
        if (method == null || !method.startsWith("plus.lock")) return null;
        if (args == null) args = new Bundle();
        switch (method) {
            case STATUS:
                return status(context);
            case PREPARE:
                // Shelter puts the way in back each time it rebuilds its policies
                // (onPoliciesEnforced); this is an extra check before opening a lock screen
                addEntryFilter(context);
                return PlusCommands.ok();
            case LOCK_NOW: {
                Boolean cold = bool(args, "cold");
                if (args.containsKey("cold") && cold == null) return PlusCommands.error("cold must be true or false");
                String err = lockProfile(context, Boolean.TRUE.equals(cold), "command");
                return err == null ? PlusCommands.ok() : PlusCommands.error(err);
            }
            case IDLE:
                return setIdle(context, args);
            case ON_LEAVE:
                return setOnLeave(context, args);
            case HARDEN:
                return setStrong(context, args, false);
            case STRONG:
                return setStrong(context, args, true);
            case REC_SETUP:
                return recoverySetup(context);
            case REC_REMOVE:
                return recoveryRemove(context);
            case REC_CHECK: {
                String code = string(args, "code");
                if (code == null) return PlusCommands.error("Missing argument: code");
                return recoveryCheck(context, code);
            }
            case RECOVER: {
                String code = string(args, "code");
                if (code == null) return PlusCommands.error("Missing argument: code");
                if (!args.containsKey("pin") || args.get("pin") == null) return PlusCommands.error("Missing argument: pin");
                // "pin" is a text argument: sent as text (--es pin 01234, or {"pin":"01234"} in
                // args) it arrives exactly as typed. A PIN sent as a number (--ei, or a JSON
                // number) may have lost leading zeros (01234 is the number 1234), so it is
                // refused rather than setting a PIN the user never chose.
                if (!(args.get("pin") instanceof String)) return PlusCommands.error(context.getString(R.string.lockplus_rec_err_pin_text));
                return recover(context, code, args.getString("pin"));
            }
            case BIO_CHECK:
                return biometricCheck(context);
            case SUPPORT:
                return setSupport(context, args);
            case SUPPORT_TEXT:
                return setSupportText(context, args);
            default:
                return null;
        }
    }

    @Override
    public Bundle handleMain(Context context, String method, Bundle args) {
        if (method == null || !method.startsWith("main.lock")) return null;
        if (args == null) args = new Bundle();
        switch (method) {
            case M_PAUSE:
                return startPause(context, true);
            case M_RESUME:
                return startPause(context, false);
            case M_PAUSE_STATUS:
                return pauseStatus(context);
            case M_PAUSE_SCHEDULE:
                return setPauseSchedule(context, args);
            case M_OPEN:
                return open(context, args);
            default:
                return null;
        }
    }

    @Override
    public boolean wantsForeground() {
        // "Lock when I leave the work apps" needs to know which work app is on screen
        // (onScreenChanged). This also starts the watcher; setStrong() calls Watch.sync when the
        // setting changes. No ticks are needed while the screen is off: the screen going off
        // already counts as leaving, and a later lock is an alarm.
        return leaveMinutes() >= 0;
    }

    @Override
    public void watcherReasons(java.util.Set<Integer> titles) {
        if (leaveMinutes() >= 0) titles.add(R.string.lockplus_leave);
    }

    @Override
    public void onPoliciesEnforced(Context context) {
        // Shelter has just rebuilt its cross-profile filters, which removes the way from the
        // personal side to Shelter's lock screens: put it back (adding one that exists does
        // nothing). Then check the lock settings, at most every 10 seconds (see maintain()).
        addEntryFilter(context);
        maintain(context, false);
    }

    // Was a work app on screen at the last look? Only leaving one counts as leaving.
    private static boolean sWorkWasOnScreen = false;

    @Override
    public void onScreenChanged(Context context, Set<String> onScreen) {
        int minutes = leaveMinutes();
        if (minutes < 0) return;
        if (workAppOnScreen(context, onScreen)) {
            // Back in a work app before the time was up
            if (!sWorkWasOnScreen) Plus.cancelAlarm(context, leaveAlarm(context));
            sWorkWasOnScreen = true;
            return;
        }
        if (!sWorkWasOnScreen) return;
        sWorkWasOnScreen = false;
        // The screen going off counts as leaving too; it is also the moment before the profile
        // is locked, so make sure the recovery screen can be reached
        addEntryFilter(context);
        if (minutes == 0) {
            lockAfterLeaving(context);
        } else {
            Plus.setAlarm(context, System.currentTimeMillis() + minutes * 60_000L, leaveAlarm(context));
        }
    }

    @Override
    public void onReschedule(Context context) {
        if (Utility.isProfileOwner(context)) {
            maintain(context, true);
            scheduleKeep(context);
        } else {
            schedulePause(context);
        }
    }

    @Override
    public boolean onAlarm(Context context, String action, Intent intent) {
        if (action == null || !action.startsWith("net.typeblog.shelter.plus.FeatLock.")) return false;
        boolean work = Utility.isProfileOwner(context);
        switch (action) {
            case ACTION_LEAVE:
                if (work) lockAfterLeaving(context);
                return true;
            case ACTION_KEEP:
                if (work) maintain(context, true);
                return true;
            // These four run on a thread of their own (asyncAlarms) and wait for the answer
            case ACTION_PAUSE:
                if (!work) {
                    // Tomorrow's alarm first, in case Android stops Shelter while it waits
                    schedulePause(context);
                    waitForAnswer(done -> startBackgroundPause(context, true, done));
                }
                return true;
            case ACTION_RESUME:
                if (!work) {
                    schedulePause(context);
                    waitForAnswer(done -> startBackgroundPause(context, false, done));
                }
                return true;
            case ACTION_RESUME_NOW:
                if (!work) waitForAnswer(done -> startBackgroundPause(context, false, done));
                return true;
            case ACTION_PAUSE_CHECK:
                if (!work) waitForAnswer(done -> checkBackgroundPause(context, done));
                return true;
            default:
                return false;
        }
    }

    // =========================================================================================
    // Work profile: the state of the work lock
    // =========================================================================================

    // Does the work profile have a lock of its own? null if Android cannot say (before 9).
    static Boolean separate(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null;
        try {
            return !Plus.dpm(context).isUsingUnifiedPassword(Plus.admin(context));
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not tell whether the work lock is separate", e);
            return null;
        }
    }

    static boolean secure(Context context) {
        try {
            KeyguardManager km = context.getSystemService(KeyguardManager.class);
            return km != null && km.isDeviceSecure();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // A PIN, pattern or password of the profile's own: then the policies of this group affect the
    // work profile only, never the phone's lock screen
    public static boolean ready(Context context) {
        return Boolean.TRUE.equals(separate(context)) && secure(context);
    }

    static int idleMinutes() {
        return Plus.store().getInt(PREF_IDLE, 0);
    }

    static int leaveMinutes() {
        return Plus.store().getInt(PREF_LEAVE, -1);
    }

    static String complexity() {
        String c = Plus.store().getString(PREF_COMPLEXITY, "none");
        return c == null ? "none" : c;
    }

    static int pinHours() {
        return Plus.store().getInt(PREF_PIN_HOURS, 0);
    }

    static int biometricFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) return DevicePolicyManager.KEYGUARD_DISABLE_BIOMETRICS;
        return DevicePolicyManager.KEYGUARD_DISABLE_FINGERPRINT;
    }

    private static Bundle status(Context context) {
        maintain(context, true);
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        Bundle r = PlusCommands.ok();
        r.putInt("sdk", Build.VERSION.SDK_INT);
        r.putInt("userId", android.os.Process.myUserHandle().hashCode());
        Boolean separate = separate(context);
        r.putBoolean("separateKnown", separate != null);
        r.putBoolean("separate", Boolean.TRUE.equals(separate));
        r.putBoolean("secure", secure(context));
        r.putBoolean("ready", ready(context));
        r.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
        r.putInt("idleMinutes", idleMinutes());
        r.putInt("leaveMinutes", leaveMinutes());
        r.putBoolean("leaveCold", Plus.store().getBoolean(PREF_LEAVE_COLD, false));
        r.putBoolean("keepSeparate", Plus.store().getBoolean(PREF_SEPARATE, false));
        r.putBoolean("biometrics", !Plus.store().getBoolean(PREF_NO_BIO, false));
        r.putString("complexity", complexity());
        r.putInt("pinHours", pinHours());
        r.putBoolean("support", Plus.store().getBoolean(PREF_SUPPORT, false));
        r.putString("supportText", shortText(context).toString());
        r.putBoolean("supportCustom", !Plus.store().getString(PREF_SUPPORT_TEXT, "").isEmpty());
        r.putBoolean("recoverySet", recoverySet());
        r.putBoolean("recoveryActive", tokenActive(context));
        int sufficient = passwordSufficient(context);
        r.putBoolean("passwordSufficientKnown", sufficient >= 0);
        r.putBoolean("passwordSufficient", sufficient != 0);
        try {
            // Android 10 and 11 let only apps with REQUEST_PASSWORD_COMPLEXITY ask; from 12 on a
            // profile owner may too
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) r.putInt("passwordComplexity", dpm.getPasswordComplexity());
        } catch (RuntimeException e) {
            // Unknown
        }
        try {
            r.putLong("maximumTimeToLock", dpm.getMaximumTimeToLock(admin));
        } catch (RuntimeException e) {
            // Unknown
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                r.putLong("strongAuthTimeout", dpm.getRequiredStrongAuthTimeout(admin));
            } catch (RuntimeException e) {
                // Unknown
            }
        }
        // Border mode's stricter timeouts, if any (0 = none)
        r.putLong("borderMaxTimeToLock", Plus.store().getLong(STATE_BORDER_TIME, 0));
        r.putLong("borderStrongAuthTimeout", Plus.store().getLong(STATE_BORDER_STRONG, 0));
        return r;
    }

    // Does the current work lock meet the strength chosen here? 1 yes, 0 no, -1 unknown.
    // Android 12 and later (see status()); the strength itself can only be chosen there.
    private static int passwordSufficient(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return -1;
        try {
            return Plus.dpm(context).getPasswordComplexity() >= complexityValue(complexity()) ? 1 : 0;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    // =========================================================================================
    // Work profile: putting the policies in place
    // =========================================================================================

    // Held while the policies are checked or changed: onPoliciesEnforced may come on a binder
    // thread while the main thread does the same
    private static final Object POLICY_LOCK = new Object();
    private static long sLastMaintain = 0;

    // Brings the policies in line with the switches: from onPoliciesEnforced (each time Shelter's
    // work side opens a screen), the page, alarms, a restart and before every lock. "No
    // fingerprint or face" is checked every time (cheap, and other parts of Shelter change the
    // same lock-screen flags); everything else at most every 10 seconds unless forced.
    public static void maintain(Context context, boolean force) {
        try {
            synchronized (POLICY_LOCK) {
                long now = SystemClock.elapsedRealtime();
                boolean full = force || now - sLastMaintain >= 10_000L;
                if (full) {
                    sLastMaintain = now;
                    applyPolicies(context);
                } else {
                    keepBiometricsOff(context);
                }
            }
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not apply the lock settings", e);
        }
    }

    // Brings the device policies in line with the switches. Apart from the two timeouts (this
    // group is their only owner), what this group never set itself it never takes away, so
    // other parts of Shelter may use the same policies.
    static void applyPolicies(Context context) {
        synchronized (POLICY_LOCK) {
            applyPoliciesLocked(context);
        }
    }

    private static void applyPoliciesLocked(Context context) {
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        boolean ready = ready(context);

        // Keep a separate work lock (no "one lock" with the phone)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                boolean want = Plus.store().getBoolean(PREF_SEPARATE, false);
                boolean has = dpm.getUserRestrictions(admin).getBoolean(UserManager.DISALLOW_UNIFIED_PASSWORD, false);
                if (want && !has) {
                    dpm.addUserRestriction(admin, UserManager.DISALLOW_UNIFIED_PASSWORD);
                } else if (!want && has && Plus.store().getBoolean(STATE_SEPARATE, false)) {
                    dpm.clearUserRestriction(admin, UserManager.DISALLOW_UNIFIED_PASSWORD);
                }
                Plus.store().setBoolean(STATE_SEPARATE, want);
            } catch (RuntimeException e) {
                DebugLog.e("Lock: could not set the separate-lock restriction", e);
            }
        }

        // Lock after N minutes without use, and the PIN at least every N hours
        applyTimeouts(context, ready);

        // Fingerprint and face: off for the work lock (and work apps)
        applyBiometrics(context, ready);

        // How strong the work PIN must be
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                int want = ready ? complexityValue(complexity()) : DevicePolicyManager.PASSWORD_COMPLEXITY_NONE;
                int applied = Plus.store().getInt(STATE_COMPLEXITY, DevicePolicyManager.PASSWORD_COMPLEXITY_NONE);
                int current = dpm.getRequiredPasswordComplexity();
                if (want != DevicePolicyManager.PASSWORD_COMPLEXITY_NONE && current != want) {
                    dpm.setRequiredPasswordComplexity(want);
                } else if (want == DevicePolicyManager.PASSWORD_COMPLEXITY_NONE
                        && applied != DevicePolicyManager.PASSWORD_COMPLEXITY_NONE && current == applied) {
                    dpm.setRequiredPasswordComplexity(DevicePolicyManager.PASSWORD_COMPLEXITY_NONE);
                }
                Plus.store().setInt(STATE_COMPLEXITY, want);
            } catch (RuntimeException e) {
                DebugLog.e("Lock: could not set the PIN strength", e);
            }
        }

        // The texts of "blocked by your admin" (Android 7 and later)
        try {
            boolean want = Plus.store().getBoolean(PREF_SUPPORT, false);
            if (want) {
                CharSequence shortText = shortText(context), longText = longText(context);
                if (!shortText.toString().equals(String.valueOf(dpm.getShortSupportMessage(admin)))) {
                    dpm.setShortSupportMessage(admin, shortText);
                }
                if (!longText.toString().equals(String.valueOf(dpm.getLongSupportMessage(admin)))) {
                    dpm.setLongSupportMessage(admin, longText);
                }
            } else if (Plus.store().getBoolean(STATE_SUPPORT, false)) {
                dpm.setShortSupportMessage(admin, null);
                dpm.setLongSupportMessage(admin, null);
            }
            Plus.store().setBoolean(STATE_SUPPORT, want);
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not set the admin texts", e);
        }
    }

    // Fingerprint and face for the work lock and work apps. Only this group's own bit is changed:
    // the other lock-screen switches belong to other parts of Shelter.
    private static void applyBiometrics(Context context, boolean ready) {
        try {
            DevicePolicyManager dpm = Plus.dpm(context);
            ComponentName admin = Plus.admin(context);
            boolean want = ready && Plus.store().getBoolean(PREF_NO_BIO, false);
            boolean applied = Plus.store().getBoolean(STATE_BIO, false);
            int flags = dpm.getKeyguardDisabledFeatures(admin);
            int bio = biometricFlags();
            if (want && (flags & bio) != bio) {
                dpm.setKeyguardDisabledFeatures(admin, flags | bio);
            } else if (!want && applied && (flags & bio) != 0) {
                dpm.setKeyguardDisabledFeatures(admin, flags & ~bio);
            }
            Plus.store().setBoolean(STATE_BIO, want);
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not set the fingerprint switch", e);
        }
    }

    // The quick version for every request: asks Android nothing unless the switch is in use
    private static void keepBiometricsOff(Context context) {
        if (!Plus.store().getBoolean(PREF_NO_BIO, false) && !Plus.store().getBoolean(STATE_BIO, false)) return;
        applyBiometrics(context, ready(context));
    }

    // ---- the two timeouts: this group's own settings and border mode's override ----

    private static final long HOUR_MS = 3600_000L;

    // The stricter of two limits where 0 (or less) means "no limit": the smaller one above 0
    static long stricter(long a, long b) {
        if (a <= 0) return Math.max(b, 0);
        if (b <= 0) return a;
        return Math.min(a, b);
    }

    // Android keeps the PIN interval between 1 hour and 72 hours (its default) and stores it
    // that way; 0 means "Android's default"
    private static long strongAuthValue(long ms) {
        if (ms <= 0) return 0;
        return Math.max(HOUR_MS, Math.min(72 * HOUR_MS, ms));
    }

    // Is border mode asking for stricter timeouts right now?
    static boolean borderOverrideActive() {
        return Plus.store().getLong(STATE_BORDER_TIME, 0) > 0 || Plus.store().getLong(STATE_BORDER_STRONG, 0) > 0;
    }

    // The work profile's idle timeout and PIN interval: the stricter of this group's own setting
    // and border mode's override. This group is the only code that sets them on the work
    // profile, so the value in place must be exactly this; anything else (left over, or set by
    // an older version of Shelter) is put right.
    //
    // Only while the work profile has a lock of its own (ready). With "one lock" Android would
    // apply both to the phone's own lock screen instead: the idle timeout would shorten the
    // phone's screen timeout, and the PIN interval would apply to unlocking the phone. Then
    // both are cleared here (the override stays stored and comes back with an own lock). The
    // work profile is then locked together with the phone, so a caller that needs the phone's
    // own lock stricter (border mode) sets that itself on the parent profile
    // (DevicePolicyManager.getParentProfileInstance).
    //
    // Before Android 9 Shelter cannot tell one lock from two (separate() is null). Border mode's
    // override is then applied anyway while the profile is secured: border mode puts the same
    // times on the phone's own lock, so with one lock this changes nothing more, and with a lock
    // of its own the work profile still locks after a minute without use. The Locking page's
    // own settings stay off there, as before.
    private static void applyTimeouts(Context context, boolean ready) {
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        boolean borderOnly = !ready && Build.VERSION.SDK_INT < Build.VERSION_CODES.P && secure(context);
        try {
            long border = Plus.store().getLong(STATE_BORDER_TIME, 0);
            long want = ready ? stricter(idleMinutes() * 60_000L, border) : borderOnly ? Math.max(border, 0) : 0;
            if (dpm.getMaximumTimeToLock(admin) != want) dpm.setMaximumTimeToLock(admin, want);
            Plus.store().setLong(STATE_IDLE, want);
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not set the idle timeout", e);
        }
        // The PIN at least every N hours, even when fingerprint or face are used (Android 8+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                long own = pinHours() > 0 ? pinHours() * HOUR_MS : 0;
                long border = Plus.store().getLong(STATE_BORDER_STRONG, 0);
                long want = ready ? strongAuthValue(stricter(own, border)) : borderOnly ? strongAuthValue(border) : 0;
                if (dpm.getRequiredStrongAuthTimeout(admin) != want) dpm.setRequiredStrongAuthTimeout(admin, want);
                Plus.store().setLong(STATE_PIN, want);
            } catch (RuntimeException e) {
                DebugLog.e("Lock: could not set the strong-auth timeout", e);
            }
        }
    }

    // For border mode (FeatSafety), work profile: make the idle timeout and the PIN interval at
    // most these (milliseconds; 0 = no override for that one) until clearBorderOverride(). The
    // stricter of these and the Locking page's own settings applies; Android keeps the PIN
    // interval between 1 and 72 hours. Kept across restarts and put back by maintain(). Applied
    // only while the work profile has a lock of its own (see applyTimeouts(); ready() says
    // whether it is now), and before Android 9, where Shelter cannot tell, whenever the profile
    // is secured. Any thread.
    public static void setBorderOverride(Context context, long maxTimeToLockMs, long strongAuthTimeoutMs) {
        if (!Utility.isProfileOwner(context)) return;
        synchronized (POLICY_LOCK) {
            Plus.store().setLong(STATE_BORDER_TIME, Math.max(0, maxTimeToLockMs));
            Plus.store().setLong(STATE_BORDER_STRONG, Math.max(0, strongAuthTimeoutMs));
            applyTimeouts(context, ready(context));
        }
        DebugLog.d("Lock: border mode timeouts " + maxTimeToLockMs + " ms, PIN every " + strongAuthTimeoutMs + " ms");
        scheduleKeep(context);
    }

    // Border mode ended: the Locking page's own settings (or none) apply again. Any thread.
    public static void clearBorderOverride(Context context) {
        if (!Utility.isProfileOwner(context)) return;
        synchronized (POLICY_LOCK) {
            Plus.store().remove(STATE_BORDER_TIME);
            Plus.store().remove(STATE_BORDER_STRONG);
            applyTimeouts(context, ready(context));
        }
        DebugLog.d("Lock: border mode timeouts cleared");
        scheduleKeep(context);
    }

    // Lets the personal side open ui/LockRecoveryActivity in the work profile. Shelter's start-up
    // clears every cross-profile filter; onPoliciesEnforced puts this one back right after, and
    // it is added again before each lock. Adding an existing one is a no-op for the system.
    static void addEntryFilter(Context context) {
        try {
            IntentFilter filter = new IntentFilter(ACTION_TOOLS);
            Plus.dpm(context).addCrossProfileIntentFilter(Plus.admin(context), filter,
                    DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not add the filter of the lock screens", e);
        }
    }

    // A light, non-waking check every half hour while something needs keeping in place: "no
    // fingerprint or face" (other parts of Shelter change the same lock-screen flags, for example
    // when border mode ends), and border mode's timeouts (they wait for an own work lock). The
    // way to the lock screens needs no check: onPoliciesEnforced puts it back each time it is
    // removed.
    static void scheduleKeep(Context context) {
        try {
            PendingIntent pi = Plus.alarmIntent(context, ACTION_KEEP, null, CODE_KEEP);
            AlarmManager am = context.getSystemService(AlarmManager.class);
            if (am == null) return;
            boolean needed = Plus.store().getBoolean(PREF_NO_BIO, false) || borderOverrideActive();
            if (needed) {
                am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + AlarmManager.INTERVAL_HALF_HOUR,
                        AlarmManager.INTERVAL_HALF_HOUR, pi);
            } else {
                am.cancel(pi);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not schedule the check", e);
        }
    }

    // =========================================================================================
    // Work profile: locking
    // =========================================================================================

    // Locks the work profile now. Returns an error message or null.
    static String lockProfile(Context context, boolean cold, String reason) {
        // With "one lock" lockNow() would switch the screen off and lock the whole phone
        if (!ready(context)) return context.getString(R.string.lockplus_err_own_lock);
        if (cold && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return context.getString(R.string.lockplus_err_android, "8");
        }
        // Lock with every switch in place (another part of Shelter may have just changed the
        // lock-screen flags), and make sure the recovery screen can be reached once the profile
        // is locked: after that, nothing can put the way in back until the work PIN is typed
        maintain(context, true);
        addEntryFilter(context);
        Bundle event = new Bundle();
        event.putString("reason", reason);
        event.putBoolean("cold", cold);
        try {
            if (cold) {
                // The profile's apps, Shelter included, are stopped by this: report first
                Api.workEvent("work_locked", event);
                Plus.dpm(context).lockNow(DevicePolicyManager.FLAG_EVICT_CREDENTIAL_ENCRYPTION_KEY);
            } else {
                Plus.dpm(context).lockNow();
                Api.workEvent("work_locked", event);
            }
            DebugLog.d("Lock: work profile locked (" + reason + (cold ? ", cold" : "") + ")");
            return null;
        } catch (UnsupportedOperationException e) {
            return context.getString(R.string.lockplus_err_cold_unsupported);
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not lock the work profile", e);
            return e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
        }
    }

    private static boolean workAppOnScreen(Context context, Set<String> onScreen) {
        // Shelter's own screens in the work profile come and go whenever the personal side
        // talks to it; they do not count as using the work profile
        for (String pkg : onScreen) if (!pkg.equals(context.getPackageName())) return true;
        return false;
    }

    private static PendingIntent leaveAlarm(Context context) {
        return Plus.alarmIntent(context, ACTION_LEAVE, null, CODE_LEAVE);
    }

    private static void lockAfterLeaving(Context context) {
        if (leaveMinutes() < 0) return;
        if (workAppOnScreen(context, Watch.onScreen())) return;
        String err = lockProfile(context, Plus.store().getBoolean(PREF_LEAVE_COLD, false), "leave");
        if (err != null) DebugLog.d("Lock: not locked after leaving: " + err);
    }

    // plus.lockIdle: like plus.lockHarden with idleMinutes, so it can only make the lock stronger
    // (sooner, or on). Switching it off or making it later needs plus.lockStrong.
    private static Bundle setIdle(Context context, Bundle args) {
        Integer minutes = integer(args, "minutes");
        if (minutes == null) return PlusCommands.error(args.containsKey("minutes")
                ? "minutes must be a whole number" : "Missing argument: minutes");
        if (minutes < 0 || minutes > 24 * 60) return PlusCommands.error("minutes must be between 0 and 1440");
        Bundle a = new Bundle();
        a.putInt("idleMinutes", minutes);
        Bundle r = setStrong(context, a, false);
        if (r.getBoolean("ok")) r.putInt("minutes", idleMinutes());
        return r;
    }

    // plus.lockOnLeave: like plus.lockHarden with leaveMinutes and leaveCold, so it can only make
    // the lock stronger. Switching it off, a longer time or no cold lock needs plus.lockStrong.
    private static Bundle setOnLeave(Context context, Bundle args) {
        Integer minutes = integer(args, "minutes");
        if (minutes == null) return PlusCommands.error(args.containsKey("minutes")
                ? "minutes must be a whole number" : "Missing argument: minutes");
        if (minutes < -1 || minutes > 24 * 60) return PlusCommands.error("minutes must be between -1 and 1440");
        Boolean cold = bool(args, "cold");
        if (args.containsKey("cold") && cold == null) return PlusCommands.error("cold must be true or false");
        Bundle a = new Bundle();
        a.putInt("leaveMinutes", minutes);
        if (cold != null) a.putBoolean("leaveCold", cold);
        Bundle r = setStrong(context, a, false);
        if (r.getBoolean("ok")) {
            r.putInt("minutes", leaveMinutes());
            r.putBoolean("cold", Plus.store().getBoolean(PREF_LEAVE_COLD, false));
        }
        return r;
    }

    // Idle lock: 0 is off, otherwise fewer minutes is stronger
    private static boolean weakerIdle(int want, int current) {
        return current > 0 && (want == 0 || want > current);
    }

    // Lock on leaving: -1 is off, 0 right away, otherwise fewer minutes is stronger
    private static boolean weakerLeave(int want, int current) {
        return current >= 0 && (want < 0 || want > current);
    }

    // =========================================================================================
    // Work profile: stronger work lock
    // =========================================================================================

    private static final String[] COMPLEXITIES = {"none", "low", "medium", "high"};

    static int complexityRank(String c) {
        for (int i = 0; i < COMPLEXITIES.length; i++) if (COMPLEXITIES[i].equals(c)) return i;
        return -1;
    }

    static int complexityValue(String c) {
        switch (c) {
            case "low":
                return DevicePolicyManager.PASSWORD_COMPLEXITY_LOW;
            case "medium":
                return DevicePolicyManager.PASSWORD_COMPLEXITY_MEDIUM;
            case "high":
                return DevicePolicyManager.PASSWORD_COMPLEXITY_HIGH;
            default:
                return DevicePolicyManager.PASSWORD_COMPLEXITY_NONE;
        }
    }

    // How long the PIN may go unasked; 0 is Android's default of 72 hours
    private static int effectiveHours(int hours) {
        return hours <= 0 ? 72 : hours;
    }

    // Every setting of the work lock in one place: plus.lockHarden (allowWeaker = false: only
    // makes the lock stronger, safe for any automation app), plus.lockStrong (either way), and
    // through them plus.lockIdle and plus.lockOnLeave.
    private static Bundle setStrong(Context context, Bundle args, boolean allowWeaker) {
        // Read and check every argument first, so nothing is half applied
        Boolean separate = bool(args, "separate");
        if (args.containsKey("separate") && separate == null) return PlusCommands.error("separate must be true or false");
        Boolean biometrics = bool(args, "biometrics");
        if (args.containsKey("biometrics") && biometrics == null) return PlusCommands.error("biometrics must be true or false");
        String complexity = string(args, "complexity");
        if (complexity != null) {
            complexity = complexity.trim().toLowerCase(Locale.ROOT);
            if (complexityRank(complexity) < 0) return PlusCommands.error("complexity must be none, low, medium or high");
        }
        Integer pinHours = integer(args, "pinHours");
        if (args.containsKey("pinHours") && pinHours == null) return PlusCommands.error("pinHours must be a whole number");
        if (pinHours != null && (pinHours < 0 || pinHours > 72)) return PlusCommands.error("pinHours must be between 0 and 72");
        Integer idle = integer(args, "idleMinutes");
        if (args.containsKey("idleMinutes") && idle == null) return PlusCommands.error("idleMinutes must be a whole number");
        if (idle != null && (idle < 0 || idle > 24 * 60)) return PlusCommands.error("idleMinutes must be between 0 and 1440");
        Integer leave = integer(args, "leaveMinutes");
        if (args.containsKey("leaveMinutes") && leave == null) return PlusCommands.error("leaveMinutes must be a whole number");
        if (leave != null && (leave < -1 || leave > 24 * 60)) return PlusCommands.error("leaveMinutes must be between -1 and 1440");
        Boolean leaveCold = bool(args, "leaveCold");
        if (args.containsKey("leaveCold") && leaveCold == null) return PlusCommands.error("leaveCold must be true or false");
        if (separate == null && biometrics == null && complexity == null && pinHours == null
                && idle == null && leave == null && leaveCold == null) {
            return PlusCommands.error("Nothing to change: give separate, biometrics, complexity, pinHours, "
                    + "idleMinutes, leaveMinutes or leaveCold");
        }

        boolean curSeparate = Plus.store().getBoolean(PREF_SEPARATE, false);
        boolean curNoBio = Plus.store().getBoolean(PREF_NO_BIO, false);
        if (!allowWeaker) {
            String weaker = context.getString(R.string.lockplus_err_weaker);
            if (separate != null && !separate && curSeparate) return PlusCommands.error(weaker);
            if (biometrics != null && biometrics && curNoBio) return PlusCommands.error(weaker);
            if (complexity != null && complexityRank(complexity) < complexityRank(complexity())) return PlusCommands.error(weaker);
            if (pinHours != null && effectiveHours(pinHours) > effectiveHours(pinHours())) return PlusCommands.error(weaker);
            if (idle != null && weakerIdle(idle, idleMinutes())) return PlusCommands.error(weaker);
            if (leave != null && weakerLeave(leave, leaveMinutes())) return PlusCommands.error(weaker);
            if (Boolean.FALSE.equals(leaveCold) && Plus.store().getBoolean(PREF_LEAVE_COLD, false)) {
                return PlusCommands.error(weaker);
            }
        }

        if (Boolean.FALSE.equals(separate)) {
            // Back to "one lock" would hand these over to the phone's own lock screen
            boolean noBio = biometrics != null ? !biometrics : curNoBio;
            String cx = complexity != null ? complexity : complexity();
            int hours = pinHours != null ? pinHours : pinHours();
            int newIdle = idle != null ? idle : idleMinutes();
            int newLeave = leave != null ? leave : leaveMinutes();
            if (newIdle > 0 || newLeave >= 0 || noBio || !"none".equals(cx) || hours > 0) {
                return PlusCommands.error(context.getString(R.string.lockplus_err_separate_needed));
            }
        }
        if (Boolean.TRUE.equals(separate) && Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return PlusCommands.error(context.getString(R.string.lockplus_err_android, "9"));
        }
        if (complexity != null && !"none".equals(complexity) && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return PlusCommands.error(context.getString(R.string.lockplus_err_android, "12"));
        }
        if (pinHours != null && pinHours > 0 && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return PlusCommands.error(context.getString(R.string.lockplus_err_android, "8"));
        }
        if (Boolean.TRUE.equals(leaveCold) && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return PlusCommands.error(context.getString(R.string.lockplus_err_android, "8"));
        }
        // These would reach the phone's own lock screen while the profile shares the phone's lock
        // (the idle timeout would limit the phone's screen timeout, lockNow() lock the phone)
        boolean tightening = Boolean.FALSE.equals(biometrics)
                || (complexity != null && !"none".equals(complexity))
                || (pinHours != null && pinHours > 0)
                || (idle != null && idle > 0)
                || (leave != null && leave >= 0);
        if (tightening && !ready(context)) return PlusCommands.error(context.getString(R.string.lockplus_err_own_lock));

        if (separate != null) Plus.store().setBoolean(PREF_SEPARATE, separate);
        if (biometrics != null) Plus.store().setBoolean(PREF_NO_BIO, !biometrics);
        if (complexity != null) Plus.store().setString(PREF_COMPLEXITY, complexity);
        if (pinHours != null) Plus.store().setInt(PREF_PIN_HOURS, pinHours);
        if (idle != null) Plus.store().setInt(PREF_IDLE, idle);
        if (leave != null) {
            Plus.store().setInt(PREF_LEAVE, leave);
            if (leave < 0) Plus.cancelAlarm(context, leaveAlarm(context));
            sWorkWasOnScreen = false;
        }
        if (leaveCold != null) Plus.store().setBoolean(PREF_LEAVE_COLD, leaveCold);
        // With any of these on, the profile must keep its own lock
        if (tightening && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Plus.store().setBoolean(PREF_SEPARATE, true);
        applyPolicies(context);
        scheduleKeep(context);
        // The watcher runs while "lock when I leave" is on
        if (leave != null) Watch.sync(context);

        Bundle r = PlusCommands.ok();
        r.putBoolean("separate", Plus.store().getBoolean(PREF_SEPARATE, false));
        r.putBoolean("biometrics", !Plus.store().getBoolean(PREF_NO_BIO, false));
        r.putString("complexity", complexity());
        r.putInt("pinHours", pinHours());
        r.putInt("idleMinutes", idleMinutes());
        r.putInt("leaveMinutes", leaveMinutes());
        r.putBoolean("leaveCold", Plus.store().getBoolean(PREF_LEAVE_COLD, false));
        r.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
        int sufficient = passwordSufficient(context);
        r.putBoolean("passwordSufficientKnown", sufficient >= 0);
        r.putBoolean("passwordSufficient", sufficient != 0);
        return r;
    }

    // =========================================================================================
    // Work profile: recovery code
    // =========================================================================================
    // The code is never stored. Android keeps a "reset password token" derived from it (with a
    // random salt kept here), and a separate check value lets Shelter tell a mistyped code from
    // a wrong one before asking Android. 100 random bits make guessing pointless; wrong tries
    // still slow down after five.

    private static final char[] CODE_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();
    private static final int CODE_LENGTH = 20;

    static boolean recoverySet() {
        String check = Plus.store().getString(PREF_REC_CHECK, null);
        return check != null && !check.isEmpty();
    }

    public static boolean tokenActive(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !recoverySet()) return false;
        try {
            return Plus.dpm(context).isResetPasswordTokenActive(Plus.admin(context));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String newCode() {
        SecureRandom random = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < CODE_LENGTH; i++) {
            if (i > 0 && i % 4 == 0) b.append('-');
            b.append(CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)]);
        }
        return b.toString();
    }

    // Upper case, without spaces and dashes; letters that look alike count as the same
    static String normalize(String code) {
        StringBuilder b = new StringBuilder();
        for (char c : code.toUpperCase(Locale.ROOT).toCharArray()) {
            if (c == 'O') c = '0';
            if (c == 'I' || c == 'L') c = '1';
            if (c == 'U') c = 'V';
            for (char a : CODE_ALPHABET) {
                if (a == c) {
                    b.append(c);
                    break;
                }
            }
        }
        return b.toString();
    }

    private static byte[] digest(String algorithm, String purpose, byte[] salt, String code) {
        try {
            MessageDigest md = MessageDigest.getInstance(algorithm);
            md.update(purpose.getBytes(StandardCharsets.UTF_8));
            md.update(salt);
            md.update(code.getBytes(StandardCharsets.UTF_8));
            return md.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] token(byte[] salt, String normalized) {
        // 64 bytes; Android wants at least 32
        return digest("SHA-512", "shelter-plus-recovery-token:", salt, normalized);
    }

    private static String check(byte[] salt, String normalized) {
        return hex(digest("SHA-256", "shelter-plus-recovery-check:", salt, normalized));
    }

    private static Bundle recoverySetup(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
            // 8.0 has the token, but only 8.1 lets Shelter's recovery screen open over the work lock
            return PlusCommands.error(context.getString(R.string.lockplus_err_android, "8.1"));
        }
        if (!ready(context)) return PlusCommands.error(context.getString(R.string.lockplus_err_own_lock));
        String code = newCode();
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String normalized = normalize(code);
        try {
            if (!Plus.dpm(context).setResetPasswordToken(Plus.admin(context), token(salt, normalized))) {
                return PlusCommands.error(context.getString(R.string.lockplus_rec_err_refused));
            }
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not set the recovery token", e);
            return PlusCommands.error(context.getString(R.string.lockplus_rec_err_refused) + " (" + e.getMessage() + ")");
        }
        Plus.store().setString(PREF_REC_SALT, hex(salt));
        Plus.store().setString(PREF_REC_CHECK, check(salt, normalized));
        Plus.store().setInt(PREF_REC_FAILS, 0);
        Plus.store().setLong(PREF_REC_WAIT, 0);
        addEntryFilter(context);
        scheduleKeep(context);
        DebugLog.d("Lock: a new recovery code was set up");
        Bundle r = PlusCommands.ok();
        r.putString("code", code);
        r.putBoolean("active", tokenActive(context));
        return r;
    }

    private static Bundle recoveryRemove(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                Plus.dpm(context).clearResetPasswordToken(Plus.admin(context));
            } catch (RuntimeException e) {
                DebugLog.e("Lock: could not clear the recovery token", e);
            }
        }
        Plus.store().remove(PREF_REC_SALT);
        Plus.store().remove(PREF_REC_CHECK);
        Plus.store().remove(PREF_REC_FAILS);
        Plus.store().remove(PREF_REC_WAIT);
        scheduleKeep(context);
        return PlusCommands.ok();
    }

    // Seconds still to wait after too many wrong codes, or 0
    private static long waitSeconds() {
        long until = Plus.store().getLong(PREF_REC_WAIT, 0);
        long left = until - System.currentTimeMillis();
        return left > 0 ? (left + 999) / 1000 : 0;
    }

    private static void wrongCode() {
        int fails = Plus.store().getInt(PREF_REC_FAILS, 0) + 1;
        Plus.store().setInt(PREF_REC_FAILS, fails);
        if (fails >= 5) {
            // 30 s, 1 min, 2 min, ... up to a day
            long wait = Math.min(24 * 3600_000L, 30_000L << Math.min(fails - 5, 20));
            Plus.store().setLong(PREF_REC_WAIT, System.currentTimeMillis() + wait);
        }
    }

    // Checks a code. Returns null if it is the right one, otherwise the error to answer with.
    private static Bundle verify(Context context, String code) {
        if (!recoverySet()) return PlusCommands.error(context.getString(R.string.lockplus_rec_err_none));
        long wait = waitSeconds();
        if (wait > 0) {
            int w = (int) Math.min(wait, Integer.MAX_VALUE);
            Bundle e = PlusCommands.error(context.getResources().getQuantityString(R.plurals.lockplus_rec_err_wait_n, w, w));
            e.putLong("waitSeconds", wait);
            return e;
        }
        String normalized = normalize(code);
        if (normalized.length() != CODE_LENGTH) {
            return PlusCommands.error(context.getString(R.string.lockplus_rec_err_format));
        }
        byte[] salt = unhex(Plus.store().getString(PREF_REC_SALT, ""));
        String expected = Plus.store().getString(PREF_REC_CHECK, "");
        if (salt == null || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                check(salt, normalized).getBytes(StandardCharsets.UTF_8))) {
            wrongCode();
            Bundle e = PlusCommands.error(context.getString(R.string.lockplus_rec_err_wrong));
            e.putBoolean("wrongCode", true);
            e.putLong("waitSeconds", waitSeconds());
            return e;
        }
        return null;
    }

    private static Bundle recoveryCheck(Context context, String code) {
        Bundle refused = verify(context, code);
        if (refused != null && refused.getBoolean("wrongCode")) {
            // A wrong code is an answer, not a failure of the command
            Bundle r = PlusCommands.ok();
            r.putBoolean("valid", false);
            r.putLong("waitSeconds", refused.getLong("waitSeconds"));
            return r;
        }
        if (refused != null) return refused;
        Plus.store().setInt(PREF_REC_FAILS, 0);
        Bundle r = PlusCommands.ok();
        r.putBoolean("valid", true);
        r.putBoolean("active", tokenActive(context));
        return r;
    }

    // Sets a new work PIN (or password) with the recovery code. Also used by the recovery screen.
    public static Bundle recover(Context context, String code, String pin) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return PlusCommands.error(context.getString(R.string.lockplus_err_android, "8.1"));
        }
        Bundle refused = verify(context, code);
        if (refused != null) return refused;
        if (pin == null || pin.length() < 4) return PlusCommands.error(context.getString(R.string.lockplus_rec_err_short));
        if (!tokenActive(context)) return PlusCommands.error(context.getString(R.string.lockplus_rec_err_inactive));
        byte[] salt = unhex(Plus.store().getString(PREF_REC_SALT, ""));
        if (salt == null) return PlusCommands.error(context.getString(R.string.lockplus_rec_err_none));
        try {
            boolean done = Plus.dpm(context).resetPasswordWithToken(Plus.admin(context), pin,
                    token(salt, normalize(code)), 0);
            // Android answers "false" (it does not throw) when the PIN is too short or too simple
            // for the strength the profile requires; the code and token were checked above
            if (!done) return PlusCommands.error(rejectedPin(context));
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not reset the work PIN", e);
            return PlusCommands.error(context.getString(R.string.lockplus_rec_err_rejected) + " (" + e.getMessage() + ")");
        }
        Plus.store().setInt(PREF_REC_FAILS, 0);
        Plus.store().setLong(PREF_REC_WAIT, 0);
        DebugLog.d("Lock: the work PIN was reset with the recovery code");
        Api.workEvent("work_pin_recovered", null);
        return PlusCommands.ok();
    }

    // Why Android may have refused a new PIN: the strength the work profile requires, if any
    private static String rejectedPin(Context context) {
        DevicePolicyManager dpm = Plus.dpm(context);
        String complexity = "none";
        boolean required = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                int c = dpm.getRequiredPasswordComplexity();
                if (c == DevicePolicyManager.PASSWORD_COMPLEXITY_HIGH) complexity = "high";
                else if (c == DevicePolicyManager.PASSWORD_COMPLEXITY_MEDIUM) complexity = "medium";
                else if (c == DevicePolicyManager.PASSWORD_COMPLEXITY_LOW) complexity = "low";
                required = c != DevicePolicyManager.PASSWORD_COMPLEXITY_NONE;
            } catch (RuntimeException e) {
                // Unknown
            }
        }
        try {
            // The older kind of requirement (quality, minimum length), from any part of Shelter
            ComponentName admin = Plus.admin(context);
            required |= dpm.getPasswordQuality(admin) > DevicePolicyManager.PASSWORD_QUALITY_UNSPECIFIED
                    || dpm.getPasswordMinimumLength(admin) > 0;
        } catch (RuntimeException e) {
            // Unknown
        }
        if (!required) return context.getString(R.string.lockplus_rec_err_rejected);
        String text = context.getString(R.string.lockplus_rec_err_weak);
        if ("high".equals(complexity)) text += " " + context.getString(R.string.lockplus_rec_err_weak_high);
        else if ("medium".equals(complexity)) text += " " + context.getString(R.string.lockplus_rec_err_weak_medium);
        return text;
    }

    private static String hex(byte[] bytes) {
        StringBuilder b = new StringBuilder();
        for (byte x : bytes) b.append(String.format(Locale.ROOT, "%02x", x));
        return b.toString();
    }

    private static byte[] unhex(String s) {
        if (s == null || s.isEmpty() || s.length() % 2 != 0) return null;
        byte[] out = new byte[s.length() / 2];
        try {
            for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }

    // =========================================================================================
    // Work profile: fingerprint check
    // =========================================================================================

    private static Bundle biometricCheck(Context context) {
        Bundle r = PlusCommands.ok();
        Boolean separate = separate(context);
        boolean secure = secure(context);
        boolean shelterOff = false;
        try {
            shelterOff = (Plus.dpm(context).getKeyguardDisabledFeatures(Plus.admin(context)) & biometricFlags()) != 0;
        } catch (RuntimeException e) {
            // Unknown
        }
        r.putBoolean("separate", Boolean.TRUE.equals(separate));
        r.putBoolean("secure", secure);
        r.putBoolean("shelterOff", shelterOff);

        String state;
        String action = null;
        int text;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            state = "old_android";
            text = R.string.lockplus_bio_old;
            action = "worklock";
        } else {
            int strong, weak;
            try {
                android.hardware.biometrics.BiometricManager bm =
                        context.getSystemService(android.hardware.biometrics.BiometricManager.class);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    strong = bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG);
                    weak = bm.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK);
                } else {
                    strong = bm.canAuthenticate();
                    weak = strong;
                }
            } catch (RuntimeException e) {
                DebugLog.e("Lock: could not ask about biometrics", e);
                strong = weak = -1;
            }
            r.putInt("strong", strong);
            r.putInt("weak", weak);
            if (shelterOff) {
                // Shelter's own switch also keeps work apps from using fingerprint and face
                state = "shelter";
                text = R.string.lockplus_bio_shelter;
                action = "shelter";
            } else if (!secure) {
                state = "no_lock";
                text = R.string.lockplus_bio_no_lock;
                action = "worklock";
            } else if (strong == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS) {
                state = "ok";
                text = R.string.lockplus_bio_ok;
            } else if (strong == android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE
                    && weak != android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS) {
                state = "no_hardware";
                text = R.string.lockplus_bio_no_hardware;
            } else if (weak == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS) {
                state = "weak_only";
                text = R.string.lockplus_bio_weak_only;
            } else if (strong == android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                state = "none_enrolled";
                if (Boolean.TRUE.equals(separate)) {
                    text = R.string.lockplus_bio_enroll_work;
                    action = "enroll";
                } else {
                    text = R.string.lockplus_bio_enroll_phone;
                    action = "personal";
                }
            } else if (strong == android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED) {
                state = "update_required";
                text = R.string.lockplus_bio_update;
            } else if (strong == android.hardware.biometrics.BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE) {
                state = "unavailable";
                text = Boolean.TRUE.equals(separate) ? R.string.lockplus_bio_unavailable_separate
                        : R.string.lockplus_bio_unavailable;
                action = Boolean.TRUE.equals(separate) ? "enroll" : "personal";
            } else {
                state = "unknown";
                text = R.string.lockplus_bio_unknown;
                action = "worklock";
            }
        }
        r.putString("state", state);
        r.putString("text", context.getString(text));
        if (action != null) r.putString("action", action);
        return r;
    }

    // =========================================================================================
    // Work profile: "blocked by your admin"
    // =========================================================================================

    static CharSequence shortText(Context context) {
        String custom = Plus.store().getString(PREF_SUPPORT_TEXT, "");
        return custom == null || custom.isEmpty() ? context.getString(R.string.lockplus_support_short_default) : custom;
    }

    static CharSequence longText(Context context) {
        String custom = Plus.store().getString(PREF_SUPPORT_LONG, "");
        return custom == null || custom.isEmpty() ? context.getString(R.string.lockplus_support_long_default) : custom;
    }

    // plus.lockSupport: only switches the texts on and off. Android shows them as coming from the
    // system or "your admin", so choosing their words is plus.lockSupportText's job (delete/expose
    // access): any app could otherwise put a phishing message there.
    private static Bundle setSupport(Context context, Bundle args) {
        Boolean on = bool(args, "on");
        if (on == null) return PlusCommands.error(args.containsKey("on") ? "on must be true or false" : "Missing argument: on");
        if (args.containsKey("text") || args.containsKey("longText")) {
            return PlusCommands.error("text and longText are set with plus.lockSupportText");
        }
        Plus.store().setBoolean(PREF_SUPPORT, on);
        applyPolicies(context);
        Bundle r = PlusCommands.ok();
        r.putString("text", shortText(context).toString());
        return r;
    }

    // plus.lockSupportText: the user's own words (empty = Shelter's), and optionally on / off
    private static Bundle setSupportText(Context context, Bundle args) {
        String text = string(args, "text"), longText = string(args, "longText");
        if (text == null && longText == null) return PlusCommands.error("Missing argument: text or longText");
        Boolean on = bool(args, "on");
        if (args.containsKey("on") && on == null) return PlusCommands.error("on must be true or false");
        if (text != null && text.trim().length() > 200) return PlusCommands.error("text can have at most 200 characters");
        if (longText != null && longText.trim().length() > 2000) return PlusCommands.error("longText can have at most 2000 characters");
        if (text != null) Plus.store().setString(PREF_SUPPORT_TEXT, text.trim());
        if (longText != null) Plus.store().setString(PREF_SUPPORT_LONG, longText.trim());
        if (on != null) Plus.store().setBoolean(PREF_SUPPORT, on);
        applyPolicies(context);
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", Plus.store().getBoolean(PREF_SUPPORT, false));
        r.putString("text", shortText(context).toString());
        return r;
    }

    // =========================================================================================
    // Personal profile: pausing the whole work profile (quiet mode)
    // =========================================================================================
    // Android lets only the home app and the system pause a profile. The shell, which Shizuku
    // runs as, may do it too (ShizukuShellService.setQuietMode). Turning it back on asks for the
    // work PIN if the profile has one of its own: Android does that itself.

    public interface Done {
        // Always on the main thread
        void done(boolean ok, String message);
    }

    // The personal side remembers which user the work profile is, for when it is paused
    public static void rememberWorkUser(int userId) {
        if (userId > 0) Plus.store().setInt(PREF_WORK_USER, userId);
    }

    static UserHandle workProfile(Context context) {
        UserManager um = context.getSystemService(UserManager.class);
        UserHandle me = android.os.Process.myUserHandle();
        List<UserHandle> profiles;
        try {
            profiles = um.getUserProfiles();
        } catch (RuntimeException e) {
            return null;
        }
        int stored = Plus.store().getInt(PREF_WORK_USER, -1);
        // UserHandle#hashCode() is the numeric id
        for (UserHandle h : profiles) if (!h.equals(me) && h.hashCode() == stored) return h;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                // Profiles in which Shelter is installed: the work profile, not a private space
                List<UserHandle> targets = context.getSystemService(android.content.pm.CrossProfileApps.class)
                        .getTargetUserProfiles();
                if (!targets.isEmpty()) return targets.get(0);
            } catch (RuntimeException e) {
                // Fall back to any other profile
            }
        }
        for (UserHandle h : profiles) if (!h.equals(me)) return h;
        return null;
    }

    // The work profile answers, so it is not paused: a "paused" notice left over goes away
    public static void clearPausedNotice(Context context) {
        if (!isPaused(context)) PlusNotify.cancel(context, ID_PAUSED);
    }

    static boolean isPaused(Context context) {
        UserHandle work = workProfile(context);
        try {
            return work != null && context.getSystemService(UserManager.class).isQuietModeEnabled(work);
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Shelter itself, where Android lets it (it is the home app). true if it was done.
    private static Boolean tryDirect(Context context, UserHandle work, boolean quiet) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null;
        try {
            return context.getSystemService(UserManager.class).requestQuietModeEnabled(quiet, work);
        } catch (SecurityException e) {
            return null;
        } catch (RuntimeException e) {
            DebugLog.e("Lock: quiet mode refused", e);
            return null;
        }
    }

    // Pause (quiet = true) or resume, from Shelter's own page. The answer comes later.
    public static void setPaused(Context context, boolean quiet, Done done) {
        Context app = context.getApplicationContext();
        UserHandle work = workProfile(app);
        if (work == null) {
            done.done(false, app.getString(R.string.lockplus_pause_err_profile));
            return;
        }
        Boolean direct = tryDirect(app, work, quiet);
        if (direct != null) {
            afterPause(app, quiet, direct, done);
            return;
        }
        String err = shizukuProblem(app);
        if (err != null) {
            done.done(false, err);
            return;
        }
        viaShizuku(app, work, quiet, done);
    }

    // Is Shizuku ready to be used without asking? null if it is, otherwise what is missing
    static String shizukuProblem(Context context) {
        if (!ShizukuHelper.isAvailable()) return context.getString(R.string.lockplus_pause_err_shizuku);
        if (!ShizukuHelper.hasPermission()) return context.getString(R.string.lockplus_pause_err_shizuku_allow);
        return null;
    }

    private static void viaShizuku(Context app, UserHandle work, boolean quiet, Done done) {
        final int id = work.hashCode();
        ShizukuHelper.runInShell((quiet ? "pause" : "resume") + " the work profile",
                shell -> shell.setQuietMode(id, quiet), 20_000L, (ok, output) -> {
                    if (!ok) {
                        done.done(false, app.getString(R.string.lockplus_pause_err_failed, output));
                        return;
                    }
                    afterPause(app, quiet, output == null || !output.contains("confirm"), done);
                });
    }

    private static void afterPause(Context app, boolean quiet, boolean finished, Done done) {
        if (quiet) {
            PlusNotify.postWithAction(app, ID_PAUSED, app.getString(R.string.lockplus_paused_title),
                    app.getString(R.string.lockplus_paused_text), app.getString(R.string.lockplus_paused_resume),
                    resumeButton(app), 0);
            Api.emit(app, "work_paused", null);
            done.done(true, app.getString(R.string.lockplus_paused_title));
        } else {
            PlusNotify.cancel(app, ID_PAUSED);
            Api.emit(app, finished ? "work_resumed" : "work_resume_asked", null);
            done.done(true, app.getString(finished ? R.string.lockplus_resumed : R.string.lockplus_resume_asked));
        }
    }

    // The "Resume" button of the paused notice. Resuming opens Android's work PIN screen, and a
    // button that sends a broadcast leaves the notification shade open: the PIN screen then
    // opens behind it and nothing seems to happen (since Android 12 an app may no longer close
    // the shade itself). A button that opens an activity makes Android close the shade. So it
    // opens ui.ActionActivity (RESUME_WORK), which sends the broadcast the button used to send
    // (resumeFromNotice()) and is gone at once.
    private static PendingIntent resumeButton(Context context) {
        Intent intent = net.typeblog.shelter.ui.ActionActivity.intent(context,
                        net.typeblog.shelter.ui.ActionActivity.RESUME_WORK)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        return PendingIntent.getActivity(context, CODE_RESUME_NOW, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    // For ui.ActionActivity (RESUME_WORK): resume as the paused notice's button always did. As a
    // broadcast, so PlusReceiver keeps Shelter running until Shizuku has answered (asyncAlarms).
    public static void resumeFromNotice(Context context) {
        context.sendBroadcast(new Intent(context, PlusReceiver.class).setAction(ACTION_RESUME_NOW));
    }

    // From an automation app: what can be checked at once is answered at once, the rest by event
    private static Bundle startPause(Context context, boolean quiet) {
        Context app = context.getApplicationContext();
        UserHandle work = workProfile(app);
        if (work == null) return PlusCommands.error(app.getString(R.string.lockplus_pause_err_profile));
        Boolean direct = tryDirect(app, work, quiet);
        if (direct != null) {
            afterPause(app, quiet, direct, (ok, message) -> { });
            Bundle r = PlusCommands.ok();
            r.putBoolean("done", direct);
            return r;
        }
        String err = shizukuProblem(app);
        if (err != null) return PlusCommands.error(err);
        viaShizuku(app, work, quiet, (ok, message) -> {
            if (!ok) failed(app, quiet, message);
        });
        Bundle r = PlusCommands.ok();
        r.putBoolean("pending", true);
        return r;
    }

    private static void failed(Context app, boolean quiet, String message) {
        DebugLog.d("Lock: could not " + (quiet ? "pause" : "resume") + " the work profile: " + message);
        Bundle b = new Bundle();
        b.putBoolean("pause", quiet);
        b.putString("error", message);
        Api.emit(app, "work_pause_failed", b);
    }

    // From an alarm or the notification. Shizuku, then its shell process, answer later. These
    // actions are in asyncAlarms(), so PlusReceiver holds the broadcast while onAlarm waits for
    // the answer on a thread of its own (waitForAnswer), and Android keeps Shelter running
    // meanwhile. The hold has a time limit, and Android may stop Shelter after it, so the
    // progress is written down and a check comes a minute later: if nothing has answered by
    // then, it tries once more, and then tells the user.
    private static final long PAUSE_CHECK_DELAY = 60_000L;
    // A little less than PlusReceiver lets a broadcast be held; long enough for Shizuku to come
    // up (8 s at most, whenShizukuReady) and for the shell to answer (20 s at most, viaShizuku)
    private static final long PAUSE_WAIT = PlusReceiver.ASYNC_LIMIT - 5_000L;

    interface Job {
        void start(Runnable finished);
    }

    // Starts a job that answers later on the main thread (as it always ran) and, on
    // PlusReceiver's own thread, waits until it calls finished (or PAUSE_WAIT has passed).
    // Called on the main thread, it does not wait.
    private static void waitForAnswer(Job job) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            job.start(() -> { });
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                job.start(latch::countDown);
            } catch (RuntimeException e) {
                DebugLog.e("Lock: could not pause or resume the work profile", e);
                latch.countDown();
            }
        });
        try {
            if (!latch.await(PAUSE_WAIT, TimeUnit.MILLISECONDS)) {
                DebugLog.d("Lock: no answer yet, the check alarm will look again");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void startBackgroundPause(Context context, boolean quiet, Runnable finished) {
        Context app = context.getApplicationContext();
        Plus.store().setString(PREF_PAUSE_PENDING, quiet ? "pause" : "resume");
        Plus.store().setInt(PREF_PAUSE_TRIES, 1);
        Plus.setAlarm(app, System.currentTimeMillis() + PAUSE_CHECK_DELAY, pauseCheckAlarm(app));
        backgroundPause(app, quiet, finished);
    }

    private static PendingIntent pauseCheckAlarm(Context context) {
        return Plus.alarmIntent(context, ACTION_PAUSE_CHECK, null, CODE_PAUSE_CHECK);
    }

    // An answer came (either way): nothing left to check
    private static void pauseAnswered(Context app) {
        Plus.store().setString(PREF_PAUSE_PENDING, "");
        Plus.cancelAlarm(app, pauseCheckAlarm(app));
    }

    private static void checkBackgroundPause(Context context, Runnable finished) {
        Context app = context.getApplicationContext();
        String pending = Plus.store().getString(PREF_PAUSE_PENDING, "");
        if (pending == null || pending.isEmpty()) {
            finished.run();
            return;
        }
        boolean quiet = "pause".equals(pending);
        if (isPaused(app) == quiet) {
            // Done, only the answer was lost: show what the answer would have shown
            pauseAnswered(app);
            afterPause(app, quiet, true, (ok, message) -> { });
            finished.run();
            return;
        }
        int tries = Plus.store().getInt(PREF_PAUSE_TRIES, 1);
        if (tries < 2) {
            DebugLog.d("Lock: no answer to " + pending + " the work profile, trying again");
            Plus.store().setInt(PREF_PAUSE_TRIES, tries + 1);
            Plus.setAlarm(app, System.currentTimeMillis() + PAUSE_CHECK_DELAY, pauseCheckAlarm(app));
            backgroundPause(app, quiet, finished);
            return;
        }
        pauseAnswered(app);
        notifyFailed(app, quiet, app.getString(R.string.lockplus_pause_err_no_answer));
        finished.run();
    }

    // The process may have just started, and Shizuku hands over its connection a moment later.
    // finished runs once the answer has been handled, whatever it was.
    private static void backgroundPause(Context context, boolean quiet, Runnable finished) {
        Context app = context.getApplicationContext();
        UserHandle work = workProfile(app);
        if (work == null) {
            pauseAnswered(app);
            finished.run();
            return;
        }
        Boolean direct = tryDirect(app, work, quiet);
        if (direct != null) {
            pauseAnswered(app);
            afterPause(app, quiet, direct, (ok, message) -> { });
            finished.run();
            return;
        }
        whenShizukuReady(() -> {
            String err = shizukuProblem(app);
            if (err != null) {
                pauseAnswered(app);
                notifyFailed(app, quiet, err);
                finished.run();
                return;
            }
            viaShizuku(app, work, quiet, (ok, message) -> {
                pauseAnswered(app);
                if (!ok) notifyFailed(app, quiet, message);
                finished.run();
            });
        });
    }

    private static void notifyFailed(Context app, boolean quiet, String message) {
        failed(app, quiet, message);
        PlusNotify.post(app, ID_PAUSE_FAILED, app.getString(quiet
                ? R.string.lockplus_pause_failed_title : R.string.lockplus_resume_failed_title), message, null);
    }

    private static void whenShizukuReady(Runnable then) {
        Handler handler = new Handler(Looper.getMainLooper());
        if (ShizukuHelper.isAvailable()) {
            handler.post(then);
            return;
        }
        final boolean[] once = new boolean[]{false};
        final rikka.shizuku.Shizuku.OnBinderReceivedListener[] listener = new rikka.shizuku.Shizuku.OnBinderReceivedListener[1];
        final Runnable finish = () -> {
            if (once[0]) return;
            once[0] = true;
            try {
                rikka.shizuku.Shizuku.removeBinderReceivedListener(listener[0]);
            } catch (Throwable e) {
                // Never added
            }
            then.run();
        };
        listener[0] = () -> handler.post(finish);
        try {
            rikka.shizuku.Shizuku.addBinderReceivedListenerSticky(listener[0]);
        } catch (Throwable e) {
            handler.post(finish);
            return;
        }
        // Shizuku not running at all: give up after a while
        handler.postDelayed(finish, 8000);
    }

    private static Bundle pauseStatus(Context context) {
        Bundle r = PlusCommands.ok();
        UserHandle work = workProfile(context);
        r.putBoolean("found", work != null);
        r.putBoolean("paused", isPaused(context));
        r.putBoolean("shizuku", ShizukuHelper.isAvailable());
        r.putBoolean("shizukuAllowed", ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission());
        r.putInt("pauseAt", Plus.store().getInt(PREF_PAUSE_AT, -1));
        r.putInt("resumeAt", Plus.store().getInt(PREF_RESUME_AT, -1));
        return r;
    }

    private static Bundle setPauseSchedule(Context context, Bundle args) {
        Integer pauseAt = integer(args, "pauseAt"), resumeAt = integer(args, "resumeAt");
        if (args.containsKey("pauseAt") && pauseAt == null) return PlusCommands.error("pauseAt must be a whole number");
        if (args.containsKey("resumeAt") && resumeAt == null) return PlusCommands.error("resumeAt must be a whole number");
        if (pauseAt == null && resumeAt == null) return PlusCommands.error("Missing argument: pauseAt or resumeAt");
        if (pauseAt != null && (pauseAt < -1 || pauseAt >= 24 * 60)) return PlusCommands.error("pauseAt must be -1 or a minute of the day (0-1439)");
        if (resumeAt != null && (resumeAt < -1 || resumeAt >= 24 * 60)) return PlusCommands.error("resumeAt must be -1 or a minute of the day (0-1439)");
        if (pauseAt != null) Plus.store().setInt(PREF_PAUSE_AT, pauseAt);
        if (resumeAt != null) Plus.store().setInt(PREF_RESUME_AT, resumeAt);
        schedulePause(context);
        Bundle r = PlusCommands.ok();
        r.putInt("pauseAt", Plus.store().getInt(PREF_PAUSE_AT, -1));
        r.putInt("resumeAt", Plus.store().getInt(PREF_RESUME_AT, -1));
        return r;
    }

    static void schedulePause(Context context) {
        int pauseAt = Plus.store().getInt(PREF_PAUSE_AT, -1), resumeAt = Plus.store().getInt(PREF_RESUME_AT, -1);
        PendingIntent pause = Plus.alarmIntent(context, ACTION_PAUSE, null, CODE_PAUSE);
        PendingIntent resume = Plus.alarmIntent(context, ACTION_RESUME, null, CODE_RESUME);
        if (pauseAt >= 0) Plus.setAlarm(context, Plus.nextTimeOfDay(pauseAt), pause);
        else Plus.cancelAlarm(context, pause);
        if (resumeAt >= 0) Plus.setAlarm(context, Plus.nextTimeOfDay(resumeAt), resume);
        else Plus.cancelAlarm(context, resume);
    }

    // =========================================================================================
    // Personal profile: opening screens
    // =========================================================================================

    // Opens one of Shelter's lock screens inside the work profile: "recover", "confirm" (type the
    // work PIN once, which switches a new recovery code on) or "enroll" (add a fingerprint).
    // Returns an error message or null.
    public static String openWorkTool(Context context, String mode) {
        Intent intent = new Intent(ACTION_TOOLS);
        try {
            Utility.transferIntentToProfile(context, intent);
        } catch (RuntimeException e) {
            return context.getString(R.string.lockplus_open_err);
        }
        intent.putExtra("mode", mode);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return null;
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not open " + mode + " in the work profile", e);
            return context.getString(R.string.lockplus_open_err);
        }
    }

    // The personal profile's fingerprint settings
    public static boolean openPersonalBiometrics(Context context) {
        List<Intent> candidates = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            candidates.add(new Intent(android.provider.Settings.ACTION_BIOMETRIC_ENROLL));
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            candidates.add(new Intent(android.provider.Settings.ACTION_FINGERPRINT_ENROLL));
        }
        candidates.add(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS));
        return startFirst(context, candidates);
    }

    static boolean startFirst(Context context, List<Intent> candidates) {
        for (Intent i : candidates) {
            if (!(context instanceof Activity)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(i);
                return true;
            } catch (RuntimeException e) {
                // Not on this phone; try the next one
            }
        }
        return false;
    }

    private static Bundle open(Context context, Bundle args) {
        String screen = string(args, "screen");
        if (screen == null) return PlusCommands.error("Missing argument: screen");
        switch (screen) {
            case "recover":
            case "confirm":
            case "enroll": {
                String err = openWorkTool(context, screen);
                return err == null ? PlusCommands.ok() : PlusCommands.error(err);
            }
            case "worklock":
                Utility.openWorkProfileSettings(context, "lock", null);
                return PlusCommands.ok();
            case "security": {
                List<Intent> list = new java.util.ArrayList<>();
                list.add(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS));
                return startFirst(context, list) ? PlusCommands.ok() : PlusCommands.error("No security settings on this phone");
            }
            case "fingerprint":
                return openPersonalBiometrics(context) ? PlusCommands.ok()
                        : PlusCommands.error("No fingerprint settings on this phone");
            default:
                return PlusCommands.error("screen must be recover, confirm, enroll, worklock, security or fingerprint");
        }
    }

    // =========================================================================================
    // Arguments, which automation apps may send as text
    // =========================================================================================

    static Boolean bool(Bundle args, String key) {
        if (args == null || !args.containsKey(key)) return null;
        Object v = args.get(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Integer && ((Integer) v == 0 || (Integer) v == 1)) return (Integer) v == 1;
        if (v instanceof String) {
            String t = ((String) v).trim().toLowerCase(Locale.ROOT);
            if (t.equals("true") || t.equals("yes") || t.equals("on") || t.equals("1")) return true;
            if (t.equals("false") || t.equals("no") || t.equals("off") || t.equals("0")) return false;
        }
        return null;
    }

    static Integer integer(Bundle args, String key) {
        if (args == null || !args.containsKey(key)) return null;
        Object v = args.get(key);
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof Long && (Long) v >= Integer.MIN_VALUE && (Long) v <= Integer.MAX_VALUE) return (int) (long) (Long) v;
        if (v instanceof Double && (Double) v == Math.rint((Double) v)) return (int) (double) (Double) v;
        if (v instanceof String) {
            try {
                return Integer.parseInt(((String) v).trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    static String string(Bundle args, String key) {
        if (args == null || !args.containsKey(key)) return null;
        Object v = args.get(key);
        if (v == null) return null;
        if (v instanceof String) return (String) v;
        if (v instanceof Number || v instanceof Boolean) return String.valueOf(v);
        return null;
    }
}
