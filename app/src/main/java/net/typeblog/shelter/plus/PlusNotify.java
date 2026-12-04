package net.typeblog.shelter.plus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.os.Build;

import net.typeblog.shelter.R;

// Notifications of the Plus features, in a channel of their own so they can be silenced apart
public final class PlusNotify {
    private PlusNotify() {
    }

    static final String CHANNEL = "plus";
    public static final int ID_UNDO = 0x5e1700;
    public static final int ID_FOCUS = 0x5e1701;
    public static final int ID_WEEKLY = 0x5e1702;
    public static final int ID_LIMIT = 0x5e1800;      // + hash
    public static final int ID_DISPOSABLE = 0x5e1900; // + hash
    public static final int ID_UPDATE = 0x5e1703;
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

    public static void post(Context context, int id, String title, String text, PendingIntent tap) {
        try {
            Notification.Builder b = builder(context, title, text);
            if (tap != null) b.setContentIntent(tap);
            manager(context).notify(id, b.build());
        } catch (RuntimeException e) {
            // Notifications may be switched off; nothing depends on them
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
