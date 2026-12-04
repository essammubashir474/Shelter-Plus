package net.typeblog.shelter.plus;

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
    public static final String M_TRAVEL_PACK = "main.travelPack";    // passphrase, packages, labels, plus
    public static final String M_TRAVEL_OPEN = "main.travelOpen";    // passphrase
    public static final String M_TRAVEL_DELETE = "main.travelDelete";

    private static final Set<String> DANGEROUS = new HashSet<>(Arrays.asList(
            // Switch a protection off, or can delete the profile
            BORDER_END, THEFT, DEADMAN, INTRUDER, INTRUDER_CLEAR,
            M_INTRUDER, M_INTRUDER_CLEAR, M_DURESS, M_PANIC_RESPONSE, M_TRAVEL_DELETE));

    private static final Set<String> WAKING = new HashSet<>(Arrays.asList(
            BORDER_END, REPAIR_END, RESTORE));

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
    static final String S_LAST_SEEN = "plus_state_safety_last_seen";
    static final String S_DEADMAN_WARNED = "plus_state_safety_deadman_warned";

    // Notifications
    static final int ID_INTRUDER = 0x5afe01;
    static final int ID_REACTION = 0x5afe02;
    static final int ID_DEADMAN = 0x5afe03;
    static final int ID_DIAL = 0x5afe04;

    private static final long HOUR = 3600_000L;
    private static final long DAY = 24 * HOUR;
    private static final int MAX_LOG = 100;

    @Override
    public Set<String> dangerousCommands() {
        return DANGEROUS;
    }

    @Override
    public Set<String> wakingCommands() {
        return WAKING;
    }

    // The theft triggers, the dead-man's switch and border mode need a live process in the work
    // profile: what they listen for is only announced to apps that are running
    @Override
    public boolean wantsWatcher() {
        try {
            return SafetyWatch.wanted();
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public void onTick(Context context, long now) {
        SafetyWatch.tick(context);
    }

    @Override
    public void onReschedule(Context context) {
        if (Utility.isProfileOwner(context)) {
            SafetyWatch.sync(context);
            reassertBorder(context);
            checkDeadman(context);
            // After a restart or a cold lock this is the first moment the profile is open again
            postNotices(context);
        }
    }

    @Override
    public boolean onAlarm(Context context, String action, Intent intent) {
        if (!SafetyWatch.ACTION_CHECK.equals(action)) return false;
        if (Utility.isProfileOwner(context)) {
            SafetyWatch.sync(context);
            reassertBorder(context);
            SafetyWatch.checkStates(context);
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
                return react(context, reason == null || reason.isEmpty() ? "panic" : reason,
                        !"lock".equals(level), 1000);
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

    // The apps an emergency hides: the chosen ones, or every app the user put into the profile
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
        List<String> all = new ArrayList<>();
        for (ApplicationInfo info : Plus.userApps(context)) {
            if (!info.packageName.equals(keyboard)) all.add(info.packageName);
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

    // Hide (freeze) the chosen apps, remember which, and lock the profile. Used by panic, the
    // duress code, the theft triggers, too many wrong unlocks and the dead-man's switch.
    static Bundle react(Context context, String reason, boolean freeze, long lockDelay) {
        List<String> changed = freeze ? Plus.setFrozen(context, protectedApps(context), true) : new ArrayList<>();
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
        lockProfile(context, lockDelay);
        Bundle result = PlusCommands.ok();
        result.putInt("count", changed.size());
        return result;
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
        List<String> changed = Plus.setFrozen(context, frozen, false);
        Plus.store().remove(S_FROZEN);
        Plus.store().remove(S_REACTION);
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
            // switch, so its page shows the truth). It sets the profile's lock features anew.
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

            // 4. The PIN is needed again after a minute without use...
            try {
                long work = dpm.getMaximumTimeToLock(admin);
                s.put("lockWas", work);
                if (work == 0 || work > 60_000L) dpm.setMaximumTimeToLock(admin, 60_000L);
                DevicePolicyManager parent = dpm.getParentProfileInstance(admin);
                long phone = parent.getMaximumTimeToLock(admin);
                s.put("parentLockWas", phone);
                if (phone == 0 || phone > 60_000L) parent.setMaximumTimeToLock(admin, 60_000L);
            } catch (RuntimeException e) {
                DebugLog.e("Border mode: time to lock", e);
                failed.add("timeToLock");
            }
            // ...and at least every hour, whatever else could keep the phone open (Android 8+)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    s.put("strongWas", dpm.getRequiredStrongAuthTimeout(admin));
                    dpm.setRequiredStrongAuthTimeout(admin, HOUR);
                    DevicePolicyManager parent = dpm.getParentProfileInstance(admin);
                    s.put("parentStrongWas", parent.getRequiredStrongAuthTimeout(admin));
                    parent.setRequiredStrongAuthTimeout(admin, HOUR);
                } catch (RuntimeException e) {
                    DebugLog.e("Border mode: strong authentication timeout", e);
                    failed.add("strongAuth");
                }
            }
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }

        // 5. Hide the apps
        List<String> changed = freeze ? Plus.setFrozen(context, protectedApps(context), true) : new ArrayList<>();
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
        // The notification switch first: it sets the profile's lock features anew
        if (!s.optBoolean("notifWas", true)) {
            ProfilePolicies.set(context, ProfilePolicies.HIDE_LOCKSCREEN_NOTIFICATIONS, false);
        }
        try {
            int added = s.optInt("workAdded", 0);
            if (added != 0) dpm.setKeyguardDisabledFeatures(admin, dpm.getKeyguardDisabledFeatures(admin) & ~added);
        } catch (RuntimeException e) {
            DebugLog.e("Border mode: could not give the work biometrics back", e);
        }
        try {
            if (s.has("lockWas")) dpm.setMaximumTimeToLock(admin, s.optLong("lockWas", 0));
            if (s.has("parentLockWas")) {
                dpm.getParentProfileInstance(admin).setMaximumTimeToLock(admin, s.optLong("parentLockWas", 0));
            }
        } catch (RuntimeException e) {
            DebugLog.e("Border mode: could not restore the time to lock", e);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                if (s.has("strongWas")) dpm.setRequiredStrongAuthTimeout(admin, s.optLong("strongWas", 0));
                if (s.has("parentStrongWas")) {
                    dpm.getParentProfileInstance(admin).setRequiredStrongAuthTimeout(admin, s.optLong("parentStrongWas", 0));
                }
            } catch (RuntimeException e) {
                DebugLog.e("Border mode: could not restore the strong authentication timeout", e);
            }
        }
        List<String> changed = Plus.setFrozen(context, Plus.getSet(S_BORDER_FROZEN), false);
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

    // Shelter's other switches set the work profile's lock features from scratch when Shelter
    // starts; while border mode is on, put the biometrics block back
    static void reassertBorder(Context context) {
        JSONObject s = Plus.getObject(S_BORDER);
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
        List<String> changed = Plus.setFrozen(context, protectedApps(context), true);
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
        List<String> changed = Plus.setFrozen(context, Plus.getSet(S_REPAIR_FROZEN), false);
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
        if (args.containsKey("sim")) Plus.store().setBoolean(PREF_THEFT_SIM, bool(args, "sim", false));
        if (args.containsKey("airplane")) Plus.store().setBoolean(PREF_THEFT_AIRPLANE, bool(args, "airplane", false));
        if (args.containsKey("usb")) Plus.store().setBoolean(PREF_THEFT_USB, bool(args, "usb", false));
        if (args.containsKey("unlocks")) {
            int n = integer(args, "unlocks", 0);
            if (n < 0 || n > 50) return PlusCommands.error("unlocks must be 0 (off) to 50");
            Plus.store().setInt(PREF_THEFT_UNLOCKS, n);
        }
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
            int fails = Plus.store().getInt(S_FAILS, 0) + 1;
            Plus.store().setInt(S_FAILS, fails);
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

    public static void onPasswordSucceeded(Context context) {
        try {
            Plus.store().setInt(S_FAILS, 0);
            onUnlocked(context);
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not note an unlock", e);
        }
    }

    // The owner is back: the phone (or the work profile) was unlocked
    static void onUnlocked(Context context) {
        Plus.store().setLong(S_LAST_SEEN, System.currentTimeMillis());
        // A fingerprint unlock after wrong tries does not reach onPasswordSucceeded
        Plus.store().setInt(S_FAILS, 0);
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
                        context.getString(R.string.safety_reaction_notice_text, reasonText(context, r.optString("reason")),
                                time(context, r.optLong("time")), r.optInt("count")), null);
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
        if (days < 0 || days > 365) return PlusCommands.error("days must be 0 (off) to 365");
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
            if (idle < limit - DAY) return;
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
            Bundle ev = new Bundle();
            ev.putString("reason", "deadman");
            Api.workEvent("safety_wipe", ev);
            flush(context);
            try {
                // For the owner of a work profile this removes the profile, nothing else
                Plus.dpm(context).wipeData(0);
            } catch (RuntimeException e) {
                DebugLog.e("Dead-man's switch: could not delete the profile, hiding instead", e);
                react(context, "deadman", true, 0);
            }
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
