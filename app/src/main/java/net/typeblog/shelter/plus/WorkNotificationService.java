package net.typeblog.shelter.plus;

import android.app.Notification;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

// Work profile: sees the notifications of work apps. Passes them to the personal profile for the
// watch, silences muted apps, and keeps a short history. Needs notification access inside the
// work profile, which Shelter can give itself through Shizuku.
public class WorkNotificationService extends NotificationListenerService {
    static final String PREF_RELAY = "plus_watch_relay";
    static final String PREF_MUTED = "plus_muted";
    static final String PREF_HISTORY = "plus_notification_history";
    static final String PREF_HISTORY_ON = "plus_notification_history_on";
    private static final int HISTORY_MAX = 200;

    static volatile boolean sConnected = false;

    @Override
    public void onListenerConnected() {
        sConnected = true;
    }

    @Override
    public void onListenerDisconnected() {
        sConnected = false;
    }

    private static String text(Bundle e, String key) {
        CharSequence cs = e.getCharSequence(key);
        return cs == null ? "" : cs.toString();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (!Utility.isProfileOwner(this)) return;
            String pkg = sbn.getPackageName();
            if (getPackageName().equals(pkg)) return;
            Notification n = sbn.getNotification();
            if (n == null) return;
            // Muted apps: gone before anyone sees them
            Set<String> muted = Plus.getSet(PREF_MUTED);
            if (muted.contains(pkg)) {
                cancelNotification(sbn.getKey());
                return;
            }
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            if ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0) return;
            Bundle e = n.extras == null ? new Bundle() : n.extras;
            String title = text(e, Notification.EXTRA_TITLE);
            String body = text(e, Notification.EXTRA_BIG_TEXT);
            if (body.isEmpty()) body = text(e, Notification.EXTRA_TEXT);
            if (title.isEmpty() && body.isEmpty()) return;
            // Apps post the same notification again for every small update (progress, a chat
            // that is being typed in...). If what it says did not change, it is not news.
            String said = title + "\n" + body;
            if (said.equals(mLastText.get(sbn.getKey()))) return;
            if (mLastText.size() > 500) mLastText.clear(); // removals were missed somewhere
            mLastText.put(sbn.getKey(), said);
            String label = Plus.label(this, pkg);

            if (Plus.store().getBoolean(PREF_HISTORY_ON, true)) record(pkg, label, title, body, sbn.getPostTime());
            stateChanged();
            if (Plus.store().getBoolean(PREF_RELAY, false)) {
                Bundle d = new Bundle();
                d.putString("key", sbn.getKey());
                d.putString("package", pkg);
                d.putString("label", label);
                d.putString("title", title);
                d.putString("text", body);
                d.putLong("when", sbn.getPostTime());
                if (!Link.send("notification", d)) DebugLog.d("Watch relay: no link to the main profile");
            }
        } catch (RuntimeException ex) {
            DebugLog.e("Work notifications: could not handle one", ex);
        }
    }

    // What each notification shown right now says (by key), to tell updates from news
    private final Map<String, String> mLastText = new HashMap<>();

    // Tell the personal profile (widget, tiles) at most every few seconds; a burst of
    // notifications ends with one last report
    private static final long STATE_EVERY = 5000;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private long mLastState = 0;
    private boolean mStatePending = false;
    private final Runnable mState = () -> {
        mStatePending = false;
        mLastState = SystemClock.elapsedRealtime();
        try {
            Link.stateChanged(this);
        } catch (RuntimeException e) {
            DebugLog.e("Work notifications: could not report the state", e);
        }
    };

    private void stateChanged() {
        if (mStatePending) return;
        long wait = mLastState + STATE_EVERY - SystemClock.elapsedRealtime();
        if (wait <= 0) {
            mState.run();
        } else {
            mStatePending = true;
            mHandler.postDelayed(mState, wait);
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        mLastText.remove(sbn.getKey());
        try {
            if (!Utility.isProfileOwner(this) || !Plus.store().getBoolean(PREF_RELAY, false)) return;
            Bundle d = new Bundle();
            d.putString("key", sbn.getKey());
            Link.send("notification_removed", d);
        } catch (RuntimeException ex) {
            // Nothing depends on it
        }
    }

    private static synchronized void record(String pkg, String label, String title, String body, long when) {
        JSONArray history = Plus.getArray(PREF_HISTORY);
        try {
            JSONArray next = new JSONArray();
            next.put(new JSONObject().put("p", pkg).put("l", label).put("t", title)
                    .put("b", body.length() > 300 ? body.substring(0, 300) : body).put("w", when));
            for (int i = 0; i < history.length() && next.length() < HISTORY_MAX; i++) next.put(history.get(i));
            Plus.putArray(PREF_HISTORY, next);
        } catch (Exception e) {
            // Losing history is fine
        }
    }

    // Unread counts per app, from what is shown right now (for the widget)
    static Bundle activeCounts() {
        Bundle counts = new Bundle();
        WorkNotificationService self = sSelf;
        if (self == null) return counts;
        try {
            for (StatusBarNotification sbn : self.getActiveNotifications()) {
                if ((sbn.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                counts.putInt(sbn.getPackageName(), counts.getInt(sbn.getPackageName()) + 1);
            }
        } catch (RuntimeException e) {
            // Not connected
        }
        return counts;
    }

    private static volatile WorkNotificationService sSelf = null;

    @Override
    public void onCreate() {
        super.onCreate();
        sSelf = this;
    }

    @Override
    public void onDestroy() {
        if (sSelf == this) sSelf = null;
        mHandler.removeCallbacks(mState);
        super.onDestroy();
    }
}
