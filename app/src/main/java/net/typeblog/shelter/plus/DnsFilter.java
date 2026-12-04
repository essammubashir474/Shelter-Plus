package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.system.OsConstants;

import net.typeblog.shelter.util.DebugLog;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.regex.Pattern;

// The ad and tracker filter for work apps (feature 70) and its log (71). Shelter's VPN for the
// work profile routes only one made-up address into itself: the DNS server it tells work apps to
// use. Every name a work app looks up arrives here; names on the chosen lists get "no such
// domain", the rest are asked of the network's own DNS server (or, if the user chose one, of an
// encrypted DNS server) and the answer is passed back. Other traffic never enters Shelter.
// List 3: filter lists of your choice (42), encrypted DNS (41) and SafeSearch (43) live here too.
public final class DnsFilter {
    public static final String TUN_IP = "10.111.222.1";
    public static final String DNS_IP = "10.111.222.2";
    public static final String PREF_ON = "plus_dns_filter";
    public static final String PREF_ALLOW = "plus_dns_allow";   // user exceptions
    public static final String PREF_BLOCK = "plus_dns_block";   // user additions
    // Keep the filter running while apps are cut off from the internet, blocking those apps only
    // by refusing their lookups. Off: cut-off apps get a full block and the filter pauses.
    public static final String PREF_SOFT_CUTOFF = "plus_dns_soft_cutoff";
    // Encrypted DNS: the DNS-over-HTTPS address in use ("" = the network's own DNS), the
    // provider it came from, and whether a failed encrypted lookup may fall back to plain DNS
    public static final String PREF_DOH_URL = "plus_net_doh_url";
    public static final String PREF_DOH = "plus_net_doh";
    public static final String PREF_DOH_STRICT = "plus_net_doh_strict";
    // SafeSearch: off, always, or kids (only while a kids mode is on); YouTube: strict, moderate, off
    public static final String PREF_SAFE = "plus_net_safe";
    public static final String PREF_SAFE_YT = "plus_net_safe_yt";
    private static final String FALLBACK_DNS = "9.9.9.9";       // Quad9, only if the network has none

    private static volatile NetLists.Matcher sLists = null;

    // ---- the log ----
    public static final class Entry {
        public final long time;
        public final String app, domain;
        public final boolean blocked;
        public final String note;   // "" or where SafeSearch sent the lookup

        Entry(long time, String app, String domain, boolean blocked, String note) {
            this.time = time;
            this.app = app;
            this.domain = domain;
            this.blocked = blocked;
            this.note = note == null ? "" : note;
        }
    }

    private static final Deque<Entry> sLog = new ArrayDeque<>();
    private static long sBlockedCount = 0, sAllowedCount = 0;

    private static void log(String app, String domain, boolean blocked) {
        log(app, domain, blocked, null);
    }

    private static synchronized void log(String app, String domain, boolean blocked, String note) {
        sLog.addFirst(new Entry(System.currentTimeMillis(), app, domain, blocked, note));
        while (sLog.size() > 400) sLog.removeLast();
        if (blocked) sBlockedCount++;
        else sAllowedCount++;
    }

    public static synchronized Bundle logBundle() {
        Bundle b = PlusCommands.ok();
        ArrayList<String> apps = new ArrayList<>(), domains = new ArrayList<>(), notes = new ArrayList<>();
        long[] times = new long[sLog.size()];
        boolean[] blocked = new boolean[sLog.size()];
        int i = 0;
        for (Entry e : sLog) {
            apps.add(e.app);
            domains.add(e.domain);
            notes.add(e.note);
            times[i] = e.time;
            blocked[i] = e.blocked;
            i++;
        }
        b.putStringArrayList("apps", apps);
        b.putStringArrayList("domains", domains);
        b.putStringArrayList("notes", notes);
        b.putLongArray("times", times);
        b.putBooleanArray("blocked", blocked);
        b.putLong("blockedCount", sBlockedCount);
        b.putLong("allowedCount", sAllowedCount);
        b.putBoolean("running", sRunning);
        return b;
    }

    public static boolean isRunning() {
        return sRunning;
    }

    // ---- the lists ----

    private static final Object LIST_LOCK = new Object();

    // Reads the chosen lists the first time (slow: only from the filter's own thread). Its own
    // lock, so the log can be read meanwhile.
    static NetLists.Matcher list(Context context) {
        NetLists.Matcher list = sLists;
        if (list != null) return list;
        synchronized (LIST_LOCK) {
            if (sLists != null) return sLists;
            sLists = NetLists.load(context);
            return sLists;
        }
    }

    static boolean listsLoaded() {
        return sLists != null;
    }

    static void setLists(NetLists.Matcher lists) {
        sLists = lists;
    }

    // The user's exceptions, read again only when they changed
    private static final class Cached {
        String raw;
        Set<String> set = new HashSet<>();
    }

    private static final Cached sAllow = new Cached(), sBlock = new Cached();

    private static Set<String> cached(String key, Cached c) {
        String raw = Plus.store().getString(key, "");
        synchronized (c) {
            if (!raw.equals(c.raw)) {
                c.set = Plus.getSet(key);
                c.raw = raw;
            }
            return c.set;
        }
    }

    // A name is blocked if it or any parent domain is on a list, unless the user allowed it
    static boolean isBlocked(Context context, String name) {
        Set<String> allow = cached(PREF_ALLOW, sAllow);
        Set<String> extra = cached(PREF_BLOCK, sBlock);
        NetLists.Matcher list = list(context);
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".")) n = n.substring(0, n.length() - 1);
        while (true) {
            if (allow.contains(n)) return false;
            if (list.contains(n) || extra.contains(n)) return true;
            int dot = n.indexOf('.');
            if (dot < 0 || dot == n.length() - 1) return false;
            n = n.substring(dot + 1);
            if (n.indexOf('.') < 0) return false; // do not match whole top-level domains
        }
    }

    // ---- SafeSearch (idea 43) ----

    private static final Pattern GOOGLE_TLD = Pattern.compile("[a-z]{2,3}|(co|com)\\.[a-z]{2}");
    private static volatile long sKidsCheckedAt = -1;
    private static volatile boolean sKids = false;

    static boolean safeSearchActive() {
        String mode = Plus.store().getString(PREF_SAFE, "off");
        if ("always".equals(mode)) return true;
        if (!"kids".equals(mode)) return false;
        long now = SystemClock.elapsedRealtime();
        if (sKidsCheckedAt < 0 || now - sKidsCheckedAt > 10_000) {
            Modes.Mode m = Modes.find(Modes.current());
            sKids = m != null && m.kids;
            sKidsCheckedAt = now;
        }
        return sKids;
    }

    // The providers' own "safe" address for a search or video site, or null. These are the
    // names Google, Microsoft and DuckDuckGo document for networks that enforce SafeSearch.
    static String safeTarget(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".")) n = n.substring(0, n.length() - 1);
        switch (n) {
            case "www.bing.com":
            case "bing.com":
                return "strict.bing.com";
            case "duckduckgo.com":
            case "www.duckduckgo.com":
                return "safe.duckduckgo.com";
            case "www.youtube.com":
            case "m.youtube.com":
            case "youtubei.googleapis.com":
            case "youtube.googleapis.com":
            case "www.youtube-nocookie.com": {
                String yt = Plus.store().getString(PREF_SAFE_YT, "strict");
                if ("moderate".equals(yt)) return "restrictmoderate.youtube.com";
                return "off".equals(yt) ? null : "restrict.youtube.com";
            }
            default:
                break;
        }
        String rest = n.startsWith("www.google.") ? n.substring(11) : n.startsWith("google.") ? n.substring(7) : null;
        if (rest != null && !rest.equals("org") && !rest.equals("dev") && GOOGLE_TLD.matcher(rest).matches()) {
            return "forcesafesearch.google.com";
        }
        return null;
    }

    // ---- encrypted DNS (idea 41) ----

    private static long sDohOk = 0, sDohFailed = 0, sDohFallback = 0;
    private static String sDohError = "";

    public static synchronized Bundle dohStats() {
        Bundle b = new Bundle();
        b.putLong("answered", sDohOk);
        b.putLong("failed", sDohFailed);
        b.putLong("fellBack", sDohFallback);
        b.putString("lastError", sDohError);
        return b;
    }

    static synchronized void resetDohStats() {
        sDohOk = sDohFailed = sDohFallback = 0;
        sDohError = "";
    }

    private static synchronized void dohResult(boolean ok, String error, boolean fellBack) {
        if (ok) {
            sDohOk++;
        } else {
            sDohFailed++;
            sDohError = error == null ? "" : error;
            if (fellBack) sDohFallback++;
        }
    }

    // A lookup sent to the network's DNS without trying the encrypted server (it failed a moment ago)
    private static synchronized void dohSkipped() {
        sDohFallback++;
    }

    // ---- the running filter ----
    private static volatile boolean sRunning = false;
    private final VpnService mVpn;
    private final ParcelFileDescriptor mTun;
    private volatile Set<Integer> mBlockedUids;
    // Encrypted lookups and older Android (no system resolver API) use a few threads; when
    // lookups pile up the oldest are dropped instead of everything waiting
    private final ExecutorService mPool = pool();
    private final Map<Integer, String> mNames = new HashMap<>();
    private FileOutputStream mOut;
    private volatile boolean mStopped = false;
    private Thread mReader;

    private static ExecutorService pool() {
        java.util.concurrent.ThreadPoolExecutor p = new java.util.concurrent.ThreadPoolExecutor(6, 6, 30,
                java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(128),
                new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());
        p.allowCoreThreadTimeOut(true);
        return p;
    }

    public DnsFilter(VpnService vpn, ParcelFileDescriptor tun, Set<String> blockedPackages) {
        mVpn = vpn;
        mTun = tun;
        setBlockedPackages(blockedPackages);
    }

    // Apps that get no lookups at all; changed in place, without rebuilding the VPN
    public void setBlockedPackages(Set<String> blockedPackages) {
        Set<Integer> uids = new HashSet<>();
        PackageManager pm = mVpn.getPackageManager();
        for (String pkg : blockedPackages) {
            try {
                uids.add(pm.getPackageUid(pkg, 0));
            } catch (PackageManager.NameNotFoundException e) {
                // Gone
            }
        }
        mBlockedUids = uids;
    }

    public void start() {
        mOut = new FileOutputStream(mTun.getFileDescriptor());
        sRunning = true;
        mReader = new Thread(this::readLoop, "DnsFilter");
        mReader.start();
    }

    public void stop() {
        mStopped = true;
        sRunning = false;
        mPool.shutdownNow();
        if (mReader != null) mReader.interrupt();
    }

    private void readLoop() {
        // The lists are read here, not on the service's main thread: lookups wait a moment
        list(mVpn);
        byte[] buf = new byte[32767];
        try (FileInputStream in = new FileInputStream(mTun.getFileDescriptor())) {
            while (!mStopped) {
                int n = in.read(buf);
                if (n <= 0) {
                    Thread.sleep(20);
                    continue;
                }
                byte[] packet = new byte[n];
                System.arraycopy(buf, 0, packet, 0, n);
                try {
                    handle(packet);
                } catch (RuntimeException e) {
                    DebugLog.e("DNS filter: bad packet", e);
                }
            }
        } catch (Exception e) {
            if (!mStopped) DebugLog.e("DNS filter: stopped reading", e);
        }
    }

    private void handle(byte[] p) {
        if (p.length < 28 || (p[0] >> 4) != 4) return;           // IPv4 only
        int ihl = (p[0] & 0x0f) * 4;
        if (p[9] != 17 || p.length < ihl + 8 + 12) return;         // UDP only
        int total = ((p[2] & 0xff) << 8) | (p[3] & 0xff);
        int dstPort = ((p[ihl + 2] & 0xff) << 8) | (p[ihl + 3] & 0xff);
        if (dstPort != 53) return;
        int srcPort = ((p[ihl] & 0xff) << 8) | (p[ihl + 1] & 0xff);
        byte[] src = {p[12], p[13], p[14], p[15]}, dst = {p[16], p[17], p[18], p[19]};
        int start = ihl + 8;
        int end = Math.min(total, p.length);
        if (end <= start + 12) return;
        byte[] dns = new byte[end - start];
        System.arraycopy(p, start, dns, 0, dns.length);
        String name = queryName(dns);
        if (name == null) return;

        int uid = -1;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                ConnectivityManager cm = mVpn.getSystemService(ConnectivityManager.class);
                uid = cm.getConnectionOwnerUid(OsConstants.IPPROTO_UDP,
                        new InetSocketAddress(InetAddress.getByAddress(src), srcPort),
                        new InetSocketAddress(InetAddress.getByAddress(dst), 53));
            } catch (Exception e) {
                // Unknown sender
            }
        }
        String app = appName(uid);
        boolean appBlocked = uid >= 0 && mBlockedUids.contains(uid);
        boolean domainBlocked = !appBlocked && isBlocked(mVpn, name);
        if (appBlocked || domainBlocked) {
            log(app, name, true);
            if (domainBlocked) Stats.count(Stats.BLOCKED_LOOKUPS, 1);
            reply(dst, src, srcPort, blockedAnswer(dns));
            return;
        }

        // SafeSearch: answer with the address of the provider's safe service instead
        String safe = safeSearchActive() ? safeTarget(name) : null;
        if (safe != null) {
            log(app, name, false, safe);
            int type = queryType(dns);
            if (type != 1 && type != 28) {
                // Other kinds of record (such as HTTPS records) could point around it: none
                reply(dst, src, srcPort, emptyAnswer(dns));
                return;
            }
            resolve(buildQuery(safe, type), answer -> reply(dst, src, srcPort,
                    answer == null ? failure(dns) : rewrite(dns, answer, type)));
            return;
        }

        log(app, name, false);
        resolve(dns, answer -> reply(dst, src, srcPort, answer == null ? failure(dns) : answer));
    }

    private String appName(int uid) {
        if (uid < 0) return "?";
        synchronized (mNames) {
            String n = mNames.get(uid);
            if (n != null) return n;
            String[] pkgs = mVpn.getPackageManager().getPackagesForUid(uid);
            n = pkgs == null || pkgs.length == 0 ? "uid " + uid : Plus.label(mVpn, pkgs[0]);
            mNames.put(uid, n);
            return n;
        }
    }

    static String queryName(byte[] dns) {
        int qd = ((dns[4] & 0xff) << 8) | (dns[5] & 0xff);
        if (qd < 1) return null;
        StringBuilder b = new StringBuilder();
        int i = 12;
        while (i < dns.length) {
            int len = dns[i] & 0xff;
            if (len == 0) break;
            if ((len & 0xc0) != 0 || i + 1 + len > dns.length) return null;
            if (b.length() > 0) b.append('.');
            for (int k = 1; k <= len; k++) b.append((char) (dns[i + k] & 0xff));
            i += len + 1;
        }
        return b.length() == 0 ? null : b.toString();
    }

    // The type of record asked for (1 = IPv4 address, 28 = IPv6 address), or -1
    static int queryType(byte[] dns) {
        int i = 12;
        while (i < dns.length && dns[i] != 0) i += (dns[i] & 0xff) + 1;
        if (i + 2 >= dns.length) return -1;
        return ((dns[i + 1] & 0xff) << 8) | (dns[i + 2] & 0xff);
    }

    // "No such domain", reusing the question
    static byte[] blockedAnswer(byte[] query) {
        int qEnd = 12;
        while (qEnd < query.length && query[qEnd] != 0) qEnd += (query[qEnd] & 0xff) + 1;
        qEnd += 5; // zero byte, type, class
        if (qEnd > query.length) qEnd = query.length;
        byte[] r = new byte[qEnd];
        System.arraycopy(query, 0, r, 0, qEnd);
        r[2] = (byte) ((query[2] & 0x79) | 0x80);  // QR=1, keep opcode and RD
        r[3] = (byte) 0x83;                         // RA=1, RCODE=3 (NXDOMAIN)
        r[4] = 0;
        r[5] = 1;                                   // one question
        for (int k = 6; k < 12; k++) r[k] = 0;     // no answers
        return r;
    }

    // "The name exists, but has no record of that kind"
    static byte[] emptyAnswer(byte[] query) {
        byte[] r = blockedAnswer(query);
        r[3] = (byte) 0x80;                         // RA=1, RCODE=0
        return r;
    }

    static byte[] failure(byte[] query) {
        byte[] r = blockedAnswer(query);
        r[3] = (byte) 0x82;                         // RA=1, RCODE=2 (SERVFAIL)
        return r;
    }

    // A fresh question for a name, asking for one type of record
    static byte[] buildQuery(String name, int type) {
        ByteArrayOutputStream b = new ByteArrayOutputStream(64);
        int id = (int) (System.nanoTime() & 0xffff);
        b.write(id >> 8);
        b.write(id);
        b.write(0x01);  // RD
        b.write(0x00);
        b.write(0);
        b.write(1);     // one question
        for (int k = 0; k < 6; k++) b.write(0);
        for (String label : name.split("\\.")) {
            if (label.isEmpty()) continue;
            b.write(label.length());
            for (int k = 0; k < label.length(); k++) b.write(label.charAt(k));
        }
        b.write(0);
        b.write(type >> 8);
        b.write(type);
        b.write(0);
        b.write(1);     // class IN
        return b.toByteArray();
    }

    // Answer the original question with the addresses found for the safe name
    static byte[] rewrite(byte[] query, byte[] upstream, int type) {
        List<byte[]> data = new ArrayList<>();
        List<Integer> ttls = new ArrayList<>();
        int rcode;
        try {
            rcode = upstream[3] & 0x0f;
            int qd = u16(upstream, 4), an = u16(upstream, 6);
            int i = 12;
            for (int k = 0; k < qd; k++) i = skipName(upstream, i) + 4;
            for (int k = 0; k < an; k++) {
                i = skipName(upstream, i);
                int t = u16(upstream, i);
                long ttl = ((long) u16(upstream, i + 4) << 16) | u16(upstream, i + 6);
                int len = u16(upstream, i + 8);
                i += 10;
                if (i + len > upstream.length) break;
                if (t == type && (len == 4 || len == 16)) {
                    byte[] d = new byte[len];
                    System.arraycopy(upstream, i, d, 0, len);
                    data.add(d);
                    ttls.add((int) Math.max(60, Math.min(ttl, 3600)));
                }
                i += len;
            }
        } catch (IndexOutOfBoundsException e) {
            return failure(query);
        }
        byte[] head = emptyAnswer(query);
        ByteArrayOutputStream b = new ByteArrayOutputStream(head.length + data.size() * 28);
        b.write(head, 0, head.length);
        for (int k = 0; k < data.size(); k++) {
            byte[] d = data.get(k);
            int ttl = ttls.get(k);
            b.write(0xc0);
            b.write(0x0c);          // the name of the question
            b.write(type >> 8);
            b.write(type);
            b.write(0);
            b.write(1);             // class IN
            b.write(ttl >> 24);
            b.write(ttl >> 16);
            b.write(ttl >> 8);
            b.write(ttl);
            b.write(d.length >> 8);
            b.write(d.length);
            b.write(d, 0, d.length);
        }
        byte[] r = b.toByteArray();
        r[6] = (byte) (data.size() >> 8);
        r[7] = (byte) data.size();
        if (data.isEmpty() && rcode == 2) r[3] = (byte) 0x82;
        return r;
    }

    private static int u16(byte[] b, int i) {
        return ((b[i] & 0xff) << 8) | (b[i + 1] & 0xff);
    }

    // Index after a (possibly compressed) name
    private static int skipName(byte[] b, int i) {
        while (true) {
            int len = b[i] & 0xff;
            if (len == 0) return i + 1;
            if ((len & 0xc0) == 0xc0) return i + 2;
            i += len + 1;
        }
    }

    // ---- asking upstream ----

    private interface Answer {
        // null: no answer
        void done(byte[] answer);
    }

    private void execute(Runnable r) {
        try {
            mPool.execute(r);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // Stopping
        }
    }

    // After a failed encrypted lookup, and unless the user chose "never fall back", lookups go
    // straight to the network's DNS for a minute. A network that silently drops the encrypted
    // server's traffic would otherwise make every lookup wait for the timeout first, and the few
    // lookup threads would fall far behind.
    private static final long DOH_PAUSE = 60_000;
    private volatile long mDohPausedUntil = 0;
    private volatile String mDohPausedFor = null;

    private void resolve(byte[] query, Answer answer) {
        String doh = Plus.store().getString(PREF_DOH_URL, "");
        if (doh != null && !doh.isEmpty()) {
            boolean strict = Plus.store().getBoolean(PREF_DOH_STRICT, false);
            if (!strict && dohPaused(doh)) {
                dohSkipped();
                plain(query, answer, false);
                return;
            }
            execute(() -> {
                // Waited in the queue while another lookup found the server unreachable
                if (!strict && dohPaused(doh)) {
                    dohSkipped();
                    if (!mStopped) plain(query, answer, true);
                    return;
                }
                String[] error = new String[1];
                byte[] r = askDoh(doh, query, error);
                if (r != null) {
                    dohResult(true, null, false);
                    answer.done(r);
                    return;
                }
                dohResult(false, error[0], !strict);
                if (mStopped) return;
                if (strict) {
                    answer.done(null);
                } else {
                    mDohPausedFor = doh;
                    mDohPausedUntil = SystemClock.elapsedRealtime() + DOH_PAUSE;
                    plain(query, answer, true);
                }
            });
            return;
        }
        plain(query, answer, false);
    }

    private boolean dohPaused(String doh) {
        return doh.equals(mDohPausedFor) && SystemClock.elapsedRealtime() < mDohPausedUntil;
    }

    // The network's own DNS
    private void plain(byte[] query, Answer answer, boolean onPool) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && forwardWithSystem(query, answer)) return;
        if (onPool) answer.done(forward(query));
        else execute(() -> answer.done(forward(query)));
    }

    // Android 10 and later: ask the system resolver of the real network. It uses that network's
    // DNS servers and the user's Private DNS setting, exactly as if Shelter were not there.
    @android.annotation.TargetApi(Build.VERSION_CODES.Q)
    private boolean forwardWithSystem(byte[] dns, Answer answer) {
        Network network = underlying();
        if (network == null) return false;
        try {
            android.net.DnsResolver.getInstance().rawQuery(network, dns, android.net.DnsResolver.FLAG_EMPTY,
                    Runnable::run, null, new android.net.DnsResolver.Callback<byte[]>() {
                        @Override
                        public void onAnswer(@androidx.annotation.NonNull byte[] a, int rcode) {
                            answer.done(a);
                        }

                        @Override
                        public void onError(@androidx.annotation.NonNull android.net.DnsResolver.DnsException error) {
                            // "Server failure": the app's resolver gives up or tries again at once
                            answer.done(null);
                        }
                    });
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Shelter itself is left out of its VPN, so its default network is the real one
    private Network underlying() {
        ConnectivityManager cm = mVpn.getSystemService(ConnectivityManager.class);
        Network n = cm.getActiveNetwork();
        if (n == null) return null;
        NetworkCapabilities caps = cm.getNetworkCapabilities(n);
        if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return null;
        return n;
    }

    private byte[] forward(byte[] dns) {
        try (DatagramSocket socket = new DatagramSocket()) {
            mVpn.protect(socket);
            Network network = underlying();
            if (network != null) network.bindSocket(socket);
            socket.setSoTimeout(5000);
            socket.send(new DatagramPacket(dns, dns.length, upstream(), 53));
            byte[] buf = new byte[4096];
            DatagramPacket answer = new DatagramPacket(buf, buf.length);
            socket.receive(answer);
            byte[] r = new byte[answer.getLength()];
            System.arraycopy(buf, 0, r, 0, r.length);
            return r;
        } catch (Exception e) {
            if (!mStopped) DebugLog.d("DNS filter: no answer from upstream: " + e);
            return null;
        }
    }

    // DNS over HTTPS (RFC 8484): the question as the body of a POST, the answer as the response.
    // Connections are kept open between lookups by the system's HTTP client.
    private byte[] askDoh(String endpoint, byte[] query, String[] error) {
        byte[] body = query.clone();
        body[0] = 0;    // id 0, as the standard asks, so answers can be cached
        body[1] = 0;
        HttpURLConnection c = null;
        try {
            URL url = new URL(endpoint);
            Network network = dohNetwork();
            c = (HttpURLConnection) (network != null ? network.openConnection(url) : url.openConnection());
            // A short wait for the connection: an unreachable server should not hold up lookups
            c.setConnectTimeout(3000);
            c.setReadTimeout(5000);
            c.setUseCaches(false);
            c.setDoOutput(true);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/dns-message");
            c.setRequestProperty("Accept", "application/dns-message");
            c.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = c.getOutputStream()) {
                out.write(body);
            }
            int code = c.getResponseCode();
            if (code != 200) {
                error[0] = "HTTP " + code;
                c.disconnect();
                return null;
            }
            byte[] r;
            try (InputStream in = c.getInputStream()) {
                r = readAll(in, 65535);
            }
            if (r == null || r.length < 12) {
                error[0] = "Bad answer";
                return null;
            }
            r[0] = query[0];
            r[1] = query[1];
            return r;
        } catch (Exception e) {
            error[0] = e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
            if (c != null) c.disconnect();
            return null;
        }
    }

    // Each Network object has its own pool of open connections: keep using the same one while
    // the network stays the same, so lookups do not each start a new encrypted connection
    private Network mDohNetwork = null;
    private final Object mDohLock = new Object();

    private Network dohNetwork() {
        Network n = underlying();
        if (n == null) return null;
        synchronized (mDohLock) {
            if (!n.equals(mDohNetwork)) mDohNetwork = n;
            return mDohNetwork;
        }
    }

    private static byte[] readAll(InputStream in, int max) throws java.io.IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(512);
        byte[] buf = new byte[2048];
        int n;
        while ((n = in.read(buf)) > 0) {
            b.write(buf, 0, n);
            if (b.size() > max) return null;
        }
        return b.toByteArray();
    }

    // The DNS server of the network in use (the one the socket is bound to), as if Shelter were
    // not there
    private InetAddress upstream() throws Exception {
        ConnectivityManager cm = mVpn.getSystemService(ConnectivityManager.class);
        Network n = underlying();
        LinkProperties lp = n == null ? null : cm.getLinkProperties(n);
        if (lp != null) {
            List<InetAddress> servers = lp.getDnsServers();
            for (InetAddress a : servers) if (a instanceof Inet4Address) return a;
            if (!servers.isEmpty()) return servers.get(0);
        }
        return InetAddress.getByName(FALLBACK_DNS);
    }

    private void reply(byte[] from, byte[] to, int toPort, byte[] payload) {
        if (mStopped) return;
        int udpLen = 8 + payload.length, total = 20 + udpLen;
        byte[] p = new byte[total];
        p[0] = 0x45;
        p[2] = (byte) (total >> 8);
        p[3] = (byte) total;
        p[6] = 0x40;            // don't fragment
        p[8] = 64;              // TTL
        p[9] = 17;              // UDP
        System.arraycopy(from, 0, p, 12, 4);
        System.arraycopy(to, 0, p, 16, 4);
        int sum = 0;
        for (int i = 0; i < 20; i += 2) sum += ((p[i] & 0xff) << 8) | (p[i + 1] & 0xff);
        while ((sum >> 16) != 0) sum = (sum & 0xffff) + (sum >> 16);
        int cks = ~sum & 0xffff;
        p[10] = (byte) (cks >> 8);
        p[11] = (byte) cks;
        p[20] = 0;
        p[21] = 53;             // source port 53
        p[22] = (byte) (toPort >> 8);
        p[23] = (byte) toPort;
        p[24] = (byte) (udpLen >> 8);
        p[25] = (byte) udpLen;  // UDP checksum 0: allowed for IPv4
        System.arraycopy(payload, 0, p, 28, payload.length);
        synchronized (this) {
            try {
                mOut.write(p);
            } catch (Exception e) {
                if (!mStopped) DebugLog.e("DNS filter: could not answer", e);
            }
        }
    }
}
