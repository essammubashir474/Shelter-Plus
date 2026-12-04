package net.typeblog.shelter.plus;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.admin.ConnectEvent;
import android.app.admin.DnsEvent;
import android.app.admin.NetworkEvent;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;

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

// A network log that keeps your VPN (idea 38 of list 3). Android itself can record which names
// work apps look up and which servers they connect to, for the owner of a work profile (Android 12
// and later). Unlike Shelter's DNS filter it needs no VPN, so a real VPN app can stay in the
// profile. Android hands the record over in batches, about every hour and a half; Shelter fetches
// them every so often and keeps the latest few thousand entries in its own storage. Nothing leaves
// the phone.
final class NetActivity {
    private NetActivity() {
    }

    static final String ACTION = "net.typeblog.shelter.plus.NET.COLLECT";
    // Internal state: not part of a settings backup
    private static final String PREF_TOKEN = "net_activity_token";   // last batch fetched
    private static final String PREF_BOOT = "net_activity_boot";     // batches count anew after a restart
    private static final String PREF_FETCHED = "net_activity_fetched";
    private static final String FILE = "net_activity.json";
    private static final int MAX = 3000;
    private static final long EVERY = 45 * 60_000L;

    // Newest first; read from storage the first time
    private static JSONArray sEvents = null;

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

    // Fetch the batches Android has ready. Binder calls and a file write: never on the main
    // thread. Returns how many new entries arrived.
    static synchronized int collect(Context context) {
        if (!isOn(context)) return 0;
        // After a restart Android counts the batches from 1 again
        int boot = bootCount(context);
        long last = Plus.store().getLong(PREF_TOKEN, 0);
        if (boot != Plus.store().getInt(PREF_BOOT, -1)) {
            last = 0;
            Plus.store().setInt(PREF_BOOT, boot);
        }
        List<NetworkEvent> fresh = new ArrayList<>();
        long found = fetchFrom(context, last, fresh);
        if (found == last && last > 0) {
            // Nothing after the last batch: perhaps the numbering started again (logging was
            // switched off and on). Batches fetched a moment ago may still be there, so only a
            // highest number below the last one means a new count.
            List<NetworkEvent> again = new ArrayList<>();
            long top = fetchFrom(context, 0, again);
            if (top > 0 && top < last) {
                found = top;
                fresh.addAll(again);
            }
        }
        Plus.store().setLong(PREF_TOKEN, found);
        Plus.store().setLong(PREF_FETCHED, System.currentTimeMillis());
        if (fresh.isEmpty()) return 0;
        add(context, fresh);
        DebugLog.d("Network log: " + fresh.size() + " new entries");
        return fresh.size();
    }

    // Batches have tokens 1, 2, 3 ... Android keeps the last few; one may be missing if it was
    // dropped. Returns the last token found.
    private static long fetchFrom(Context context, long last, List<NetworkEvent> into) {
        long token = last;
        int misses = 0;
        for (long t = last + 1; misses < 3 && t < last + 60; t++) {
            List<NetworkEvent> batch = null;
            try {
                batch = Plus.dpm(context).retrieveNetworkLogs(Plus.admin(context), t);
            } catch (RuntimeException e) {
                DebugLog.e("Network log: could not fetch batch " + t, e);
            }
            if (batch == null) {
                misses++;
                continue;
            }
            misses = 0;
            token = t;
            into.addAll(batch);
        }
        return token;
    }

    private static void add(Context context, List<NetworkEvent> fresh) {
        JSONArray old = events(context);
        // Addresses to names, from the lookups, so a connection can show whom it went to
        Map<String, String> names = new HashMap<>();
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
                    if (host == null) host = knownName(old, address);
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
        sEvents = out;
        save(context, out);
    }

    // The name an address was looked up as earlier (only the last few hundred lookups)
    private static String knownName(JSONArray old, String address) {
        for (int i = 0; i < old.length() && i < 500; i++) {
            JSONObject o = old.optJSONObject(i);
            if (o != null && "connect".equals(o.optString("k")) && address.equals(o.optString("a")) && o.has("h")) {
                return o.optString("h");
            }
        }
        return null;
    }

    static synchronized JSONArray events(Context context) {
        if (sEvents != null) return sEvents;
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
        sEvents = a;
        return a;
    }

    private static void save(Context context, JSONArray a) {
        File f = new File(context.getFilesDir(), FILE);
        File tmp = new File(context.getFilesDir(), FILE + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(a.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            DebugLog.e("Network log: could not save", e);
            return;
        }
        if (!tmp.renameTo(f)) DebugLog.d("Network log: could not replace the saved log");
    }

    static synchronized void clear(Context context) {
        sEvents = new JSONArray();
        //noinspection ResultOfMethodCallIgnored
        new File(context.getFilesDir(), FILE).delete();
    }

    static void collectAsync(Context context) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                collect(app);
            } catch (RuntimeException e) {
                DebugLog.e("Network log: fetching failed", e);
            }
        }, "NetActivity").start();
    }

    // Fetch every 45 minutes while it is on, whenever the phone is awake anyway: Android keeps
    // only the last few batches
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
