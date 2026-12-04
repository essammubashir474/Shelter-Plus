package net.typeblog.shelter.plus;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.ui.DummyActivity;

import java.util.LinkedHashMap;
import java.util.Map;

// Main profile: shows the work notifications that the work profile passes over, so that watch
// apps and other notification readers of the personal profile see them too. Chats get a Reply
// button that watches and Android Auto can use; the answer goes back to the work app.
public final class WatchRelay {
    private WatchRelay() {
    }

    static final String CHANNEL = "work_relay";
    // The RemoteInput key of the Reply button on the copies
    static final String REPLY_KEY = "plus_reply";

    // The newest copies with a Reply button, to show the answer under them afterwards
    private static final Map<String, Bundle> sCopies = new LinkedHashMap<String, Bundle>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bundle> eldest) {
            return size() > 60;
        }
    };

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
        // Older versions sent the other reports of the notification features this way (they now
        // have kinds of their own, FeatNotify.handleLinkEvent). Still understood for one release,
        // in case the two profiles briefly run different versions of Shelter.
        String feat = d.getString("feat");
        if (feat != null) {
            FeatNotify.onReport(context, feat, d);
            return;
        }
        String key = d.getString("key", "");
        if (d.getBoolean("canReply")) {
            NotifyReply.setWork(d.getParcelable("back"));
            Bundle copy = new Bundle(d);
            copy.remove("back");
            synchronized (sCopies) {
                sCopies.put(key, copy);
            }
        }
        nm(context).notify("relay", key.hashCode(), build(context, d, null));
    }

    private static PendingIntent button(Context context, String action, String key, boolean mutable) {
        Intent intent = new Intent(context, PlusReceiver.class).setAction(action)
                .setData(Uri.parse("plus://" + action + "/" + Uri.encode(key)))
                .putExtra("key", key);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        // The Reply button's answer is written into the intent, so it must stay open for that
        if (mutable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;
        } else {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, key.hashCode(), intent, flags);
    }

    // The copy; "answered" is the user's reply, shown under the message once sent
    private static Notification build(Context context, Bundle d, CharSequence answered) {
        String key = d.getString("key", "");
        String pkg = d.getString("package", "");
        String app = d.getString("label", pkg);
        String title = d.getString("title", "");
        String text = d.getString("text", "");
        long when = d.getLong("when", System.currentTimeMillis());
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
                .setWhen(when)
                .setShowWhen(true)
                .setGroup("work_" + pkg)
                .setContentIntent(tap)
                .setAutoCancel(true);
        if (d.getBoolean("canReply")) chat(context, b, d, answered);
        return b.build();
    }

    // A chat: shown as a conversation (watches and cars read those aloud) with Reply and
    // Mark as read buttons
    private static void chat(Context context, Notification.Builder b, Bundle d, CharSequence answered) {
        String key = d.getString("key", "");
        String app = d.getString("label", "");
        String title = d.getString("title", "");
        String chat = d.getString("conversation", "");
        String sender = title.isEmpty() ? app : title;
        long when = d.getLong("when", System.currentTimeMillis());
        CharSequence me = context.getString(R.string.fn_reply_me);
        Notification.MessagingStyle style;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            style = new Notification.MessagingStyle(new Person.Builder().setName(me).build());
            style.setGroupConversation(d.getBoolean("group"));
            style.addMessage(new Notification.MessagingStyle.Message(d.getString("text", ""), when,
                    new Person.Builder().setName(sender).build()));
            if (answered != null) {
                style.addMessage(new Notification.MessagingStyle.Message(answered, System.currentTimeMillis(), (Person) null));
            }
        } else {
            style = new Notification.MessagingStyle(me);
            style.addMessage(d.getString("text", ""), when, sender);
            if (answered != null) style.addMessage(answered, System.currentTimeMillis(), (CharSequence) null);
        }
        style.setConversationTitle(chat.isEmpty() ? null : app + ": " + chat);
        b.setStyle(style).setCategory(Notification.CATEGORY_MESSAGE);
        if (answered != null) {
            b.setOnlyAlertOnce(true).setRemoteInputHistory(new CharSequence[]{answered});
        }

        RemoteInput input = new RemoteInput.Builder(REPLY_KEY).setLabel(context.getString(R.string.fn_reply_label)).build();
        Notification.Action.Builder reply = new Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_p_sms), context.getString(R.string.fn_reply_label),
                button(context, FeatNotify.ACTION_REPLY, key, true))
                .addRemoteInput(input)
                .setAllowGeneratedReplies(true);
        Notification.Action.Builder read = new Notification.Action.Builder(
                Icon.createWithResource(context, R.drawable.ic_notification_white_24dp),
                context.getString(R.string.fn_reply_read), button(context, FeatNotify.ACTION_READ, key, false));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            reply.setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY);
            read.setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ);
        }
        // Android Auto only offers voice replies for buttons that open no screen. The framework
        // has no setter for that: AndroidX (which Auto reads with) keeps it in the button's extras,
        // and on Android 8.1 and older the kind of button too.
        reply.addExtras(compatExtras(Notification.Action.SEMANTIC_ACTION_REPLY));
        read.addExtras(compatExtras(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ));
        b.addAction(reply.build()).addAction(read.build());
    }

    // NotificationCompat.Action's extras keys (androidx.core), written by hand
    private static Bundle compatExtras(int semanticAction) {
        Bundle x = new Bundle();
        x.putBoolean("android.support.action.showsUserInterface", false);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            // The values are the same as Notification.Action.SEMANTIC_ACTION_* (inlined constants)
            x.putInt("android.support.action.semanticAction", semanticAction);
        }
        return x;
    }

    static void remove(Context context, Bundle d) {
        String key = d.getString("key", "");
        synchronized (sCopies) {
            sCopies.remove(key);
        }
        nm(context).cancel("relay", key.hashCode());
    }

    private static Bundle copy(String key) {
        synchronized (sCopies) {
            return sCopies.get(key);
        }
    }

    // Which copy a button belongs to. Read from the intent's address, which was fixed when the
    // button was made: whoever presses it (a watch app) may add extras, but cannot change that.
    private static String keyOf(Intent intent) {
        Uri data = intent.getData();
        return data == null ? null : data.getLastPathSegment();
    }

    // The Reply button of a copy was used (on the phone, a watch or in the car)
    static void onReply(Context context, Intent intent) {
        String key = keyOf(intent);
        Bundle results = RemoteInput.getResultsFromIntent(intent);
        CharSequence text = results == null ? null : results.getCharSequence(REPLY_KEY);
        if (key == null || text == null || text.toString().trim().isEmpty()) return;
        Bundle d = copy(key);
        Bundle m = new Bundle();
        m.putString("key", key);
        m.putCharSequence("text", text);
        m.putString("label", d == null ? "" : d.getString("label", ""));
        m.putString("package", d == null ? "" : d.getString("package", ""));
        boolean sent = NotifyReply.toWork(NotifyReply.MSG_REPLY, m);
        // Update the copy either way: a watch waits for that before it stops its spinner
        if (d != null) nm(context).notify("relay", key.hashCode(), build(context, d, sent ? text : null));
        if (!sent) FeatNotify.onReport(context, "reply_failed", m);
    }

    // "Mark as read" on a copy: the work app's own button if it has one, and the copy goes
    static void onRead(Context context, Intent intent) {
        String key = keyOf(intent);
        if (key == null) return;
        Bundle m = new Bundle();
        m.putString("key", key);
        NotifyReply.toWork(NotifyReply.MSG_READ, m);
        synchronized (sCopies) {
            sCopies.remove(key);
        }
        nm(context).cancel("relay", key.hashCode());
    }
}
