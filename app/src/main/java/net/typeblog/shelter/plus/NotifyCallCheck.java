package net.typeblog.shelter.plus;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import net.typeblog.shelter.util.DebugLog;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// Work profile: why a messenger or calling app in the work profile may ring without a call
// screen, or not at all. Each check answers "ok", "warn" (may cause trouble), "bad" (will cause
// trouble) or "info", with the fix Shelter can offer. Only reads; fixes are separate commands.
public final class NotifyCallCheck {
    private NotifyCallCheck() {
    }

    // How the last call notification of each app arrived: {pkg: {i: importance, c: channel, w: when,
    // f: had a full-screen intent}}. Recorded by the work notification listener. State, not a setting.
    static final String SEEN = "fn_call_seen";
    private static final java.util.Map<String, Long> sLastSeen = new java.util.HashMap<>();

    // Work notification listener: remember how a call notification arrived
    static void seen(NotificationListenerService service, StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (n == null || !(Notification.CATEGORY_CALL.equals(n.category) || n.fullScreenIntent != null)) return;
        // A call notification is updated every second while the call lasts: once a minute is plenty
        long now = System.currentTimeMillis();
        synchronized (sLastSeen) {
            Long last = sLastSeen.get(sbn.getPackageName());
            if (last != null && now - last < 60_000L) return;
            sLastSeen.put(sbn.getPackageName(), now);
        }
        try {
            JSONObject o = new JSONObject().put("w", sbn.getPostTime()).put("f", n.fullScreenIntent != null)
                    .put("call", Notification.CATEGORY_CALL.equals(n.category));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationListenerService.Ranking r = new NotificationListenerService.Ranking();
                NotificationListenerService.RankingMap map = service.getCurrentRanking();
                if (map != null && map.getRanking(sbn.getKey(), r) && r.getChannel() != null) {
                    NotificationChannel ch = r.getChannel();
                    o.put("i", ch.getImportance());
                    o.put("c", ch.getName() == null ? ch.getId() : ch.getName().toString());
                }
            }
            synchronized (NotifyCallCheck.class) {
                JSONObject all = Plus.getObject(SEEN);
                all.put(sbn.getPackageName(), o);
                Plus.putObject(SEEN, all);
            }
        } catch (Exception e) {
            // Only a hint for the check
        }
    }

    private static final class Result {
        final List<String> ids = new ArrayList<>(), states = new ArrayList<>(), fixes = new ArrayList<>(),
                details = new ArrayList<>();

        void add(String id, String state, String fix, String detail) {
            ids.add(id);
            states.add(state);
            fixes.add(fix == null ? "" : fix);
            details.add(detail == null ? "" : detail);
        }
    }

    private static boolean requests(PackageInfo info, String permission) {
        if (info.requestedPermissions == null) return false;
        for (String p : info.requestedPermissions) if (permission.equals(p)) return true;
        return false;
    }

    // An app op of another app: AppOpsManager.MODE_* or -1 when this phone cannot tell
    private static int op(Context context, String op, int uid, String pkg) {
        try {
            AppOpsManager ops = context.getSystemService(AppOpsManager.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return ops.unsafeCheckOpNoThrow(op, uid, pkg);
            return ops.checkOpNoThrow(op, uid, pkg);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    // Allowed when the op says so, or when it leaves it to the permission and that is granted
    private static boolean opAllows(Context context, String op, int uid, String pkg, String permission) {
        int mode = op(context, op, uid, pkg);
        if (mode == AppOpsManager.MODE_ALLOWED) return true;
        if (mode == AppOpsManager.MODE_DEFAULT || mode == -1) {
            return context.getPackageManager().checkPermission(permission, pkg) == PackageManager.PERMISSION_GRANTED;
        }
        return false;
    }

    static Bundle check(Context context, String pkg) {
        Result r = new Result();
        PackageManager pm = context.getPackageManager();
        PackageInfo info;
        try {
            info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS | PackageManager.MATCH_UNINSTALLED_PACKAGES);
        } catch (PackageManager.NameNotFoundException e) {
            return PlusCommands.error("Not installed in the work profile: " + pkg);
        }
        ApplicationInfo app = info.applicationInfo;

        // Frozen or paused apps cannot ring at all
        boolean frozen = Plus.isFrozen(context, pkg);
        r.add("frozen", frozen ? "bad" : "ok", frozen ? "unfreeze" : null, null);
        boolean paused = !frozen && Plus.isPaused(context, pkg);
        if (!frozen) r.add("paused", paused ? "bad" : "ok", paused ? "unpause" : null, null);

        // Shelter's own silencers
        boolean muted = Plus.getSet(WorkNotificationService.PREF_MUTED).contains(pkg);
        r.add("muted", muted ? "bad" : "ok", muted ? "unmute" : null, null);
        if (NotifyDigest.on() && NotifyDigest.appIncluded(pkg)) r.add("digest", "info", null, null);

        // Android 13: notifications are a permission
        if (Build.VERSION.SDK_INT >= 33 && requests(info, "android.permission.POST_NOTIFICATIONS")) {
            boolean granted = pm.checkPermission("android.permission.POST_NOTIFICATIONS", pkg)
                    == PackageManager.PERMISSION_GRANTED;
            r.add("notifications", granted ? "ok" : "bad", granted ? null : "notifications", null);
        }

        // Android 14: ringing over the lock screen ("full-screen notifications") is a switch
        if (Build.VERSION.SDK_INT >= 34) {
            if (!requests(info, "android.permission.USE_FULL_SCREEN_INTENT")) {
                r.add("full_screen", "info", null, "not_asked");
            } else {
                boolean allowed = opAllows(context, "android:use_full_screen_intent", app.uid, pkg,
                        "android.permission.USE_FULL_SCREEN_INTENT");
                // Fixed through Shizuku (main.callFix), or on the app's own full-screen switch
                r.add("full_screen", allowed ? "ok" : "bad", allowed ? null : "full_screen", null);
            }
        }

        // How the last call arrived: a channel below "high" cannot pop up or ring over other apps
        JSONObject seen = Plus.getObject(SEEN).optJSONObject(pkg);
        if (seen == null) {
            r.add("call_channel", "info", null, "never");
        } else if (seen.has("i")) {
            int importance = seen.optInt("i");
            String state = importance >= NotificationManager.IMPORTANCE_HIGH ? "ok"
                    : importance == NotificationManager.IMPORTANCE_NONE ? "bad" : "warn";
            r.add("call_channel", state, "ok".equals(state) ? null : "open_notifications",
                    seen.optString("c") + "|" + importance + "|" + seen.optLong("w"));
        } else {
            r.add("call_channel", "info", null, "seen|" + seen.optLong("w"));
        }

        // Battery: "restricted" stops it in the background; "optimised" may delay it
        int background = op(context, "android:run_any_in_background", app.uid, pkg);
        if (background == AppOpsManager.MODE_IGNORED || background == AppOpsManager.MODE_ERRORED) {
            r.add("background", "bad", "background", null);
        }
        PowerManager power = context.getSystemService(PowerManager.class);
        boolean unoptimised = power != null && power.isIgnoringBatteryOptimizations(pkg);
        r.add("battery", unoptimised ? "ok" : "warn", unoptimised ? null : "open_battery", null);

        // Some messengers draw their call screen over other apps
        if (requests(info, "android.permission.SYSTEM_ALERT_WINDOW")) {
            boolean overlay = opAllows(context, AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, app.uid, pkg,
                    "android.permission.SYSTEM_ALERT_WINDOW");
            r.add("overlay", overlay ? "ok" : "warn", overlay ? null : "overlay", null);
        }

        // The phone itself: ringer and Do Not Disturb
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (audio != null) {
            int mode = audio.getRingerMode();
            boolean zero = audio.getStreamVolume(AudioManager.STREAM_RING) == 0;
            String state = mode == AudioManager.RINGER_MODE_SILENT || (zero && mode == AudioManager.RINGER_MODE_NORMAL) ? "bad"
                    : mode == AudioManager.RINGER_MODE_VIBRATE ? "warn" : "ok";
            r.add("ringer", state, "ok".equals(state) ? null : "open_sound",
                    mode == AudioManager.RINGER_MODE_VIBRATE ? "vibrate" : mode == AudioManager.RINGER_MODE_SILENT ? "silent" : "");
        }
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm != null) {
            int filter = nm.getCurrentInterruptionFilter();
            boolean quiet = filter != NotificationManager.INTERRUPTION_FILTER_ALL
                    && filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN;
            r.add("dnd", quiet ? "warn" : "ok", quiet ? "open_dnd" : null, null);
        }

        // The phone maker's own battery rules, which Android cannot report
        r.add("maker", "info", "guide", Build.MANUFACTURER);

        Bundle out = PlusCommands.ok();
        out.putString("package", pkg);
        out.putString("label", Plus.label(context, pkg));
        out.putStringArray("checks", Plus.toArray(r.ids));
        out.putStringArray("states", Plus.toArray(r.states));
        out.putStringArray("fixes", Plus.toArray(r.fixes));
        out.putStringArray("details", Plus.toArray(r.details));
        int problems = 0;
        for (String s : r.states) if ("bad".equals(s)) problems++;
        out.putInt("problems", problems);
        return out;
    }

    // The fixes the work side can make itself
    static Bundle fix(Context context, String pkg, String fix) {
        switch (fix) {
            case "unfreeze":
                Plus.setFrozen(context, Collections.singletonList(pkg), false);
                return PlusCommands.ok();
            case "unpause":
                Plus.setPaused(context, Collections.singletonList(pkg), false);
                return PlusCommands.ok();
            case "unmute":
                return Quarantine.setInSet(context, WorkNotificationService.PREF_MUTED, pkg, false);
            case "notifications": {
                if (Build.VERSION.SDK_INT < 33) return PlusCommands.ok();
                DevicePolicyManager dpm = Plus.dpm(context);
                try {
                    // Grant, then hand the switch back to the user (it stays granted)
                    boolean ok = dpm.setPermissionGrantState(Plus.admin(context), pkg,
                            "android.permission.POST_NOTIFICATIONS", DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
                    dpm.setPermissionGrantState(Plus.admin(context), pkg,
                            "android.permission.POST_NOTIFICATIONS", DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT);
                    return ok ? PlusCommands.ok() : PlusCommands.error("Android refused to allow notifications for " + pkg);
                } catch (RuntimeException e) {
                    DebugLog.e("Call check: could not allow notifications", e);
                    return PlusCommands.error(e.toString());
                }
            }
            default:
                return PlusCommands.error("Unknown fix " + fix + " (unfreeze, unpause, unmute or notifications)");
        }
    }
}
