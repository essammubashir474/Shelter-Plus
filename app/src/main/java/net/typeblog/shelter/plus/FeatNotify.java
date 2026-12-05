package net.typeblog.shelter.plus;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Parcelable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.ui.DummyActivity;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

// Feature group: Notifications and calls (ideas 31-37 of list 3).
// Commands of this group are named "plus.<name>" (work profile) or "main.<name>" (personal side).
//
//   31 Replies from the watch and the car   NotifyReply, WatchRelay, WorkNotificationService
//   32 Incoming call check                  NotifyCallCheck
//   33 A work sound                         NotifySound
//   34 Who may break through                here (breaksThrough), used by the mute list and the digest
//   35 Notification digest                 NotifyDigest
//   36 After-hours auto-reply               NotifyAway
//   37 Work media controls                  NotifyMedia
public final class FeatNotify extends FeatureGroup {
    // ---- commands (work profile) ----
    public static final String STATUS = "plus.notifyStatus";
    public static final String BREAK_THROUGH = "plus.breakThrough";     // words (text or list); returns only a count
    public static final String BREAK_THROUGH_LIST = "plus.breakThroughList"; // the names and words: private
    public static final String DIGEST = "plus.digest";                  // on, all, packages, times (all optional)
    public static final String DIGEST_APP = "plus.digestApp";           // package, on
    public static final String AWAY = "plus.away";                      // on, text, when, groups, all, packages
    public static final String AWAY_APP = "plus.awayApp";               // package, on
    public static final String AWAY_OFF = "plus.awayOff";               // switches the answer off, nothing else
    public static final String WORK_HOURS = "plus.workHours";           // days, from, to (all optional)
    public static final String AWAY_LOG = "plus.awayLog";               // names of chats answered: private
    public static final String WATCH_REPLIES = "plus.watchReplies";     // on
    public static final String CALL_CHECK = "plus.callCheck";           // package
    public static final String CALL_FIX = "plus.callFix";               // package, fix
    public static final String SOUND = "plus.workSound";
    public static final String SOUND_LIST = "plus.workSounds";          // type
    public static final String SOUND_SET = "plus.setWorkSound";         // type, uri ("" = silent)
    public static final String SOUND_PLAY = "plus.playWorkSound";       // uri or type
    public static final String MEDIA = "plus.workMedia";                // on
    // ---- personal side ----
    public static final String MAIN_CALL_FIX = "main.callFix";          // package, fix (background|overlay|full_screen), Shizuku

    // Settings of this group that live here (the others are in the Notify* classes)
    static final String PREF_BREAK = "plus_notify_break";
    public static final String PREF_REPLIES = "plus_watch_replies";

    // Notification buttons and alarms (PlusReceiver hands them over)
    static final String ACTION_REPLY = "net.typeblog.shelter.plus.NOTIFY.REPLY";
    static final String ACTION_READ = "net.typeblog.shelter.plus.NOTIFY.READ";

    // What the work side reports over the link (Link.send), handled in handleLinkEvent
    static final String LINK_MEDIA = "notify_media";                // what plays in a work app
    static final String LINK_MEDIA_GONE = "notify_media_gone";      // nothing plays any more
    static final String LINK_REPLY_FAILED = "notify_reply_failed";  // an answer could not be sent

    static final int ID_REPLY_FAILED = 0x5e1a10;

    @Override
    public Set<String> dangerousCommands() {
        // The names of the chats that were answered and the list of important people; messages
        // sent in the user's name (the after-hours answer); granting a permission to an app;
        // letting a work app run in the background, draw over other apps or take the whole
        // screen (main.callFix). isDangerous below lets the harmless requests of plus.away,
        // plus.awayApp and plus.callFix through.
        return new HashSet<>(Arrays.asList(AWAY_LOG, BREAK_THROUGH_LIST, AWAY, AWAY_APP, CALL_FIX, MAIN_CALL_FIX));
    }

    @Override
    public boolean isDangerous(String method, Bundle args) {
        switch (method) {
            case AWAY:
                // A plain read, or only switching the answer off, is open to everyone (as
                // plus.awayOff). Switching it on, or any other argument (its text, its apps, when
                // it answers, group chats), can send messages in the user's name.
                for (String key : args.keySet()) {
                    if (!"on".equals(key) || !Boolean.FALSE.equals(args.get(key))) return true;
                }
                return false;
            case AWAY_APP:
                // Taking an app off the list sends nothing; adding one may
                return !Boolean.FALSE.equals(args.get("on"));
            case CALL_FIX: {
                // Waking an app or ending Shelter's mute is not dangerous (the app lock guards
                // the waking, see wakesApps). "notifications" grants a permission.
                Object fix = args.get("fix");
                return !("unfreeze".equals(fix) || "unpause".equals(fix) || "unmute".equals(fix));
            }
            default:
                return dangerousCommands().contains(method);
        }
    }

    @Override
    public Set<String> wakingCommands() {
        return Collections.singleton(CALL_FIX);
    }

    @Override
    public boolean wakesApps(String method, Bundle args) {
        if (CALL_FIX.equals(method)) {
            // unfreeze and unpause wake the app; the others do not (anything else: in doubt)
            Object fix = args.get("fix");
            return !("unmute".equals(fix) || "notifications".equals(fix));
        }
        return wakingCommands().contains(method);
    }

    @Override
    public Set<String> textArgs() {
        // A break-through word may be a number ("007") or "true"; a sound's address stays as sent
        return TEXT_ARGS;
    }

    private static final Set<String> TEXT_ARGS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("words", "uri")));

    @Override
    public void onReschedule(Context context) {
        if (Utility.isProfileOwner(context)) NotifyDigest.schedule(context);
    }

    @Override
    public boolean onAlarm(Context context, String action, Intent intent) {
        switch (action) {
            case NotifyDigest.ACTION:
                if (Utility.isProfileOwner(context)) NotifyDigest.deliver(context);
                return true;
            case ACTION_REPLY:
                if (!Utility.isProfileOwner(context)) WatchRelay.onReply(context, intent);
                return true;
            case ACTION_READ:
                if (!Utility.isProfileOwner(context)) WatchRelay.onRead(context, intent);
                return true;
            case NotifyMedia.ACTION_BUTTON:
                if (!Utility.isProfileOwner(context)) NotifyMedia.onButton(context, intent);
                return true;
            default:
                return false;
        }
    }

    // ---- 34: who may break through ----

    private static String sPatternsFor = null;
    private static List<Pattern> sPatterns = new ArrayList<>();
    private static List<String> sWords = new ArrayList<>();

    static List<String> words() {
        JSONArray a = Plus.getArray(PREF_BREAK);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            String w = a.optString(i, "").trim();
            if (!w.isEmpty()) out.add(w);
        }
        return out;
    }

    // A name or word as a whole word: "Ali" matches "Ali:" but not "Alice"
    private static synchronized List<Pattern> patterns() {
        String raw = Plus.store().getString(PREF_BREAK, "");
        if (raw == null) raw = "";
        if (!raw.equals(sPatternsFor)) {
            sPatternsFor = raw;
            sWords = words();
            sPatterns = new ArrayList<>();
            for (String w : sWords) {
                sPatterns.add(Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(w) + "(?![\\p{L}\\p{N}])",
                        Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
            }
        }
        return sPatterns;
    }

    // The listed name or word this notification mentions (title, text, chat name or sender), or null
    static String breaksThrough(Notification n, String title, String body) {
        if (patterns().isEmpty()) return null;
        StringBuilder all = new StringBuilder(title).append('\n').append(body);
        Bundle e = n == null || n.extras == null ? null : n.extras;
        if (e != null) {
            for (String key : new String[]{Notification.EXTRA_CONVERSATION_TITLE, Notification.EXTRA_SUB_TEXT}) {
                CharSequence cs = e.getCharSequence(key);
                if (cs != null) all.append('\n').append(cs);
            }
            try {
                Parcelable[] messages = e.getParcelableArray(Notification.EXTRA_MESSAGES);
                if (messages != null) {
                    for (Parcelable p : messages) {
                        if (!(p instanceof Bundle)) continue;
                        CharSequence sender = ((Bundle) p).getCharSequence("sender");
                        CharSequence text = ((Bundle) p).getCharSequence("text");
                        if (sender != null) all.append('\n').append(sender);
                        if (text != null) all.append('\n').append(text);
                    }
                }
            } catch (RuntimeException ex) {
                // An app's own message format: the title and text are enough
            }
        }
        String text = all.toString();
        synchronized (FeatNotify.class) {
            // The patterns and their words, from the same moment
            List<Pattern> patterns = patterns();
            for (int i = 0; i < patterns.size() && i < sWords.size(); i++) {
                if (patterns.get(i).matcher(text).find()) return sWords.get(i);
            }
        }
        return null;
    }

    // A notification was let through although its app is muted or in the digest
    static void brokeThrough(String pkg, String label) {
        DebugLog.d("Break-through: a notification of " + pkg + " came through");
        Bundle event = new Bundle();
        event.putString("package", pkg);
        event.putString("label", label);
        Api.workEvent("notify_break_through", event);
    }

    // ---- personal side: what the work side reports ----

    // The reports of this group (LINK_*). Runs on a binder thread while the work side waits.
    @Override
    public boolean handleLinkEvent(Context context, String kind, Bundle data) {
        switch (kind) {
            case LINK_MEDIA:
                NotifyMedia.onEvent(context, data, false);
                return true;
            case LINK_MEDIA_GONE:
                NotifyMedia.onEvent(context, data, true);
                return true;
            case LINK_REPLY_FAILED:
                onReport(context, "reply_failed", data);
                return true;
            default:
                return false;
        }
    }

    // A report: "reply_failed", "media" or "media_gone". Older versions sent these as kind
    // "notification" with the name in a "feat" extra; WatchRelay.repost still passes those here,
    // in case the two profiles briefly run different versions of Shelter.
    static void onReport(Context context, String feat, Bundle d) {
        switch (feat) {
            case "reply_failed": {
                String label = d.getString("label", "");
                Intent launch = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH)
                        .setComponent(new ComponentName(context, DummyActivity.class))
                        .putExtra("packageName", d.getString("package", ""))
                        .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                android.app.PendingIntent tap = android.app.PendingIntent.getActivity(context, ID_REPLY_FAILED, launch,
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
                PlusNotify.post(context, ID_REPLY_FAILED, context.getString(R.string.fn_reply_failed_title),
                        context.getString(R.string.fn_reply_failed_desc, label.isEmpty() ? "?" : label), tap);
                break;
            }
            case "media":
            case "media_gone":
                NotifyMedia.onEvent(context, d, "media_gone".equals(feat));
                break;
            default:
                break;
        }
    }

    // ---- arguments ----

    private static String need(Bundle args, String... keys) {
        for (String k : keys) if (!args.containsKey(k) || args.get(k) == null) return "Missing argument: " + k;
        return null;
    }

    private static String needBool(Bundle args, String key) {
        if (!args.containsKey(key)) return "Missing argument: " + key;
        if (!(args.get(key) instanceof Boolean)) return key + " must be true or false";
        return null;
    }

    // Text from an argument that may have arrived as a number
    private static String str(Bundle args, String key) {
        Object v = args.get(key);
        if (v == null) return null;
        if (v instanceof String[]) return String.join(",", (String[]) v);
        return String.valueOf(v);
    }

    private static List<String> list(Bundle args, String key) {
        Object v = args.get(key);
        List<String> out = new ArrayList<>();
        if (v instanceof String[]) {
            for (String s : (String[]) v) if (s != null && !s.trim().isEmpty()) out.add(s.trim());
        } else if (v instanceof ArrayList) {
            for (Object o : (ArrayList<?>) v) if (o != null && !String.valueOf(o).trim().isEmpty()) out.add(String.valueOf(o).trim());
        } else if (v != null) {
            out.addAll(splitList(String.valueOf(v)));
        }
        return out;
    }

    // Commas, semicolons and new lines as people type them: also the Arabic comma and semicolon
    // (U+060C, U+061B), and the Chinese / Japanese commas and semicolon (U+FF0C, U+3001, U+FF1B)
    private static final Pattern LIST_SEPARATORS = Pattern.compile("[,;\\n،؛，、；]+");

    // Spaces around a part, the wide space of Chinese and Japanese (U+3000) and the no-break space
    // included
    private static final Pattern LIST_EDGES = Pattern.compile("^[\\s　 ]+|[\\s　 ]+$");

    // "Anna، Bob，Carl、Dina" -> Anna, Bob, Carl, Dina (trimmed, empty parts left out)
    static List<String> splitList(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String s : LIST_SEPARATORS.split(text)) {
            String part = LIST_EDGES.matcher(s).replaceAll("");
            if (!part.isEmpty()) out.add(part);
        }
        return out;
    }

    // "09:30", or a plain number for a full hour ("9" or 9, as automation apps send it); -1 if not
    // a time. Plain numbers are hours everywhere in this group (digest times and work hours alike).
    public static int minuteOf(Object v) {
        if (v == null) return -1;
        String s = String.valueOf(v).trim();
        try {
            int h, m = 0;
            int colon = s.indexOf(':');
            if (colon >= 0) {
                h = Integer.parseInt(s.substring(0, colon).trim());
                m = Integer.parseInt(s.substring(colon + 1).trim());
            } else {
                h = Integer.parseInt(s);
            }
            return h >= 0 && h < 24 && m >= 0 && m < 60 ? h * 60 + m : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    public static String hhmm(int minute) {
        return String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
    }

    // ---- commands ----

    @Override
    public Bundle handleWork(Context context, String method, Bundle args) {
        switch (method) {
            case STATUS:
                return status(context);
            case BREAK_THROUGH: {
                if (args.containsKey("words")) {
                    JSONArray a = new JSONArray();
                    Set<String> seen = new HashSet<>();
                    for (String w : list(args, "words")) {
                        if (w.length() > 60 || !seen.add(w.toLowerCase(Locale.ROOT))) continue;
                        a.put(w);
                        if (a.length() >= 100) break;
                    }
                    Plus.putArray(PREF_BREAK, a);
                }
                // Names of the user's important contacts: only a count here. The list itself is
                // plus.breakThroughList, which needs "delete or expose data".
                Bundle r = PlusCommands.ok();
                r.putInt("count", words().size());
                return r;
            }
            case BREAK_THROUGH_LIST: {
                Bundle r = PlusCommands.ok();
                r.putStringArray("words", Plus.toArray(words()));
                return r;
            }
            case DIGEST: {
                // Check everything first, so a bad argument changes nothing
                for (String b : new String[]{"on", "all"}) {
                    String err = args.containsKey(b) ? needBool(args, b) : null;
                    if (err != null) return PlusCommands.error(err);
                }
                if (args.getBoolean("on", false) && !NotifyDigest.supported()) {
                    return PlusCommands.error(context.getString(R.string.fn_digest_needs_oreo));
                }
                int[] times = null;
                if (args.containsKey("times")) {
                    List<Integer> minutes = new ArrayList<>();
                    for (String t : list(args, "times")) {
                        int m = minuteOf(t);
                        if (m < 0) return PlusCommands.error("Not a time of day: " + t + " (use 12:00)");
                        if (!minutes.contains(m)) minutes.add(m);
                    }
                    if (minutes.isEmpty()) return PlusCommands.error("times needs at least one time of day");
                    if (minutes.size() > NotifyDigest.MAX_TIMES) {
                        return PlusCommands.error("At most " + NotifyDigest.MAX_TIMES + " delivery times");
                    }
                    times = new int[minutes.size()];
                    for (int i = 0; i < times.length; i++) times[i] = minutes.get(i);
                }
                if (times != null) NotifyDigest.setTimes(times);
                if (args.containsKey("packages")) Plus.putSet(NotifyDigest.PREF_APPS, list(args, "packages"));
                if (args.containsKey("all")) Plus.store().setBoolean(NotifyDigest.PREF_ALL, args.getBoolean("all"));
                if (args.containsKey("on")) Plus.store().setBoolean(NotifyDigest.PREF_ON, args.getBoolean("on"));
                NotifyDigest.schedule(context);
                return status(context);
            }
            case DIGEST_APP:
            case AWAY_APP: {
                String err = need(args, "package");
                if (err == null) err = needBool(args, "on");
                if (err != null) return PlusCommands.error(err);
                String pref = DIGEST_APP.equals(method) ? NotifyDigest.PREF_APPS : NotifyAway.PREF_APPS;
                Set<String> set = Plus.getSet(pref);
                if (args.getBoolean("on")) set.add(str(args, "package"));
                else set.remove(str(args, "package"));
                Plus.putSet(pref, set);
                return status(context);
            }
            case AWAY: {
                // Check everything first, so a bad argument changes nothing
                for (String b : new String[]{"on", "groups", "all"}) {
                    String err = args.containsKey(b) ? needBool(args, b) : null;
                    if (err != null) return PlusCommands.error(err);
                }
                String when = args.containsKey("when") ? str(args, "when") : null;
                if (when != null && !"hours".equals(when) && !"always".equals(when)) {
                    return PlusCommands.error("when must be hours (outside work hours) or always");
                }
                String text = args.containsKey("text") ? str(args, "text").trim() : null;
                if (text != null && text.length() > 500) return PlusCommands.error("text is too long (500 characters at most)");
                if (when != null) Plus.store().setString(NotifyAway.PREF_WHEN, when);
                if (text != null) Plus.store().setString(NotifyAway.PREF_TEXT, text);
                if (args.containsKey("packages")) Plus.putSet(NotifyAway.PREF_APPS, list(args, "packages"));
                if (args.containsKey("groups")) Plus.store().setBoolean(NotifyAway.PREF_GROUPS, args.getBoolean("groups"));
                if (args.containsKey("all")) Plus.store().setBoolean(NotifyAway.PREF_ALL, args.getBoolean("all"));
                if (args.containsKey("on")) Plus.store().setBoolean(NotifyAway.PREF_ON, args.getBoolean("on"));
                return status(context);
            }
            case AWAY_OFF:
                // Stopping messages in the user's name is always allowed, unlike starting them
                Plus.store().setBoolean(NotifyAway.PREF_ON, false);
                return status(context);
            case WORK_HOURS: {
                int mask = -2, from = -2, to = -2;
                if (args.containsKey("days")) {
                    Object v = args.get("days");
                    mask = v instanceof Integer ? (Integer) v : NotifyAway.parseDays(String.valueOf(v));
                    if (mask < 0 || mask > 0x7f) {
                        return PlusCommands.error("days: a number 0-127 (1 = Monday ... 64 = Sunday) or names like mon,tue,wed");
                    }
                }
                if (args.containsKey("from")) {
                    from = minuteOf(args.get("from"));
                    if (from < 0) return PlusCommands.error("from is not a time of day (use 09:00)");
                }
                if (args.containsKey("to")) {
                    to = minuteOf(args.get("to"));
                    if (to < 0) return PlusCommands.error("to is not a time of day (use 17:00)");
                }
                if (mask >= 0) Plus.store().setInt(NotifyAway.PREF_DAYS, mask);
                if (from >= 0) Plus.store().setInt(NotifyAway.PREF_FROM, from);
                if (to >= 0) Plus.store().setInt(NotifyAway.PREF_TO, to);
                return status(context);
            }
            case AWAY_LOG: {
                Bundle r = PlusCommands.ok();
                r.putString("items", Plus.getArray(NotifyAway.LOG).toString());
                return r;
            }
            case WATCH_REPLIES: {
                String err = needBool(args, "on");
                if (err != null) return PlusCommands.error(err);
                Plus.store().setBoolean(PREF_REPLIES, args.getBoolean("on"));
                return status(context);
            }
            case CALL_CHECK: {
                String err = need(args, "package");
                if (err != null) return PlusCommands.error(err);
                return NotifyCallCheck.check(context, str(args, "package"));
            }
            case CALL_FIX: {
                String err = need(args, "package", "fix");
                if (err != null) return PlusCommands.error(err);
                return NotifyCallCheck.fix(context, str(args, "package"), str(args, "fix"));
            }
            case SOUND:
                return NotifySound.get(context);
            case SOUND_LIST: {
                int type = NotifySound.type(str(args, "type"));
                if (type < 0) return PlusCommands.error("type must be notification or ringtone");
                return NotifySound.list(context, type);
            }
            case SOUND_SET: {
                String err = need(args, "type", "uri");
                if (err != null) return PlusCommands.error(err);
                int type = NotifySound.type(str(args, "type"));
                if (type < 0) return PlusCommands.error("type must be notification or ringtone");
                return NotifySound.set(context, type, str(args, "uri"));
            }
            case SOUND_PLAY:
                return NotifySound.play(context, str(args, "uri"), NotifySound.type(str(args, "type")));
            case MEDIA: {
                String err = needBool(args, "on");
                if (err != null) return PlusCommands.error(err);
                Plus.store().setBoolean(NotifyMedia.PREF_ON, args.getBoolean("on"));
                if (args.getBoolean("on")) NotifyMedia.start(context);
                else NotifyMedia.stop(context);
                return status(context);
            }
            default:
                return null;
        }
    }

    private static Bundle status(Context context) {
        Bundle r = PlusCommands.ok();
        r.putBoolean("access", PlusCommands.hasListenerAccess(context));
        r.putBoolean("link", Link.available());
        r.putBoolean("relay", Plus.store().getBoolean(WorkNotificationService.PREF_RELAY, false));
        r.putBoolean("watchReplies", Plus.store().getBoolean(PREF_REPLIES, false));
        // Only how many: the names are private (plus.breakThroughList)
        r.putInt("wordCount", words().size());

        r.putBoolean("digestSupported", NotifyDigest.supported());
        r.putBoolean("digestOn", NotifyDigest.on());
        r.putBoolean("digestAll", Plus.store().getBoolean(NotifyDigest.PREF_ALL, false));
        r.putStringArray("digestApps", Plus.toArray(Plus.getSet(NotifyDigest.PREF_APPS)));
        int[] times = NotifyDigest.times();
        String[] hhmm = new String[times.length];
        for (int i = 0; i < times.length; i++) hhmm[i] = hhmm(times[i]);
        r.putStringArray("digestTimes", hhmm);
        r.putIntArray("digestMinutes", times);
        long next = NotifyDigest.next(System.currentTimeMillis());
        r.putLong("digestNext", next);
        Bundle held = NotifyDigest.heldCounts();
        int total = 0;
        for (String k : held.keySet()) total += held.getInt(k);
        r.putInt("digestHeld", total);
        r.putBundle("digestHeldApps", held);

        r.putBoolean("awayOn", NotifyAway.on());
        r.putString("awayText", NotifyAway.text(context));
        // False while the answer is the built-in one: a screen then shows it in its own language
        r.putBoolean("awayTextOwn", NotifyAway.ownText());
        r.putString("awayWhen", NotifyAway.always() ? "always" : "hours");
        r.putBoolean("awayGroups", Plus.store().getBoolean(NotifyAway.PREF_GROUPS, false));
        r.putBoolean("awayAll", Plus.store().getBoolean(NotifyAway.PREF_ALL, false));
        r.putStringArray("awayApps", Plus.toArray(Plus.getSet(NotifyAway.PREF_APPS)));
        r.putInt("workDays", NotifyAway.days());
        r.putString("workFrom", hhmm(NotifyAway.from()));
        r.putString("workTo", hhmm(NotifyAway.to()));
        r.putBoolean("inWorkHours", NotifyAway.inWorkHours(System.currentTimeMillis()));
        JSONArray log = Plus.getArray(NotifyAway.LOG);
        int today = 0;
        long start = Plus.startOfToday();
        for (int i = 0; i < log.length(); i++) {
            JSONObject o = log.optJSONObject(i);
            if (o != null && o.optLong("w") >= start) today++;
        }
        r.putInt("awayToday", today);

        r.putBoolean("media", NotifyMedia.on());
        return r;
    }

    @Override
    public Bundle handleMain(Context context, String method, Bundle args) {
        if (!MAIN_CALL_FIX.equals(method)) return null;
        if (args == null) args = new Bundle();
        String err = need(args, "package", "fix");
        if (err != null) return PlusCommands.error(err);
        String fix = str(args, "fix");
        String op = callFixOp(fix);
        if (op == null) return PlusCommands.error("fix must be background, overlay or full_screen");
        if ("full_screen".equals(fix) && android.os.Build.VERSION.SDK_INT < 34) {
            return PlusCommands.error("full_screen needs Android 14 or later");
        }
        String pkg = str(args, "package");
        if (!net.typeblog.shelter.util.ShizukuHelper.isAvailable() || !net.typeblog.shelter.util.ShizukuHelper.hasPermission()) {
            return PlusCommands.error(context.getString(R.string.fn_call_needs_shizuku));
        }
        int workUser = workUserId(context);
        if (workUser < 0) return PlusCommands.error(context.getString(R.string.work_profile_not_found));
        // Shizuku answers on the main thread. Automation requests run on a thread of their own
        // (slowCommands), so they wait for that answer; on the main thread it is only started.
        boolean wait = android.os.Looper.myLooper() != android.os.Looper.getMainLooper();
        CountDownLatch answered = new CountDownLatch(1);
        String[] failure = new String[1];
        net.typeblog.shelter.util.ShizukuHelper.runInShell("call check fix " + fix,
                shell -> shell.setAppOp(pkg, workUser, op, "allow"),
                (success, output) -> {
                    DebugLog.d("Call check: " + fix + " for " + pkg + " -> " + success);
                    if (!success) {
                        failure[0] = output == null || output.trim().isEmpty() ? "Shizuku could not change it" : output.trim();
                    }
                    answered.countDown();
                });
        Bundle r = PlusCommands.ok();
        r.putBoolean("started", true);
        if (!wait) return r;
        try {
            // Shizuku gives up after a minute itself
            if (!answered.await(70, TimeUnit.SECONDS)) return PlusCommands.error("Shizuku did not answer");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PlusCommands.error("Stopped while waiting for Shizuku");
        }
        return failure[0] != null ? PlusCommands.error(failure[0]) : r;
    }

    @Override
    public Set<String> slowCommands() {
        // main.callFix waits for Shizuku
        return Collections.singleton(MAIN_CALL_FIX);
    }

    // Work apps of the digest and of the after-hours answer, forgotten when one is uninstalled
    private static final Set<String> APP_SETTINGS = new HashSet<>(Arrays.asList(
            NotifyDigest.PREF_APPS, NotifyAway.PREF_APPS));

    @Override
    public Set<String> appSettings(Context context) {
        return Utility.isProfileOwner(context) ? APP_SETTINGS : Collections.<String>emptySet();
    }

    // The app op behind a call check fix that only the shell can make (Shizuku), or null:
    // "background" (not background restricted), "overlay" (display over other apps) and
    // "full_screen" (full-screen notifications, Android 14+: the call screen)
    public static String callFixOp(String fix) {
        if ("background".equals(fix)) return "RUN_ANY_IN_BACKGROUND";
        if ("overlay".equals(fix)) return "SYSTEM_ALERT_WINDOW";
        if ("full_screen".equals(fix)) return "USE_FULL_SCREEN_INTENT";
        return null;
    }

    // The user id of the work profile, seen from the personal side; -1 if there is none
    public static int workUserId(Context context) {
        android.os.UserManager um = context.getSystemService(android.os.UserManager.class);
        if (um == null) return -1;
        for (android.os.UserHandle h : um.getUserProfiles()) {
            if (!h.equals(android.os.Process.myUserHandle())) return h.hashCode();
        }
        return -1;
    }

    // ---- the work notification listener asks ----

    // Whether the copies on the personal side get a Reply button
    static boolean repliesOn() {
        return Plus.store().getBoolean(PREF_REPLIES, false);
    }
}
