package net.typeblog.shelter.plus;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.Base64;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.ui.CalculatorActivity;
import net.typeblog.shelter.ui.DummyActivity;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

// The personal side of FeatSafety: the duress code (in the calculator disguise), the intruder log
// of Shelter's own lock and calculator, the dial code, hiding Shelter's icon and its entry in the
// recent apps, the answer to panic apps (PanicKit), and travel mode's packed file.
public final class SafetyMain {
    private SafetyMain() {
    }

    // Starts with "plus_calc_code": never exported, like the calculator's own code
    static final String PREF_DURESS = "plus_calc_code_duress";
    static final String PREF_DURESS_WIPE = "plus_safety_duress_wipe";
    static final String PREF_RECENTS = "plus_safety_recents";
    static final String PREF_PANIC_RESPONSE = "plus_safety_panic_response";   // lock | freeze | wipe
    // Which app may trigger the panic response (only ever set on this phone, never imported)
    static final String S_PANIC_APP = "plus_state_safety_panic_app";
    static final String S_DIAL_OK = "plus_state_safety_dial_ok";
    static final String S_ICON_HIDDEN = "plus_state_safety_icon_hidden";
    static final String S_ICON_DISGUISED = "plus_state_safety_icon_disguised";
    static final String S_ICON_VERSION = "plus_state_safety_icon_version";
    static final String S_TRAVEL = "plus_state_safety_travel";
    static final String S_WORK_LOCK = "plus_state_safety_work_lock";

    // *#*#7435837#*#*: "SHELTER" on the phone's keypad. Fixed in the manifest (SafetySecretCodeReceiver).
    public static final String DIAL_CODE = "7435837";
    static final String DIAL_RECEIVER = "net.typeblog.shelter.plus.SafetySecretCodeReceiver";
    private static final String MAIN_SCREEN = "net.typeblog.shelter.ui.MainScreenActivity";
    private static final String TRAVEL_FILE = "safety_travel.pack";

    static Bundle handle(Context context, String method, Bundle args) {
        try {
            return handleChecked(context, method, args);
        } catch (IllegalArgumentException e) {
            // An argument of the wrong kind (see text())
            return PlusCommands.error(e.getMessage());
        }
    }

    private static Bundle handleChecked(Context context, String method, Bundle args) {
        switch (method) {
            case FeatSafety.M_GET:
                return get(context);
            case FeatSafety.M_INTRUDER:
                if (!args.containsKey("on")) return PlusCommands.error("Missing argument: on");
                Plus.store().setBoolean(FeatSafety.PREF_INTRUDER, FeatSafety.bool(args, "on", false));
                return PlusCommands.ok();
            case FeatSafety.M_INTRUDER_CLEAR:
                Plus.store().remove(FeatSafety.S_INTRUDERS);
                Plus.store().setLong(FeatSafety.S_INTRUDERS_SEEN, System.currentTimeMillis());
                return PlusCommands.ok();
            case FeatSafety.M_DURESS:
                return setDuress(context, args);
            case FeatSafety.M_DIAL:
                if (!args.containsKey("on")) return PlusCommands.error("Missing argument: on");
                setDial(context, FeatSafety.bool(args, "on", false));
                return PlusCommands.ok();
            case FeatSafety.M_HIDE_ICON:
                if (!args.containsKey("on")) return PlusCommands.error("Missing argument: on");
                return setIconHidden(context, FeatSafety.bool(args, "on", false));
            case FeatSafety.M_RECENTS: {
                if (!args.containsKey("on")) return PlusCommands.error("Missing argument: on");
                boolean on = FeatSafety.bool(args, "on", false);
                Plus.store().setBoolean(PREF_RECENTS, on);
                applyRecents(context, on);
                return PlusCommands.ok();
            }
            case FeatSafety.M_PANIC_RESPONSE:
                return panicResponse(args);
            case FeatSafety.M_TRAVEL_PACK:
                return travelPack(context, args);
            case FeatSafety.M_TRAVEL_OPEN:
                return travelOpen(context, args);
            case FeatSafety.M_TRAVEL_DELETE: {
                File f = new File(context.getFilesDir(), TRAVEL_FILE);
                if (f.exists() && !f.delete()) return PlusCommands.error("Could not delete the file");
                Plus.store().remove(S_TRAVEL);
                return PlusCommands.ok();
            }
            default:
                return null;
        }
    }

    private static Bundle get(Context context) {
        Bundle r = PlusCommands.ok();
        r.putBoolean("intruder", Plus.store().getBoolean(FeatSafety.PREF_INTRUDER, false));
        r.putString("intruders", Plus.getArray(FeatSafety.S_INTRUDERS).toString());
        r.putBoolean("calculatorCode", !Plus.store().getString(CalculatorActivity.PREF_CODE, "").isEmpty());
        r.putBoolean("duressSet", !duressCode().isEmpty());
        r.putBoolean("duressWipe", Plus.store().getBoolean(PREF_DURESS_WIPE, false));
        r.putBoolean("dialCode", dialOn(context));
        r.putString("dialNumber", "*#*#" + DIAL_CODE + "#*#*");
        r.putBoolean("dialTested", Plus.store().getBoolean(S_DIAL_OK, false));
        r.putBoolean("iconHidden", iconHidden(context));
        r.putBoolean("recents", Plus.store().getBoolean(PREF_RECENTS, false));
        r.putString("panicApp", Plus.store().getString(S_PANIC_APP, ""));
        r.putString("panicResponse", panicResponse());
        JSONObject travel = Plus.getObject(S_TRAVEL);
        boolean packed = travel.has("time") && new File(context.getFilesDir(), TRAVEL_FILE).exists();
        r.putBoolean("travel", packed);
        r.putLong("travelTime", packed ? travel.optLong("time") : 0);
        r.putInt("travelApps", packed ? travel.optInt("apps") : 0);
        return r;
    }

    // ---- intruder alert (Shelter's own lock and the calculator) ----

    // Someone failed Shelter's lock or typed a wrong code into the calculator
    public static void recordIntruder(Context context, String source, int count) {
        try {
            if (!Plus.store().getBoolean(FeatSafety.PREF_INTRUDER, false)) return;
            FeatSafety.addIntruder(source, Math.max(1, count));
            Bundle ev = new Bundle();
            ev.putString("source", source);
            ev.putInt("count", Math.max(1, count));
            Api.emit(context, "intruder", ev);
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not note a failed attempt", e);
        }
    }

    // The owner opened Shelter (lock passed, or the calculator's code typed): tell them what
    // happened since last time
    public static void onOwner(Context context) {
        try {
            long seen = Plus.store().getLong(FeatSafety.S_INTRUDERS_SEEN, 0);
            JSONArray log = Plus.getArray(FeatSafety.S_INTRUDERS);
            int count = 0;
            long last = 0;
            for (int i = 0; i < log.length(); i++) {
                JSONObject e = log.optJSONObject(i);
                if (e == null || e.optLong("t") <= seen) continue;
                count += Math.max(1, e.optInt("n", 1));
                last = Math.max(last, e.optLong("t"));
            }
            if (count == 0) return;
            Plus.store().setLong(FeatSafety.S_INTRUDERS_SEEN, System.currentTimeMillis());
            PlusNotify.post(context, FeatSafety.ID_INTRUDER, context.getString(R.string.safety_intruder_notice_title),
                    context.getString(R.string.safety_intruder_notice_main, count, FeatSafety.time(context, last)),
                    openShelter(context, FeatSafety.ID_INTRUDER));
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not tell about failed attempts", e);
        }
    }

    // ---- arguments that must stay exactly as typed ----

    // The automation API turns text that looks like a number or a switch into one ("0911" becomes
    // 911, "true" becomes true), which would change a code or a passphrase. For those, read the
    // text the automation app sent: the "args" JSON first (it wins over the other extras), then
    // the extra of that name. Returns null if the argument is missing; throws
    // IllegalArgumentException if it was not sent as text (a number cannot keep leading zeros).
    static String text(Context context, Bundle args, String key) {
        if (!args.containsKey(key)) return null;
        Object v = args.get(key);
        // Shelter's own pages pass text as it is
        if (v instanceof String) return (String) v;
        if (context instanceof net.typeblog.shelter.ui.CommandActivity) {
            Intent in = ((Activity) context).getIntent();
            Bundle extras = in == null ? null : in.getExtras();
            if (extras != null) {
                String json = extras.getString(Api.EXTRA_ARGS);
                Object sent = null;
                boolean inJson = false;
                if (json != null && !json.trim().isEmpty()) {
                    try {
                        JSONObject o = new JSONObject(json);
                        if (o.has(key)) {
                            inJson = true;
                            sent = o.get(key);
                        }
                    } catch (JSONException e) {
                        // The API has already refused it
                    }
                }
                if (!inJson) sent = extras.get(key);
                if (sent instanceof String) return (String) sent;
            }
        }
        throw new IllegalArgumentException(key + " must be sent as text (--es " + key
                + ", or a JSON string inside args): as a number it would lose its leading zeros");
    }

    // ---- duress code ----

    public static String duressCode() {
        return Plus.store().getString(PREF_DURESS, "");
    }

    private static Bundle setDuress(Context context, Bundle args) {
        // Read first: a code sent as a number changes nothing at all
        String code = text(context, args, "code");
        if (args.containsKey("wipe")) Plus.store().setBoolean(PREF_DURESS_WIPE, FeatSafety.bool(args, "wipe", false));
        if (code == null) {
            return args.containsKey("wipe") ? PlusCommands.ok() : PlusCommands.error("Missing argument: code");
        }
        code = code.trim();
        if (code.isEmpty()) {
            Plus.store().remove(PREF_DURESS);
            return PlusCommands.ok();
        }
        String real = Plus.store().getString(CalculatorActivity.PREF_CODE, "");
        if (real.isEmpty()) return PlusCommands.error(context.getString(R.string.safety_duress_needs_calculator));
        if (!code.matches("[0-9]{3,15}")) return PlusCommands.error(context.getString(R.string.safety_duress_short));
        if (code.equals(real)) return PlusCommands.error(context.getString(R.string.safety_duress_same));
        Plus.store().setString(PREF_DURESS, code);
        return PlusCommands.ok();
    }

    // The duress code was typed into the calculator. Nothing shows: the calculator just goes on.
    public static void onDuress(Activity activity) {
        boolean wipe = Plus.store().getBoolean(PREF_DURESS_WIPE, false);
        DebugLog.d("Safety: duress code");
        Bundle ev = new Bundle();
        ev.putBoolean("wipe", wipe);
        Api.emit(activity, "duress_code", ev);
        respond(activity, wipe ? "wipe" : "freeze", "duress");
    }

    // Panic and duress: the personal side hands the response to the work profile, without
    // anything on the screen. Returns whether it could be sent. (Whether the work profile is then
    // gone after "wipe" is found out by Shelter's main screen the next time it opens.)
    static boolean respond(Activity activity, String response, String reason) {
        if (!LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_HAS_SETUP)) return false;
        if (!workReachable(activity)) {
            // Paused, or its storage locked: its apps cannot run, and opening it would ask for its
            // PIN on screen
            DebugLog.d("Safety: the work profile is paused or locked, nothing to do for " + reason);
            return false;
        }
        // The quiet way: never asks for the work profile's own PIN on screen
        if (SafetyRoute.send(activity, response, reason)) return true;
        // Shelter's usual way in shows the work PIN screen if the work profile's own lock is
        // closed. Only safe when the work profile has no lock of its own.
        if (workLock() != WORK_LOCK_SHARED) {
            DebugLog.d("Safety: no quiet way into the work profile; nothing done for " + reason
                    + ", so that nothing shows");
            return false;
        }
        if ("wipe".equals(response)) return runInWork(activity, ServiceCommands.WIPE_PROFILE, null);
        Bundle args = new Bundle();
        args.putString("level", "lock".equals(response) ? "lock" : "freeze");
        args.putString("reason", reason);
        return runInWork(activity, FeatSafety.PANIC, args);
    }

    // Does the work profile have a lock of its own? Noted when Shelter's Safety page reads the
    // work profile (Android 9 and later can tell).
    static final int WORK_LOCK_UNKNOWN = -1, WORK_LOCK_SHARED = 0, WORK_LOCK_SEPARATE = 1;

    static int workLock() {
        return Plus.store().getInt(S_WORK_LOCK, WORK_LOCK_UNKNOWN);
    }

    public static void noteWorkLock(boolean separate) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        Plus.store().setInt(S_WORK_LOCK, separate ? WORK_LOCK_SEPARATE : WORK_LOCK_SHARED);
    }

    // Run a command in the work profile through its invisible activity, with no messages on screen
    static boolean runInWork(Context context, String method, Bundle args) {
        try {
            Intent intent = new Intent(DummyActivity.RUN_COMMAND);
            Utility.transferIntentToProfile(context, intent);
            intent.putExtra("method", method);
            intent.putExtra("args", args == null ? new Bundle() : args);
            intent.putExtra("quiet", true);
            Utility.attachLink(context, intent);
            // Nothing should be seen: no animation for the invisible activity
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not reach the work profile for " + method, e);
            return false;
        }
    }

    // Is the work profile running and unlocked (not paused, its storage not locked)?
    static boolean workReachable(Context context) {
        UserManager um = context.getSystemService(UserManager.class);
        if (um == null) return true;
        UserHandle me = android.os.Process.myUserHandle();
        List<UserHandle> profiles;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                profiles = context.getSystemService(android.content.pm.CrossProfileApps.class).getTargetUserProfiles();
            } else {
                profiles = um.getUserProfiles();
            }
        } catch (RuntimeException e) {
            return true;
        }
        boolean any = false;
        for (UserHandle h : profiles) {
            if (h.equals(me)) continue;
            any = true;
            try {
                if (!um.isQuietModeEnabled(h) && um.isUserUnlocked(h)) return true;
            } catch (RuntimeException e) {
                return true;
            }
        }
        // No other profile found: let the attempt itself find out
        return !any;
    }

    // ---- panic apps (PanicKit: Ripple, PanicButton and others) ----

    public static String panicResponse() {
        return Plus.store().getString(PREF_PANIC_RESPONSE, "freeze");
    }

    public static String panicApp() {
        return Plus.store().getString(S_PANIC_APP, "");
    }

    public static void setPanicApp(String pkg) {
        if (pkg == null || pkg.isEmpty()) Plus.store().remove(S_PANIC_APP);
        else Plus.store().setString(S_PANIC_APP, pkg);
    }

    private static Bundle panicResponse(Bundle args) {
        if (FeatSafety.bool(args, "disconnect", false)) {
            setPanicApp(null);
            if (!args.containsKey("response")) return PlusCommands.ok();
        }
        String response = FeatSafety.text(args, "response");
        if (response == null) return PlusCommands.error("Missing argument: response");
        if (!"lock".equals(response) && !"freeze".equals(response) && !"wipe".equals(response)) {
            return PlusCommands.error("response must be lock, freeze or wipe");
        }
        Plus.store().setString(PREF_PANIC_RESPONSE, response);
        return PlusCommands.ok();
    }

    // The connected panic app sent its signal (ui/SafetyPanicActivity)
    public static void onPanicTrigger(Activity activity, String caller) {
        String connected = panicApp();
        if (caller == null || connected.isEmpty() || !connected.equals(caller)) {
            DebugLog.d("Safety: panic signal from " + caller + " ignored (not the connected app)");
            return;
        }
        String response = panicResponse();
        DebugLog.d("Safety: panic signal from " + caller + ", response " + response);
        Bundle ev = new Bundle();
        ev.putString("app", caller);
        ev.putString("response", response);
        Api.emit(activity, "panic", ev);
        respond(activity, response, "panicapp");
    }

    // ---- the dial code ----

    static boolean dialOn(Context context) {
        try {
            return context.getPackageManager().getComponentEnabledSetting(new ComponentName(context, DIAL_RECEIVER))
                    == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static void setDial(Context context, boolean on) {
        context.getPackageManager().setComponentEnabledSetting(new ComponentName(context, DIAL_RECEIVER),
                on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
        // Without the code there would be no way back to a hidden Shelter
        if (!on && iconHidden(context)) setIconHidden(context, false);
    }

    // The code was dialled (SafetySecretCodeReceiver)
    static void onDialled(Context context) {
        if (Utility.isProfileOwner(context)) return;
        Plus.store().setBoolean(S_DIAL_OK, true);
        Intent open = new Intent().setClassName(context, MAIN_SCREEN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            context.startActivity(open);
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not open Shelter", e);
        }
        // Android 10 and later may not let an app open itself from the background (unless it may
        // draw over other apps): then one tap on this notification opens it
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !android.provider.Settings.canDrawOverlays(context)) {
            try {
                // Makes sure the channel exists
                PlusNotify.cancel(context, FeatSafety.ID_DIAL);
                Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? new Notification.Builder(context, PlusNotify.CHANNEL) : new Notification.Builder(context);
                b.setSmallIcon(R.drawable.ic_notification_white_24dp)
                        .setContentTitle(context.getString(R.string.safety_dial_notice_title))
                        .setContentText(context.getString(R.string.safety_dial_notice_text))
                        .setContentIntent(openShelter(context, FeatSafety.ID_DIAL))
                        .setAutoCancel(true);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) b.setTimeoutAfter(60_000L);
                context.getSystemService(NotificationManager.class).notify(FeatSafety.ID_DIAL, b.build());
            } catch (RuntimeException e) {
                // Notifications are off
            }
        }
    }

    private static PendingIntent openShelter(Context context, int code) {
        Intent open = new Intent().setClassName(context, MAIN_SCREEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(context, code, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    // ---- hiding Shelter's icon ----

    private static final String[] LAUNCHERS = {
            Utility.MAIN_LAUNCHER, Utility.DISGUISED_LAUNCHER, Utility.CALCULATOR_LAUNCHER};

    private static boolean anyLauncher(Context context) {
        PackageManager pm = context.getPackageManager();
        for (String c : LAUNCHERS) {
            int state = pm.getComponentEnabledSetting(new ComponentName(context, c));
            boolean enabled = state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    || (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && Utility.MAIN_LAUNCHER.equals(c));
            if (enabled) return true;
        }
        return false;
    }

    static boolean iconHidden(Context context) {
        if (!Plus.store().getBoolean(S_ICON_HIDDEN, false)) return false;
        try {
            if (anyLauncher(context)) {
                // Brought back elsewhere (the disguise switch)
                Plus.store().remove(S_ICON_HIDDEN);
                return false;
            }
        } catch (RuntimeException e) {
            // Keep what is stored
        }
        return true;
    }

    static Bundle setIconHidden(Context context, boolean hidden) {
        PackageManager pm = context.getPackageManager();
        try {
            if (hidden) {
                // Only once the dial code has proven to work on this phone: it is the way back
                if (!dialOn(context) || !Plus.store().getBoolean(S_DIAL_OK, false)) {
                    return PlusCommands.error(context.getString(R.string.safety_icon_needs_dial));
                }
                if (!iconHidden(context)) Plus.store().setBoolean(S_ICON_DISGUISED, Utility.isDisguised(context));
                for (String c : LAUNCHERS) {
                    pm.setComponentEnabledSetting(new ComponentName(context, c),
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
                }
                Plus.store().setBoolean(S_ICON_HIDDEN, true);
                Plus.store().setLong(S_ICON_VERSION, versionCode(context));
            } else if (Plus.store().getBoolean(S_ICON_HIDDEN, false)) {
                Utility.setDisguised(context, Plus.store().getBoolean(S_ICON_DISGUISED, false));
                Plus.store().remove(S_ICON_HIDDEN);
                Plus.store().remove(S_ICON_DISGUISED);
                Plus.store().remove(S_ICON_VERSION);
            }
        } catch (RuntimeException e) {
            return PlusCommands.error(e.toString());
        }
        return PlusCommands.ok();
    }

    // Shelter was installed over itself (SafetyUpdateReceiver): the same version again is the
    // way back to a hidden icon; a newer one keeps it hidden
    static void onReplaced(Context context) {
        if (!Plus.store().getBoolean(S_ICON_HIDDEN, false)) return;
        long now = versionCode(context);
        if (now == Plus.store().getLong(S_ICON_VERSION, -1)) {
            DebugLog.d("Safety: the same version was installed again, showing Shelter's icon");
            setIconHidden(context, false);
        } else {
            Plus.store().setLong(S_ICON_VERSION, now);
        }
    }

    @SuppressWarnings("deprecation")
    private static long versionCode(Context context) {
        try {
            android.content.pm.PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? info.getLongVersionCode() : info.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return -1;
        }
    }

    // ---- recent apps ----

    static void applyRecents(Context context, boolean exclude) {
        try {
            ActivityManager am = context.getSystemService(ActivityManager.class);
            if (am == null) return;
            for (ActivityManager.AppTask task : am.getAppTasks()) task.setExcludeFromRecents(exclude);
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not change the recent apps entry", e);
        }
    }

    // Once per process (SafetyInit): keep Shelter's screens out of the recent apps if wanted
    static void onProcessStart(Application app) {
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityResumed(Activity activity) {
                try {
                    if (Plus.store().getBoolean(PREF_RECENTS, false)) applyRecents(activity, true);
                } catch (RuntimeException e) {
                    // Settings not ready; next time
                }
            }

            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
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

            @Override
            public void onActivityDestroyed(Activity activity) {
            }
        });
    }

    // ---- travel mode: the packed file ----
    // A passphrase-protected file kept in Shelter's private storage on the personal side, which
    // stays on the phone while the work profile is deleted for the trip. It holds the list of
    // work apps and Shelter's settings of the work profile, not the apps' data.

    private static final byte[] MAGIC = {'S', 'H', 'T', '1'};
    private static final int ITERATIONS = 120_000;

    private static Bundle travelPack(Context context, Bundle args) {
        String pass = text(context, args, "passphrase");
        if (pass == null || pass.length() < 8) return PlusCommands.error(context.getString(R.string.safety_travel_pass_short));
        String[] pkgs = args.getStringArray("packages");
        if (pkgs == null) return PlusCommands.error("Missing argument: packages");
        // The packed file may be the only record of the work profile: never replaced by accident
        JSONObject before = Plus.getObject(S_TRAVEL);
        if (before.has("time") && new File(context.getFilesDir(), TRAVEL_FILE).exists()
                && !FeatSafety.bool(args, "replace", false)) {
            return PlusCommands.error(context.getString(R.string.safety_travel_exists,
                    FeatSafety.time(context, before.optLong("time"))));
        }
        String[] labels = args.getStringArray("labels");
        try {
            JSONObject o = new JSONObject();
            o.put("app", "Shelter");
            o.put("kind", "travel");
            o.put("format", 1);
            o.put("time", System.currentTimeMillis());
            JSONArray apps = new JSONArray();
            for (int i = 0; i < pkgs.length; i++) {
                JSONObject a = new JSONObject();
                a.put("p", pkgs[i]);
                a.put("l", labels != null && i < labels.length ? labels[i] : pkgs[i]);
                apps.put(a);
            }
            o.put("apps", apps);
            String plus = FeatSafety.text(args, "plus");
            if (plus != null && !plus.trim().isEmpty()) o.put("plus", new JSONObject(plus));
            String policies = FeatSafety.text(args, "policies");
            if (policies != null && !policies.trim().isEmpty()) o.put("policies", new JSONObject(policies));
            byte[] pack = encrypt(o.toString().getBytes(StandardCharsets.UTF_8), pass);
            File tmp = new File(context.getFilesDir(), TRAVEL_FILE + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(pack);
                out.getFD().sync();
            }
            File f = new File(context.getFilesDir(), TRAVEL_FILE);
            if (!tmp.renameTo(f)) throw new java.io.IOException("Could not store the file");
            JSONObject meta = new JSONObject();
            meta.put("time", o.getLong("time"));
            meta.put("apps", pkgs.length);
            Plus.putObject(S_TRAVEL, meta);
            Bundle r = PlusCommands.ok();
            r.putInt("count", pkgs.length);
            // For a copy outside Shelter (the page saves it to a file of the user's choice)
            r.putString("pack", Base64.encodeToString(pack, Base64.NO_WRAP));
            return r;
        } catch (Exception e) {
            DebugLog.e("Travel mode: could not pack", e);
            return PlusCommands.error(e.toString());
        }
    }

    private static Bundle travelOpen(Context context, Bundle args) {
        String pass = text(context, args, "passphrase");
        if (pass == null || pass.isEmpty()) return PlusCommands.error("Missing argument: passphrase");
        String given = text(context, args, "pack");
        try {
            byte[] pack;
            if (given != null && !given.isEmpty()) {
                pack = Base64.decode(given, Base64.DEFAULT);
            } else {
                File f = new File(context.getFilesDir(), TRAVEL_FILE);
                if (!f.exists()) return PlusCommands.error(context.getString(R.string.safety_travel_none));
                try (InputStream in = new FileInputStream(f)) {
                    pack = readAll(in, 4 * 1024 * 1024);
                }
            }
            JSONObject o = new JSONObject(new String(decrypt(pack, pass), StandardCharsets.UTF_8));
            if (!"travel".equals(o.optString("kind"))) return PlusCommands.error(context.getString(R.string.safety_travel_bad));
            JSONArray apps = o.optJSONArray("apps");
            ArrayList<String> pkgs = new ArrayList<>(), labels = new ArrayList<>();
            for (int i = 0; apps != null && i < apps.length(); i++) {
                JSONObject a = apps.optJSONObject(i);
                if (a == null || a.optString("p").isEmpty()) continue;
                pkgs.add(a.optString("p"));
                labels.add(a.optString("l", a.optString("p")));
            }
            Bundle r = PlusCommands.ok();
            r.putLong("time", o.optLong("time"));
            r.putStringArray("packages", pkgs.toArray(new String[0]));
            r.putStringArray("labels", labels.toArray(new String[0]));
            r.putString("plus", o.has("plus") ? o.getJSONObject("plus").toString() : "");
            r.putString("policies", o.has("policies") ? o.getJSONObject("policies").toString() : "");
            return r;
        } catch (AEADBadTagException e) {
            return PlusCommands.error(context.getString(R.string.safety_travel_wrong_pass));
        } catch (Exception e) {
            DebugLog.e("Travel mode: could not open the file", e);
            return PlusCommands.error(context.getString(R.string.safety_travel_bad));
        }
    }

    static byte[] readAll(InputStream in, int max) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int n;
        while ((n = in.read(buffer)) > -1) {
            out.write(buffer, 0, n);
            if (out.size() > max) throw new java.io.IOException("Too large");
        }
        return out.toByteArray();
    }

    // MAGIC, key derivation (1 = PBKDF2-SHA256, 0 = PBKDF2-SHA1 before Android 8), iterations,
    // salt (16), nonce (12), then AES-256-GCM
    private static byte[] encrypt(byte[] plain, String pass) throws GeneralSecurityException {
        SecureRandom random = new SecureRandom();
        byte[] salt = new byte[16], iv = new byte[12];
        random.nextBytes(salt);
        random.nextBytes(iv);
        int kdf = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? 1 : 0;
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, derive(pass, salt, kdf, ITERATIONS), new GCMParameterSpec(128, iv));
        cipher.updateAAD(MAGIC);
        byte[] body = cipher.doFinal(plain);
        ByteBuffer out = ByteBuffer.allocate(MAGIC.length + 1 + 4 + salt.length + iv.length + body.length);
        out.put(MAGIC).put((byte) kdf).putInt(ITERATIONS).put(salt).put(iv).put(body);
        return out.array();
    }

    private static byte[] decrypt(byte[] pack, String pass) throws GeneralSecurityException {
        ByteBuffer in = ByteBuffer.wrap(pack);
        byte[] magic = new byte[MAGIC.length];
        if (pack.length < MAGIC.length + 1 + 4 + 16 + 12 + 16) throw new GeneralSecurityException("Too short");
        in.get(magic);
        if (!java.util.Arrays.equals(magic, MAGIC)) throw new GeneralSecurityException("Not a travel file");
        int kdf = in.get();
        int iterations = in.getInt();
        if (iterations < 1000 || iterations > 10_000_000) throw new GeneralSecurityException("Bad file");
        byte[] salt = new byte[16], iv = new byte[12];
        in.get(salt);
        in.get(iv);
        byte[] body = new byte[in.remaining()];
        in.get(body);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, derive(pass, salt, kdf, iterations), new GCMParameterSpec(128, iv));
        cipher.updateAAD(MAGIC);
        return cipher.doFinal(body);
    }

    private static SecretKey derive(String pass, byte[] salt, int kdf, int iterations) throws GeneralSecurityException {
        SecretKeyFactory factory = SecretKeyFactory.getInstance(kdf == 1 ? "PBKDF2WithHmacSHA256" : "PBKDF2WithHmacSHA1");
        PBEKeySpec spec = new PBEKeySpec(pass.toCharArray(), salt, iterations, 256);
        try {
            return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
        } finally {
            spec.clearPassword();
        }
    }
}
