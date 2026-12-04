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
import android.system.OsConstants;

import net.typeblog.shelter.util.DebugLog;

import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// The ad and tracker filter for work apps (feature 70) and its log (71). Shelter's VPN for the
// work profile routes only one made-up address into itself: the DNS server it tells work apps to
// use. Every name a work app looks up arrives here; names on the blocklist get "no such domain",
// the rest are asked of the network's own DNS server and the answer is passed back. Other
// traffic never enters Shelter.
public final class DnsFilter {
    public static final String TUN_IP = "10.111.222.1";
    public static final String DNS_IP = "10.111.222.2";
    public static final String PREF_ON = "plus_dns_filter";
    public static final String PREF_ALLOW = "plus_dns_allow";   // user exceptions
    public static final String PREF_BLOCK = "plus_dns_block";   // user additions
    private static final String FALLBACK_DNS = "9.9.9.9";       // Quad9, only if the network has none

    private static volatile Set<String> sList = null;

    // ---- the log ----
    public static final class Entry {
        public final long time;
        public final String app, domain;
        public final boolean blocked;

        Entry(long time, String app, String domain, boolean blocked) {
            this.time = time;
            this.app = app;
            this.domain = domain;
            this.blocked = blocked;
        }
    }

    private static final Deque<Entry> sLog = new ArrayDeque<>();
    private static long sBlockedCount = 0, sAllowedCount = 0;

    private static synchronized void log(String app, String domain, boolean blocked) {
        sLog.addFirst(new Entry(System.currentTimeMillis(), app, domain, blocked));
        while (sLog.size() > 400) sLog.removeLast();
        if (blocked) sBlockedCount++;
        else sAllowedCount++;
    }

    public static synchronized Bundle logBundle() {
        Bundle b = PlusCommands.ok();
        ArrayList<String> apps = new ArrayList<>(), domains = new ArrayList<>();
        long[] times = new long[sLog.size()];
        boolean[] blocked = new boolean[sLog.size()];
        int i = 0;
        for (Entry e : sLog) {
            apps.add(e.app);
            domains.add(e.domain);
            times[i] = e.time;
            blocked[i] = e.blocked;
            i++;
        }
        b.putStringArrayList("apps", apps);
        b.putStringArrayList("domains", domains);
        b.putLongArray("times", times);
        b.putBooleanArray("blocked", blocked);
        b.putLong("blockedCount", sBlockedCount);
        b.putLong("allowedCount", sAllowedCount);
        b.putBoolean("running", sRunning);
        return b;
    }

    // ---- the list ----
    static Set<String> list(Context context) {
        Set<String> list = sList;
        if (list != null) return list;
        synchronized (DnsFilter.class) {
            if (sList != null) return sList;
            Set<String> set = new HashSet<>(100_000);
            try (BufferedReader r = new BufferedReader(new InputStreamReader(context.getAssets().open("blocklist.txt")))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.isEmpty()) set.add(line);
                }
            } catch (Exception e) {
                DebugLog.e("DNS filter: could not read the blocklist", e);
            }
            sList = set;
            DebugLog.d("DNS filter: " + set.size() + " domains on the list");
            return set;
        }
    }

    // A name is blocked if it or any parent domain is on the list, unless the user allowed it
    static boolean isBlocked(Context context, String name) {
        Set<String> allow = Plus.getSet(PREF_ALLOW);
        Set<String> extra = Plus.getSet(PREF_BLOCK);
        Set<String> list = list(context);
        String n = name.toLowerCase();
        while (true) {
            if (allow.contains(n)) return false;
            if (list.contains(n) || extra.contains(n)) return true;
            int dot = n.indexOf('.');
            if (dot < 0 || dot == n.length() - 1) return false;
            n = n.substring(dot + 1);
            if (n.indexOf('.') < 0) return false; // do not match whole top-level domains
        }
    }

    // ---- the running filter ----
    private static volatile boolean sRunning = false;
    private final VpnService mVpn;
    private final ParcelFileDescriptor mTun;
    private final Set<Integer> mBlockedUids;
    private final ExecutorService mPool = Executors.newFixedThreadPool(6);
    private final Map<Integer, String> mNames = new HashMap<>();
    private FileOutputStream mOut;
    private volatile boolean mStopped = false;
    private Thread mReader;

    public DnsFilter(VpnService vpn, ParcelFileDescriptor tun, Set<String> blockedPackages) {
        mVpn = vpn;
        mTun = tun;
        mBlockedUids = new HashSet<>();
        PackageManager pm = vpn.getPackageManager();
        for (String pkg : blockedPackages) {
            try {
                mBlockedUids.add(pm.getPackageUid(pkg, 0));
            } catch (PackageManager.NameNotFoundException e) {
                // Gone
            }
        }
    }

    public void start() {
        mOut = new FileOutputStream(mTun.getFileDescriptor());
        list(mVpn);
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
        log(app, name, false);
        mPool.execute(() -> forward(dns, dst, src, srcPort));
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

    private void forward(byte[] dns, byte[] vpnDns, byte[] app, int appPort) {
        try (DatagramSocket socket = new DatagramSocket()) {
            mVpn.protect(socket);
            socket.setSoTimeout(5000);
            socket.send(new DatagramPacket(dns, dns.length, upstream(), 53));
            byte[] buf = new byte[4096];
            DatagramPacket answer = new DatagramPacket(buf, buf.length);
            socket.receive(answer);
            byte[] r = new byte[answer.getLength()];
            System.arraycopy(buf, 0, r, 0, r.length);
            reply(vpnDns, app, appPort, r);
        } catch (Exception e) {
            if (!mStopped) DebugLog.d("DNS filter: no answer from upstream: " + e);
        }
    }

    // The network's own DNS server, as if Shelter were not there
    private InetAddress upstream() throws Exception {
        ConnectivityManager cm = mVpn.getSystemService(ConnectivityManager.class);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
            LinkProperties lp = cm.getLinkProperties(n);
            if (lp == null) continue;
            List<InetAddress> servers = lp.getDnsServers();
            for (InetAddress a : servers) if (a instanceof Inet4Address) return a;
        }
        return InetAddress.getByName(FALLBACK_DNS);
    }

    private void reply(byte[] from, byte[] to, int toPort, byte[] payload) {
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
