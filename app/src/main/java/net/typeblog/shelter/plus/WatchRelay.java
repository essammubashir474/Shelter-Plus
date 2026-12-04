package net.typeblog.shelter.plus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.ui.DummyActivity;

// Main profile: shows the work notifications that the work profile passes over, so that watch
// apps and other notification readers of the personal profile see them too.
public final class WatchRelay {
    private WatchRelay() {
    }

    static final String CHANNEL = "work_relay";

    private static NotificationManager nm(Context context) {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL,
                    context.getString(R.string.relay_channel), NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription(context.getString(R.string.relay_channel_desc));
            nm.createNotificationChannel(channel);
        }
        return nm;
    }

    static void repost(Context context, Bundle d) {
        String key = d.getString("key", "");
        String pkg = d.getString("package", "");
        String app = d.getString("label", pkg);
        String title = d.getString("title", "");
        String text = d.getString("text", "");
        Intent launch = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH)
                .setComponent(new ComponentName(context, DummyActivity.class))
                .putExtra("packageName", pkg)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent tap = PendingIntent.getActivity(context, key.hashCode(), launch,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, CHANNEL) : new Notification.Builder(context);
        b.setSmallIcon(R.drawable.ic_notification_white_24dp)
                .setContentTitle(title.isEmpty() ? app : app + ": " + title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSubText(context.getString(R.string.relay_subtext))
                .setWhen(d.getLong("when", System.currentTimeMillis()))
                .setShowWhen(true)
                .setGroup("work_" + pkg)
                .setContentIntent(tap)
                .setAutoCancel(true);
        nm(context).notify("relay", key.hashCode(), b.build());
    }

    static void remove(Context context, Bundle d) {
        nm(context).cancel("relay", d.getString("key", "").hashCode());
    }
}
