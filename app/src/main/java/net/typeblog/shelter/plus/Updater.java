package net.typeblog.shelter.plus;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Updates from the project's GitHub releases. The update check goes online only to
// api.github.com and github.com: when the user asks, and by itself once the user has been told
// about it and did not switch it off (ui/UpdateNews asks once; until then PREF_AUTO is not set
// and counts as off). GitHub cannot send a message to the phone, so "right away" means looking
// often: every six hours, and when Shelter is opened.
// A download is installed only if it is signed with the same key as the running app.
public final class Updater {
    private Updater() {
    }

    public static final String REPO = "essammubashir474/Shelter-Plus";
    public static final String RELEASES = "https://github.com/" + REPO + "/releases";
    static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    public static final String PREF_AUTO = "plus_update_auto";
    static final String PREF_LAST_CHECK = "plus_update_last_check";
    // When the last check by itself started, whether it worked or not
    static final String PREF_LAST_TRY = "plus_update_last_try";
    // When the updater last went online, for whatever reason (GuideSelf's history)
    static final String PREF_ONLINE = "plus_update_online";
    // The newest release GitHub named, as JSON (see known())
    static final String PREF_LATEST = "plus_update_latest";
    // Release tags: looked at on the Updates page, told in a notification, told to automation
    // apps, told in a window when Shelter was opened, and "Not now" on the Plus tab's card
    public static final String PREF_SEEN = "plus_update_seen";
    public static final String PREF_NOTIFIED = "plus_update_notified";
    static final String PREF_EVENT = "plus_update_event";
    public static final String PREF_OFFERED = "plus_update_offered";
    public static final String PREF_CARD_HIDDEN = "plus_update_card_hidden";
    static final String ACTION_CHECK = "net.typeblog.shelter.plus.UPDATE_CHECK";
    static final String ACTION_INSTALLED = "net.typeblog.shelter.plus.UPDATE_INSTALLED";

    public static final class Release {
        public String tag, name, notes, apkUrl;
        public long apkSize;

        // The first lines of its text, without Markdown marks
        public String summary() {
            return ReleaseText.summary(notes, 400);
        }

        private JSONObject toJson() throws org.json.JSONException {
            String text = notes == null ? "" : notes;
            return new JSONObject().put("tag", tag).put("name", name)
                    .put("notes", text.length() > 20_000 ? text.substring(0, 20_000) : text)
                    .put("apkUrl", apkUrl == null ? "" : apkUrl).put("apkSize", apkSize);
        }

        private static Release fromJson(String json) throws org.json.JSONException {
            JSONObject o = new JSONObject(json);
            Release r = new Release();
            r.tag = o.optString("tag");
            r.name = o.optString("name", r.tag);
            r.notes = o.optString("notes");
            r.apkUrl = o.optString("apkUrl");
            if (r.apkUrl.isEmpty()) r.apkUrl = null;
            r.apkSize = o.optLong("apkSize");
            return r;
        }
    }

    private static String sKnownJson = null;
    private static Release sKnown = null;

    // The newest release Shelter has heard of, if it is newer than this app and can be installed;
    // else null. Does not go online.
    public static synchronized Release known(Context context) {
        String json = Plus.store().getString(PREF_LATEST, "");
        if (json == null || json.isEmpty()) return null;
        if (!json.equals(sKnownJson)) {
            sKnownJson = json;
            try {
                sKnown = Release.fromJson(json);
            } catch (org.json.JSONException e) {
                sKnown = null;
            }
        }
        return sKnown != null && sKnown.apkUrl != null && isNewer(context, sKnown) ? sKnown : null;
    }

    // Compares release names by their numbers, in order: "1.9.1-honor7" is 1, 9, 1, 7 and
    // "2.0.0-plus1" is 2, 0, 0, 1, so any naming that keeps counting up works. A build made after
    // a release ("1.9.1-honor7-3-gabc123", from git describe) ranks just above that release.
    // Returns < 0, 0 or > 0 like compareTo.
    static int compareVersions(String a, String b) {
        java.util.List<Long> x = numbers(a), y = numbers(b);
        for (int i = 0; i < Math.max(x.size(), y.size()); i++) {
            long p = i < x.size() ? x.get(i) : 0, q = i < y.size() ? y.get(i) : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return Boolean.compare(isDevBuild(a), isDevBuild(b));
    }

    private static final Pattern DEV_SUFFIX = Pattern.compile("-\\d+-g[0-9a-f]+(-dirty)?$");

    private static boolean isDevBuild(String version) {
        return version != null && (DEV_SUFFIX.matcher(version).find() || version.endsWith("-dirty"));
    }

    private static java.util.List<Long> numbers(String version) {
        java.util.List<Long> out = new java.util.ArrayList<>();
        if (version == null) return out;
        String main = DEV_SUFFIX.matcher(version).replaceFirst("").replaceFirst("-dirty$", "");
        Matcher m = Pattern.compile("\\d+").matcher(main);
        while (m.find() && out.size() < 8) {
            try {
                out.add(Long.parseLong(m.group()));
            } catch (NumberFormatException e) {
                out.add(Long.MAX_VALUE);
            }
        }
        return out;
    }

    public static String currentVersion(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    public static boolean isNewer(Context context, Release r) {
        return r != null && r.tag != null && !r.tag.isEmpty()
                && compareVersions(r.tag, currentVersion(context)) > 0;
    }

    // Network: call from a background thread
    public static Release fetchLatest() throws Exception {
        Plus.store().setLong(PREF_ONLINE, System.currentTimeMillis());
        HttpURLConnection c = (HttpURLConnection) new URL(API).openConnection();
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "Shelter-Plus-Updater");
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        try {
            if (c.getResponseCode() != 200) throw new java.io.IOException("GitHub answered " + c.getResponseCode());
            // All bytes first, then one decoding: a letter of several bytes may straddle two reads
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            }
            JSONObject o = new JSONObject(new String(b.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
            Release r = new Release();
            r.tag = o.optString("tag_name");
            // A release without a name or text has null there, which optString turns into "null"
            r.name = o.isNull("name") ? r.tag : o.optString("name", r.tag);
            r.notes = o.isNull("body") ? "" : o.optString("body", "");
            JSONArray assets = o.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (a.optString("name").toLowerCase().endsWith(".apk")) {
                        r.apkUrl = a.optString("browser_download_url");
                        r.apkSize = a.optLong("size");
                        break;
                    }
                }
            }
            Plus.store().setString(PREF_LATEST, r.toJson().toString());
            Plus.store().setLong(PREF_LAST_CHECK, System.currentTimeMillis());
            return r;
        } finally {
            c.disconnect();
        }
    }

    public interface Progress {
        void at(long done, long total);
    }

    // Network: call from a background thread. Returns the downloaded, verified file.
    public static File download(Context context, Release r, Progress progress) throws Exception {
        if (r.apkUrl == null || !r.apkUrl.startsWith("https://github.com/" + REPO + "/")) {
            throw new SecurityException("Unexpected download address");
        }
        Plus.store().setLong(PREF_ONLINE, System.currentTimeMillis());
        File dir = new File(context.getCacheDir(), "update");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File file = new File(dir, "Shelter-Plus-update.apk");
        HttpURLConnection c = (HttpURLConnection) new URL(r.apkUrl).openConnection();
        c.setRequestProperty("User-Agent", "Shelter-Plus-Updater");
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(file)) {
            byte[] buf = new byte[65536];
            long done = 0, total = r.apkSize > 0 ? r.apkSize : c.getContentLengthLong();
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                if (progress != null) progress.at(done, total);
            }
        } finally {
            c.disconnect();
        }
        verify(context, file);
        return file;
    }

    // Same package, same signing key, newer version: otherwise refuse
    static void verify(Context context, File file) throws Exception {
        PackageManager pm = context.getPackageManager();
        int flags = ApkCheck.signerFlags();
        PackageInfo update = pm.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        PackageInfo self = pm.getPackageInfo(context.getPackageName(), flags);
        if (update == null || !context.getPackageName().equals(update.packageName)) {
            throw new SecurityException(context.getString(R.string.update_wrong_file));
        }
        Set<String> a = new HashSet<>(ApkCheck.signersOf(update));
        List<String> b = ApkCheck.signersOf(self);
        a.retainAll(b);
        if (a.isEmpty()) throw new SecurityException(context.getString(R.string.update_wrong_signer));
        long uv = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? update.getLongVersionCode() : update.versionCode;
        long sv = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? self.getLongVersionCode() : self.versionCode;
        if (uv <= sv) throw new SecurityException(context.getString(R.string.update_not_newer));
    }

    // Hand the verified file to Android's installer. On recent Android versions an app that
    // installed itself before may update without a prompt; otherwise Android asks once.
    public static void install(Context context, File file) throws Exception {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        params.setSize(file.length());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(file); OutputStream out = session.openWrite("base.apk", 0, file.length())) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                session.fsync(out);
            }
            Intent intent = new Intent(context, PlusReceiver.class).setAction(ACTION_INSTALLED);
            PendingIntent pi = PendingIntent.getBroadcast(context, 0x5e1e, intent, PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE : 0));
            session.commit(pi.getIntentSender());
        }
    }

    // The answer of the installer
    static void onInstallResult(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        DebugLog.d("Update: installer status " + status + " " + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                // Android 10 and later quietly ignore a screen opened from the background (no
                // error to catch), so the notification to tap is always there; the screen is
                // tried as well, for when Shelter is still in front
                PlusNotify.post(context, PlusNotify.ID_UPDATE_INSTALL, context.getString(R.string.update_ready_title),
                        context.getString(R.string.update_tap_to_install), PendingIntent.getActivity(context, 1, confirm,
                                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
                try {
                    context.startActivity(confirm);
                } catch (RuntimeException e) {
                    DebugLog.d("Update: could not open the confirmation, the notification stays: " + e);
                }
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            // Done: the "tap to install" notification has nothing left to do
            PlusNotify.cancel(context, PlusNotify.ID_UPDATE_INSTALL);
        } else {
            PlusNotify.post(context, PlusNotify.ID_UPDATE_INSTALL, context.getString(R.string.update_failed_title),
                    String.valueOf(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)), null);
        }
    }

    // ---- checking by itself ----

    private static final long EVERY = 6 * 3600_000L, AFTER_FAILURE = 3600_000L;
    private static final long OPEN_EVERY = 3600_000L, OPEN_AFTER_FAILURE = 10 * 60_000L;

    // Switched on? Not set (the user was not told yet) counts as off.
    public static boolean auto() {
        return Plus.store().getBoolean(PREF_AUTO, false);
    }

    // When to check next: six hours after the last answer, an hour after a try that failed.
    // Times in the future (the clock was set back) do not count.
    static long nextCheck(long now, long answered, long tried) {
        if (answered > now) answered = 0;
        if (tried > now) tried = 0;
        return Math.max(Math.max(answered + EVERY, tried + AFTER_FAILURE), now + 60_000L);
    }

    // Is opening Shelter a reason to check? Not again within the hour.
    static boolean dueOnOpen(long now, long answered, long tried) {
        if (answered > now) answered = 0;
        if (tried > now) tried = 0;
        return now - answered > OPEN_EVERY && now - tried > OPEN_AFTER_FAILURE;
    }

    // One alarm for the next check; every check sets the one after it. It does not wake a
    // sleeping phone: it then comes when the phone is next used.
    public static void schedule(Context context) {
        PendingIntent pi = Plus.alarmIntent(context, ACTION_CHECK, null, 0);
        android.app.AlarmManager am = context.getSystemService(android.app.AlarmManager.class);
        if (am == null) return;
        am.cancel(pi);
        if (!auto()) return;
        am.set(android.app.AlarmManager.RTC, nextCheck(System.currentTimeMillis(),
                Plus.store().getLong(PREF_LAST_CHECK, 0), Plus.store().getLong(PREF_LAST_TRY, 0)), pi);
    }

    // After a restart or an update of Shelter (personal profile)
    static void onStart(Context context) {
        schedule(context);
        // Just updated: the news about this version is old, and so is "tap to install"
        if (known(context) == null) {
            PlusNotify.cancel(context, PlusNotify.ID_UPDATE);
            PlusNotify.cancel(context, PlusNotify.ID_UPDATE_INSTALL);
        }
    }

    // Shelter was opened
    public static void onOpen(Context context) {
        if (!auto()) return;
        long now = System.currentTimeMillis();
        if (dueOnOpen(now, Plus.store().getLong(PREF_LAST_CHECK, 0), Plus.store().getLong(PREF_LAST_TRY, 0))) {
            checkNow(context, null);
        } else {
            // A force stop takes the alarm away; its time follows from the last check, so setting
            // it again does not push it back
            schedule(context);
        }
    }

    // Who wants to know (on the main thread) that a check by itself is over: the Plus tab while
    // it shows
    private static Runnable sListener = null;

    public static void setListener(Runnable listener) {
        sListener = listener;
    }

    public static void clearListener(Runnable listener) {
        if (sListener == listener) sListener = null;
    }

    private static final java.util.concurrent.atomic.AtomicBoolean sChecking =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    // Checks on a thread of its own and tells the user about a new version; done (may be null)
    // runs when it is over, on that thread
    public static void checkNow(Context context, Runnable done) {
        if (!sChecking.compareAndSet(false, true)) {
            if (done != null) done.run();
            return;
        }
        final Context app = context.getApplicationContext();
        Plus.store().setLong(PREF_LAST_TRY, System.currentTimeMillis());
        // Set now, for the case that Android ends the process before the answer is there
        schedule(app);
        new Thread(() -> {
            try {
                tell(app, fetchLatest());
            } catch (Exception e) {
                DebugLog.d("Update: check failed: " + e);
            } finally {
                sChecking.set(false);
                try {
                    schedule(app);
                } catch (RuntimeException e) {
                    DebugLog.e("Update: could not plan the next check", e);
                }
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    if (sListener != null) sListener.run();
                });
                if (done != null) done.run();
            }
        }, "UpdateCheck").start();
    }

    // The event update_available and a notification, each once for each version
    private static void tell(Context app, Release r) {
        // A release told about earlier was withdrawn
        if (!isNewer(app, r)) PlusNotify.cancel(app, PlusNotify.ID_UPDATE);
        // Switched off meanwhile, no newer version, or its file is not there yet
        if (!auto() || known(app) == null || told(r, PREF_SEEN)) return;
        if (!told(r, PREF_EVENT)) {
            Plus.store().setString(PREF_EVENT, r.tag);
            android.os.Bundle ev = new android.os.Bundle();
            ev.putString("version", r.tag);
            Api.emit(app, "update_available", ev);
        }
        // Not marked as told while Android would not show it: then a window says it when Shelter
        // is opened (ui/UpdateNews), or a later check once notifications are allowed
        if (told(r, PREF_NOTIFIED) || told(r, PREF_OFFERED) || told(r, PREF_CARD_HIDDEN)
                || !PlusNotify.allowed(app)) return;
        Plus.store().setString(PREF_NOTIFIED, r.tag);
        // Shelter's own language, also while no screen is open
        Context context = net.typeblog.shelter.util.AppLocales.appContext(app);
        Intent open = new Intent().setClassName(app, "net.typeblog.shelter.ui.MainScreenActivity")
                .putExtra("plusPage", "net.typeblog.shelter.ui.UpdatesPage")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String summary = r.summary(), tap = context.getString(R.string.update_available_desc);
        PlusNotify.post(context, PlusNotify.ID_UPDATE, context.getString(R.string.update_available_title, r.tag),
                summary.isEmpty() ? tap : summary + "\n\n" + tap, PendingIntent.getActivity(app, 2, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
    }

    // Is this release the one noted there (one of the PREF_ keys for release tags)?
    public static boolean told(Release r, String pref) {
        return r.tag.equals(Plus.store().getString(pref, ""));
    }

    // The user is looking at this version: nothing more to tell about it. (Not one whose file is
    // still missing: that one is told about once it can be installed.)
    public static void seen(Context context, Release r) {
        if (r == null || r.tag == null || r.apkUrl == null) return;
        Plus.store().setString(PREF_SEEN, r.tag);
        PlusNotify.cancel(context, PlusNotify.ID_UPDATE);
    }

    static void backgroundCheck(Context context, android.content.BroadcastReceiver.PendingResult pending) {
        if (!auto()) {
            pending.finish();
            return;
        }
        // A slow network must not hold the broadcast longer than Android allows; the check goes on
        // without it, and the alarm for the next one is set already
        final java.util.concurrent.atomic.AtomicBoolean finished = new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable finish = () -> {
            if (finished.compareAndSet(false, true)) pending.finish();
        };
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(finish, PlusReceiver.ASYNC_LIMIT);
        checkNow(context, finish);
    }
}
