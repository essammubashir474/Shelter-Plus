package net.typeblog.shelter.plus;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.admin.ConnectEvent;
import android.app.admin.DnsEvent;
import android.app.admin.NetworkEvent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import androidx.annotation.RequiresApi;

import net.typeblog.shelter.util.DebugLog;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

// A network log that keeps your VPN (idea 38 of list 3). Android itself can record which names
// work apps look up and which servers they connect to, for the owner of a work profile (Android 12
// and later). Unlike Shelter's DNS filter it needs no VPN, so a real VPN app can stay in the
// profile. Android hands the record over in batches, about every hour and a half, and announces
// each one (ShelterDeviceAdminReceiver.onNetworkLogsAvailable); Shelter fetches it then, checks
// every few hours for batches whose announcement it missed, and keeps the latest few thousand
// entries in its own storage. Nothing leaves the phone.
public final class NetActivity {
    private NetActivity() {
    }

    static final String ACTION = "net.typeblog.shelter.plus.NET.COLLECT";
    // Internal state: not part of a settings backup
    private static final String PREF_TOKEN = "net_activity_token";   // last batch fetched
    private static final String PREF_BOOT = "net_activity_boot";     // batches count anew after a restart
    private static final String PREF_FETCHED = "net_activity_fetched";
    private static final String PREF_EMPTY = "net_activity_empty";   // fetches in a row that found nothing
    private static final String FILE = "net_activity.json";
    private static final int MAX = 3000;
    // The slow check, only for batches whose announcement was missed (the app was stopped, the
    // profile was off or locked). Android keeps 5 batches of up to 90 minutes each, so a check
    // every 4 hours still finds them.
    private static final long EVERY = 4 * 3600_000L;

    // Android keeps at most this many batches it has not handed out (NetworkLoggingHandler's
    // MAX_BATCHES) and drops the oldest when more wait
    private static final int KEPT = 5;
    // How far past the last batch fetched to look: every time a little way, now and then far
    private static final int NEAR = 40, FAR = 1000;

    // FETCH lets one fetch run at a time (many binder calls, building the new log). LOG guards
    // the log in memory, only for a moment, so reading it never waits for a fetch. FILE_LOCK
    // keeps writing and deleting the saved log apart.
    private static final Object FETCH = new Object(), LOG = new Object(), FILE_LOCK = new Object();
    // Newest first; read from storage the first time. Never changed in place, only replaced.
    private static JSONArray sEvents = null;
    // Counts up when the log is deleted, so a fetch that ran meanwhile does not bring it back
    private static int sGeneration = 0;

    static boolean supported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
    }

    static boolean isOn(Context context) {
        if (!supported()) return false;
        try {
            return Plus.dpm(context).isNetworkLoggingEnabled(Plus.admin(context));
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Returns null when it worked, or what went wrong
    static String setOn(Context context, boolean on) {
        if (!supported()) return "Needs Android 12 or later";
        try {
            if (on && !isOn(context)) {
                // Android numbers the batches from the start again
                Plus.store().setLong(PREF_TOKEN, 0);
                Plus.store().setInt(PREF_EMPTY, 0);
                Plus.store().setInt(PREF_BOOT, bootCount(context));
            }
            Plus.dpm(context).setNetworkLoggingEnabled(Plus.admin(context), on);
        } catch (RuntimeException e) {
            DebugLog.e("Network log: could not switch it " + (on ? "on" : "off"), e);
            return e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
        }
        schedule(context);
        return null;
    }

    private static int bootCount(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    // Fetch the batches Android has ready. Many binder calls and a file write: never on the main
    // thread. batchToken: the batch Android announced, or 0 when not known (the slow check, a
    // fetch the user asked for). Returns how many new entries arrived.
    static int collect(Context context, long batchToken) {
        synchronized (FETCH) {
            // (isOn() is false before Android 12 as well; said here again so that lint sees it)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !isOn(context)) return 0;
            int generation;
            synchronized (LOG) {
                generation = sGeneration;
            }
            // After a restart Android counts the batches from 1 again
            int boot = bootCount(context);
            long last = Plus.store().getLong(PREF_TOKEN, 0);
            int empty = Plus.store().getInt(PREF_EMPTY, 0);
            if (boot != Plus.store().getInt(PREF_BOOT, -1)) {
                last = 0;
                empty = 0;
                Plus.store().setInt(PREF_BOOT, boot);
            }
            // Announced, and fetched already (by the slow check, or a fetch the user asked for)
            if (batchToken > 0 && batchToken == last) return 0;
            List<NetworkEvent> fresh = new ArrayList<>();
            long found = -1;
            if (batchToken > last) {
                // Android said which batch is newest: fetch it and the older ones it still keeps,
                // no need to look for them
                found = fetchRun(context, last, batchToken, batchToken, 1, fresh);
            } else if (batchToken > 0) {
                // Newest, yet below the last one fetched: Android counts from 1 again. Unless the
                // announcement came late, after a fetch that took that batch and later ones: then
                // the run goes on up to the last one fetched (as in deepSearch).
                List<NetworkEvent> again = new ArrayList<>();
                long top = fetchRun(context, 0, batchToken, batchToken, 1, again);
                if (top > 0 && top < last) {
                    fresh.addAll(again);
                    found = top;
                }
            }
            // Not announced (or gone again): look for it. Normally the next batch is there, or
            // none yet.
            if (found < 0) found = fetchRun(context, last, last + 1, last + 1, 1, fresh);
            // Not there: batches may have been dropped since the last fetch (more than 5 waited).
            // What Android still keeps then is 5 batches in a row a little further on.
            if (found < 0) found = fetchRun(context, last, last + KEPT, last + NEAR, KEPT, fresh);
            if (found < 0) {
                // Now and then, after fetches in a row that found nothing (2, 4, 8, 16 ...),
                // look much further: very many batches may have come since, or the numbering
                // started again
                int run = empty + 1;
                if (run >= 2 && (run & (run - 1)) == 0) found = deepSearch(context, last, fresh);
            }
            Plus.store().setLong(PREF_TOKEN, found < 0 ? last : found);
            Plus.store().setInt(PREF_EMPTY, found < 0 ? empty + 1 : 0);
            Plus.store().setLong(PREF_FETCHED, System.currentTimeMillis());
            if (fresh.isEmpty()) return 0;
            add(context, fresh, generation);
            DebugLog.d("Network log: " + fresh.size() + " new entries, up to batch " + found);
            return fresh.size();
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private static long deepSearch(Context context, long last, List<NetworkEvent> into) {
        long found = fetchRun(context, last, last + NEAR + KEPT, last + FAR, KEPT, into);
        if (found >= 0 || last <= 0) return found;
        // Perhaps the numbering started again (Android's service restarted). Batches fetched a
        // moment ago may still be there, so only a newest token below the last one means a new
        // count.
        List<NetworkEvent> again = new ArrayList<>();
        long top = fetchRun(context, 0, 1, 1, 1, again);
        if (top < 0) top = fetchRun(context, 0, KEPT, Math.min(last - 1, FAR), KEPT, again);
        if (top > 0 && top < last) {
            into.addAll(again);
            return top;
        }
        return -1;
    }

    // Batches have tokens 1, 2, 3 ... Android keeps at most the 5 newest it has not handed out,
    // and lets go of handed-out ones a few minutes later, so what is there is always a run of
    // tokens in a row. Probes `from`, `from + step` ... up to `to` (a step of at most 5 cannot
    // jump over a run of 5); at the first batch found, fetches the whole run around it, but
    // nothing at or below `after`. Returns the newest token fetched, or -1 if none was found.
    @RequiresApi(Build.VERSION_CODES.O)
    private static long fetchRun(Context context, long after, long from, long to, int step, List<NetworkEvent> into) {
        for (long t = Math.max(from, after + 1); t <= to; t += step) {
            List<NetworkEvent> hit = batch(context, t);
            if (hit == null) continue;
            // The older batches of the run, then this one, then the newer ones
            for (long o = t - 1; o > after && o > t - KEPT; o--) {
                List<NetworkEvent> b = batch(context, o);
                if (b == null) break;
                into.addAll(b);
            }
            into.addAll(hit);
            long top = t;
            for (long n = t + 1; n <= t + 100; n++) {
                List<NetworkEvent> b = batch(context, n);
                if (b == null) break;
                into.addAll(b);
                top = n;
            }
            return top;
        }
        return -1;
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private static List<NetworkEvent> batch(Context context, long token) {
        try {
            return Plus.dpm(context).retrieveNetworkLogs(Plus.admin(context), token);
        } catch (RuntimeException e) {
            DebugLog.e("Network log: could not fetch batch " + token, e);
            return null;
        }
    }

    // Builds the new log without holding the lock, then swaps it in. `generation`: as when the
    // fetch began; if the log was deleted since, what was fetched goes with it.
    @RequiresApi(Build.VERSION_CODES.O)
    private static void add(Context context, List<NetworkEvent> fresh, int generation) {
        JSONArray old = events(context);
        // Addresses to names, from the lookups, so a connection can show whom it went to; then
        // from the connections saved last (only the newest few hundred)
        Map<String, String> names = new HashMap<>();
        for (int i = Math.min(old.length(), 500) - 1; i >= 0; i--) {
            JSONObject o = old.optJSONObject(i);
            if (o != null && "connect".equals(o.optString("k")) && o.has("h")) names.put(o.optString("a"), o.optString("h"));
        }
        for (NetworkEvent e : fresh) {
            if (!(e instanceof DnsEvent)) continue;
            DnsEvent d = (DnsEvent) e;
            for (InetAddress a : d.getInetAddresses()) names.put(a.getHostAddress(), d.getHostname());
        }
        fresh.sort((a, b) -> Long.compare(b.getTimestamp(), a.getTimestamp()));
        JSONArray out = new JSONArray();
        try {
            for (NetworkEvent e : fresh) {
                if (out.length() >= MAX) break;
                JSONObject o = new JSONObject();
                o.put("t", e.getTimestamp());
                o.put("p", e.getPackageName() == null ? "" : e.getPackageName());
                if (e instanceof DnsEvent) {
                    DnsEvent d = (DnsEvent) e;
                    o.put("k", "dns");
                    o.put("h", d.getHostname());
                    if (d.getTotalResolvedAddressCount() == 0) o.put("x", true);   // no answer
                } else if (e instanceof ConnectEvent) {
                    ConnectEvent c = (ConnectEvent) e;
                    String address = c.getInetAddress() == null ? "" : c.getInetAddress().getHostAddress();
                    o.put("k", "connect");
                    o.put("a", address);
                    o.put("n", c.getPort());
                    String host = names.get(address);
                    if (host != null) o.put("h", host);
                } else {
                    continue;
                }
                out.put(o);
            }
            for (int i = 0; i < old.length() && out.length() < MAX; i++) out.put(old.get(i));
        } catch (JSONException e) {
            DebugLog.e("Network log: could not add entries", e);
            return;
        }
        synchronized (LOG) {
            // Deleted meanwhile: what was fetched before that goes too
            if (generation != sGeneration) return;
            sEvents = out;
        }
        save(context, out, generation);
    }

    // The saved log. Reading the file the first time holds only FILE_LOCK (always taken before
    // LOG, never the other way round).
    static JSONArray events(Context context) {
        synchronized (LOG) {
            if (sEvents != null) return sEvents;
        }
        synchronized (FILE_LOCK) {
            synchronized (LOG) {
                if (sEvents != null) return sEvents;
            }
            File f = new File(context.getFilesDir(), FILE);
            JSONArray a = new JSONArray();
            if (f.isFile()) {
                try (FileInputStream in = new FileInputStream(f)) {
                    byte[] buf = new byte[(int) f.length()];
                    int off = 0;
                    while (off < buf.length) {
                        int n = in.read(buf, off, buf.length - off);
                        if (n < 0) break;
                        off += n;
                    }
                    a = new JSONArray(new String(buf, 0, off, StandardCharsets.UTF_8));
                } catch (IOException | JSONException e) {
                    DebugLog.e("Network log: could not read the saved log", e);
                }
            }
            synchronized (LOG) {
                if (sEvents == null) sEvents = a;
                return sEvents;
            }
        }
    }

    private static void save(Context context, JSONArray a, int generation) {
        byte[] bytes = a.toString().getBytes(StandardCharsets.UTF_8);
        synchronized (FILE_LOCK) {
            synchronized (LOG) {
                if (generation != sGeneration) return;
            }
            File f = new File(context.getFilesDir(), FILE);
            File tmp = new File(context.getFilesDir(), FILE + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(bytes);
            } catch (IOException e) {
                DebugLog.e("Network log: could not save", e);
                return;
            }
            if (!tmp.renameTo(f)) DebugLog.d("Network log: could not replace the saved log");
        }
    }

    // Does not wait for a fetch: one that is running throws its entries away
    static void clear(Context context) {
        synchronized (LOG) {
            sEvents = new JSONArray();
            sGeneration++;
        }
        synchronized (FILE_LOCK) {
            //noinspection ResultOfMethodCallIgnored
            new File(context.getFilesDir(), FILE).delete();
        }
    }

    // Fetch on a thread of its own, without knowing which batch is new
    public static void collectAsync(Context context) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                collect(app, 0);
            } catch (RuntimeException e) {
                DebugLog.e("Network log: fetching failed", e);
            }
        }, "NetActivity").start();
    }

    // Android announced a new batch (DeviceAdminReceiver.onNetworkLogsAvailable, work profile
    // only). Fetches exactly that batch and the ones before it, on a thread of its own. Holds the
    // broadcast (goAsync) until done, or at most as long as PlusReceiver holds its own, so that
    // Android does not freeze the process meanwhile. Call it from the receiver's callback.
    public static void onLogsAvailable(BroadcastReceiver receiver, Context context, Intent intent, long batchToken) {
        final BroadcastReceiver.PendingResult pending = receiver.goAsync();
        final Context app = context.getApplicationContext();
        final AtomicBoolean finished = new AtomicBoolean(false);
        final Runnable finish = () -> {
            if (pending == null || !finished.compareAndSet(false, true)) return;
            try {
                pending.finish();
            } catch (RuntimeException e) {
                // Already let go
            }
        };
        long limit = intent != null && (intent.getFlags() & Intent.FLAG_RECEIVER_FOREGROUND) != 0
                ? PlusReceiver.ASYNC_LIMIT_FOREGROUND : PlusReceiver.ASYNC_LIMIT;
        new Handler(Looper.getMainLooper()).postDelayed(finish, limit);
        new Thread(() -> {
            try {
                collect(app, batchToken);
            } catch (RuntimeException e) {
                DebugLog.e("Network log: could not fetch batch " + batchToken, e);
            } finally {
                finish.run();
            }
        }, "NetActivity").start();
    }

    // The slow check while it is on, whenever the phone is awake anyway (see EVERY)
    static void schedule(Context context) {
        PendingIntent pi = Plus.alarmIntent(context, ACTION, null, 0);
        AlarmManager am = context.getSystemService(AlarmManager.class);
        if (am == null) return;
        am.cancel(pi);
        if (!isOn(context)) return;
        am.set(AlarmManager.RTC, System.currentTimeMillis() + EVERY, pi);
    }

    // ---- the command's answer ----

    // The latest entries (optionally of one app) and a summary per app
    static Bundle state(Context context, int limit, String pkg) {
        Bundle r = PlusCommands.ok();
        r.putBoolean("supported", supported());
        r.putBoolean("on", isOn(context));
        r.putLong("fetched", Plus.store().getLong(PREF_FETCHED, 0));
        JSONArray all = events(context);
        r.putInt("count", all.length());
        JSONArray latest = new JSONArray();
        // Per app: lookups, connections, and how often each name came up
        Map<String, int[]> counts = new LinkedHashMap<>();
        Map<String, Map<String, Integer>> hosts = new HashMap<>();
        try {
            for (int i = 0; i < all.length(); i++) {
                JSONObject o = all.getJSONObject(i);
                String p = o.optString("p");
                if (pkg != null && !pkg.isEmpty() && !pkg.equals(p)) continue;
                if (latest.length() < limit) {
                    JSONObject e = new JSONObject();
                    e.put("time", o.optLong("t"));
                    e.put("package", p);
                    e.put("kind", o.optString("k"));
                    if (o.has("h")) e.put("host", o.optString("h"));
                    if (o.has("a")) e.put("address", o.optString("a"));
                    if (o.has("n")) e.put("port", o.optInt("n"));
                    if (o.optBoolean("x")) e.put("unanswered", true);
                    latest.put(e);
                }
                int[] c = counts.get(p);
                if (c == null) {
                    c = new int[2];
                    counts.put(p, c);
                    hosts.put(p, new HashMap<>());
                }
                c["dns".equals(o.optString("k")) ? 0 : 1]++;
                String h = o.has("h") ? o.optString("h") : o.optString("a");
                if (!h.isEmpty()) {
                    Map<String, Integer> m = hosts.get(p);
                    Integer n = m.get(h);
                    m.put(h, n == null ? 1 : n + 1);
                }
            }
            JSONArray apps = new JSONArray();
            for (Map.Entry<String, int[]> e : counts.entrySet()) {
                JSONObject a = new JSONObject();
                a.put("package", e.getKey());
                a.put("label", e.getKey().isEmpty() ? "?" : Plus.label(context, e.getKey()));
                a.put("lookups", e.getValue()[0]);
                a.put("connections", e.getValue()[1]);
                List<Map.Entry<String, Integer>> top = new ArrayList<>(hosts.get(e.getKey()).entrySet());
                top.sort((x, y) -> y.getValue() - x.getValue());
                JSONArray names = new JSONArray(), times = new JSONArray();
                for (int k = 0; k < top.size() && k < 40; k++) {
                    names.put(top.get(k).getKey());
                    times.put(top.get(k).getValue());
                }
                a.put("hosts", names);
                a.put("hostCounts", times);
                apps.put(a);
            }
            r.putString("events", latest.toString());
            r.putString("apps", apps.toString());
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }
        return r;
    }
}
