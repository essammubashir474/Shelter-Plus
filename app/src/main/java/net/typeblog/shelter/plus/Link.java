package net.typeblog.shelter.plus;

import android.content.Context;
import android.os.Bundle;

import net.typeblog.shelter.services.IScreenshotSink;
import net.typeblog.shelter.services.ScreenshotSyncService;
import net.typeblog.shelter.util.DebugLog;

// The direct connection from the work profile to the main profile. It is the one screenshot sync
// sets up and keeps alive, so the Plus features that report to the main profile need "Sync Work
// Screenshots" switched on.
public final class Link {
    private Link() {
    }

    // Work profile: is there a live line?
    public static boolean available() {
        return ScreenshotSyncService.sink() != null;
    }

    // Work profile: send something; false if there is no line
    public static boolean send(String kind, Bundle data) {
        IScreenshotSink sink = ScreenshotSyncService.sink();
        if (sink == null) return false;
        try {
            sink.event(kind, data);
            return true;
        } catch (android.os.DeadObjectException e) {
            // Android ended the personal half a moment ago, which is no fault: not an error, which
            // the health check would count and ask the user to fix
            DebugLog.d("Link: the personal side has closed, " + kind + " not sent");
            return false;
        } catch (Exception e) {
            DebugLog.e("Link: could not send " + kind, e);
            return false;
        }
    }

    public static void stateChanged(Context context) {
        Bundle data = new Bundle();
        Modes.Mode mode = Modes.find(Modes.current());
        data.putString("mode", mode == null ? "" : mode.name);
        data.putString("modeId", Modes.current());
        data.putBoolean("kids", mode != null && mode.kids);
        data.putLong("focusUntil", Focus.sessionUntil());
        long ms = 0;
        for (Long v : Focus.usageToday(context).values()) ms += v;
        data.putLong("minutesToday", ms / 60_000L);
        data.putBundle("counts", WorkNotificationService.activeCounts());
        send("state", data);
    }

    // Main profile: a mode switched by a tile, link, schedule or rule: its personal apps,
    // through Shizuku if it is running and already allowed (no dialogs from the background)
    private static void personalApps(Context context, String[] on, String[] off) {
        if (!net.typeblog.shelter.util.ShizukuHelper.isAvailable()
                || !net.typeblog.shelter.util.ShizukuHelper.hasPermission()) {
            DebugLog.d("Modes: personal apps need Shizuku, which is not ready");
            return;
        }
        final int user = android.os.Process.myUid() / 100000;
        final java.util.Set<String> never = LifePersonal.neverOff(context);
        net.typeblog.shelter.util.ShizukuHelper.runInShell("mode personal apps", shell -> {
            StringBuilder out = new StringBuilder();
            if (on != null) for (String p : on) out.append(shell.setAppEnabled(p, user, true));
            if (off != null) for (String p : off) if (!never.contains(p)) out.append(shell.setAppEnabled(p, user, false));
            return out.toString();
        }, (success, output) -> DebugLog.d("Modes: personal apps -> " + success + " " + output));
    }

    // Main profile: what arrived. Runs on a binder thread while the work side waits.
    public static Bundle onEvent(Context context, String kind, Bundle data) {
        if (kind == null) return new Bundle();
        try {
            switch (kind) {
                case "notification":
                    WatchRelay.repost(context, data);
                    break;
                case "notification_removed":
                    WatchRelay.remove(context, data);
                    break;
                case "state":
                    PlusConditionsMain.onState(context, data);
                    break;
                case "api_event":
                    Api.emit(context, data.getString("event", "unknown"), data);
                    break;
                case "personal_apps":
                    personalApps(context, data.getStringArray("on"), data.getStringArray("off"));
                    break;
                default:
                    // The feature groups (FeatureGroup.handleLinkEvent): the first that knows it
                    if (!Features.onLinkEvent(context, kind, data)) DebugLog.d("Link: nobody handles " + kind);
                    break;
            }
        } catch (RuntimeException e) {
            DebugLog.e("Link: could not handle " + kind, e);
        }
        return new Bundle();
    }
}
