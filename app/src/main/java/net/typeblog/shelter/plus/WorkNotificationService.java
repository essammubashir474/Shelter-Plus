package net.typeblog.shelter.plus;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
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
// watch (with a Reply button), silences muted apps (except for the break-through list), holds
// them for the digest, answers chats after hours, and keeps a short history. Needs notification
// access inside the work profile, which Shelter can give itself through Shizuku.
public class WorkNotificationService extends NotificationListenerService {
    static final String PREF_RELAY = "plus_watch_relay";
    static final String PREF_MUTED = "plus_muted";
    static final String PREF_HISTORY = "plus_notification_history";
    static final String PREF_HISTORY_ON = "plus_notification_history_on";
    private static final int HISTORY_MAX = 200;

    static volatile boolean sConnected = false;

    // What is made from here (the digest, the after-hours answer, the notices of the feature
    // groups) comes in Shelter's own language where the user gave it one, also while no screen
    // is open (util/AppLocales)
    @Override
    public android.content.res.Resources getResources() {
        return net.typeblog.shelter.util.AppLocales.resources(this, super.getResources());
    }

    @Override
    public void onListenerConnected() {
        sConnected = true;
        // Work media controls follow the work apps' media sessions through this access
        NotifyMedia.start(this);
    }

    @Override
    public void onListenerDisconnected() {
        sConnected = false;
        NotifyMedia.stop(this);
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
            // Calls: remember how they arrive, for the incoming call check
            NotifyCallCheck.seen(this, sbn);
            // The feature groups first (FeatureGroup.onNotificationPosted): one that takes the
            // notification over handles it alone, and nothing below happens to it
            if (Features.onNotificationPosted(this, sbn, this)) return;
            Bundle e = n.extras == null ? new Bundle() : n.extras;
            String title = text(e, Notification.EXTRA_TITLE);
            String body = text(e, Notification.EXTRA_BIG_TEXT);
            if (body.isEmpty()) body = text(e, Notification.EXTRA_TEXT);
            // Muted apps: gone before anyone sees them, unless it is from someone (or about
            // something) on the break-through list
            Set<String> muted = Plus.getSet(PREF_MUTED);
            boolean brokeThrough = false;
            if (muted.contains(pkg)) {
                // Removing a group's summary removes the whole group: keep it while one of its
                // messages came through
                boolean keep = (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0
                        ? childShown(sbn) : FeatNotify.breaksThrough(n, title, body) != null;
                if (!keep) {
                    cancelNotification(sbn.getKey());
                    return;
                }
                brokeThrough = (n.flags & Notification.FLAG_GROUP_SUMMARY) == 0;
            }
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            if ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0) return;
            if (title.isEmpty() && body.isEmpty()) return;
            // Apps post the same notification again for every small update (progress, a chat
            // that is being typed in...). If what it says did not change, it is not news.
            String said = title + "\n" + body;
            if (said.equals(mLastText.get(sbn.getKey()))) return;
            if (mLastText.size() > 500) mLastText.clear(); // removals were missed somewhere
            mLastText.put(sbn.getKey(), said);
            String label = Plus.label(this, pkg);
            // Tell automation apps once per news, not for every update (the digest tells its own)
            if (brokeThrough && !(NotifyDigest.on() && NotifyDigest.appIncluded(pkg))) FeatNotify.brokeThrough(pkg, label);

            // Outside work hours: the after-hours answer (also for notifications the digest holds)
            NotifyAway.maybeReply(this, sbn, label, title, body);
            // The digest holds it until the next delivery time, or this is one coming back
            int digest = NotifyDigest.check(this, sbn, label, title, body);
            if (digest != NotifyDigest.RETURNED && Plus.store().getBoolean(PREF_HISTORY_ON, true)) {
                record(pkg, label, title, body, sbn.getPostTime());
            }
            stateChanged();
            if (digest == NotifyDigest.HELD) return;
            if (Plus.store().getBoolean(PREF_RELAY, false)) {
                Bundle d = new Bundle();
                d.putString("key", sbn.getKey());
                d.putString("package", pkg);
                d.putString("label", label);
                d.putString("title", title);
                d.putString("text", body);
                d.putLong("when", sbn.getPostTime());
                d.putString("category", n.category == null ? "" : n.category);
                CharSequence chat = e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
                if (chat != null) d.putString("conversation", chat.toString());
                Notification.Action reply = FeatNotify.repliesOn() ? NotifyReply.replyAction(n) : null;
                if (reply != null) {
                    // The copy gets a Reply button; answers come back through this line and may
                    // only go to notifications that were passed over this way
                    NotifyReply.remember(sbn.getKey(), n);
                    d.putBoolean("canReply", true);
                    d.putParcelable("back", NotifyReply.messenger(this));
                    // The same rules as the after-hours answer (also on Android 8.1 and older)
                    d.putBoolean("group", Boolean.TRUE.equals(NotifyAway.groupChat(this, pkg, e)));
                }
                if (!Link.send("notification", d)) DebugLog.d("Watch relay: no link to the main profile");
            }
        } catch (RuntimeException ex) {
            DebugLog.e("Work notifications: could not handle one", ex);
        }
    }

    // Is another notification of this one's group still shown? (Only possible with a
    // break-through list: otherwise every notification of a muted app is gone.)
    private boolean childShown(StatusBarNotification summary) {
        if (FeatNotify.words().isEmpty()) return false;
        try {
            for (StatusBarNotification other : getActiveNotifications()) {
                if (other.getKey().equals(summary.getKey())) continue;
                if (!other.getPackageName().equals(summary.getPackageName())) continue;
                if ((other.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                if (summary.getGroupKey().equals(other.getGroupKey())) return true;
            }
        } catch (RuntimeException e) {
            // Not connected
        }
        return false;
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
        NotifyReply.forget(sbn.getKey());
        try {
            if (!Utility.isProfileOwner(this)) return;
            // The feature groups (FeatureGroup.onNotificationRemoved), not for Shelter's own
            if (!getPackageName().equals(sbn.getPackageName())) Features.onNotificationRemoved(this, sbn, this);
            if (!Plus.store().getBoolean(PREF_RELAY, false)) return;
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
            String own = self.getPackageName();
            for (StatusBarNotification sbn : self.getActiveNotifications()) {
                if ((sbn.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                // Shelter's own (the watcher, disguised copies...) are not a work app's
                if (own.equals(sbn.getPackageName())) continue;
                counts.putInt(sbn.getPackageName(), counts.getInt(sbn.getPackageName()) + 1);
            }
        } catch (RuntimeException e) {
            // Not connected
        }
        return counts;
    }

    // Keys of the work notifications Android still has, shown or snoozed (the digest's held
    // ones), or null when that cannot be told (the listener is not connected)
    static Set<String> presentKeys() {
        WorkNotificationService self = sSelf;
        if (self == null || !sConnected) return null;
        try {
            StatusBarNotification[] active = self.getActiveNotifications();
            if (active == null) return null;
            StatusBarNotification[] snoozed = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O
                    ? self.getSnoozedNotifications() : new StatusBarNotification[0];
            if (snoozed == null) return null;
            Set<String> keys = new java.util.HashSet<>();
            for (StatusBarNotification sbn : active) keys.add(sbn.getKey());
            for (StatusBarNotification sbn : snoozed) keys.add(sbn.getKey());
            return keys;
        } catch (RuntimeException e) {
            // Not connected after all
            return null;
        }
    }

    private static volatile WorkNotificationService sSelf = null;

    // After a restart Android does not always bind this listener again (seen on Android 16: the
    // work profile unlocks, the listener stays unbound), and then muting, the digest, the relay
    // and the history stop until Shelter is updated. Turning the component off and on again
    // makes Android bind it. Only when access is granted and the listener is not connected.
    public static void rebindIfLost(Context context) {
        if (sConnected || !wanted(context)) return;
        rebind(context, "the listener was not bound after the start");
    }

    // Android 16 can also leave this listener connected but deaf: when the notification access of
    // a personal app changes, Android rebuilds its list of listeners that may hear anything from
    // the personal side alone, and work notifications then reach nobody (muting, the digest, the
    // relay, the history and disguised notifications stop). Android still shows Shelter its own
    // notifications, but a deaf listener gets none of them: then ask Android to bind it again.
    public static void rebindIfDeaf(Context context) {
        WorkNotificationService self = sSelf;
        if (self == null || !sConnected || !Utility.isProfileOwner(context)) return;
        try {
            StatusBarNotification[] own = context.getSystemService(android.app.NotificationManager.class)
                    .getActiveNotifications();
            if (own == null || own.length == 0) return;   // nothing to compare with
            StatusBarNotification[] heard = self.getActiveNotifications();
            if (heard != null) {
                for (StatusBarNotification s : heard) {
                    if (context.getPackageName().equals(s.getPackageName())) return;
                }
            }
        } catch (RuntimeException e) {
            return;   // not known
        }
        rebind(context, "the listener is connected but hears nothing");
    }

    // The deaf check above also runs on a timer, so that work notifications are not missed until
    // Shelter is next opened: the work profile's existing periodic hooks call this (the watcher's
    // ticks in Watch, and every Plus alarm in PlusReceiver, such as the half-hour lock check or
    // App care's 15-minute check). It looks at most every 30 minutes, and only while the listener
    // is wanted. Main thread, quick.
    private static final long DEAF_CHECK_EVERY = 30 * 60_000L;
    private static long sLastDeafCheck = -1;

    public static void rebindIfDeafNowAndThen(Context context) {
        long now = SystemClock.elapsedRealtime();
        if (sLastDeafCheck >= 0 && now - sLastDeafCheck < DEAF_CHECK_EVERY) return;
        sLastDeafCheck = now;
        try {
            if (!wanted(context)) return;
            rebindIfDeaf(context);
        } catch (RuntimeException e) {
            DebugLog.e("Work notifications: could not check the listener", e);
        }
    }

    // Turning the component off and on again makes Android bind it again
    private static void rebind(Context context, String why) {
        ComponentName me = new ComponentName(context, WorkNotificationService.class);
        PackageManager pm = context.getPackageManager();
        try {
            pm.setComponentEnabledSetting(me, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
            pm.setComponentEnabledSetting(me, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
            DebugLog.d("Work notifications: " + why + ", asked Android to bind it again");
        } catch (RuntimeException e) {
            DebugLog.e("Work notifications: could not ask Android to bind the listener again", e);
        }
    }

    // Whether this listener can run here: work profile, access granted. Quick (BootReceiver asks
    // before it waits for Android).
    public static boolean wanted(Context context) {
        try {
            return Utility.isProfileOwner(context) && PlusCommands.hasListenerAccess(context);
        } catch (RuntimeException e) {
            DebugLog.e("Work notifications: could not check the listener", e);
            return false;
        }
    }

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
