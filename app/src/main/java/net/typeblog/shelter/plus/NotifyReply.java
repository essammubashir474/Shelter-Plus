package net.typeblog.shelter.plus;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import net.typeblog.shelter.util.DebugLog;

import java.util.LinkedHashMap;
import java.util.Map;

// Answering work notifications without opening the work app: from a watch or a car (the copy
// shown in the personal profile gets a Reply button), and the after-hours auto-reply.
//
// The work app's own Reply button (a PendingIntent with a RemoteInput) is only usable inside the
// work profile, so the work side keeps the buttons of the notifications it has seen. The personal
// side talks back to it through a Messenger the work side hands over with each copy: a plain
// binder, so no screen has to open in the work profile to send a reply.
public final class NotifyReply {
    private NotifyReply() {
    }

    // What the personal side may ask the work side through the Messenger
    static final int MSG_REPLY = 1;     // key, text
    static final int MSG_READ = 2;      // key
    static final int MSG_MEDIA = 3;     // action, position

    // ---- work profile ----

    // The reply and mark-as-read buttons of recent work notifications, by notification key
    private static final int KEEP = 150;
    private static final Map<String, Notification.Action[]> sButtons = new LinkedHashMap<String, Notification.Action[]>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Notification.Action[]> eldest) {
            return size() > KEEP;
        }
    };

    private static Messenger sMessenger;
    private static Context sContext;

    // The button that takes a typed answer, or null. Prefers the one marked as "reply".
    public static Notification.Action replyAction(Notification n) {
        if (n == null) return null;
        Notification.Action found = pick(n.actions);
        if (found != null) return found;
        // Older apps put it only on the watch page of the notification
        try {
            return pick(new Notification.WearableExtender(n).getActions().toArray(new Notification.Action[0]));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Notification.Action pick(Notification.Action[] actions) {
        if (actions == null) return null;
        Notification.Action first = null;
        for (Notification.Action a : actions) {
            if (a == null || a.actionIntent == null || !takesText(a)) continue;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    && a.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_REPLY) return a;
            if (first == null) first = a;
        }
        return first;
    }

    private static boolean takesText(Notification.Action a) {
        RemoteInput[] inputs = a.getRemoteInputs();
        if (inputs == null) return false;
        for (RemoteInput ri : inputs) if (ri.getAllowFreeFormInput()) return true;
        return false;
    }

    // The app's own "Mark as read" button (Android 9 and later), or null
    static Notification.Action readAction(Notification n) {
        if (n == null || n.actions == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null;
        for (Notification.Action a : n.actions) {
            if (a != null && a.actionIntent != null
                    && a.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ) return a;
        }
        return null;
    }

    // Work side: remember the buttons of a notification that was just posted
    static void remember(String key, Notification n) {
        Notification.Action reply = replyAction(n);
        synchronized (sButtons) {
            if (reply == null) sButtons.remove(key);
            else sButtons.put(key, new Notification.Action[]{reply, readAction(n)});
        }
    }

    static void forget(String key) {
        synchronized (sButtons) {
            sButtons.remove(key);
        }
    }

    private static Notification.Action[] buttons(String key) {
        synchronized (sButtons) {
            return sButtons.get(key);
        }
    }

    // Work side: fill in the answer and press the app's Reply button. True if it was sent.
    public static boolean send(Context context, Notification.Action action, CharSequence text) {
        if (action == null || action.actionIntent == null || text == null) return false;
        RemoteInput[] inputs = action.getRemoteInputs();
        if (inputs == null || inputs.length == 0) return false;
        Bundle results = new Bundle();
        for (RemoteInput ri : inputs) if (ri.getAllowFreeFormInput()) results.putCharSequence(ri.getResultKey(), text);
        Intent fill = new Intent();
        RemoteInput.addResultsToIntent(inputs, fill, results);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT);
        }
        try {
            action.actionIntent.send(context, 0, fill);
            return true;
        } catch (PendingIntent.CanceledException | RuntimeException e) {
            DebugLog.e("Replies: the app's reply button no longer works", e);
            return false;
        }
    }

    // Work side: the line the personal side answers through. One per process.
    static synchronized Messenger messenger(Context context) {
        sContext = context.getApplicationContext();
        if (sMessenger == null) {
            sMessenger = new Messenger(new Handler(Looper.getMainLooper(), NotifyReply::onMessage));
        }
        return sMessenger;
    }

    private static boolean onMessage(Message msg) {
        Context context = sContext;
        Bundle data = msg.getData();
        if (context == null || data == null) return true;
        try {
            switch (msg.what) {
                case MSG_REPLY: {
                    String key = data.getString("key", "");
                    Notification.Action[] b = buttons(key);
                    boolean sent = b != null && send(context, b[0], data.getCharSequence("text"));
                    DebugLog.d("Replies: answer from the personal side " + (sent ? "sent" : "could not be sent"));
                    if (!sent) {
                        Bundle d = new Bundle();
                        d.putString("feat", "reply_failed");
                        d.putString("key", key);
                        d.putString("label", data.getString("label", ""));
                        d.putString("package", data.getString("package", ""));
                        Link.send("notification", d);
                    }
                    break;
                }
                case MSG_READ: {
                    Notification.Action[] b = buttons(data.getString("key", ""));
                    if (b != null && b[1] != null) {
                        try {
                            b[1].actionIntent.send(context, 0, new Intent());
                        } catch (PendingIntent.CanceledException e) {
                            // The notification is gone already
                        }
                    }
                    break;
                }
                case MSG_MEDIA:
                    NotifyMedia.control(context, data.getString("action", ""), data.getLong("position", -1));
                    break;
                default:
                    break;
            }
        } catch (RuntimeException e) {
            DebugLog.e("Replies: could not handle a request from the personal side", e);
        }
        return true;
    }

    // ---- personal profile ----

    // The work side's line, from the newest copy that came with one
    private static volatile Messenger sWork;

    static void setWork(Messenger m) {
        if (m != null) sWork = m;
    }

    // Personal side: pass something to the work side. False if there is no live line.
    static boolean toWork(int what, Bundle data) {
        Messenger m = sWork;
        if (m == null) return false;
        Message msg = Message.obtain(null, what);
        msg.setData(data);
        try {
            m.send(msg);
            return true;
        } catch (RemoteException | RuntimeException e) {
            // The work profile's process ended; the next copy brings a new line
            sWork = null;
            return false;
        }
    }

    static boolean hasWork() {
        return sWork != null;
    }
}
