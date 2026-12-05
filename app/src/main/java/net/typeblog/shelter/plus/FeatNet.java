package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.ProxyInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Looper;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.BlockVpnService;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Feature group: Network (ideas 38-44 of list 3).
// Commands of this group are named "plus.<name>" (work profile) or "main.<name>" (personal side).
//
//   38 Network log that keeps your VPN    plus.netActivity, plus.netActivityOn, plus.netActivityClear
//   39 Wi-Fi-only work apps               plus.wifiOnly, plus.wifiOnlyApp
//   40 Exceptions to "block without VPN"  plus.vpnExceptions
//   41 Encrypted DNS for work apps        plus.netDns, plus.netDnsCustom
//   42 Choose your filter lists           plus.netLists, plus.netListsUpdate
//   43 SafeSearch and family filter       plus.netSafeSearch
//   44 What work apps see                 plus.netSee, plus.netPublicIp, main.netSee, main.netPublicIp
public final class FeatNet extends FeatureGroup {
    public static final String ACTIVITY = "plus.netActivity";
    public static final String ACTIVITY_ON = "plus.netActivityOn";
    public static final String ACTIVITY_CLEAR = "plus.netActivityClear";
    public static final String WIFI_ONLY = "plus.wifiOnly";
    public static final String WIFI_ONLY_APP = "plus.wifiOnlyApp";
    public static final String VPN_EXCEPTIONS = "plus.vpnExceptions";
    public static final String DNS = "plus.netDns";
    public static final String DNS_CUSTOM = "plus.netDnsCustom";
    public static final String LISTS = "plus.netLists";
    public static final String LISTS_UPDATE = "plus.netListsUpdate";
    public static final String SAFE_SEARCH = "plus.netSafeSearch";
    public static final String SEE = "plus.netSee";
    public static final String PUBLIC_IP = "plus.netPublicIp";
    public static final String MAIN_SEE = "main.netSee";
    public static final String MAIN_PUBLIC_IP = "main.netPublicIp";

    static final int ID_LISTS = 0x5e2a01;
    // The user's wish for the VPN exceptions, to apply again if the VPN was set anew
    static final String PREF_VPN_EXCEPTIONS = "plus_net_vpn_exceptions";
    // The last public address seen from this profile (JSON); not part of a backup
    private static final String PREF_LAST_IP = "net_last_public_ip";

    // ---- encrypted DNS providers (idea 41) ----

    public static final class Provider {
        public final String id, name, url;
        public final int about;

        Provider(String id, String name, String url, int about) {
            this.id = id;
            this.name = name;
            this.url = url;
            this.about = about;
        }
    }

    // Well-known public DNS-over-HTTPS services. NextDNS and any other address go through
    // plus.netDnsCustom, because they could send every lookup to someone's own account.
    // Quad9 is asked over TLS (DnsFilter.TLS_PREFIX): its DNS-over-HTTPS servers answer
    // "HTTP 505" to HTTP/1.1, the only kind Android's own HTTP client speaks. Those who chose
    // Quad9 before get the new address by itself (DnsFilter.endpoint()).
    public static final Provider[] PROVIDERS = {
            new Provider("quad9", "Quad9", DnsFilter.TLS_PREFIX + "dns.quad9.net", R.string.netx_dns_quad9),
            new Provider("mullvad", "Mullvad", "https://dns.mullvad.net/dns-query", R.string.netx_dns_mullvad),
            new Provider("mullvad_adblock", "Mullvad (ad blocking)", "https://adblock.dns.mullvad.net/dns-query",
                    R.string.netx_dns_mullvad_adblock),
            new Provider("cloudflare", "Cloudflare", "https://cloudflare-dns.com/dns-query", R.string.netx_dns_cloudflare),
            new Provider("cloudflare_family", "Cloudflare for Families", "https://family.cloudflare-dns.com/dns-query",
                    R.string.netx_dns_cloudflare_family),
            new Provider("google", "Google Public DNS", "https://dns.google/dns-query", R.string.netx_dns_google),
            new Provider("adguard", "AdGuard DNS", "https://dns.adguard-dns.com/dns-query", R.string.netx_dns_adguard),
            new Provider("adguard_family", "AdGuard DNS Family", "https://family.adguard-dns.com/dns-query",
                    R.string.netx_dns_adguard_family),
            new Provider("cleanbrowsing_family", "CleanBrowsing Family", "https://doh.cleanbrowsing.org/doh/family-filter/",
                    R.string.netx_dns_cleanbrowsing),
    };

    public static Provider provider(String id) {
        for (Provider p : PROVIDERS) if (p.id.equals(id)) return p;
        return null;
    }

    // Providers that block adult sites themselves
    private static final Set<String> FAMILY_PROVIDERS = new HashSet<>(Arrays.asList(
            "cloudflare_family", "adguard_family", "cleanbrowsing_family"));
    // The same, and a custom address: it may be a parent's own filtering account (such as
    // NextDNS with parental control)
    private static final Set<String> FAMILY_DNS = new HashSet<>(FAMILY_PROVIDERS);

    static {
        FAMILY_DNS.add("custom");
    }

    // Lists that block adult sites
    public static final Set<String> ADULT_LISTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            NetLists.NSFW, "oisd_nsfw_small")));
    // Lists that protect children: the adult lists, and the list of encrypted DNS servers that
    // apps could otherwise use to go around the filter (and so around SafeSearch)
    private static final Set<String> KIDS_LISTS = new HashSet<>(Arrays.asList(
            NetLists.NSFW, "oisd_nsfw_small", "hagezi_doh"));

    // ---- the feature group ----

    // Always dangerous, whatever the arguments
    private static final Set<String> DANGEROUS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            ACTIVITY,          // hands out which servers work apps talked to
            ACTIVITY_CLEAR,    // deletes that log
            DNS_CUSTOM,        // could send every lookup to someone else's server
            PUBLIC_IP,         // hands out the work profile's public address and place,
            MAIN_PUBLIC_IP))); // even when the personal side hides its own behind a VPN

    @Override
    public Set<String> dangerousCommands() {
        return DANGEROUS;
    }

    // Reading, and changes that only add protection, are normal. A change that can take
    // protection away is dangerous. Decided from the arguments only (the other profile must come
    // to the same answer), so a change counts as taking protection away whenever it could,
    // whatever is set now. Anything unexpected counts as dangerous.
    @Override
    public boolean isDangerous(String method, Bundle args) {
        if (DANGEROUS.contains(method)) return true;
        switch (method) {
            case LISTS:
                // "lists" replaces the choice, so it can take a list away
                if (args.containsKey("lists")) return true;
                // One list: only adding it is normal
                if (args.containsKey("list") && !Boolean.TRUE.equals(bool(args, "on"))) return true;
                // Weekly updates: only switching them on is normal
                return args.containsKey("auto") && !Boolean.TRUE.equals(bool(args, "auto"));
            case DNS:
                // Any provider: this side cannot see the one in use, so it cannot tell a step up
                // from a step down. Even a family provider replaces a custom address (it may be a
                // parent's own account, with stricter rules, and is lost) and decides who sees
                // every lookup. Only reading, and strict=true, are normal.
                if (args.containsKey("provider")) return true;
                // strict=false lets lookups fall back to the network's DNS
                return args.containsKey("strict") && !Boolean.TRUE.equals(bool(args, "strict"));
            case SAFE_SEARCH:
                // Only the strongest settings are normal: "kids" or "moderate" can be a step down
                if (args.containsKey("mode") && !"always".equals(args.get("mode"))) return true;
                return args.containsKey("youtube") && !"strict".equals(args.get("youtube"));
            case VPN_EXCEPTIONS:
                // Apps allowed around the VPN's kill switch, or lockdown off, weaken it. Reading,
                // or taking every exception away, does not.
                if (args.containsKey("packages") && !noPackages(args)) return true;
                return args.containsKey("lockdown") && !Boolean.TRUE.equals(bool(args, "lockdown"));
            default:
                return false;
        }
    }

    // An empty list of packages, of a type list() reads
    private static boolean noPackages(Bundle args) {
        Object v = args.get("packages");
        if (!(v instanceof String[] || v instanceof ArrayList || v instanceof String)) return false;
        return list(args, "packages").isEmpty();
    }

    // Names, ids and levels: never numbers or switches ("provider", "url", "list" and "mode" are
    // text for every command already)
    private static final Set<String> TEXT = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "lists", "youtube")));

    @Override
    public Set<String> textArgs() {
        return TEXT;
    }

    // Asks a server on the internet (up to about half a minute when one does not answer): runs on
    // a thread of its own, and the automation app gets the address in the answer
    private static final Set<String> SLOW = Collections.unmodifiableSet(new HashSet<>(Collections.singletonList(
            MAIN_PUBLIC_IP)));

    @Override
    public Set<String> slowCommands() {
        return SLOW;
    }

    // The network log check: many calls to Android and a file write
    private static final Set<String> ASYNC = Collections.unmodifiableSet(new HashSet<>(Collections.singletonList(
            NetActivity.ACTION)));

    @Override
    public Set<String> asyncAlarms() {
        return ASYNC;
    }

    @Override
    public Bundle handleWork(Context context, String method, Bundle args) {
        switch (method) {
            case ACTIVITY:
                return activity(context, args);
            case ACTIVITY_ON: {
                Boolean on = bool(args, "on");
                if (on == null) return PlusCommands.error("Missing argument: on");
                String err = NetActivity.setOn(context, on);
                if (err != null) return PlusCommands.error(err);
                Bundle r = PlusCommands.ok();
                r.putBoolean("on", NetActivity.isOn(context));
                return r;
            }
            case ACTIVITY_CLEAR:
                NetActivity.clear(context);
                return PlusCommands.ok();
            case WIFI_ONLY:
                return wifiOnly(context, args.containsKey("packages") ? list(args, "packages") : null);
            case WIFI_ONLY_APP: {
                String pkg = args.getString("package");
                Boolean on = bool(args, "on");
                if (pkg == null || pkg.isEmpty()) return PlusCommands.error("Missing argument: package");
                if (on == null) return PlusCommands.error("Missing argument: on");
                Set<String> now = new HashSet<>(meteredDisabled(context));
                if (on) now.add(pkg);
                else now.remove(pkg);
                return wifiOnly(context, new ArrayList<>(now));
            }
            case VPN_EXCEPTIONS:
                return vpnExceptions(context, args);
            case DNS:
                return dns(context, args);
            case DNS_CUSTOM:
                return dnsCustom(context, args);
            case LISTS:
                return lists(context, args);
            case LISTS_UPDATE: {
                Boolean missing = bool(args, "missing"), quietly = bool(args, "quietly");
                boolean any = false;
                for (String id : NetLists.chosen()) {
                    NetLists.Source s = NetLists.find(id);
                    if (s != null && !s.builtIn()) any = true;
                }
                if (!any) return PlusCommands.error(context.getString(R.string.netx_lists_none_chosen));
                boolean started = NetLists.updateAsync(context, missing != null && missing, quietly == null || !quietly);
                Bundle r = NetLists.state(context);
                r.putBoolean("started", started);
                return r;
            }
            case SAFE_SEARCH:
                return safeSearch(context, args);
            case SEE:
                return withoutPrivate(seeWork(context), args);
            case PUBLIC_IP:
                return publicIpCommand(context, true);
            default:
                return null;
        }
    }

    @Override
    public Bundle handleMain(Context context, String method, Bundle args) {
        switch (method) {
            case MAIN_SEE:
                return withoutPrivate(see(context, false), args);
            case MAIN_PUBLIC_IP:
                return publicIpCommand(context, false);
            default:
                return null;
        }
    }

    @Override
    public void onReschedule(Context context) {
        if (!Utility.isProfileOwner(context)) return;
        NetActivity.schedule(context);
        NetLists.schedule(context);
        // A restored backup may have chosen other lists
        NetLists.reload(context);
    }

    @Override
    public boolean onAlarm(Context context, String action, Intent intent) {
        if (NetActivity.ACTION.equals(action)) {
            if (Utility.isProfileOwner(context)) {
                // The next check first: Android may stop the process during this one
                NetActivity.schedule(context);
                // In asyncAlarms(): on a thread of its own, the broadcast held until done
                if (onMainThread()) {
                    NetActivity.collectAsync(context);
                } else {
                    try {
                        NetActivity.collect(context, 0);
                    } catch (RuntimeException e) {
                        DebugLog.e("Network log: fetching failed", e);
                    }
                }
            }
            return true;
        }
        if (NetLists.ACTION_UPDATE.equals(action)) {
            if (Utility.isProfileOwner(context)) NetLists.onAlarm(context);
            return true;
        }
        return false;
    }

    // ---- arguments ----

    // A switch, given as a boolean, a number or a word; null if missing
    static Boolean bool(Bundle args, String key) {
        Object v = args.get(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Integer) return (Integer) v != 0;
        if (v instanceof Long) return (Long) v != 0;
        if (v instanceof String) {
            String t = ((String) v).trim().toLowerCase(java.util.Locale.ROOT);
            if (t.equals("true") || t.equals("yes") || t.equals("on") || t.equals("1")) return true;
            if (t.equals("false") || t.equals("no") || t.equals("off") || t.equals("0")) return false;
        }
        return null;
    }

    // A list, given as an array or as one text separated by commas or spaces
    static List<String> list(Bundle args, String key) {
        Object v = args.get(key);
        List<String> out = new ArrayList<>();
        if (v instanceof String[]) {
            for (String s : (String[]) v) if (s != null && !s.trim().isEmpty()) out.add(s.trim());
        } else if (v instanceof ArrayList) {
            for (Object o : (ArrayList<?>) v) if (o != null && !o.toString().trim().isEmpty()) out.add(o.toString().trim());
        } else if (v instanceof String) {
            out.addAll(Arrays.asList(Api.splitList((String) v)));
        }
        return out;
    }

    private static boolean onMainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    // Like leaving a kids mode: while one is on, only the owner may weaken a child protection.
    // "owner" is set only by Shelter's own pages, after the phone's lock; other apps cannot send
    // it. Returns the refusal (kidsLocked=true), or null if the change may go ahead.
    private static Bundle kidsLocked(Context context, Bundle args) {
        return PlusCommands.kidsLocked(context, args, R.string.netx_kids_locked);
    }

    // Only Shelter's own pages (which send "fromUi") get the last public address and the Private
    // DNS server name; other apps only learn whether Private DNS is on
    private static Bundle withoutPrivate(Bundle r, Bundle args) {
        if (args.getBoolean("fromUi", false)) return r;
        for (String key : new String[]{"lastIp", "lastCountry", "lastCity", "lastOrg", "lastServer", "lastIpTime",
                "privateDnsServer"}) {
            r.remove(key);
        }
        return r;
    }

    private static String describe(Exception e) {
        return e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
    }

    // ---- 38: the network log ----

    private static Bundle activity(Context context, Bundle args) {
        if (!NetActivity.supported()) {
            Bundle r = PlusCommands.ok();
            r.putBoolean("supported", false);
            r.putBoolean("on", false);
            return r;
        }
        Boolean fetch = bool(args, "fetch");
        int fresh = 0;
        if (fetch == null || fetch) {
            // From an automation app the command runs on the main thread: fetch in the background,
            // the new entries are there next time
            if (onMainThread()) NetActivity.collectAsync(context);
            else fresh = NetActivity.collect(context, 0);
        }
        int limit = args.getInt("limit", 100);
        Bundle r = NetActivity.state(context, Math.max(1, Math.min(limit, 1000)), args.getString("package"));
        r.putInt("newEntries", fresh);
        return r;
    }

    // ---- 39: Wi-Fi-only apps ----

    private static List<String> meteredDisabled(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return new ArrayList<>();
        try {
            List<String> l = Plus.dpm(context).getMeteredDataDisabledPackages(Plus.admin(context));
            return l == null ? new ArrayList<>() : new ArrayList<>(l);
        } catch (RuntimeException e) {
            DebugLog.e("Wi-Fi only: could not read the list", e);
            return new ArrayList<>();
        }
    }

    private static Bundle wifiOnly(Context context, List<String> packages) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            Bundle r = PlusCommands.error(context.getString(R.string.netx_needs_android, 9));
            r.putBoolean("supported", false);
            return r;
        }
        List<String> failed = new ArrayList<>();
        if (packages != null) {
            try {
                // The system removes what it cannot restrict from this list, so give it a copy
                List<String> result = Plus.dpm(context).setMeteredDataDisabledPackages(Plus.admin(context),
                        new ArrayList<>(new HashSet<>(packages)));
                if (result != null) failed.addAll(result);
            } catch (RuntimeException e) {
                DebugLog.e("Wi-Fi only: could not set the list", e);
                return PlusCommands.error(describe(e));
            }
        }
        Bundle r = PlusCommands.ok();
        r.putBoolean("supported", true);
        List<String> now = meteredDisabled(context);
        Collections.sort(now);
        r.putStringArray("packages", now.toArray(new String[0]));
        r.putStringArray("failed", failed.toArray(new String[0]));
        return r;
    }

    // ---- 40: apps allowed around the VPN's kill switch ----

    private static Bundle vpnExceptions(Context context, Bundle args) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Bundle r = PlusCommands.error(context.getString(R.string.netx_needs_android, 10));
            r.putBoolean("supported", false);
            return r;
        }
        String vpn;
        boolean lockdown;
        try {
            vpn = Plus.dpm(context).getAlwaysOnVpnPackage(Plus.admin(context));
            lockdown = vpn != null && Plus.dpm(context).isAlwaysOnVpnLockdownEnabled(Plus.admin(context));
        } catch (RuntimeException e) {
            return PlusCommands.error(describe(e));
        }
        boolean ours = context.getPackageName().equals(vpn);
        if (args.containsKey("packages") && (vpn == null || ours)) {
            // No VPN app holds the slot (none, or Shelter's own filter or block, which never uses
            // lockdown), so no app is allowed around one. Taking every exception away is then
            // already done: forget the saved choice too, so it is not offered again later.
            // Allowing apps, or lockdown, needs a VPN app.
            Boolean wantLockdown = bool(args, "lockdown");
            if (!list(args, "packages").isEmpty() || Boolean.TRUE.equals(wantLockdown)) {
                return PlusCommands.error(context.getString(ours ? R.string.netx_exc_shelter_vpn : R.string.netx_exc_no_vpn));
            }
            Plus.putSet(PREF_VPN_EXCEPTIONS, new HashSet<>());
        } else if (args.containsKey("packages")) {
            Boolean wantLockdown = bool(args, "lockdown");
            boolean lock = wantLockdown != null ? wantLockdown : lockdown;
            // Only apps that are installed here; the system refuses the whole list otherwise
            Set<String> chosen = new HashSet<>();
            for (String p : list(args, "packages")) {
                if (p.equals(vpn)) continue;
                try {
                    context.getPackageManager().getApplicationInfo(p, 0);
                    chosen.add(p);
                } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                    // Not in the work profile
                }
            }
            if (!lock && !chosen.isEmpty()) return PlusCommands.error(context.getString(R.string.netx_exc_needs_lockdown));
            try {
                Plus.dpm(context).setAlwaysOnVpnPackage(Plus.admin(context), vpn, lock, chosen);
            } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) {
                DebugLog.e("VPN exceptions: could not set them", e);
                return PlusCommands.error(describe(e));
            }
            Plus.putSet(PREF_VPN_EXCEPTIONS, chosen);
            lockdown = lock;
        }
        Bundle r = PlusCommands.ok();
        r.putBoolean("supported", true);
        r.putString("vpn", vpn == null ? "" : vpn);
        r.putString("vpnLabel", vpn == null ? "" : Plus.label(context, vpn));
        r.putBoolean("shelter", ours);
        r.putBoolean("lockdown", lockdown);
        Set<String> now = new HashSet<>();
        try {
            Set<String> l = Plus.dpm(context).getAlwaysOnVpnLockdownWhitelist(Plus.admin(context));
            if (l != null) now.addAll(l);
        } catch (RuntimeException e) {
            // Unknown
        }
        List<String> sorted = new ArrayList<>(now);
        Collections.sort(sorted);
        r.putStringArray("packages", sorted.toArray(new String[0]));
        // What the user chose last. Setting the VPN again keeps the exceptions in force
        // (ServiceCommands.setAlwaysOnVpn), but Android forgets them when lockdown goes off, and
        // apps that were frozen or not installed then drop out.
        List<String> saved = new ArrayList<>(Plus.getSet(PREF_VPN_EXCEPTIONS));
        Collections.sort(saved);
        r.putStringArray("saved", saved.toArray(new String[0]));
        // Of those, the ones not in force that could be allowed again now
        List<String> dropped = new ArrayList<>();
        if (vpn != null && !ours) {
            for (String p : saved) {
                if (now.contains(p) || p.equals(vpn)) continue;
                try {
                    // Frozen or not installed: Android would refuse it
                    context.getPackageManager().getApplicationInfo(p, 0);
                    dropped.add(p);
                } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                    // Not now
                }
            }
        }
        r.putStringArray("dropped", dropped.toArray(new String[0]));
        return r;
    }

    // ---- 41: encrypted DNS ----

    private static Bundle dns(Context context, Bundle args) {
        Boolean strict = bool(args, "strict");
        String id = args.getString("provider");
        Provider p = null;
        boolean off = false;
        if (id != null) {
            id = id.trim();
            off = id.isEmpty() || id.equalsIgnoreCase("off") || id.equalsIgnoreCase("network");
            if (!off) {
                p = provider(id);
                if (p == null) return PlusCommands.error("Unknown provider " + id + ". Known: " + providerIds());
            }
        }
        String now = Plus.store().getString(DnsFilter.PREF_DOH, "");
        String next = id == null ? now : off ? "" : p.id;
        Bundle refused = lowersDns(now, next, false, strict) ? kidsLocked(context, args) : null;
        if (refused != null) return refused;
        if (strict != null) Plus.store().setBoolean(DnsFilter.PREF_DOH_STRICT, strict);
        if (id != null) {
            Plus.store().setString(DnsFilter.PREF_DOH, off ? "" : p.id);
            Plus.store().setString(DnsFilter.PREF_DOH_URL, off ? "" : p.url);
            DnsFilter.resetDohStats();
        }
        return dnsState(context);
    }

    // Does the change take away a DNS that blocks adult sites? Going from a family provider (or a
    // custom address) to one that is not, to another custom address, from a custom address to
    // any provider (it may be a parent's own account, with stricter rules than a family
    // provider), or letting lookups fall back to the network's own DNS.
    private static boolean lowersDns(String now, String next, boolean otherCustom, Boolean strict) {
        if (!FAMILY_DNS.contains(now)) return false;
        if (!FAMILY_DNS.contains(next) || otherCustom) return true;
        if ("custom".equals(now) && !"custom".equals(next)) return true;
        return strict != null && !strict && Plus.store().getBoolean(DnsFilter.PREF_DOH_STRICT, false);
    }

    private static String providerIds() {
        StringBuilder b = new StringBuilder("off");
        for (Provider p : PROVIDERS) b.append(", ").append(p.id);
        return b.toString();
    }

    private static Bundle dnsCustom(Context context, Bundle args) {
        String url = args.getString("url");
        if (url == null || url.trim().isEmpty()) return PlusCommands.error("Missing argument: url");
        url = url.trim();
        try {
            URL u = new URL(url);
            if (!"https".equalsIgnoreCase(u.getProtocol()) || u.getHost() == null || u.getHost().isEmpty()) {
                return PlusCommands.error(context.getString(R.string.netx_dns_custom_bad));
            }
        } catch (java.net.MalformedURLException e) {
            return PlusCommands.error(context.getString(R.string.netx_dns_custom_bad));
        }
        Boolean strict = bool(args, "strict");
        // Another address than the one in use: it may not filter what the old one did
        String now = Plus.store().getString(DnsFilter.PREF_DOH, "");
        boolean other = !url.equals(DnsFilter.endpoint());
        Bundle refused = lowersDns(now, "custom", other, strict) ? kidsLocked(context, args) : null;
        if (refused != null) return refused;
        if (strict != null) Plus.store().setBoolean(DnsFilter.PREF_DOH_STRICT, strict);
        Plus.store().setString(DnsFilter.PREF_DOH, "custom");
        Plus.store().setString(DnsFilter.PREF_DOH_URL, url);
        DnsFilter.resetDohStats();
        return dnsState(context);
    }

    private static Bundle dnsState(Context context) {
        Bundle r = PlusCommands.ok();
        r.putString("provider", Plus.store().getString(DnsFilter.PREF_DOH, ""));
        // The address really asked (a known provider's current one)
        String url = DnsFilter.endpoint();
        r.putString("url", url);
        Provider p = provider(Plus.store().getString(DnsFilter.PREF_DOH, ""));
        r.putString("name", p != null ? p.name : url);
        r.putBoolean("strict", Plus.store().getBoolean(DnsFilter.PREF_DOH_STRICT, false));
        r.putBoolean("filterOn", Plus.store().getBoolean(DnsFilter.PREF_ON, false));
        r.putBoolean("filterRunning", DnsFilter.isRunning());
        String[] ids = new String[PROVIDERS.length], names = new String[PROVIDERS.length];
        for (int i = 0; i < PROVIDERS.length; i++) {
            ids[i] = PROVIDERS[i].id;
            names[i] = PROVIDERS[i].name;
        }
        r.putStringArray("providers", ids);
        r.putStringArray("providerNames", names);
        r.putAll(DnsFilter.dohStats());
        return r;
    }

    // ---- 42: filter lists ----

    private static Bundle lists(Context context, Bundle args) {
        Set<String> before = new HashSet<>(NetLists.chosen());
        Set<String> after = null;
        if (args.containsKey("lists")) {
            List<String> ids = list(args, "lists");
            for (String id : ids) {
                if (NetLists.find(id) == null) return PlusCommands.error("Unknown list " + id);
            }
            after = new HashSet<>(ids);
        }
        // One list on or off, without naming all the others
        String one = args.getString("list");
        Boolean on = bool(args, "on");
        if (one != null && on != null) {
            if (NetLists.find(one) == null) return PlusCommands.error("Unknown list " + one);
            if (after == null) after = new HashSet<>(before);
            if (on) after.add(one);
            else after.remove(one);
        }
        // Taking away a list that protects children
        if (after != null) {
            for (String id : KIDS_LISTS) {
                if (!before.contains(id) || after.contains(id)) continue;
                Bundle refused = kidsLocked(context, args);
                if (refused != null) return refused;
                break;
            }
        }
        Boolean auto = bool(args, "auto");
        if (auto != null) {
            Plus.store().setBoolean(NetLists.PREF_AUTO, auto);
            NetLists.schedule(context);
        }
        if (after != null) NetLists.setChosen(context, after);
        return NetLists.state(context);
    }

    private static boolean anyAdultList() {
        for (String id : NetLists.chosen()) if (ADULT_LISTS.contains(id)) return true;
        return false;
    }

    // ---- 43: SafeSearch ----

    private static Bundle safeSearch(Context context, Bundle args) {
        String mode = args.getString("mode");
        String yt = args.getString("youtube");
        if (mode != null && !Arrays.asList("off", "always", "kids").contains(mode)) {
            return PlusCommands.error("mode must be off, always or kids");
        }
        if (yt != null && !Arrays.asList("strict", "moderate", "off").contains(yt)) {
            return PlusCommands.error("youtube must be strict, moderate or off");
        }
        // Like leaving a kids mode: while one is on, only the owner may weaken this
        boolean lowering = ("off".equals(mode) && !"off".equals(Plus.store().getString(DnsFilter.PREF_SAFE, "off")))
                || (yt != null && rank(yt) < rank(Plus.store().getString(DnsFilter.PREF_SAFE_YT, "strict")));
        Bundle refused = lowering ? kidsLocked(context, args) : null;
        if (refused != null) return refused;
        if (mode != null) Plus.store().setString(DnsFilter.PREF_SAFE, mode);
        if (yt != null) Plus.store().setString(DnsFilter.PREF_SAFE_YT, yt);
        Bundle r = PlusCommands.ok();
        r.putString("mode", Plus.store().getString(DnsFilter.PREF_SAFE, "off"));
        r.putString("youtube", Plus.store().getString(DnsFilter.PREF_SAFE_YT, "strict"));
        boolean running = DnsFilter.isRunning();
        // Applies: always, or a kids mode is on. Active: applies and the filter is running (it
        // pauses while apps are cut off from the internet), so lookups are answered with it.
        boolean applies = DnsFilter.safeSearchActive();
        r.putBoolean("applies", applies);
        r.putBoolean("active", running && applies);
        r.putBoolean("filterOn", Plus.store().getBoolean(DnsFilter.PREF_ON, false));
        r.putBoolean("filterRunning", running);
        r.putBoolean("adultList", anyAdultList());
        return r;
    }

    private static int rank(String youtube) {
        return "strict".equals(youtube) ? 2 : "moderate".equals(youtube) ? 1 : 0;
    }

    // ---- 44: what apps see ----

    // The network as apps of this profile see it. Local only: nothing is sent anywhere.
    public static Bundle see(Context context, boolean work) {
        Bundle r = PlusCommands.ok();
        r.putString("side", work ? "work" : "personal");
        ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
        Network n = null;
        NetworkCapabilities caps = null;
        LinkProperties lp = null;
        try {
            n = cm.getActiveNetwork();
            caps = n == null ? null : cm.getNetworkCapabilities(n);
            lp = n == null ? null : cm.getLinkProperties(n);
            r.putBoolean("metered", cm.isActiveNetworkMetered());
        } catch (RuntimeException e) {
            DebugLog.e("What apps see: could not read the network", e);
        }
        r.putBoolean("online", caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET));
        r.putString("transport", transport(caps));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && caps != null) {
            r.putBoolean("roaming", !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING));
        }
        boolean vpn = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN);
        r.putBoolean("vpn", vpn);
        r.putString("vpnBy", vpn ? "other" : "");
        ArrayList<String> dns = new ArrayList<>();
        if (lp != null) {
            for (InetAddress a : lp.getDnsServers()) dns.add(a.getHostAddress());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                r.putBoolean("privateDns", lp.isPrivateDnsActive());
                r.putString("privateDnsServer", lp.getPrivateDnsServerName() == null ? "" : lp.getPrivateDnsServerName());
            }
        }
        r.putStringArray("dns", dns.toArray(new String[0]));
        String proxy = "";
        try {
            ProxyInfo p = cm.getDefaultProxy();
            if (p != null && p.getHost() != null) proxy = p.getHost() + ":" + p.getPort();
        } catch (RuntimeException e) {
            // None
        }
        r.putString("proxy", proxy);
        r.putStringArray("vpnInterfaces", vpnInterfaces().toArray(new String[0]));
        putLastIp(r);
        return r;
    }

    // Work profile: Shelter leaves itself out of its own VPN, so what it sees is corrected for that
    private static Bundle seeWork(Context context) {
        Bundle r = see(context, true);
        String always = "";
        boolean lockdown = false;
        try {
            String p = Plus.dpm(context).getAlwaysOnVpnPackage(Plus.admin(context));
            always = p == null ? "" : p;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && p != null) {
                lockdown = Plus.dpm(context).isAlwaysOnVpnLockdownEnabled(Plus.admin(context));
            }
        } catch (RuntimeException e) {
            // Unknown
        }
        r.putString("alwaysOn", always);
        r.putString("alwaysOnLabel", always.isEmpty() ? "" : Plus.label(context, always));
        r.putBoolean("lockdown", lockdown);
        boolean filter = DnsFilter.isRunning();
        r.putBoolean("filterRunning", filter);
        if (filter) {
            // Every work app's traffic belongs to Shelter's VPN (only lookups go through it), so
            // to work apps the network looks like a VPN, with Shelter's filter as DNS server.
            // "metered" and "transport" stay those of the real network: Android gives a VPN the
            // transports of the network underneath, and Shelter's VPN is not metered by itself
            // (BlockVpnService.notMetered; before Android 10 a VPN always was), so it is exactly
            // as metered as that network.
            r.putBoolean("vpn", true);
            r.putString("vpnBy", "shelter");
            r.putStringArray("networkDns", r.getStringArray("dns"));
            r.putStringArray("dns", new String[]{DnsFilter.DNS_IP});
            String doh = DnsFilter.endpoint();
            r.putString("upstream", doh.isEmpty() ? "" : doh);
        } else if (context.getPackageName().equals(always)
                && Plus.store().getInt(BlockVpnService.PREF_MODE, BlockVpnService.MODE_OFF) == BlockVpnService.MODE_ALL) {
            // The whole profile is cut off through Shelter's VPN
            r.putBoolean("vpn", true);
            r.putString("vpnBy", "shelter");
        } else if (r.getBoolean("vpn") && !always.isEmpty()) {
            r.putString("vpnBy", always);
        }
        r.putString("safeSearch", Plus.store().getString(DnsFilter.PREF_SAFE, "off"));
        r.putBoolean("safeSearchActive", filter && DnsFilter.safeSearchActive());
        return r;
    }

    private static String transport(NetworkCapabilities caps) {
        if (caps == null) return "none";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "wifi";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "mobile";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "ethernet";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) return "bluetooth";
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return "vpn";
        return "other";
    }

    // Network interfaces that look like a VPN. Every app on the phone, in either profile, can
    // list them: a VPN on the personal side shows up to work apps this way too.
    static List<String> vpnInterfaces() {
        List<String> out = new ArrayList<>();
        try {
            java.util.Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
            if (all == null) return out;
            for (NetworkInterface i : Collections.list(all)) {
                String name = i.getName();
                if (name == null) continue;
                boolean looksVpn = name.startsWith("tun") || name.startsWith("ppp") || name.startsWith("wg")
                        || name.startsWith("ipsec") || name.startsWith("tap") || name.startsWith("utun")
                        || name.startsWith("l2tp") || name.startsWith("pptp");
                try {
                    if (looksVpn && i.isUp()) out.add(name);
                } catch (java.net.SocketException e) {
                    // Gone in the meantime
                }
            }
        } catch (Exception e) {
            DebugLog.d("What apps see: could not list the network interfaces: " + e);
        }
        Collections.sort(out);
        return out;
    }

    private static void putLastIp(Bundle r) {
        JSONObject o = Plus.getObject(PREF_LAST_IP);
        r.putString("lastIp", o.optString("ip"));
        r.putString("lastCountry", o.optString("country"));
        r.putString("lastCity", o.optString("city"));
        r.putString("lastOrg", o.optString("org"));
        r.putString("lastServer", o.optString("server"));
        r.putLong("lastIpTime", o.optLong("time"));
    }

    // The public address, as a server on the internet sees this profile. Asks a server, so it
    // runs only when the user (or their automation) asks. Off the main thread it answers when
    // done (main.netPublicIp from an automation app: slowCommands). On the main thread (the work
    // side's plus.netPublicIp from an automation app) the answer comes later, as the event
    // "net_public_ip".
    private static Bundle publicIpCommand(Context context, boolean work) {
        if (!onMainThread()) return publicIp(context, work);
        Context app = context.getApplicationContext();
        new Thread(() -> {
            Bundle event = publicIp(app, work);
            if (work) Api.workEvent("net_public_ip", event);
            else Api.emit(app, "net_public_ip", event);
        }, "NetPublicIp").start();
        Bundle r = PlusCommands.ok();
        r.putBoolean("started", true);
        r.putString("side", work ? "work" : "personal");
        putLastIp(r);
        return r;
    }

    private static final String[] IP_SERVERS = {"https://ifconfig.co/json", "https://am.i.mullvad.net/json"};

    // Blocking: background threads only
    public static Bundle publicIp(Context context, boolean work) {
        String lastError = "";
        for (String server : IP_SERVERS) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(server).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setUseCaches(false);
                c.setRequestProperty("Accept", "application/json");
                c.setRequestProperty("User-Agent", "Shelter");
                if (c.getResponseCode() != 200) {
                    lastError = server + ": HTTP " + c.getResponseCode();
                    continue;
                }
                String body;
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[2048];
                    int k;
                    while ((k = in.read(buf)) > 0 && b.size() < 65536) b.write(buf, 0, k);
                    body = new String(b.toByteArray(), StandardCharsets.UTF_8);
                }
                JSONObject o = new JSONObject(body);
                JSONObject keep = new JSONObject();
                keep.put("ip", o.optString("ip"));
                keep.put("country", o.optString("country"));
                keep.put("city", o.optString("city"));
                keep.put("org", o.has("asn_org") ? o.optString("asn_org") : o.optString("organization"));
                keep.put("server", android.net.Uri.parse(server).getHost());
                keep.put("time", System.currentTimeMillis());
                Plus.putObject(PREF_LAST_IP, keep);
                Bundle r = PlusCommands.ok();
                r.putString("side", work ? "work" : "personal");
                r.putString("ip", keep.optString("ip"));
                r.putString("country", keep.optString("country"));
                r.putString("city", keep.optString("city"));
                r.putString("org", keep.optString("org"));
                r.putString("server", keep.optString("server"));
                return r;
            } catch (java.io.IOException | JSONException | RuntimeException e) {
                lastError = server + ": " + describe(e);
            } finally {
                if (c != null) c.disconnect();
            }
        }
        Bundle r = PlusCommands.error(context.getString(R.string.netx_see_ip_failed, lastError));
        r.putString("side", work ? "work" : "personal");
        return r;
    }
}
