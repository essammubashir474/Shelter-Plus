package net.typeblog.shelter.plus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.os.Build;

import net.typeblog.shelter.R;

// Notifications of the Plus features, in a channel of their own so they can be silenced apart
//
// Notification ids. Each profile has its own set (a work-side id never replaces a personal-side
// one), but within a profile two features with the same id replace each other's notification.
// Reserved ranges, with what uses them today (W = work side, P = personal side):
//
//   Shelter's core
//     0x049a11            ShelterService (W, P)              0x05c4ee  ScreenshotSyncService (W)
//     0x05c4ef            ScreenshotSinkService (P)          0x0e49c0  FreezeService
//     0x0e49c3            AutomationService (W)              0x0e49c4  BlockVpnService (W)
//     114514 (0x01bf52)   ShelterDeviceAdminReceiver
//     tag "relay" + hash  WatchRelay (P): a tag of its own, cannot clash with plain ids
//   Shelter Plus core: 0x5e1700 - 0x5e17ff, below (ID_UNDO ... ID_ACHIEVEMENT)
//     0x5e1720            API answer not sent (Api.ID_NOT_SENT, P)
//     0x5e1800 + hash     ID_LIMIT, per app            0x5e1900 + hash   ID_DISPOSABLE, per app
//   Feature groups: use fixed ids from your own range for new notifications
//     FeatLock      0x5e2100 - 0x5e21ff   (0x5e2100 paused P, 0x5e2101 pause failed P)
//     FeatSafety    0x5afe00 - 0x5afeff   (0x5afe01 - 0x5afe04, both sides)
//     FeatExposure  0x5e2000 - 0x5e20ff   (0x5e2000 + hash: safety alerts P)
//     FeatNotify    0x5e1a00 - 0x5e1aff   (0x5e1a00 digest W, 0x5e1a10 reply failed P,
//                                          0x5e1a20 work media player P)
//     FeatNet       0x5e2a00 - 0x5e2aff   (0x5e2a01 filter lists W)
//     FeatAppCare   0x5e2b00 - 0x5e2bff   (today it uses 0x5e1a01, update window W, which is
//                                          inside FeatNotify's range: move it when you next touch it)
//     FeatLife      0x5e2c00 - 0x5e2cff   (today: 0x5e1a00 + hash personal limits P, which starts
//                                          inside FeatNotify's range; 0x5e1b00 + hash team kit W)
//     FeatAuto      0x5e2d00 - 0x5e2dff   (none yet)
//     FeatGuide     0x5e6100 - 0x5e61ff   (0x5e6140 + 0..63 trips W, 0x5e6150 overnight test,
//                                          0x5e6160 sharing keeper W: the trip range covers the
//                                          other two; no pack id lands on them today)
//
// "base + hash" ids (base + String.hashCode()) can land anywhere in the whole int range, so they
// can clash with any id, very rarely. For a notification per app or per item, prefer
// NotificationManager.notify(tag, id, ...) with a tag of your own.
public final class PlusNotify {
    private PlusNotify() {
    }

    static final String CHANNEL = "plus";
    public static final int ID_UNDO = 0x5e1700;
    public static final int ID_FOCUS = 0x5e1701;
    public static final int ID_WEEKLY = 0x5e1702;
    public static final int ID_LIMIT = 0x5e1800;      // + hash
    public static final int ID_DISPOSABLE = 0x5e1900; // + hash
    public static final int ID_UPDATE = 0x5e1703;          // a new version is out
    public static final int ID_UPDATE_INSTALL = 0x5e1706;  // it is ready to install, or did not install
    public static final int ID_CODE = 0x5e1704;
    public static final int ID_ACHIEVEMENT = 0x5e1705;

    private static NotificationManager manager(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL,
                    context.getString(R.string.plus_channel), NotificationManager.IMPORTANCE_DEFAULT);
            channel.setSound(null, null);
            nm.createNotificationChannel(channel);
        }
        return nm;
    }

    private static Notification.Builder builder(Context context, String title, String text) {
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, CHANNEL) : new Notification.Builder(context);
        return b.setSmallIcon(R.drawable.ic_notification_white_24dp)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true);
    }

    // Would Android show one of these now? Not while Shelter's notifications, or this channel of
    // them, are switched off.
    public static boolean allowed(Context context) {
        try {
            NotificationManager nm = manager(context);
            if (!nm.areNotificationsEnabled()) return false;
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
            NotificationChannel channel = nm.getNotificationChannel(CHANNEL);
            return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static void post(Context context, int id, String title, String text, PendingIntent tap) {
        try {
            Notification.Builder b = builder(context, title, text);
            if (tap != null) b.setContentIntent(tap);
            manager(context).notify(id, b.build());
        } catch (RuntimeException e) {
            // Notifications may be switched off; nothing depends on them
        }
    }

    // Like post, but a tap does not take it away: for a notification whose tap asks for
    // something that may be refused or cancelled (more time), so it can be tapped again. Cancel
    // it yourself when it is done.
    public static void postKept(Context context, int id, String title, String text, PendingIntent tap) {
        try {
            Notification.Builder b = builder(context, title, text).setAutoCancel(false);
            if (tap != null) b.setContentIntent(tap);
            manager(context).notify(id, b.build());
        } catch (RuntimeException e) {
            // As above
        }
    }

    public static void postWithAction(Context context, int id, String title, String text, String action,
                                      PendingIntent pi, long timeout) {
        try {
            Notification.Builder b = builder(context, title, text)
                    .addAction(new Notification.Action.Builder(null, action, pi).build());
            if (timeout > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) b.setTimeoutAfter(timeout);
            manager(context).notify(id, b.build());
        } catch (RuntimeException e) {
            // As above
        }
    }

    public static void cancel(Context context, int id) {
        try {
            manager(context).cancel(id);
        } catch (RuntimeException e) {
            // Gone already
        }
    }
}
