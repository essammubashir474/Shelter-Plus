package net.typeblog.shelter.plus;

import android.app.Application;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.ProfilePolicies;
import net.typeblog.shelter.util.Utility;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Feature group: When someone else holds your phone (ideas 6, 9-19 of list 3).
// Border mode, intruder alert, theft triggers, the dead-man's switch, panic, repair-shop mode, the
// cover name and "freeze again when left" live in the work profile (this class and SafetyWatch).
// The duress code, the dial code, hiding Shelter's icon, the recent-apps list, panic apps and
// travel mode live on the personal side (SafetyMain).
// Commands of this group are named "plus.<name>" (work profile) or "main.<name>" (personal side).
public final class FeatSafety extends FeatureGroup {
    // ---- work profile commands ----
    public static final String GET = "plus.safety";
    public static final String APPS = "plus.safetyApps";             // packages (empty = all apps)
    public static final String RESTORE = "plus.safetyRestore";       // unfreeze what an emergency froze
    public static final String PANIC = "plus.panic";                 // level (lock|freeze), reason
    public static final String BORDER_START = "plus.borderStart";    // freeze, lock (both default true)
    public static final String BORDER_END = "plus.borderEnd";
    public static final String REPAIR_START = "plus.repairStart";
    public static final String REPAIR_END = "plus.repairEnd";
    public static final String THEFT = "plus.theft";                 // sim, airplane, usb, unlocks
    public static final String DEADMAN = "plus.deadman";             // days, wipe
    public static final String INTRUDER = "plus.intruder";           // on
    public static final String INTRUDER_CLEAR = "plus.intruderClear";
    public static final String COVER_NAME = "plus.coverName";        // name ("" = none)
    public static final String HIDE_AGAIN = "plus.hideAgain";        // packages

    // ---- personal side commands (answered by SafetyMain) ----
    public static final String M_GET = "main.safety";
    public static final String M_INTRUDER = "main.intruder";         // on
    public static final String M_INTRUDER_CLEAR = "main.intruderClear";
    public static final String M_DURESS = "main.duress";             // code ("" = none), wipe
    public static final String M_DIAL = "main.dialCode";             // on
    public static final String M_HIDE_ICON = "main.hideIcon";        // on
    public static final String M_RECENTS = "main.recents";           // on
    public static final String M_PANIC_RESPONSE = "main.panicResponse"; // response (lock|freeze|wipe), disconnect
    public static final String M_TRAVEL_PACK = "main.travelPack";    // passphrase, packages, labels, plus, replace
    public static final String M_TRAVEL_OPEN = "main.travelOpen";    // passphrase
    public static final String M_TRAVEL_DELETE = "main.travelDelete";

    // Dangerous whatever the arguments: they end a protective mode, can switch a protection off
    // or narrow it, delete data, or replace a setting whose old value the request cannot show
    // (the dead-man's switch also starts its count again, the duress code may stop working).
    // Opening the travel file hands out what it holds (the work apps, the settings and the
    // policies): its answer must never go to every app.
    private static final Set<String> DANGEROUS = new HashSet<>(Arrays.asList(
            RESTORE, BORDER_END, REPAIR_END, DEADMAN, INTRUDER_CLEAR, HIDE_AGAIN,
            M_INTRUDER_CLEAR, M_DURESS, M_PANIC_RESPONSE, M_TRAVEL_OPEN, M_TRAVEL_DELETE));
    // Commands that are harmless when they switch something on, and dangerous otherwise
    // (isDangerous): off weakens a protection or shows a hidden Shelter again
    private static final Set<String> SAFE_WHEN_ON = new HashSet<>(Arrays.asList(
            INTRUDER, M_INTRUDER, M_DIAL, M_HIDE_ICON, M_RECENTS));

    private static final Set<String> WAKING = new HashSet<>(Arrays.asList(
            BORDER_END, REPAIR_END, RESTORE));

    // Arguments of this group that are always text (code, passphrase, reason and response are
    // text for every command already, see Api)
    private static final Set<String> TEXT = new HashSet<>(Arrays.asList(
            "level", "plus", "policies", "pack"));

    // Deriving the travel file's key takes a few seconds
    private static final Set<String> SLOW = new HashSet<>(Arrays.asList(
            M_TRAVEL_PACK, M_TRAVEL_OPEN));

    // The three-hourly check may freeze many apps or delete the profile (dead-man's switch)
    private static final Set<String> ASYNC = new HashSet<>(Arrays.asList(
            SafetyWatch.ACTION_CHECK));

    // ---- settings (work profile) ----
    static final String PREF_APPS = "plus_safety_apps";
    // Both profiles, each its own copy
    static final String PREF_INTRUDER = "plus_safety_intruder";
    static final String PREF_THEFT_SIM = "plus_safety_theft_sim";
    static final String PREF_THEFT_AIRPLANE = "plus_safety_theft_airplane";
    static final String PREF_THEFT_USB = "plus_safety_theft_usb";
    static final String PREF_THEFT_UNLOCKS = "plus_safety_theft_unlocks";   // 0 = off
    static final String PREF_DEADMAN_DAYS = "plus_safety_deadman_days";     // 0 = off
    static final String PREF_DEADMAN_WIPE = "plus_safety_deadman_wipe";
    static final String PREF_HIDE_AGAIN = "plus_safety_hide_again";

    // ---- state. Keys starting with "plus_state_" are never exported (SettingsBackup) ----
    static final String S_FROZEN = "plus_state_safety_frozen";
    static final String S_REACTION = "plus_state_safety_reaction";
    static final String S_BORDER = "plus_state_safety_border";
    static final String S_BORDER_FROZEN = "plus_state_safety_border_frozen";
    static final String S_REPAIR = "plus_state_safety_repair";
    static final String S_REPAIR_FROZEN = "plus_state_safety_repair_frozen";
    static final String S_INTRUDERS = "plus_state_safety_intruders";       // both profiles
    static final String S_INTRUDERS_SEEN = "plus_state_safety_intruders_seen";
    static final String S_FAILS = "plus_state_safety_fails";
    static final String S_FAIL_AT = "plus_state_safety_fail_at";
    // A wrong unlock of this count came while the work profile was locked (see checkUnlocked)
    static final String S_FAIL_LOCKED = "plus_state_safety_fail_locked";
    static final String S_LAST_SEEN = "plus_state_safety_last_seen";
    static final String S_DEADMAN_WARNED = "plus_state_safety_deadman_warned";
    // The duress code with one lock for phone and profile: cold-lock when the screen next goes off
    static final String S_LOCK_AT_SCREEN_OFF = "plus_state_safety_lock_at_screen_off";

    // Notifications
    static final int ID_INTRUDER = 0x5afe01;
    static final int ID_REACTION = 0x5afe02;
    static final int ID_DEADMAN = 0x5afe03;
    static final int ID_DIAL = 0x5afe04;

    private static final long HOUR = 3600_000L;
    private static final long DAY = 24 * HOUR;
    private static final int MAX_LOG = 100;
    // Wrong unlocks count "in a row" only while each follows the one before within this time
    private static final long FAIL_GAP = HOUR;

    @Override
    public Set<String> dangerousCommands() {
        return DANGEROUS;
    }

    // Decided from the command and its arguments only (both profiles must agree). Anything
    // unexpected counts as dangerous.
    @Override
    public boolean isDangerous(String method, Bundle args) {
        if (DANGEROUS.contains(method)) return true;
        if (SAFE_WHEN_ON.contains(method)) return !bool(args, "on", false);
        switch (method) {
            case APPS: {
                // An empty list means every app: the most an emergency can hide. Any other list
                // may be shorter than the one it replaces.
                Object p = args.get("packages");
                return !(p instanceof String[] && ((String[]) p).length == 0);
            }
            case THEFT: {
                // Switching triggers on is harmless; off is not. A number of wrong unlocks may be
                // higher than the one it replaces, so it always counts.
                if (args.containsKey("unlocks")) return true;
                boolean any = false;
                for (String k : new String[]{"sim", "airplane", "usb"}) {
                    if (!args.containsKey(k)) continue;
                    if (!bool(args, k, false)) return true;
                    any = true;
                }
                return !any;
            }
            case M_TRAVEL_PACK:
                // Without replace=true it never touches an existing packed file
                return bool(args, "replace", false);
            default:
                return false;
        }
    }

    @Override
    public Set<String> wakingCommands() {
        return WAKING;
    }

    @Override
    public Set<String> textArgs() {
        return TEXT;
    }

    @Override
    public Set<String> slowCommands() {
        return SLOW;
    }

    @Override
    public Set<String> asyncAlarms() {
        return ASYNC;
    }

    // The theft triggers, the dead-man's switch and border mode need a live process in the work
    // profile: what they listen for is only announced to apps that are running. The receiver
    // itself catches screen-off, so no ticks are needed while the screen is off.
    @Override
    public boolean wantsWatcher() {
        try {
            return SafetyWatch.wanted();
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public void watcherReasons(java.util.Set<Integer> titles) {
        // Nothing, on purpose: anyone who holds the unlocked phone can read the notification, and
        // it must not say that a theft trigger or border mode is set
    }

    // Both profiles, once per process. A restarted process has lost its receivers.
    @Override
    public void onProcessStart(Context context) {
        if (Utility.isProfileOwner(context)) {
            // Listen again for theft signs and unlocks, if they are on
            SafetyWatch.sync(context);
            // Keep the quiet way in open for the duress code and panic apps (in the background)
            SafetyRoute.ensureSoon(context, 0);
        } else if (context instanceof Application) {
            // Keep Shelter's screens out of the recent apps, if that is on
            SafetyMain.onProcessStart((Application) context);
        }
    }

    // Work profile: Shelter has just rebuilt its cross-profile filters and lock-screen flags
    @Override
    public void onPoliciesEnforced(Context context) {
        // The quiet way in for the duress code and panic apps was cleared with the other filters
        SafetyRoute.addNow(context);
        // Another switch may have taken border mode's lock-screen bits away
        reassertBorder(context);
    }

    // Work profile: the slow tick (about once a minute while the screen is on, see wantsWatcher),
    // or every few seconds when another feature watches the screen
    @Override
    public void onTick(Context context, long now) {
        SafetyWatch.tick(context);
        lockIfPending(context);
        checkUnlocked(context);
    }

    @Override
    public void onReschedule(Context context) {
        if (Utility.isProfileOwner(context)) {
            SafetyWatch.sync(context);
            SafetyRoute.ensureSoon(context, 0);
            reassertBorder(context);
            lockIfPending(context);
            checkDeadman(context);
            // After a restart or a cold lock this is the first moment the profile is open again
            postNotices(context);
        }
    }

    // On a thread of its own (asyncAlarms)
    @Override
    public boolean onAlarm(Context context, String action, Intent intent) {
        if (!SafetyWatch.ACTION_CHECK.equals(action)) return false;
        if (Utility.isProfileOwner(context)) {
            SafetyWatch.sync(context);
            SafetyRoute.ensureSoon(context, 0);
            reassertBorder(context);
            lockIfPending(context);
            SafetyWatch.checkStates(context);
            checkUnlocked(context);
            checkDeadman(context);
        }
        return true;
    }

    @Override
    public Bundle handleMain(Context context, String method, Bundle args) {
        if (!method.startsWith("main.")) return null;
        return SafetyMain.handle(context, method, args);
    }

    @Override
    public Bundle handleWork(Context context, String method, Bundle args) {
        switch (method) {
            case GET:
                return get(context, args);
            case APPS: {
                String[] pkgs = args.getStringArray("packages");
                if (pkgs == null) return PlusCommands.error("Missing argument: packages");
                Plus.putSet(PREF_APPS, Plus.setOf(pkgs));
                return PlusCommands.ok();
            }
            case RESTORE:
                return restore(context);
            case PANIC: {
                String level = text(args, "level");
                if (level != null && !"lock".equals(level) && !"freeze".equals(level)) {
                    return PlusCommands.error("level must be lock or freeze");
                }
                String reason = text(args, "reason");
                return panic(context, reason == null || reason.isEmpty() ? "panic" : reason,
                        !"lock".equals(level));
            }
            case BORDER_START:
                return borderStart(context, bool(args, "freeze", true), bool(args, "lock", true));
            case BORDER_END:
                return borderEnd(context);
            case REPAIR_START:
                return repairStart(context);
            case REPAIR_END:
                return repairEnd(context);
            case THEFT:
                return theft(context, args);
            case DEADMAN:
                return deadman(context, args);
            case INTRUDER: {
                if (!args.containsKey("on")) return PlusCommands.error("Missing argument: on");
                Plus.store().setBoolean(PREF_INTRUDER, bool(args, "on", false));
                return PlusCommands.ok();
            }
            case INTRUDER_CLEAR:
                Plus.store().remove(S_INTRUDERS);
                Plus.store().setLong(S_INTRUDERS_SEEN, System.currentTimeMillis());
                return PlusCommands.ok();
            case COVER_NAME:
                return coverName(context, args);
            case HIDE_AGAIN:
                return hideAgain(context, args);
            default:
                return null;
        }
    }

    // ---- small helpers ----

    // Automation apps may send switches and numbers as text
    static boolean bool(Bundle args, String key, boolean def) {
        Object v = args.get(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Integer) return (Integer) v != 0;
        if (v instanceof String) {
            String t = ((String) v).trim().toLowerCase();
            if (t.equals("true") || t.equals("yes") || t.equals("on") || t.equals("1")) return true;
            if (t.equals("false") || t.equals("no") || t.equals("off") || t.equals("0")) return false;
        }
        return def;
    }

    static int integer(Bundle args, String key, int def) {
        Object v = args.get(key);
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof Long) return (int) (long) (Long) v;
        if (v instanceof Double) return (int) (double) (Double) v;
        if (v instanceof String) {
            try {
                return Integer.parseInt(((String) v).trim());
            } catch (NumberFormatException e) {
                return def;
            }
        }
        return def;
    }

    static String text(Bundle args, String key) {
        Object v = args.get(key);
        return v == null ? null : String.valueOf(v);
    }

    private static void addToSet(String key, Collection<String> values) {
        if (values.isEmpty()) return;
        Set<String> set = Plus.getSet(key);
        set.addAll(values);
        Plus.putSet(key, set);
    }

    // Preferences are written in the background. A cold lock (or deleting the profile) ends this
    // process at once: write everything out first.
    private static void flush(Context context) {
        try {
            SharedPreferences prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE);
            prefs.edit().commit();
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not write the settings out", e);
        }
    }

    // Is the phone's lock screen up? (Not the work profile's own lock: that one is closed most of
    // the time while the owner uses the phone.)
    static boolean locked(Context context) {
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        try {
            return keyguard != null && keyguard.isKeyguardLocked();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Someone is using the phone right now: screen on and not locked
    static boolean inUse(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return power != null && power.isInteractive() && keyguard != null && !keyguard.isKeyguardLocked();
    }

    // The work profile has a lock of its own (Android 9 and later can tell)
    static boolean separateLock(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false;
        try {
            return !Plus.dpm(context).isUsingUnifiedPassword(Plus.admin(context));
        } catch (RuntimeException e) {
            return false;
        }
    }

    // The apps an emergency hides: the chosen ones, or every work app
    // except the keyboard in use (without it no work app could be typed into)
    static List<String> protectedApps(Context context) {
        Set<String> chosen = Plus.getSet(PREF_APPS);
        if (!chosen.isEmpty()) return new ArrayList<>(chosen);
        String keyboard = null;
        try {
            String ime = android.provider.Settings.Secure.getString(context.getContentResolver(),
                    android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            if (ime != null && ime.contains("/")) keyboard = ime.substring(0, ime.indexOf('/'));
        } catch (RuntimeException e) {
            // Unknown; nothing to leave out
        }
        // Every app with an icon in the work profile (Plus.visibleApps()), not only the ones the
        // Plus tab counts: the profile's own Play Store, Contacts or Files, and before Android 13
        // a built-in app the user copied (Clock, Camera) must not stay showing in an emergency.
        // The Emergencies page counts only the apps the user added, so its number matches the
        // Plus tab.
        List<String> all = new ArrayList<>();
        for (String pkg : Plus.visibleApps(context)) {
            if (!pkg.equals(keyboard)) all.add(pkg);
        }
        return all;
    }

    // Lock the work profile. "Cold": Android also drops the key to its storage (Android 8 and
    // later), so its data stays encrypted until the PIN is typed again; a fingerprint is not
    // enough then. With one lock for both profiles this locks the whole phone.
    static void lockProfile(Context context, long delay) {
        final Context app = context.getApplicationContext();
        Runnable lock = () -> {
            DevicePolicyManager dpm = Plus.dpm(app);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    dpm.lockNow(DevicePolicyManager.FLAG_EVICT_CREDENTIAL_ENCRYPTION_KEY);
                    return;
                } catch (RuntimeException e) {
                    DebugLog.e("Safety: cold lock not possible, locking normally", e);
                }
            }
            try {
                dpm.lockNow();
            } catch (RuntimeException e) {
                DebugLog.e("Safety: could not lock", e);
            }
        };
        // A delay lets the answer reach Shelter's screen before this process is ended
        if (delay <= 0) lock.run();
        else new Handler(Looper.getMainLooper()).postDelayed(lock, delay);
    }

    // ---- the emergency response ----

    // Hide (freeze) the chosen apps, remember which, and lock the profile (not if lockDelay < 0).
    // Used by panic, the duress code, the theft triggers, too many wrong unlocks and the dead-man's
    // switch.
    static Bundle react(Context context, String reason, boolean freeze, long lockDelay) {
        List<String> changed = freeze ? Plus.setFrozen(context, protectedApps(context), true, true) : new ArrayList<>();
        addToSet(S_FROZEN, changed);
        JSONObject r = new JSONObject();
        try {
            r.put("reason", reason);
            r.put("time", System.currentTimeMillis());
            r.put("count", changed.size());
            r.put("froze", freeze);
            r.put("told", false);
        } catch (JSONException e) {
            // Cannot happen with these values
        }
        Plus.putObject(S_REACTION, r);
        DebugLog.d("Safety: " + reason + ", " + changed.size() + " apps frozen, locking");
        Bundle ev = new Bundle();
        ev.putString("reason", reason);
        ev.putInt("count", changed.size());
        ev.putBoolean("frozen", freeze);
        Api.workEvent("safety_reaction", ev);
        flush(context);
        if (lockDelay >= 0) lockProfile(context, lockDelay);
        Bundle result = PlusCommands.ok();
        result.putInt("count", changed.size());
        return result;
    }

    // The panic button, panic apps and the duress code. The duress code must not give itself
    // away: with one lock for the phone and the work profile, locking now would switch the whole
    // screen off in front of whoever is watching. Then the apps are hidden now, and the cold lock
    // follows the next time the screen goes off. (Before Android 9 Shelter cannot tell which kind
    // of lock there is, and waits as well.)
    static Bundle panic(Context context, String reason, boolean freeze) {
        if (!"duress".equals(reason) || separateLock(context)) return react(context, reason, freeze, 1000);
        Plus.store().setBoolean(S_LOCK_AT_SCREEN_OFF, true);
        Bundle r = react(context, reason, freeze, -1);
        // Listen for the screen going off (and keep the process for it)
        SafetyWatch.sync(context);
        Watch.sync(context);
        return r;
    }

    // Work profile: the duress code or a panic app, sent by the personal side through
    // ui/SafetyRespondActivity. response: freeze | lock | wipe
    public static void respond(Context context, String response, String reason) {
        try {
            if (reason == null || reason.isEmpty()) reason = "panic";
            DebugLog.d("Safety: response " + response + " for " + reason);
            if ("wipe".equals(response)) {
                wipe(context, reason);
            } else if ("lock".equals(response) || "freeze".equals(response)) {
                panic(context, reason, "freeze".equals(response));
            }
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not respond to " + reason, e);
        }
    }

    // Delete the work profile (the dead-man's switch, the duress code, a panic app). If Android
    // refuses, hide the apps and lock instead.
    static void wipe(Context context, String reason) {
        Bundle ev = new Bundle();
        ev.putString("reason", reason);
        Api.workEvent("safety_wipe", ev);
        flush(context);
        try {
            // For the owner of a work profile this removes the profile, nothing else
            Plus.dpm(context).wipeData(0);
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not delete the profile, hiding instead", e);
            panic(context, reason, true);
        }
    }

    // The deferred cold lock of the duress code: carried out once the screen is off (or the phone
    // locked), from the screen-off broadcast, the watcher's tick or the alarm
    static void lockIfPending(Context context) {
        if (!Plus.store().getBoolean(S_LOCK_AT_SCREEN_OFF, false)) return;
        PowerManager power = context.getSystemService(PowerManager.class);
        boolean screenOn = power != null && power.isInteractive();
        if (screenOn && !locked(context)) return;
        Plus.store().remove(S_LOCK_AT_SCREEN_OFF);
        DebugLog.d("Safety: the screen is off, cold-locking after the duress code");
        flush(context);
        lockProfile(context, 0);
        SafetyWatch.sync(context);
        Watch.sync(context);
    }

    static boolean lockPending() {
        return Plus.store().getBoolean(S_LOCK_AT_SCREEN_OFF, false);
    }

    // Has an emergency response already happened since the owner last unlocked?
    static boolean reactedSinceUnlock() {
        return Plus.getObject(S_REACTION).optLong("time", 0) > Plus.store().getLong(S_LAST_SEEN, 0);
    }

    // A theft sign seen by SafetyWatch (SIM, airplane mode, a computer) or too many wrong unlocks
    static void onTheftSign(Context context, String reason, boolean needsLock) {
        if (needsLock && !locked(context)) return;
        if (reactedSinceUnlock()) return;
        react(context, reason, true, 0);
    }

    private static Bundle restore(Context context) {
        Set<String> frozen = Plus.getSet(S_FROZEN);
        List<String> changed = Plus.setFrozen(context, frozen, false, true);
        Plus.store().remove(S_FROZEN);
        Plus.store().remove(S_REACTION);
        // The owner is back before the screen went off: no cold lock after the duress code
        if (lockPending()) {
            Plus.store().remove(S_LOCK_AT_SCREEN_OFF);
            SafetyWatch.sync(context);
            Watch.sync(context);
        }
        PlusNotify.cancel(context, ID_REACTION);
        Bundle r = PlusCommands.ok();
        r.putInt("count", changed.size());
        return r;
    }

    // ---- border and protest mode ----

    static boolean borderActive() {
        return Plus.getObject(S_BORDER).has("since");
    }

    // Fingerprint, face, iris and Smart Lock
    private static int biometricBits() {
        int bits = DevicePolicyManager.KEYGUARD_DISABLE_FINGERPRINT | DevicePolicyManager.KEYGUARD_DISABLE_TRUST_AGENTS;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            bits |= DevicePolicyManager.KEYGUARD_DISABLE_FACE | DevicePolicyManager.KEYGUARD_DISABLE_IRIS;
        }
        return bits;
    }

    private static Bundle borderStart(Context context, boolean freeze, boolean lock) {
        if (borderActive()) {
            Bundle r = PlusCommands.ok();
            r.putBoolean("already", true);
            return r;
        }
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        JSONObject s = new JSONObject();
        ArrayList<String> failed = new ArrayList<>();
        try {
            s.put("since", System.currentTimeMillis());

            // 1. No fingerprint, face or Smart Lock on the phone's own lock screen
            try {
                DevicePolicyManager parent = dpm.getParentProfileInstance(admin);
                int cur = parent.getKeyguardDisabledFeatures(admin);
                int bits = biometricBits();
                s.put("parentAdded", bits & ~cur);
                parent.setKeyguardDisabledFeatures(admin, cur | bits);
            } catch (RuntimeException e) {
                DebugLog.e("Border mode: biometrics of the phone's lock", e);
                failed.add("phoneBiometrics");
            }

            // 2. Work notifications on the lock screen without their content (Shelter's own
            // switch, so its page shows the truth). It only changes its own lock-screen bit.
            boolean wasHidden = ProfilePolicies.get(ProfilePolicies.HIDE_LOCKSCREEN_NOTIFICATIONS);
            s.put("notifWas", wasHidden);
            if (!wasHidden) {
                String err = ProfilePolicies.set(context, ProfilePolicies.HIDE_LOCKSCREEN_NOTIFICATIONS, true);
                if (err != null) failed.add("notifications");
            }

            // 3. ...and no fingerprint or face for the work profile's own lock
            try {
                int cur = dpm.getKeyguardDisabledFeatures(admin);
                int bits = biometricBits();
                s.put("workAdded", bits & ~cur);
                dpm.setKeyguardDisabledFeatures(admin, cur | bits);
            } catch (RuntimeException e) {
                DebugLog.e("Border mode: biometrics of the work lock", e);
                failed.add("workBiometrics");
            }

            // 4. The PIN is needed again after a minute without use, and at least every hour
            // (Android 8+), whatever else could keep the phone open. The work profile's own
            // lock times belong to the Locking group, which keeps this on top of its settings
            // until border mode ends (so the two never undo each other).
            try {
                FeatLock.setBorderOverride(context, 60_000L,
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? HOUR : 0);
            } catch (RuntimeException e) {
                DebugLog.e("Border mode: lock times of the work profile", e);
                failed.add("timeToLock");
            }
            // Marks a border mode whose work lock times the Locking group holds
            s.put("override", true);
            // The phone's own lock (only border mode sets these): put back when it ends
            try {
                DevicePolicyManager parent = dpm.getParentProfileInstance(admin);
                long phone = parent.getMaximumTimeToLock(admin);
                s.put("parentLockWas", phone);
                if (phone == 0 || phone > 60_000L) parent.setMaximumTimeToLock(admin, 60_000L);
            } catch (RuntimeException e) {
                DebugLog.e("Border mode: time to lock of the phone", e);
                if (!failed.contains("timeToLock")) failed.add("timeToLock");
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    DevicePolicyManager parent = dpm.getParentProfileInstance(admin);
                    s.put("parentStrongWas", parent.getRequiredStrongAuthTimeout(admin));
                    parent.setRequiredStrongAuthTimeout(admin, HOUR);
                } catch (RuntimeException e) {
                    DebugLog.e("Border mode: strong authentication timeout of the phone", e);
                    failed.add("strongAuth");
                }
            }
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }

        // 5. Hide the apps
        List<String> changed = freeze ? Plus.setFrozen(context, protectedApps(context), true, true) : new ArrayList<>();
        Plus.putSet(S_BORDER_FROZEN, changed);
        Plus.putObject(S_BORDER, s);
        DebugLog.d("Border mode on, " + changed.size() + " apps frozen" + (failed.isEmpty() ? "" : ", not possible: " + failed));

        Bundle ev = new Bundle();
        ev.putBoolean("on", true);
        Api.workEvent("border_mode", ev);
        SafetyWatch.sync(context);
        Watch.sync(context);
        flush(context);
        // 6. Lock, dropping the key to the profile's storage
        if (lock) lockProfile(context, 1500);

        Bundle r = PlusCommands.ok();
        r.putInt("count", changed.size());
        r.putStringArrayList("failed", failed);
        return r;
    }

    private static Bundle borderEnd(Context context) {
        JSONObject s = Plus.getObject(S_BORDER);
        if (!s.has("since")) {
            Bundle r = PlusCommands.ok();
            r.putBoolean("wasOff", true);
            return r;
        }
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        try {
            DevicePolicyManager parent = dpm.getParentProfileInstance(admin);
            int added = s.optInt("parentAdded", 0);
            if (added != 0) parent.setKeyguardDisabledFeatures(admin, parent.getKeyguardDisabledFeatures(admin) & ~added);
        } catch (RuntimeException e) {
            DebugLog.e("Border mode: could not give the phone's biometrics back", e);
        }
        // The notification switch (it only changes its own lock-screen bit)
        if (!s.optBoolean("notifWas", true)) {
            ProfilePolicies.set(context, ProfilePolicies.HIDE_LOCKSCREEN_NOTIFICATIONS, false);
        }
        try {
            int added = s.optInt("workAdded", 0);
            if (added != 0) dpm.setKeyguardDisabledFeatures(admin, dpm.getKeyguardDisabledFeatures(admin) & ~added);
        } catch (RuntimeException e) {
            DebugLog.e("Border mode: could not give the work biometrics back", e);
        }
        // The work profile's lock times: the Locking group's own settings apply again
        try {
            FeatLock.clearBorderOverride(context);
        } catch (RuntimeException e) {
            DebugLog.e("Border mode: could not hand the work lock times back", e);
        }
        // The bits taken off above may include ones the Locking group wants on ("no fingerprint
        // or face" switched on during border mode): let it put its own back now
        FeatLock.maintain(context, true);
        // The phone's own lock: only border mode sets these, so its saved values go back
        try {
            if (s.has("parentLockWas")) {
                dpm.getParentProfileInstance(admin).setMaximumTimeToLock(admin, s.optLong("parentLockWas", 0));
            }
        } catch (RuntimeException e) {
            DebugLog.e("Border mode: could not restore the phone's time to lock", e);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                if (s.has("parentStrongWas")) {
                    dpm.getParentProfileInstance(admin).setRequiredStrongAuthTimeout(admin, s.optLong("parentStrongWas", 0));
                }
            } catch (RuntimeException e) {
                DebugLog.e("Border mode: could not restore the phone's strong authentication timeout", e);
            }
        }
        List<String> changed = Plus.setFrozen(context, Plus.getSet(S_BORDER_FROZEN), false, true);
        Plus.store().remove(S_BORDER_FROZEN);
        Plus.store().remove(S_BORDER);
        DebugLog.d("Border mode off, " + changed.size() + " apps back");
        Bundle ev = new Bundle();
        ev.putBoolean("on", false);
        Api.workEvent("border_mode", ev);
        SafetyWatch.sync(context);
        Watch.sync(context);
        Bundle r = PlusCommands.ok();
        r.putInt("count", changed.size());
        return r;
    }

    // While border mode is on, keep its biometrics block in place: another switch (the Locking
    // group's fingerprint switch, for one) may clear the same bits. Called after Shelter enforces
    // its policies, on screen-off, by the alarm and when the page loads. Any thread; cheap.
    static void reassertBorder(Context context) {
        JSONObject s = Plus.getObject(S_BORDER);
        if (!s.has("since")) return;
        // Started by an older Shelter, which set the work lock times itself: hand them to the
        // Locking group now, so that the end of border mode gives them back
        if (!s.has("override")) {
            try {
                FeatLock.setBorderOverride(context, 60_000L,
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? HOUR : 0);
            } catch (RuntimeException e) {
                DebugLog.e("Border mode: could not hand the work lock times over", e);
            }
            try {
                s.put("override", true);
                Plus.putObject(S_BORDER, s);
            } catch (JSONException e) {
                // Cannot happen with this value
            }
        }
        int bits = s.optInt("workAdded", 0);
        if (bits == 0) return;
        try {
            DevicePolicyManager dpm = Plus.dpm(context);
            ComponentName admin = Plus.admin(context);
            int cur = dpm.getKeyguardDisabledFeatures(admin);
            if ((cur & bits) != bits) dpm.setKeyguardDisabledFeatures(admin, cur | bits);
        } catch (RuntimeException e) {
            DebugLog.e("Border mode: could not keep biometrics off", e);
        }
    }

    // ---- repair-shop mode ----

    private static Bundle repairStart(Context context) {
        if (Plus.store().getLong(S_REPAIR, 0) > 0) {
            Bundle r = PlusCommands.ok();
            r.putBoolean("already", true);
            return r;
        }
        List<String> changed = Plus.setFrozen(context, protectedApps(context), true, true);
        Plus.putSet(S_REPAIR_FROZEN, changed);
        Plus.store().setLong(S_REPAIR, System.currentTimeMillis());
        Bundle ev = new Bundle();
        ev.putBoolean("on", true);
        Api.workEvent("repair_mode", ev);
        flush(context);
        lockProfile(context, 1500);
        Bundle r = PlusCommands.ok();
        r.putInt("count", changed.size());
        return r;
    }

    private static Bundle repairEnd(Context context) {
        List<String> changed = Plus.setFrozen(context, Plus.getSet(S_REPAIR_FROZEN), false, true);
        Plus.store().remove(S_REPAIR_FROZEN);
        Plus.store().remove(S_REPAIR);
        Bundle ev = new Bundle();
        ev.putBoolean("on", false);
        Api.workEvent("repair_mode", ev);
        Bundle r = PlusCommands.ok();
        r.putInt("count", changed.size());
        return r;
    }

    // ---- theft triggers (SafetyWatch listens; wrong unlocks arrive at onPasswordFailed) ----

    private static Bundle theft(Context context, Bundle args) {
        if (!args.containsKey("sim") && !args.containsKey("airplane") && !args.containsKey("usb")
                && !args.containsKey("unlocks")) {
            return PlusCommands.error("Missing argument: sim, airplane, usb or unlocks");
        }
        // Check the number first, so that a refused request changes nothing
        int n = args.containsKey("unlocks") ? integer(args, "unlocks", -1) : 0;
        if (n < 0 || n > 50) return PlusCommands.error("unlocks must be 0 (off) to 50");
        if (args.containsKey("sim")) Plus.store().setBoolean(PREF_THEFT_SIM, bool(args, "sim", false));
        if (args.containsKey("airplane")) Plus.store().setBoolean(PREF_THEFT_AIRPLANE, bool(args, "airplane", false));
        if (args.containsKey("usb")) Plus.store().setBoolean(PREF_THEFT_USB, bool(args, "usb", false));
        if (args.containsKey("unlocks")) Plus.store().setInt(PREF_THEFT_UNLOCKS, n);
        // What the phone looks like now is what "normal" is
        SafetyWatch.learnBaseline(context);
        SafetyWatch.sync(context);
        Watch.sync(context);
        return PlusCommands.ok();
    }

    // ---- intruder alert and wrong unlocks (ShelterDeviceAdminReceiver) ----

    static void addIntruder(String source, int count) {
        JSONArray log = Plus.getArray(S_INTRUDERS);
        JSONObject entry = new JSONObject();
        try {
            entry.put("t", System.currentTimeMillis());
            entry.put("src", source);
            entry.put("n", count);
        } catch (JSONException e) {
            return;
        }
        log.put(entry);
        // Keep the newest ones
        while (log.length() > MAX_LOG) log.remove(0);
        Plus.putArray(S_INTRUDERS, log);
    }

    // A wrong PIN, pattern or password for the work profile's lock (or, with one lock for both
    // profiles, for the phone's)
    public static void onPasswordFailed(Context context) {
        try {
            long now = System.currentTimeMillis();
            long last = Plus.store().getLong(S_FAIL_AT, 0);
            int fails = Plus.store().getInt(S_FAILS, 0);
            // "In a row": any unlock in between starts the count again (onUnlocked), and so does
            // an hour without wrong tries, in case that unlock went unnoticed (a fingerprint or
            // face does not reach onPasswordSucceeded)
            if (last == 0 || now < last || now - last > FAIL_GAP) fails = 0;
            boolean lockedBefore = fails > 0 && Plus.store().getBoolean(S_FAIL_LOCKED, false);
            fails++;
            Plus.store().setInt(S_FAILS, fails);
            Plus.store().setLong(S_FAIL_AT, now);
            Plus.store().setBoolean(S_FAIL_LOCKED, lockedBefore || workLocked(context));
            if (Plus.store().getBoolean(PREF_INTRUDER, false)) {
                addIntruder("unlock", 1);
                Bundle ev = new Bundle();
                ev.putString("source", "unlock");
                ev.putInt("count", fails);
                Api.workEvent("intruder", ev);
            }
            int limit = Plus.store().getInt(PREF_THEFT_UNLOCKS, 0);
            // The work profile's own lock is shown over an unlocked phone: no "locked" check here
            if (limit > 0 && fails >= limit) onTheftSign(context, "unlocks", false);
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not note a wrong unlock", e);
        }
    }

    // Android sends this (ACTION_PASSWORD_SUCCEEDED) only for a right PIN typed after wrong ones,
    // and only from the unlock screens that report it: the phone's lock screen does, the work
    // PIN prompt does not (see checkUnlocked)
    public static void onPasswordSucceeded(Context context) {
        try {
            onUnlocked(context);
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not note an unlock", e);
        }
    }

    // Is the work profile's own lock (or, with one lock for both, the phone's) closed right now?
    // Asked in the work profile, Android answers for the work profile's lock.
    private static boolean workLocked(Context context) {
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        try {
            return keyguard != null && keyguard.isDeviceLocked();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // A right work PIN does not always reach onPasswordSucceeded. The work PIN prompt (shown by
    // Android's system UI, the BiometricPrompt credential screen on Android 10 and later) tells
    // the device admin about each wrong PIN (onPasswordFailed), but a right one only marks the
    // work profile as unlocked and does not report a successful attempt, and the phone's
    // ACTION_USER_PRESENT (SafetyWatch) only comes for the phone's own lock screen. So after a
    // wrong work PIN the count stayed up, through any number of right ones. If a wrong unlock came while the work profile was locked, and now
    // both the work profile and the phone are open, the right PIN (or a fingerprint) has been
    // given since: the owner is back. Checked on the watcher's tick (about once a minute while
    // the screen is on, which the theft trigger keeps going), by its alarm and when the Safety
    // page or plus.safety asks. Work profile only.
    static void checkUnlocked(Context context) {
        try {
            if (Plus.store().getInt(S_FAILS, 0) <= 0 || !Plus.store().getBoolean(S_FAIL_LOCKED, false)) return;
            if (locked(context) || workLocked(context)) return;
            DebugLog.d("Safety: the work profile was unlocked after a wrong unlock, counting starts again");
            onUnlocked(context);
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not check for an unlock", e);
        }
    }

    // The owner is back: the phone (or the work profile) was unlocked
    static void onUnlocked(Context context) {
        Plus.store().setLong(S_LAST_SEEN, System.currentTimeMillis());
        // A fingerprint unlock after wrong tries does not reach onPasswordSucceeded: the phone's
        // unlock (ACTION_USER_PRESENT, SafetyWatch) resets the count as well, and the work
        // profile's own lock is checked by checkUnlocked()
        Plus.store().setInt(S_FAILS, 0);
        Plus.store().remove(S_FAIL_AT);
        Plus.store().remove(S_FAIL_LOCKED);
        if (Plus.store().getLong(S_DEADMAN_WARNED, 0) > 0) {
            Plus.store().remove(S_DEADMAN_WARNED);
            PlusNotify.cancel(context, ID_DEADMAN);
        }
        SafetyWatch.learnBaseline(context);
        postNotices(context);
    }

    // Told after the next unlock, never on the lock screen: who held the phone should not learn it
    static void postNotices(Context context) {
        try {
            if (locked(context)) return;
            long seen = Plus.store().getLong(S_INTRUDERS_SEEN, 0);
            JSONArray log = Plus.getArray(S_INTRUDERS);
            int count = 0;
            long last = 0;
            for (int i = 0; i < log.length(); i++) {
                JSONObject e = log.optJSONObject(i);
                if (e == null || e.optLong("t") <= seen) continue;
                count += Math.max(1, e.optInt("n", 1));
                last = Math.max(last, e.optLong("t"));
            }
            if (count > 0) {
                PlusNotify.post(context, ID_INTRUDER, context.getString(R.string.safety_intruder_notice_title),
                        context.getString(R.string.safety_intruder_notice_work, count, time(context, last)), null);
                Plus.store().setLong(S_INTRUDERS_SEEN, System.currentTimeMillis());
            }
            JSONObject r = Plus.getObject(S_REACTION);
            if (r.has("time") && !r.optBoolean("told", true)) {
                PlusNotify.post(context, ID_REACTION, context.getString(R.string.safety_reaction_notice_title),
                        context.getResources().getQuantityString(R.plurals.safety_reaction_notice_text_n, r.optInt("count"),
                                reasonText(context, r.optString("reason")), time(context, r.optLong("time")),
                                r.optInt("count")), null);
                r.put("told", true);
                Plus.putObject(S_REACTION, r);
            }
        } catch (RuntimeException | JSONException e) {
            DebugLog.e("Safety: could not post the notices", e);
        }
    }

    public static String time(Context context, long t) {
        java.util.Date d = new java.util.Date(t);
        return android.text.format.DateFormat.getMediumDateFormat(context).format(d) + " "
                + android.text.format.DateFormat.getTimeFormat(context).format(d);
    }

    public static String reasonText(Context context, String reason) {
        if (reason == null) reason = "";
        switch (reason) {
            case "sim": return context.getString(R.string.safety_reason_sim);
            case "airplane": return context.getString(R.string.safety_reason_airplane);
            case "usb": return context.getString(R.string.safety_reason_usb);
            case "unlocks": return context.getString(R.string.safety_reason_unlocks);
            case "deadman": return context.getString(R.string.safety_reason_deadman);
            case "duress": return context.getString(R.string.safety_reason_duress);
            case "panic": return context.getString(R.string.safety_reason_panic);
            case "panicapp": return context.getString(R.string.safety_reason_panicapp);
            default: return reason;
        }
    }

    // ---- dead-man's switch ----

    static boolean deadmanOn() {
        return Plus.store().getInt(PREF_DEADMAN_DAYS, 0) > 0;
    }

    private static Bundle deadman(Context context, Bundle args) {
        if (!args.containsKey("days")) return PlusCommands.error("Missing argument: days");
        int days = integer(args, "days", -1);
        // At least 2: the warning comes a day ahead and must not follow every unlock
        if (days < 0 || days == 1 || days > 365) return PlusCommands.error("days must be 0 (off) or 2 to 365");
        Plus.store().setInt(PREF_DEADMAN_DAYS, days);
        if (args.containsKey("wipe")) Plus.store().setBoolean(PREF_DEADMAN_WIPE, bool(args, "wipe", false));
        // Counting starts now
        Plus.store().setLong(S_LAST_SEEN, System.currentTimeMillis());
        Plus.store().remove(S_DEADMAN_WARNED);
        PlusNotify.cancel(context, ID_DEADMAN);
        SafetyWatch.sync(context);
        Watch.sync(context);
        return PlusCommands.ok();
    }

    // Runs every few hours (SafetyWatch's alarm). Warns a day ahead; acts only when the warning
    // has been up for at least half a day, so that a missed unlock can never act at once.
    static void checkDeadman(Context context) {
        int days = Plus.store().getInt(PREF_DEADMAN_DAYS, 0);
        if (days <= 0) return;
        long now = System.currentTimeMillis();
        if (inUse(context)) {
            onUnlocked(context);
            return;
        }
        long last = Plus.store().getLong(S_LAST_SEEN, 0);
        if (last == 0 || last > now) {
            // Never seen, or the clock went back: start counting now
            Plus.store().setLong(S_LAST_SEEN, now);
            return;
        }
        long idle = now - last;
        long limit = days * DAY;
        long warned = Plus.store().getLong(S_DEADMAN_WARNED, 0);
        boolean wipe = Plus.store().getBoolean(PREF_DEADMAN_WIPE, false);
        if (warned == 0) {
            // A day ahead (half way for a 1-day setting stored by an older version)
            if (idle < Math.max(limit - DAY, limit / 2)) return;
            Plus.store().setLong(S_DEADMAN_WARNED, now);
            PlusNotify.post(context, ID_DEADMAN, context.getString(R.string.safety_deadman_warning_title),
                    context.getString(wipe ? R.string.safety_deadman_warning_wipe : R.string.safety_deadman_warning_hide), null);
            Bundle ev = new Bundle();
            ev.putInt("days", days);
            Api.workEvent("deadman_warning", ev);
            return;
        }
        if (idle < limit || now - warned < 12 * HOUR) return;
        if (reactedSinceUnlock()) return;
        DebugLog.d("Dead-man's switch: not unlocked for " + (idle / DAY) + " days");
        if (wipe) {
            wipe(context, "deadman");
        } else {
            react(context, "deadman", true, 0);
        }
    }

    // ---- cover name ----

    private static Bundle coverName(Context context, Bundle args) {
        if (!args.containsKey("name")) return PlusCommands.error("Missing argument: name");
        String name = text(args, "name");
        name = name == null ? "" : name.trim();
        if (name.length() > 60) return PlusCommands.error("The name is too long (60 characters at most)");
        try {
            Plus.dpm(context).setOrganizationName(Plus.admin(context), name.isEmpty() ? null : name);
        } catch (RuntimeException e) {
            return PlusCommands.error(e.toString());
        }
        return PlusCommands.ok();
    }

    static String coverName(Context context) {
        try {
            CharSequence name = Plus.dpm(context).getOrganizationName(Plus.admin(context));
            return name == null ? "" : name.toString();
        } catch (RuntimeException e) {
            return "";
        }
    }

    // ---- freeze again when left ----
    // Uses Shelter's own per-app rule "freeze right after leaving" (Auto Freeze), which the
    // watcher carries out with usage access. Only rules set here are taken back here.
    private static Bundle hideAgain(Context context, Bundle args) {
        String[] pkgs = args.getStringArray("packages");
        if (pkgs == null) return PlusCommands.error("Missing argument: packages");
        Set<String> wanted = Plus.setOf(pkgs);
        Set<String> before = Plus.getSet(PREF_HIDE_AGAIN);
        for (String p : before) {
            if (!wanted.contains(p) && FreezeAutomation.getRule(p) == 0) {
                FreezeAutomation.setRule(context, p, FreezeAutomation.RULE_DEFAULT);
            }
        }
        for (String p : wanted) FreezeAutomation.setRule(context, p, 0);
        Plus.putSet(PREF_HIDE_AGAIN, wanted);
        Watch.sync(context);
        Bundle r = PlusCommands.ok();
        r.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
        return r;
    }

    // ---- everything at once, for Shelter's page and automation apps ----

    private static Bundle get(Context context, Bundle args) {
        // Shelter's own page counts as the owner being there (dead-man's switch)
        if (args.getBoolean("fromUi", false)) {
            Plus.store().setLong(S_LAST_SEEN, System.currentTimeMillis());
            if (Plus.store().getLong(S_DEADMAN_WARNED, 0) > 0) {
                Plus.store().remove(S_DEADMAN_WARNED);
                PlusNotify.cancel(context, ID_DEADMAN);
            }
        }
        SafetyWatch.sync(context);
        reassertBorder(context);
        checkUnlocked(context);
        Bundle r = PlusCommands.ok();
        Set<String> chosen = Plus.getSet(PREF_APPS);
        r.putStringArray("protectedApps", Plus.toArray(chosen));
        r.putBoolean("allApps", chosen.isEmpty());

        JSONObject border = Plus.getObject(S_BORDER);
        r.putBoolean("border", border.has("since"));
        r.putLong("borderSince", border.optLong("since", 0));
        long repair = Plus.store().getLong(S_REPAIR, 0);
        r.putBoolean("repair", repair > 0);
        r.putLong("repairSince", repair);

        JSONObject reaction = Plus.getObject(S_REACTION);
        r.putStringArray("frozenBySafety", Plus.toArray(Plus.getSet(S_FROZEN)));
        r.putString("reaction", reaction.optString("reason", ""));
        r.putLong("reactionTime", reaction.optLong("time", 0));

        r.putBoolean("theftSim", Plus.store().getBoolean(PREF_THEFT_SIM, false));
        r.putBoolean("theftAirplane", Plus.store().getBoolean(PREF_THEFT_AIRPLANE, false));
        r.putBoolean("theftUsb", Plus.store().getBoolean(PREF_THEFT_USB, false));
        r.putInt("theftUnlocks", Plus.store().getInt(PREF_THEFT_UNLOCKS, 0));

        r.putInt("deadmanDays", Plus.store().getInt(PREF_DEADMAN_DAYS, 0));
        r.putBoolean("deadmanWipe", Plus.store().getBoolean(PREF_DEADMAN_WIPE, false));
        r.putLong("lastSeen", Plus.store().getLong(S_LAST_SEEN, 0));

        r.putBoolean("intruder", Plus.store().getBoolean(PREF_INTRUDER, false));
        r.putString("intruders", Plus.getArray(S_INTRUDERS).toString());

        r.putString("coverName", coverName(context));
        r.putStringArray("hideAgain", Plus.toArray(Plus.getSet(PREF_HIDE_AGAIN)));
        r.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
        r.putBoolean("separateLock", separateLock(context));
        r.putBoolean("coldLock", Build.VERSION.SDK_INT >= Build.VERSION_CODES.O);
        return r;
    }
}
