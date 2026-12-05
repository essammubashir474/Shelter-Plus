package net.typeblog.shelter.plus;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.net.ConnectivityManager;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// Filter lists for the ad and tracker filter (idea 42 of list 3): the StevenBlack list built into
// the app, and a short choice of well-known public lists. Nothing is downloaded until the user
// taps "download" (or switched on weekly updates). Each downloaded list is kept sorted and packed
// in the work profile's own storage; the filter looks a name up in every chosen list.
public final class NetLists {
    private NetLists() {
    }

    public static final String BUILTIN = "stevenblack";
    public static final String NSFW = "hagezi_nsfw";
    static final String PREF_CHOSEN = "plus_net_lists";          // JSON array of list ids
    static final String PREF_AUTO = "plus_net_lists_auto";       // weekly updates, Wi-Fi only
    // Internal state, not part of a settings backup (no "plus_" in front)
    private static final String PREF_ERROR = "net_lists_error";
    private static final String PREF_UPDATED = "net_lists_updated_";   // + id: when downloaded
    private static final String PREF_COUNT = "net_lists_count_";       // + id: domains in it
    private static final String PREF_LAST_RUN = "net_lists_last_run";
    static final String ACTION_UPDATE = "net.typeblog.shelter.plus.NET.LISTS_UPDATE";

    // A list that is far too big would not fit into the memory of the VPN service
    private static final int MAX_DOMAINS = 600_000;
    private static final long WEEK = 7L * 24 * 3600 * 1000;

    public static final class Source {
        public final String id, url, host;
        public final int name, about;
        public final int approx;   // domains, roughly (0: not known)

        Source(String id, int name, int about, int approx, String url) {
            this.id = id;
            this.name = name;
            this.about = about;
            this.approx = approx;
            this.url = url;
            this.host = url == null ? null : java.net.URI.create(url).getHost();
        }

        public boolean builtIn() {
            return url == null;
        }
    }

    private static final String HAGEZI = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/";

    // The choice. Every list here can be read by a filter that also blocks subdomains.
    public static final Source[] ALL = {
            new Source(BUILTIN, R.string.netx_list_stevenblack, R.string.netx_list_stevenblack_desc, 80_000, null),
            new Source("hagezi_light", R.string.netx_list_hagezi_light, R.string.netx_list_hagezi_light_desc, 90_000,
                    HAGEZI + "light-onlydomains.txt"),
            new Source("hagezi_multi", R.string.netx_list_hagezi_multi, R.string.netx_list_hagezi_multi_desc, 180_000,
                    HAGEZI + "multi-onlydomains.txt"),
            new Source("hagezi_pro", R.string.netx_list_hagezi_pro, R.string.netx_list_hagezi_pro_desc, 230_000,
                    HAGEZI + "pro-onlydomains.txt"),
            new Source("hagezi_proplus", R.string.netx_list_hagezi_proplus, R.string.netx_list_hagezi_proplus_desc, 250_000,
                    HAGEZI + "pro.plus-onlydomains.txt"),
            new Source("hagezi_tif_mini", R.string.netx_list_hagezi_tif, R.string.netx_list_hagezi_tif_desc, 150_000,
                    HAGEZI + "tif.mini-onlydomains.txt"),
            new Source("hagezi_fake", R.string.netx_list_hagezi_fake, R.string.netx_list_hagezi_fake_desc, 11_000,
                    HAGEZI + "fake-onlydomains.txt"),
            new Source("hagezi_popup", R.string.netx_list_hagezi_popup, R.string.netx_list_hagezi_popup_desc, 72_000,
                    HAGEZI + "popupads-onlydomains.txt"),
            new Source("hagezi_doh", R.string.netx_list_hagezi_doh, R.string.netx_list_hagezi_doh_desc, 4_000,
                    HAGEZI + "doh-onlydomains.txt"),
            new Source(NSFW, R.string.netx_list_hagezi_nsfw, R.string.netx_list_hagezi_nsfw_desc, 100_000,
                    HAGEZI + "nsfw-onlydomains.txt"),
            new Source("oisd_small", R.string.netx_list_oisd_small, R.string.netx_list_oisd_small_desc, 0,
                    "https://small.oisd.nl/domainswild2"),
            new Source("oisd_big", R.string.netx_list_oisd_big, R.string.netx_list_oisd_big_desc, 0,
                    "https://big.oisd.nl/domainswild2"),
            new Source("oisd_nsfw_small", R.string.netx_list_oisd_nsfw_small, R.string.netx_list_oisd_nsfw_small_desc, 0,
                    "https://nsfw-small.oisd.nl/domainswild2"),
    };

    public static Source find(String id) {
        for (Source s : ALL) if (s.id.equals(id)) return s;
        return null;
    }

    // A list's name in the language of the screen that shows it. The names the work side sends
    // are in the work copy's language, which is not always the screen's ("fallback": that name,
    // for a list this side does not know).
    public static String name(Context context, String id, String fallback) {
        Source s = find(id);
        return s == null ? fallback : context.getString(s.name);
    }

    // ---- what the user chose ----

    // In the order of the catalogue. Nothing chosen yet: the built-in list, as before.
    public static List<String> chosen() {
        if (!Plus.store().contains(PREF_CHOSEN)) return Collections.singletonList(BUILTIN);
        Set<String> set = Plus.getSet(PREF_CHOSEN);
        List<String> out = new ArrayList<>();
        for (Source s : ALL) if (set.contains(s.id)) out.add(s.id);
        return out;
    }

    static void setChosen(Context context, Set<String> ids) {
        Set<String> clean = new LinkedHashSet<>();
        for (String id : ids) if (find(id) != null) clean.add(id);
        Plus.putSet(PREF_CHOSEN, clean);
        // Lists no longer chosen take no room: they are downloaded again if chosen again
        for (Source s : ALL) if (!s.builtIn() && !clean.contains(s.id)) delete(context, s.id);
        reload(context);
    }

    static File dir(Context context) {
        File d = new File(context.getFilesDir(), "netlists");
        if (!d.isDirectory() && !d.mkdirs()) DebugLog.d("Filter lists: could not create " + d);
        return d;
    }

    static File file(Context context, String id) {
        return new File(dir(context), id + ".bin");
    }

    static boolean downloaded(Context context, Source s) {
        return s.builtIn() || file(context, s.id).isFile();
    }

    // ---- the lists in memory ----

    // All chosen lists together; one name is checked against each of them
    static final class Matcher {
        final DomainSet[] sets;
        final int total;

        Matcher(List<DomainSet> sets) {
            this.sets = sets.toArray(new DomainSet[0]);
            int t = 0;
            for (DomainSet s : sets) t += s.size();
            total = t;
        }

        boolean contains(String name) {
            for (DomainSet s : sets) if (s.contains(name)) return true;
            return false;
        }
    }

    // Reads every chosen list that is there. Slow (up to a second or two): never on the main thread.
    static Matcher load(Context context) {
        List<DomainSet> sets = new ArrayList<>();
        for (String id : chosen()) {
            Source s = find(id);
            if (s == null) continue;
            try {
                if (s.builtIn()) {
                    sets.add(loadBuiltIn(context));
                } else if (file(context, id).isFile()) {
                    sets.add(DomainSet.load(file(context, id)));
                }
            } catch (IOException | RuntimeException e) {
                DebugLog.e("Filter lists: could not read " + id, e);
            }
        }
        Matcher m = new Matcher(sets);
        DebugLog.d("Filter lists: " + m.total + " domains in " + sets.size() + " lists");
        return m;
    }

    private static DomainSet loadBuiltIn(Context context) throws IOException {
        List<String> lines = new ArrayList<>(100_000);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(context.getAssets().open("blocklist.txt")))) {
            String line;
            while ((line = r.readLine()) != null) {
                String d = parseLine(line);
                if (d != null) lines.add(d);
            }
        }
        return DomainSet.build(lines);
    }

    // The choice changed or a list was downloaded: the running filter swaps to the new lists
    // once they are read, and keeps the old ones meanwhile
    static void reload(Context context) {
        if (!DnsFilter.listsLoaded()) return;  // read when the filter next starts
        Context app = context.getApplicationContext();
        new Thread(() -> DnsFilter.setLists(load(app)), "NetListsReload").start();
    }

    // ---- reading a list ----

    // One line of a hosts file, a domain list or an Adblock-style list; null if it holds no domain
    static String parseLine(String line) {
        String s = line.trim();
        if (s.isEmpty() || s.charAt(0) == '#' || s.charAt(0) == '!' || s.charAt(0) == '[') return null;
        int hash = s.indexOf('#');
        if (hash > 0) s = s.substring(0, hash).trim();
        // "0.0.0.0 example.com" (hosts file)
        int space = s.lastIndexOf(' ');
        int tab = s.lastIndexOf('\t');
        int cut = Math.max(space, tab);
        if (cut >= 0) s = s.substring(cut + 1);
        // "||example.com^" (Adblock), "*.example.com" (wildcard)
        if (s.startsWith("||")) s = s.substring(2);
        if (s.endsWith("^")) s = s.substring(0, s.length() - 1);
        if (s.startsWith("*.")) s = s.substring(2);
        if (s.startsWith(".")) s = s.substring(1);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        s = s.toLowerCase(Locale.ROOT);
        if (s.length() < 3 || s.length() > 253 || s.indexOf('.') < 0) return null;
        if (s.equals("localhost.localdomain") || s.equals("0.0.0.0") || s.equals("broadcasthost")) return null;
        boolean digitsOnly = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.' || c == '_';
            if (!ok) return null;
            if (c != '.' && (c < '0' || c > '9')) digitsOnly = false;
        }
        // An IP address, not a name
        return digitsOnly ? null : s;
    }

    // ---- downloading ----

    private static volatile boolean sUpdating = false;

    public static boolean updating() {
        return sUpdating;
    }

    // Download the chosen lists in the background (all of them, or only those not there yet).
    // Returns false if an update is already running.
    static synchronized boolean updateAsync(Context context, boolean onlyMissing, boolean byUser) {
        if (sUpdating) return false;
        sUpdating = true;
        Context app = context.getApplicationContext();
        new Thread(() -> {
            List<String> failed = new ArrayList<>();
            int done = 0;
            try {
                StringBuilder errors = new StringBuilder();
                for (String id : chosen()) {
                    Source s = find(id);
                    if (s == null || s.builtIn()) continue;
                    if (onlyMissing && file(app, id).isFile()) continue;
                    String err = download(app, s);
                    if (err == null) {
                        done++;
                    } else {
                        failed.add(id);
                        if (errors.length() > 0) errors.append("\n");
                        errors.append(app.getString(s.name)).append(": ").append(err);
                    }
                }
                Plus.store().setString(PREF_ERROR, errors.toString());
                Plus.store().setLong(PREF_LAST_RUN, System.currentTimeMillis());
                reload(app);
            } finally {
                sUpdating = false;
            }
            // As plus.netLists counts them: the built-in list too, and only lists on the phone
            int total = state(app).getInt("domains");
            if (byUser) {
                PlusNotify.post(app, FeatNet.ID_LISTS,
                        app.getString(failed.isEmpty() ? R.string.netx_lists_done_title : R.string.netx_lists_failed_title),
                        failed.isEmpty() ? app.getResources().getQuantityString(R.plurals.netx_lists_done_desc, done, done)
                                : Plus.store().getString(PREF_ERROR, ""), null);
            }
            Bundle event = new Bundle();
            event.putInt("downloaded", done);
            event.putInt("domains", total);
            event.putStringArray("failed", failed.toArray(new String[0]));
            Api.workEvent("net_lists_updated", event);
        }, "NetListsUpdate").start();
        return true;
    }

    // Returns null when it worked, or what went wrong
    private static String download(Context context, Source s) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(s.url).openConnection();
            c.setConnectTimeout(15_000);
            c.setReadTimeout(30_000);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "Shelter");
            int code = c.getResponseCode();
            if (code != 200) return "HTTP " + code;
            List<String> domains = new ArrayList<>(Math.max(1000, s.approx));
            try (InputStream in = c.getInputStream();
                 BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    String d = parseLine(line);
                    if (d == null) continue;
                    domains.add(d);
                    if (domains.size() > MAX_DOMAINS) return context.getString(R.string.netx_lists_too_big);
                }
            }
            if (domains.isEmpty()) return context.getString(R.string.netx_lists_empty);
            DomainSet set = DomainSet.build(domains);
            domains = null;
            File target = file(context, s.id);
            File tmp = new File(target.getPath() + ".tmp");
            set.save(tmp);
            if (!tmp.renameTo(target)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return "Could not save the list";
            }
            Plus.store().setLong(PREF_UPDATED + s.id, System.currentTimeMillis());
            Plus.store().setInt(PREF_COUNT + s.id, set.size());
            DebugLog.d("Filter lists: " + s.id + " downloaded, " + set.size() + " domains");
            return null;
        } catch (IOException | RuntimeException e) {
            DebugLog.e("Filter lists: could not download " + s.id, e);
            return e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    static void delete(Context context, String id) {
        //noinspection ResultOfMethodCallIgnored
        file(context, id).delete();
        Plus.store().remove(PREF_UPDATED + id);
        Plus.store().remove(PREF_COUNT + id);
    }

    // ---- weekly updates ----

    static void schedule(Context context) {
        PendingIntent pi = Plus.alarmIntent(context, ACTION_UPDATE, null, 0);
        AlarmManager am = context.getSystemService(AlarmManager.class);
        if (am == null) return;
        am.cancel(pi);
        if (!Plus.store().getBoolean(PREF_AUTO, false)) return;
        long last = Plus.store().getLong(PREF_LAST_RUN, 0);
        long at = Math.max(System.currentTimeMillis() + 60_000L, last + WEEK);
        // Not exact and not waking the phone: whenever it is awake after that time
        am.set(AlarmManager.RTC, at, pi);
    }

    static void onAlarm(Context context) {
        if (!Plus.store().getBoolean(PREF_AUTO, false)) return;
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        boolean metered = cm == null || cm.getActiveNetwork() == null || cm.isActiveNetworkMetered();
        if (metered) {
            // Only on Wi-Fi (or another unmetered network): try again in a few hours
            AlarmManager am = context.getSystemService(AlarmManager.class);
            if (am != null) {
                am.set(AlarmManager.RTC, System.currentTimeMillis() + 3 * 3600_000L,
                        Plus.alarmIntent(context, ACTION_UPDATE, null, 0));
            }
            return;
        }
        // Counts as run even if it fails, so a broken list is not fetched over and over
        Plus.store().setLong(PREF_LAST_RUN, System.currentTimeMillis());
        updateAsync(context, false, false);
        schedule(context);
    }

    // ---- the command's answer ----

    static Bundle state(Context context) {
        Bundle r = PlusCommands.ok();
        List<String> chosen = chosen();
        String[] ids = new String[ALL.length], names = new String[ALL.length];
        int[] counts = new int[ALL.length], approx = new int[ALL.length];
        long[] updated = new long[ALL.length];
        boolean[] there = new boolean[ALL.length], on = new boolean[ALL.length];
        int total = 0;
        for (int i = 0; i < ALL.length; i++) {
            Source s = ALL[i];
            ids[i] = s.id;
            names[i] = context.getString(s.name);
            approx[i] = s.approx;
            there[i] = downloaded(context, s);
            on[i] = chosen.contains(s.id);
            counts[i] = s.builtIn() ? s.approx : Plus.store().getInt(PREF_COUNT + s.id, 0);
            updated[i] = s.builtIn() ? 0 : Plus.store().getLong(PREF_UPDATED + s.id, 0);
            if (on[i] && there[i]) total += counts[i];
        }
        r.putStringArray("ids", ids);
        r.putStringArray("names", names);
        r.putIntArray("counts", counts);
        r.putIntArray("approx", approx);
        r.putLongArray("updated", updated);
        r.putBooleanArray("downloaded", there);
        r.putBooleanArray("chosen", on);
        r.putStringArray("lists", chosen.toArray(new String[0]));
        r.putInt("domains", total);
        r.putBoolean("auto", Plus.store().getBoolean(PREF_AUTO, false));
        r.putBoolean("updating", sUpdating);
        r.putString("lastError", Plus.store().getString(PREF_ERROR, ""));
        r.putLong("lastRun", Plus.store().getLong(PREF_LAST_RUN, 0));
        r.putBoolean("filterOn", Plus.store().getBoolean(DnsFilter.PREF_ON, false));
        return r;
    }

    // ---- a compact, sorted set of domain names ----

    // All names in one byte array, sorted, with the start of each: a fraction of the memory a
    // HashSet of strings needs, and still quick to search
    static final class DomainSet {
        private static final int MAGIC = 0x53484c31;  // "SHL1"
        private final byte[] blob;
        private final int[] starts;   // one more than there are names

        private DomainSet(byte[] blob, int[] starts) {
            this.blob = blob;
            this.starts = starts;
        }

        int size() {
            return starts.length - 1;
        }

        static DomainSet build(List<String> names) {
            String[] sorted = names.toArray(new String[0]);
            Arrays.sort(sorted);
            int count = 0, bytes = 0;
            for (int i = 0; i < sorted.length; i++) {
                if (i > 0 && sorted[i].equals(sorted[i - 1])) continue;
                count++;
                bytes += sorted[i].length();
            }
            byte[] blob = new byte[bytes];
            int[] starts = new int[count + 1];
            int pos = 0, n = 0;
            for (int i = 0; i < sorted.length; i++) {
                if (i > 0 && sorted[i].equals(sorted[i - 1])) continue;
                starts[n++] = pos;
                String s = sorted[i];
                for (int k = 0; k < s.length(); k++) blob[pos++] = (byte) s.charAt(k);
            }
            starts[n] = pos;
            return new DomainSet(blob, starts);
        }

        boolean contains(String name) {
            int lo = 0, hi = size() - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int c = compare(mid, name);
                if (c == 0) return true;
                if (c < 0) lo = mid + 1;
                else hi = mid - 1;
            }
            return false;
        }

        private int compare(int index, String name) {
            int a = starts[index], end = starts[index + 1];
            int len = end - a;
            int n = Math.min(len, name.length());
            for (int k = 0; k < n; k++) {
                int x = blob[a + k] & 0xff, y = name.charAt(k);
                if (x != y) return x - y;
            }
            return len - name.length();
        }

        void save(File f) throws IOException {
            ByteBuffer head = ByteBuffer.allocate(12 + starts.length * 4);
            head.putInt(MAGIC).putInt(starts.length).putInt(blob.length);
            head.asIntBuffer().put(starts);
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(head.array());
                out.write(blob);
                out.getFD().sync();
            }
        }

        static DomainSet load(File f) throws IOException {
            try (FileInputStream in = new FileInputStream(f)) {
                ByteBuffer head = ByteBuffer.wrap(readFully(in, 12));
                if (head.getInt() != MAGIC) throw new IOException("Not a list file");
                int n = head.getInt(), bytes = head.getInt();
                if (n < 1 || n > MAX_DOMAINS + 1 || bytes < 0 || 12L + n * 4L + bytes != f.length()) {
                    throw new IOException("Broken list file");
                }
                int[] starts = new int[n];
                ByteBuffer.wrap(readFully(in, n * 4)).asIntBuffer().get(starts);
                return new DomainSet(readFully(in, bytes), starts);
            }
        }

        private static byte[] readFully(InputStream in, int length) throws IOException {
            byte[] buf = new byte[length];
            int off = 0;
            while (off < length) {
                int n = in.read(buf, off, length - off);
                if (n < 0) throw new IOException("Short file");
                off += n;
            }
            return buf;
        }
    }
}
