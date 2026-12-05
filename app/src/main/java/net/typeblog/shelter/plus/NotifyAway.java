package net.typeblog.shelter.plus;

import android.app.Notification;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;

import net.typeblog.shelter.util.DebugLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Iterator;
import java.util.List;

// Work profile: the after-hours auto-reply. Outside work hours (or all the time, while away) a
// chat message in a chosen work app is answered once with the user's text, through the app's own
// Reply button, the way a smartwatch answers. Only apps whose notifications have such a button.
public final class NotifyAway {
    private NotifyAway() {
    }

    static final String PREF_ON = "plus_away_on";
    static final String PREF_TEXT = "plus_away_text";
    static final String PREF_WHEN = "plus_away_when";        // "hours" (outside work hours) or "always"
    static final String PREF_GROUPS = "plus_away_groups";    // also answer group chats
    static final String PREF_ALL = "plus_away_all";
    static final String PREF_APPS = "plus_away_apps";
    // Work hours, shared with anything else that needs them: days (bit 0 = Monday) and minutes
    static final String PREF_DAYS = "plus_work_days";
    static final String PREF_FROM = "plus_work_from";
    static final String PREF_TO = "plus_work_to";
    // State, not settings (kept out of backups): when each chat was last answered, and a short log
    static final String SENT = "fn_away_sent";
    static final String LOG = "fn_away_log";

    // Each chat gets the answer at most once in this time
    static final long COOLDOWN = 12 * 3600_000L;
    private static final int LOG_MAX = 30;

    static boolean on() {
        return Plus.store().getBoolean(PREF_ON, false);
    }

    // The answer: the user's own text, or the built-in one in Shelter's language (read through
    // the application, which keeps that language while no screen is open, see util/AppLocales)
    static String text(Context context) {
        String t = Plus.store().getString(PREF_TEXT, "");
        if (!(t == null || t.trim().isEmpty())) return t;
        Context app = context.getApplicationContext();
        return (app != null ? app : context).getString(net.typeblog.shelter.R.string.fn_away_default);
    }

    // True when the user wrote an answer of their own
    static boolean ownText() {
        String t = Plus.store().getString(PREF_TEXT, "");
        return !(t == null || t.trim().isEmpty());
    }

    static boolean always() {
        return "always".equals(Plus.store().getString(PREF_WHEN, "hours"));
    }

    static int days() {
        return Plus.store().getInt(PREF_DAYS, 0x1f);
    }

    static int from() {
        return Plus.store().getInt(PREF_FROM, 9 * 60);
    }

    static int to() {
        return Plus.store().getInt(PREF_TO, 17 * 60);
    }

    // Is "time" within work hours? Hours may run past midnight (a night shift: 22:00 to 06:00
    // belongs to the day it started on).
    static boolean inWorkHours(long time) {
        int from = from(), to = to(), days = days();
        if (from == to) return false;
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(time);
        int minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        if (from < to) return minute >= from && minute < to && Modes.dayChosen(days, time);
        if (minute >= from) return Modes.dayChosen(days, time);
        if (minute < to) return Modes.dayChosen(days, time - 24 * 3600_000L);
        return false;
    }

    private static CharSequence cs(Bundle b, String key) {
        CharSequence c = b.getCharSequence(key);
        return c == null ? "" : c;
    }

    // Did the user write the newest message of the conversation themselves? (Then the update is
    // our own answer, or the user answering from the phone.)
    private static boolean lastFromMe(Bundle extras) {
        Parcelable[] messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (messages == null || messages.length == 0) return false;
        Parcelable last = messages[messages.length - 1];
        if (!(last instanceof Bundle)) return false;
        Bundle m = (Bundle) last;
        CharSequence sender = m.getCharSequence("sender");
        if (sender == null) return true;
        // Some apps name the user instead of leaving the sender empty
        CharSequence me = extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Object person = extras.get(Notification.EXTRA_MESSAGING_PERSON);
            if (person instanceof android.app.Person && ((android.app.Person) person).getName() != null) {
                me = ((android.app.Person) person).getName();
            }
        }
        return me != null && me.toString().equals(sender.toString());
    }

    // Notification.EXTRA_IS_GROUP_CONVERSATION (Android 9). AndroidX writes the same key on older
    // versions too, so it is read by name on all of them.
    private static final String KEY_IS_GROUP = "android.isGroupConversation";

    // Is this chat notification a group chat? TRUE or FALSE, or null when it does not say (not a
    // MessagingStyle chat). The rules of MessagingStyle: the group flag where the app set one;
    // before that flag existed (Android 8.1 and older, and apps made for them), a conversation
    // title is what marks a group.
    static Boolean groupChat(Context context, String pkg, Bundle e) {
        if (e == null) return null;
        boolean titled = e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) != null;
        if (e.containsKey(KEY_IS_GROUP)) {
            if (e.getBoolean(KEY_IS_GROUP)) return true;
            // Android 9 writes "false" for apps made for older versions, whose groups only have a title
            return titled && targetsBeforeP(context, pkg);
        }
        if (titled) return true;
        try {
            Parcelable[] messages = e.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (messages != null && messages.length > 0) return false;
        } catch (RuntimeException ex) {
            // An app's own message format: unknown
        }
        return null;
    }

    private static boolean targetsBeforeP(Context context, String pkg) {
        try {
            return context.getPackageManager().getApplicationInfo(pkg, 0).targetSdkVersion < Build.VERSION_CODES.P;
        } catch (Exception ex) {
            // Unknown: count it as old, so a titled chat counts as a group (the careful side)
            return true;
        }
    }

    // Called by the work notification listener for each new work notification
    static void maybeReply(Context context, StatusBarNotification sbn, String label, String title, String body) {
        if (!on()) return;
        long now = System.currentTimeMillis();
        if (!always() && inWorkHours(now)) return;
        String pkg = sbn.getPackageName();
        if (!Plus.store().getBoolean(PREF_ALL, false) && !Plus.getSet(PREF_APPS).contains(pkg)) return;
        Notification n = sbn.getNotification();
        if ((n.flags & (Notification.FLAG_GROUP_SUMMARY | Notification.FLAG_ONGOING_EVENT)) != 0) return;
        if (Notification.CATEGORY_CALL.equals(n.category)) return;
        Notification.Action reply = NotifyReply.replyAction(n);
        if (reply == null) return;
        Bundle e = n.extras == null ? new Bundle() : n.extras;
        // Without permission for groups, only chats the app clearly marks as one-to-one: a
        // notification that does not say what kind of chat it is gets no answer
        if (!Plus.store().getBoolean(PREF_GROUPS, false) && !Boolean.FALSE.equals(groupChat(context, pkg, e))) return;
        if (lastFromMe(e)) return;
        String answer = text(context);
        // Never answer our own answer (an app that shows the sent text as a new notification)
        if (body.contains(answer.trim()) || title.isEmpty()) return;

        String chat = cs(e, Notification.EXTRA_CONVERSATION_TITLE).toString();
        if (chat.isEmpty()) chat = title;
        String id = pkg + "/" + (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && n.getShortcutId() != null
                ? n.getShortcutId() : chat);
        synchronized (NotifyAway.class) {
            JSONObject sent = Plus.getObject(SENT);
            if (now - sent.optLong(id, 0) < COOLDOWN) return;
            if (!NotifyReply.send(context, reply, answer)) return;
            try {
                sent.put(id, now);
                // Forget chats answered long ago
                List<String> old = new ArrayList<>();
                Iterator<String> keys = sent.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    if (now - sent.optLong(k, 0) > COOLDOWN) old.add(k);
                }
                for (String k : old) sent.remove(k);
                Plus.putObject(SENT, sent);
                JSONArray log = Plus.getArray(LOG);
                JSONArray next = new JSONArray();
                next.put(new JSONObject().put("l", label).put("c", chat).put("w", now));
                for (int i = 0; i < log.length() && next.length() < LOG_MAX; i++) next.put(log.get(i));
                Plus.putArray(LOG, next);
            } catch (org.json.JSONException ex) {
                // The answer went out; only the note is missing
            }
        }
        DebugLog.d("Auto-reply: answered a chat in " + pkg);
        Bundle event = new Bundle();
        event.putString("package", pkg);
        event.putString("label", label);
        Api.workEvent("notify_auto_replied", event);
    }

    // Days as Monday..Sunday bits from "mon,tue" style text, or -1
    static int parseDays(String s) {
        String[] names = {"mon", "tue", "wed", "thu", "fri", "sat", "sun"};
        int mask = 0;
        for (String part : s.toLowerCase(java.util.Locale.ROOT).split("[,\\s]+")) {
            if (part.isEmpty()) continue;
            boolean found = false;
            for (int i = 0; i < 7; i++) {
                if (part.startsWith(names[i])) {
                    mask |= 1 << i;
                    found = true;
                }
            }
            if (!found) return -1;
        }
        return mask;
    }
}
