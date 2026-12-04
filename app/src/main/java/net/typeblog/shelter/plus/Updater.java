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

// Updates from the project's GitHub releases. Shelter Plus goes online only for this, only to
// api.github.com and github.com, and only when the user asks (or switched on the daily check).
// A download is installed only if it is signed with the same key as the running app.
public final class Updater {
    private Updater() {
    }

    public static final String REPO = "essammubashir474/Shelter-Plus";
    public static final String RELEASES = "https://github.com/" + REPO + "/releases";
    static final String API = "https://api.github.com/repos/" + REPO + "/releases/latest";
    public static final String PREF_AUTO = "plus_update_auto";
    static final String PREF_LAST_CHECK = "plus_update_last_check";
    public static final String PREF_SEEN = "plus_update_seen";
    static final String ACTION_CHECK = "net.typeblog.shelter.plus.UPDATE_CHECK";
    static final String ACTION_INSTALLED = "net.typeblog.shelter.plus.UPDATE_INSTALLED";

    public static final class Release {
        public String tag, name, notes, apkUrl;
        public long apkSize;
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
            r.name = o.optString("name", r.tag);
            r.notes = o.optString("body", "");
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
                PlusNotify.post(context, PlusNotify.ID_UPDATE, context.getString(R.string.update_ready_title),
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
            PlusNotify.cancel(context, PlusNotify.ID_UPDATE);
        } else {
            PlusNotify.post(context, PlusNotify.ID_UPDATE, context.getString(R.string.update_failed_title),
                    String.valueOf(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)), null);
        }
    }

    // ---- the daily check (off unless switched on) ----

    public static void schedule(Context context) {
        PendingIntent pi = Plus.alarmIntent(context, ACTION_CHECK, null, 0);
        android.app.AlarmManager am = context.getSystemService(android.app.AlarmManager.class);
        if (am == null) return;
        am.cancel(pi);
        if (!Plus.store().getBoolean(PREF_AUTO, false)) return;
        am.setInexactRepeating(android.app.AlarmManager.RTC, System.currentTimeMillis() + 60 * 60_000L,
                android.app.AlarmManager.INTERVAL_DAY, pi);
    }

    static void backgroundCheck(Context context, android.content.BroadcastReceiver.PendingResult pending) {
        new Thread(() -> {
            try {
                Release r = fetchLatest();
                if (isNewer(context, r) && !r.tag.equals(Plus.store().getString(PREF_SEEN, ""))) {
                    Intent open = new Intent().setClassName(context, "net.typeblog.shelter.ui.MainScreenActivity")
                            .putExtra("plusPage", "net.typeblog.shelter.ui.UpdatesPage")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    PlusNotify.post(context, PlusNotify.ID_UPDATE, context.getString(R.string.update_available_title, r.tag),
                            context.getString(R.string.update_available_desc), PendingIntent.getActivity(context, 2, open,
                                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
                    android.os.Bundle ev = new android.os.Bundle();
                    ev.putString("version", r.tag);
                    Api.emit(context, "update_available", ev);
                }
            } catch (Exception e) {
                DebugLog.d("Update: daily check failed: " + e);
            } finally {
                pending.finish();
            }
        }, "UpdateCheck").start();
    }
}
