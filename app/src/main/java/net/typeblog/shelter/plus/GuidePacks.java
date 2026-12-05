package net.typeblog.shelter.plus;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.Utility;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// Country packs (ideas 86-89): guided set-ups that put existing Shelter features together for
// the apps people in a country are asked to use: permissions refused, frozen after use, a VPN
// check, an inspection tile, and trip sets that switch on abroad. A pack never installs or
// removes anything; it works on the apps that are in the work profile.
public final class GuidePacks {
    private GuidePacks() {
    }

    // What a pack does with one of its apps
    public static final int MESSENGER = 0;  // refuse contacts and location; calls and notifications keep working
    public static final int SERVICE = 1;    // refuse most; frozen a few minutes after you leave it
    public static final int STORE = 2;      // refuse everything; frozen after use
    public static final int ID = 3;         // ID-card apps: camera kept (and NFC, which needs no permission)
    public static final int INERT = 4;      // present but inert: everything refused, quarantined, frozen
    public static final int TRAVEL = 5;     // trip apps: location kept, frozen when the trip ends

    // "Frozen after use" leaves time to fetch a code from another app without losing the login
    static final int FREEZE_AFTER_MINUTES = 5;

    public static final class App {
        public final String name;
        final String[] pkgs;    // known package names
        final String[] labels;  // names the app shows, in case the package name differs
        public final int role;
        // The name shown, translated (0: the brand name above, the same in every language)
        final int nameRes;

        App(String name, String[] pkgs, String[] labels, int role) {
            this(name, pkgs, labels, role, 0);
        }

        App(String name, String[] pkgs, String[] labels, int role, int nameRes) {
            this.name = name;
            this.pkgs = pkgs;
            this.labels = labels;
            this.role = role;
            this.nameRes = nameRes;
        }

        // The name to show in this language
        public String displayName(Context context) {
            return nameRes != 0 ? context.getString(nameRes) : name;
        }

        // The package to look for in an app store, or null if only the name is known
        public String firstPackage() {
            return pkgs.length == 0 ? null : pkgs[0];
        }
    }

    public static final class Pack {
        public final String id;
        public final int title, summary, text;
        public final App[] apps;
        final String[] domains;      // added to the filter's block list if the user wants
        public final boolean vpnCheck, nfcCheck;
        public final String trip;    // country code of a trip pack, or null
        public final int extraRole;  // the role of apps the user adds

        Pack(String id, int title, int summary, int text, App[] apps, String[] domains, boolean vpnCheck,
             boolean nfcCheck, String trip, int extraRole) {
            this.id = id;
            this.title = title;
            this.summary = summary;
            this.text = text;
            this.apps = apps;
            this.domains = domains;
            this.vpnCheck = vpnCheck;
            this.nfcCheck = nfcCheck;
            this.trip = trip;
            this.extraRole = extraRole;
        }

        public boolean hasDomains() {
            return domains.length > 0;
        }
    }

    private static String[] a(String... s) {
        return s;
    }

    private static final String[] NONE = new String[0];

    public static final Pack[] PACKS = {
            new Pack("ru", R.string.guide_pack_ru, R.string.guide_pack_ru_desc, R.string.guide_pack_ru_text, new App[]{
                    new App("MAX", a("ru.oneme.app"), a("MAX"), MESSENGER),
                    new App("Gosuslugi", a("ru.rostel"), a("Госуслуги", "Gosuslugi"), SERVICE),
                    new App("RuStore", a("ru.vk.store"), a("RuStore"), STORE)},
                    // Analytics services of VK's app kits (myTracker, APPTracer)
                    a("tracker-api.vk-analytics.ru", "tracker-api.my.com", "sdk-api.apptracer.ru"),
                    true, false, null, SERVICE),
            new Pack("cn", R.string.guide_pack_cn, R.string.guide_pack_cn_desc, R.string.guide_pack_cn_text, new App[]{
                    new App("WeChat", a("com.tencent.mm"), a("WeChat", "微信"), MESSENGER),
                    new App("Alipay", a("com.eg.android.AlipayGphone"), a("Alipay", "支付宝"), SERVICE),
                    new App("National Anti-Fraud Center", a("com.hicorenational.antifraud"),
                            a("国家反诈中心", "National Anti-Fraud Center"), INERT, R.string.guide_pack_cn_antifraud_app)},
                    NONE, false, false, null, SERVICE),
            new Pack("ir", R.string.guide_pack_ir, R.string.guide_pack_ir_desc, R.string.guide_pack_ir_text, new App[]{
                    new App("Eitaa", a("ir.eitaa.messenger"), a("Eitaa", "ایتا"), MESSENGER),
                    new App("Bale", a("ir.nasim"), a("Bale", "بله"), MESSENGER),
                    new App("Rubika", a("app.rbmain.a"), a("Rubika", "روبیکا"), SERVICE)},
                    NONE, true, false, null, SERVICE),
            new Pack("vn", R.string.guide_pack_vn, R.string.guide_pack_vn_desc, R.string.guide_pack_vn_text, new App[]{
                    new App("VNeID", NONE, a("VNeID"), ID)},
                    NONE, false, true, null, ID),
            new Pack("gulf", R.string.guide_pack_gulf, R.string.guide_pack_gulf_desc, R.string.guide_pack_gulf_text, new App[]{
                    new App("BOTIM", a("im.thebot.messenger"), a("BOTIM", "Botim"), MESSENGER),
                    new App("ToTok", a("ai.totok.chat"), a("ToTok"), MESSENGER),
                    new App("UAE PASS", a("ae.uaepass.mainapp"), a("UAE PASS"), SERVICE),
                    new App("Tawakkalna", a("sa.gov.nic.tawakkalna"), a("Tawakkalna", "توكلنا"), SERVICE),
                    new App("Absher", a("sa.gov.moi"), a("Absher", "أبشر"), SERVICE)},
                    NONE, false, false, null, SERVICE),
            new Pack("trip_cn", R.string.guide_pack_trip_cn, R.string.guide_pack_trip_cn_desc, R.string.guide_pack_trip_cn_text, new App[]{
                    new App("WeChat", a("com.tencent.mm"), a("WeChat", "微信"), TRAVEL),
                    new App("Alipay", a("com.eg.android.AlipayGphone"), a("Alipay", "支付宝"), TRAVEL),
                    new App("DiDi", a("com.sdu.didi.psnger", "com.didiglobal.passenger"), a("DiDi", "滴滴出行"), TRAVEL),
                    new App("Amap", a("com.autonavi.minimap"), a("Amap", "高德地图"), TRAVEL)},
                    NONE, false, false, "cn", TRAVEL),
            new Pack("trip", R.string.guide_pack_trip, R.string.guide_pack_trip_desc, R.string.guide_pack_trip_text, new App[0],
                    NONE, false, false, "", TRAVEL),
    };

    public static Pack find(String id) {
        if (id == null) return null;
        for (Pack p : PACKS) if (p.id.equals(id)) return p;
        return null;
    }

    // Permission groups (Quarantine.GROUPS) a role refuses
    static String[] refused(int role) {
        switch (role) {
            case MESSENGER:
                return a("contacts", "location", "phone", "calendar", "sensors", "activity", "nearby");
            case SERVICE:
                return a("contacts", "location", "phone", "calendar", "sensors", "activity", "nearby", "sms");
            case STORE:
                return a("contacts", "location", "phone", "calendar", "sensors", "activity", "nearby", "sms",
                        "camera", "microphone");
            case ID:
                return a("contacts", "location", "phone", "calendar", "sensors", "activity", "nearby", "sms",
                        "microphone");
            case INERT:
                return Quarantine.GROUPS.keySet().toArray(new String[0]);
            case TRAVEL:
                return a("contacts", "phone", "calendar", "sensors", "activity", "nearby", "sms");
            default:
                return NONE;
        }
    }

    static boolean freezesAfterUse(int role) {
        return role == SERVICE || role == STORE || role == ID;
    }

    // ---- finding the apps ----

    private static boolean installed(PackageManager pm, String pkg) {
        try {
            ApplicationInfo info = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return (info.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // The apps of one profile by the names they show. Reading every app's name is slow, so it is
    // done at most once per look at the packs, and only if an app is not found by its package.
    public static final class Lookup {
        private final Context context;
        private final boolean personal;
        private Map<String, String> byName;   // name in lower case -> package

        private Lookup(Context context, boolean personal) {
            this.context = context;
            this.personal = personal;
        }

        static Lookup work(Context context) {
            return new Lookup(context, false);
        }

        // Personal profile: the apps the user could clone into the work profile
        public static Lookup personal(Context context) {
            return new Lookup(context, true);
        }

        String find(String[] labels) {
            if (labels.length == 0) return null;
            if (byName == null) {
                byName = new HashMap<>();
                PackageManager pm = context.getPackageManager();
                List<ApplicationInfo> apps;
                try {
                    apps = personal ? personalCandidates(context) : Plus.userApps(context);
                } catch (RuntimeException e) {
                    DebugLog.e("Packs: could not list apps", e);
                    apps = Collections.emptyList();
                }
                for (ApplicationInfo info : apps) {
                    try {
                        String label = pm.getApplicationLabel(info).toString().trim().toLowerCase(Locale.ROOT);
                        // The first app with a name wins, as before
                        if (!byName.containsKey(label)) byName.put(label, info.packageName);
                    } catch (RuntimeException e) {
                        // No name: skip it
                    }
                }
            }
            for (String l : labels) {
                String pkg = byName.get(l.trim().toLowerCase(Locale.ROOT));
                if (pkg != null) return pkg;
            }
            return null;
        }
    }

    // The package of a pack app in this profile, or null. Known package names first; then the
    // name the app shows (apps get new package names, and some are only on local stores).
    public static String resolve(Context context, App app, Lookup lookup) {
        PackageManager pm = context.getPackageManager();
        for (String p : app.pkgs) if (installed(pm, p)) return p;
        if (app.labels.length == 0 || lookup == null) return null;
        return lookup.find(app.labels);
    }

    // Personal profile: the apps the user could open (the same list Shelter may see there)
    public static List<ApplicationInfo> personalCandidates(Context context) {
        List<ApplicationInfo> result = new ArrayList<>();
        PackageManager pm = context.getPackageManager();
        try {
            for (ApplicationInfo info : pm.getInstalledApplications(0)) {
                if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                        && (info.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) continue;
                result.add(info);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Packs: could not list personal apps", e);
        }
        return result;
    }

    private static String extraKey(String id) {
        return "plus_guide_extra_" + id;
    }

    // The packages of a pack in the work profile with their role: the pack's apps that are here,
    // then the apps the user added
    private static List<String[]> members(Context context, Pack pack, Lookup lookup) {
        List<String[]> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (App app : pack.apps) {
            String pkg = resolve(context, app, lookup);
            if (pkg != null && seen.add(pkg)) out.add(new String[]{pkg, String.valueOf(app.role)});
        }
        PackageManager pm = context.getPackageManager();
        for (String pkg : Plus.getSet(extraKey(pack.id))) {
            if (installed(pm, pkg) && seen.add(pkg)) out.add(new String[]{pkg, String.valueOf(pack.extraRole)});
        }
        return out;
    }

    // ---- commands ----

    // Every pack in one look: how many of its apps are in the work profile, and whether applied
    static Bundle list(Context context) {
        Bundle r = PlusCommands.ok();
        JSONObject applied = Plus.getObject(PREF_APPLIED);
        String[] ids = new String[PACKS.length];
        int[] found = new int[PACKS.length];
        boolean[] done = new boolean[PACKS.length];
        boolean[] trips = new boolean[PACKS.length];
        // One list of the profile's apps for every pack
        Lookup lookup = Lookup.work(context);
        for (int i = 0; i < PACKS.length; i++) {
            ids[i] = PACKS[i].id;
            found[i] = members(context, PACKS[i], lookup).size();
            done[i] = applied.has(PACKS[i].id);
            trips[i] = PACKS[i].trip != null && Plus.store().getBoolean(tripActiveKey(PACKS[i].id), false);
        }
        r.putStringArray("packs", ids);
        r.putIntArray("found", found);
        r.putBooleanArray("applied", done);
        r.putBooleanArray("tripActive", trips);
        r.putString("inspectApp", Plus.store().getString(PREF_INSPECT, ""));
        return r;
    }

    // One pack in detail
    static Bundle status(Context context, String id) {
        Pack pack = find(id);
        if (pack == null) return PlusCommands.error("Unknown pack " + id);
        DevicePolicyManager dpm = Plus.dpm(context);
        Lookup lookup = Lookup.work(context);
        int n = pack.apps.length;
        String[] pkgs = new String[n];
        int[] refused = new int[n], rules = new int[n];
        boolean[] frozen = new boolean[n];
        for (int i = 0; i < n; i++) {
            String pkg = resolve(context, pack.apps[i], lookup);
            pkgs[i] = pkg == null ? "" : pkg;
            // 0 would read as "freeze at once"
            rules[i] = FreezeAutomation.RULE_DEFAULT;
            if (pkg == null) continue;
            frozen[i] = Plus.isFrozen(context, pkg);
            refused[i] = countRefused(context, dpm, pkg, refused(pack.apps[i].role));
            rules[i] = FreezeAutomation.getRule(pkg);
        }
        Bundle r = PlusCommands.ok();
        r.putStringArray("packages", pkgs);
        r.putBooleanArray("frozen", frozen);
        r.putIntArray("refused", refused);
        r.putIntArray("freezeRules", rules);
        // Apps the user added
        List<String> extras = new ArrayList<>(Plus.getSet(extraKey(id)));
        Collections.sort(extras);
        ArrayList<String> extraLabels = new ArrayList<>();
        for (String p : extras) extraLabels.add(Plus.label(context, p));
        r.putStringArray("extras", extras.toArray(new String[0]));
        r.putStringArrayList("extraLabels", extraLabels);
        JSONObject applied = Plus.getObject(PREF_APPLIED).optJSONObject(id);
        r.putBoolean("applied", applied != null);
        r.putLong("appliedAt", applied == null ? 0 : applied.optLong("time"));
        r.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
        if (pack.vpnCheck) putVpn(context, r);
        if (pack.nfcCheck) putNfcAndCamera(context, r, pkgs);
        if (pack.trip != null) putTrip(context, pack, r);
        r.putString("inspectApp", Plus.store().getString(PREF_INSPECT, ""));
        return r;
    }

    private static int countRefused(Context context, DevicePolicyManager dpm, String pkg, String[] groups) {
        return deniedGroups(context, pkg, groups).size();
    }

    // The groups (of those given) in which the app asks for a permission that is refused now
    private static Set<String> deniedGroups(Context context, String pkg, String[] groups) {
        DevicePolicyManager dpm = Plus.dpm(context);
        Set<String> denied = new HashSet<>();
        Set<String> requested;
        try {
            String[] req = context.getPackageManager().getPackageInfo(pkg,
                    PackageManager.GET_PERMISSIONS | PackageManager.MATCH_UNINSTALLED_PACKAGES).requestedPermissions;
            requested = Plus.setOf(req);
        } catch (PackageManager.NameNotFoundException e) {
            return denied;
        }
        for (String g : groups) {
            String[] perms = Quarantine.GROUPS.get(g);
            if (perms == null) continue;
            for (String perm : perms) {
                if (!requested.contains(perm)) continue;
                try {
                    if (dpm.getPermissionGrantState(Plus.admin(context), pkg, perm)
                            == DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED) {
                        denied.add(g);
                        break;
                    }
                } catch (RuntimeException e) {
                    // Unknown on this phone
                }
            }
        }
        return denied;
    }

    // Is there a VPN in the work profile? State apps that refuse to run with one only see this
    // profile's network.
    private static void putVpn(Context context, Bundle r) {
        String alwaysOn = "";
        try {
            String pkg = Plus.dpm(context).getAlwaysOnVpnPackage(Plus.admin(context));
            if (pkg != null) alwaysOn = pkg;
        } catch (RuntimeException e) {
            // Unknown
        }
        r.putString("alwaysOnVpn", alwaysOn);
        r.putString("alwaysOnVpnLabel", alwaysOn.isEmpty() ? "" : Plus.label(context, alwaysOn));
        r.putBoolean("filterOn", Plus.store().getBoolean(DnsFilter.PREF_ON, false));
        // Shelter's own filter or block counts: apps that refuse a VPN see it as one
        r.putBoolean("vpnActive", net.typeblog.shelter.services.ServiceCommands.isVpnActive(context));
    }

    // ID-card apps read the chip over NFC and take a photo
    private static void putNfcAndCamera(Context context, Bundle r, String[] pkgs) {
        boolean hasNfc = false, nfcOn = false;
        try {
            android.nfc.NfcAdapter nfc = android.nfc.NfcAdapter.getDefaultAdapter(context);
            hasNfc = nfc != null;
            nfcOn = nfc != null && nfc.isEnabled();
        } catch (RuntimeException e) {
            // No NFC service in this profile
        }
        r.putBoolean("hasNfc", hasNfc);
        r.putBoolean("nfcOn", nfcOn);
        boolean cameraBlocked = false;
        try {
            cameraBlocked = Plus.dpm(context).getCameraDisabled(Plus.admin(context));
        } catch (RuntimeException e) {
            // Unknown
        }
        r.putBoolean("cameraBlocked", cameraBlocked);
        boolean cameraRefused = false;
        for (String pkg : pkgs) {
            if (pkg == null || pkg.isEmpty()) continue;
            try {
                if (Plus.dpm(context).getPermissionGrantState(Plus.admin(context), pkg, android.Manifest.permission.CAMERA)
                        == DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED) cameraRefused = true;
            } catch (RuntimeException e) {
                // Unknown
            }
        }
        r.putBoolean("cameraRefused", cameraRefused);
    }

    // ---- applying and undoing ----

    static final String PREF_APPLIED = "plus_guide_applied";   // pack -> what it changed

    private static String[] strings(JSONArray a) {
        if (a == null) return NONE;
        String[] s = new String[a.length()];
        for (int i = 0; i < s.length; i++) s[i] = a.optString(i);
        return s;
    }

    // The permission groups the applied packs refuse for an app. Quarantine counts these as
    // refused by a rule (Quarantine.deniedGroupsFor), so that its own switches never hand them
    // back while the pack is applied.
    static Set<String> refusedByPacks(String pkg) {
        Set<String> out = new HashSet<>();
        JSONObject all = Plus.getObject(PREF_APPLIED);
        for (Iterator<String> it = all.keys(); it.hasNext(); ) {
            JSONObject record = all.optJSONObject(it.next());
            JSONObject apps = record == null ? null : record.optJSONObject("apps");
            JSONObject rec = apps == null ? null : apps.optJSONObject(pkg);
            if (rec == null) continue;
            JSONArray refuse = rec.has("refuse") ? rec.optJSONArray("refuse") : rec.optJSONArray("groups");
            out.addAll(Arrays.asList(strings(refuse)));
        }
        return out;
    }

    static Bundle apply(Context context, String id, boolean refuse, boolean freeze, boolean trackers) {
        Pack pack = find(id);
        if (pack == null) return PlusCommands.error("Unknown pack " + id);
        List<String[]> members = members(context, pack, Lookup.work(context));
        JSONObject all = Plus.getObject(PREF_APPLIED);
        JSONObject record = all.optJSONObject(id);
        if (record == null) record = new JSONObject();
        JSONObject apps = record.optJSONObject("apps");
        if (apps == null) apps = new JSONObject();
        ArrayList<String> done = new ArrayList<>();
        // Quarantined once the pack is saved, so that Quarantine already knows its refusals
        List<String> toQuarantine = new ArrayList<>();
        boolean tripActive = pack.trip != null && Plus.store().getBoolean(tripActiveKey(id), false);
        try {
            for (String[] m : members) {
                String pkg = m[0];
                int role = Integer.parseInt(m[1]);
                JSONObject rec = apps.optJSONObject(pkg);
                if (rec == null) rec = new JSONObject();
                if (!rec.has("kept")) {
                    // Refusals the app had before the pack that no rule holds: the user's own,
                    // and those strict start made when the app was new. "Undo" runs
                    // Quarantine.enforce, which hands back what no rule holds, so it refuses
                    // these again afterwards. Noted once, before the pack refuses anything.
                    Set<String> kept = deniedGroups(context, pkg, Quarantine.GROUPS.keySet().toArray(new String[0]));
                    // Held by a rule (quarantine, profile-wide switches, another pack): that rule keeps them
                    kept.removeAll(Quarantine.deniedGroupsFor(pkg));
                    rec.put("kept", new JSONArray(kept));
                }
                if (refuse) {
                    String[] groups = refused(role);
                    // Only what the pack takes is given back by "undo": a group refused before
                    // (by the user or another rule) stays refused
                    Set<String> before = deniedGroups(context, pkg, groups);
                    Quarantine.setGroups(context, pkg, groups, true);
                    Set<String> taken = new HashSet<>(Arrays.asList(groups));
                    taken.removeAll(before);
                    JSONArray had = rec.optJSONArray("groups");
                    if (had != null) for (int i = 0; i < had.length(); i++) taken.add(had.optString(i));
                    rec.put("groups", new JSONArray(taken));
                    // Everything the pack keeps refused while it is applied (refusedByPacks)
                    rec.put("refuse", new JSONArray(Arrays.asList(groups)));
                }
                if (freeze && freezesAfterUse(role)) {
                    // Remember the rule it had, once, so that "undo" can bring it back
                    if (!rec.has("rule")) rec.put("rule", FreezeAutomation.getRule(pkg));
                    FreezeAutomation.setRule(context, pkg, FREEZE_AFTER_MINUTES);
                }
                if (role == INERT) {
                    if (!Plus.getSet(Quarantine.PREF_QUARANTINE).contains(pkg)) {
                        toQuarantine.add(pkg);
                        rec.put("quarantine", true);
                    }
                    Plus.setFrozen(context, Collections.singletonList(pkg), true);
                    // The inspection tile shows this app when someone asks to see it
                    if (Plus.store().getString(PREF_INSPECT, "").isEmpty()) {
                        Plus.store().setString(PREF_INSPECT, pkg);
                        record.put("inspect", pkg);
                    }
                }
                if (role == TRAVEL && !tripActive) {
                    // Trip apps sleep until the trip starts
                    Plus.setFrozen(context, Collections.singletonList(pkg), true);
                }
                apps.put(pkg, rec);
                done.add(pkg);
            }
            record.put("apps", apps);
            if (trackers && pack.hasDomains()) {
                Set<String> block = Plus.getSet(DnsFilter.PREF_BLOCK);
                JSONArray added = record.optJSONArray("domains");
                if (added == null) added = new JSONArray();
                for (String d : pack.domains) {
                    if (block.add(d)) added.put(d);
                }
                Plus.putSet(DnsFilter.PREF_BLOCK, block);
                record.put("domains", added);
            }
            record.put("time", System.currentTimeMillis());
            all.put(id, record);
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }
        Plus.putObject(PREF_APPLIED, all);
        for (String pkg : toQuarantine) Quarantine.setQuarantined(context, pkg, true);
        Watch.sync(context);
        DebugLog.d("Packs: applied " + id + " to " + done);
        Bundle event = new Bundle();
        event.putString("pack", id);
        event.putStringArray("packages", done.toArray(new String[0]));
        Api.workEvent("guide_pack_applied", event);
        Bundle r = PlusCommands.ok();
        r.putStringArrayList("applied", done);
        r.putInt("count", done.size());
        r.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
        return r;
    }

    // Give back what the pack took: permissions back to the apps' own asking, the freeze rules
    // they had, out of quarantine, the domains it added
    static Bundle undo(Context context, String id) {
        if (find(id) == null) return PlusCommands.error("Unknown pack " + id);
        JSONObject all = Plus.getObject(PREF_APPLIED);
        JSONObject record = all.optJSONObject(id);
        if (record == null) return PlusCommands.error("This pack was not applied");
        JSONObject apps = record.optJSONObject("apps");
        ArrayList<String> undone = new ArrayList<>();
        PackageManager pm = context.getPackageManager();
        // Forget the pack first: Quarantine keeps refusing what an applied pack refuses
        all.remove(id);
        Plus.putObject(PREF_APPLIED, all);
        if (apps != null) {
            for (Iterator<String> it = apps.keys(); it.hasNext(); ) {
                String pkg = it.next();
                JSONObject rec = apps.optJSONObject(pkg);
                if (rec == null || !installed(pm, pkg)) continue;
                // The user's own refusals from before the pack that are still in place
                Set<String> kept = deniedGroups(context, pkg, strings(rec.optJSONArray("kept")));
                Quarantine.setGroups(context, pkg, strings(rec.optJSONArray("groups")), false);
                if (rec.optBoolean("quarantine")) Quarantine.setQuarantined(context, pkg, false);
                if (rec.has("rule")) FreezeAutomation.setRule(context, pkg, rec.optInt("rule", FreezeAutomation.RULE_DEFAULT));
                // Rules set elsewhere (quarantine, profile-wide switches, other packs) still apply
                Quarantine.enforce(context, pkg);
                if (!kept.isEmpty()) {
                    // Quarantine may have handed them back with its own: refuse them again, as
                    // the user's and not a rule's, so that no rule hands them back later
                    Quarantine.setGroups(context, pkg, Plus.toArray(kept), true);
                    Set<String> touched = Plus.getSet("plus_touched_" + pkg);
                    if (touched.removeAll(kept)) Plus.putSet("plus_touched_" + pkg, touched);
                }
                undone.add(pkg);
            }
        }
        JSONArray domains = record.optJSONArray("domains");
        if (domains != null && domains.length() > 0) {
            Set<String> block = Plus.getSet(DnsFilter.PREF_BLOCK);
            for (int i = 0; i < domains.length(); i++) block.remove(domains.optString(i));
            Plus.putSet(DnsFilter.PREF_BLOCK, block);
        }
        // The inspection tile's app, if this pack chose it
        String inspect = record.optString("inspect", "");
        if (!inspect.isEmpty() && inspect.equals(Plus.store().getString(PREF_INSPECT, ""))) {
            Plus.store().setString(PREF_INSPECT, "");
        }
        Watch.sync(context);
        Bundle r = PlusCommands.ok();
        r.putStringArrayList("undone", undone);
        r.putInt("count", undone.size());
        return r;
    }

    // Add an app to a pack, or take it out again
    static Bundle setExtra(Context context, String id, String pkg, boolean on) {
        Pack pack = find(id);
        if (pack == null) return PlusCommands.error("Unknown pack " + id);
        if (on && !installed(context.getPackageManager(), pkg)) return PlusCommands.error("Not in the work profile: " + pkg);
        Set<String> set = Plus.getSet(extraKey(id));
        if (on) set.add(pkg);
        else set.remove(pkg);
        Plus.putSet(extraKey(id), set);
        return PlusCommands.ok();
    }

    // ---- the inspection tile (idea 87) ----

    static final String PREF_INSPECT = "plus_guide_inspect_app";

    static Bundle setInspectApp(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            Plus.store().setString(PREF_INSPECT, "");
            return PlusCommands.ok();
        }
        if (!installed(context.getPackageManager(), pkg)) return PlusCommands.error("Not in the work profile: " + pkg);
        Plus.store().setString(PREF_INSPECT, pkg);
        Bundle r = PlusCommands.ok();
        r.putString("label", Plus.label(context, pkg));
        return r;
    }

    // Unfreeze the app for a few minutes and, from a screen, open it. It is frozen again by
    // Shelter's timer afterwards, whatever happens in between.
    static Bundle inspect(Context context, String pkg, int minutes) {
        if (pkg == null || pkg.isEmpty()) pkg = Plus.store().getString(PREF_INSPECT, "");
        if (pkg.isEmpty() || !installed(context.getPackageManager(), pkg)) {
            // From the tile there is nobody else to tell
            if (context instanceof android.app.Activity) {
                android.widget.Toast.makeText(context, R.string.guide_inspect_none, android.widget.Toast.LENGTH_LONG).show();
            }
            return PlusCommands.error(pkg.isEmpty() ? context.getString(R.string.guide_inspect_none)
                    : "Not in the work profile: " + pkg);
        }
        if (minutes <= 0) minutes = 10;
        if (minutes > 120) minutes = 120;
        FreezeAutomation.timedUnfreeze(context, pkg, minutes);
        boolean opened = false;
        if (context instanceof android.app.Activity) {
            android.content.Intent launch = context.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                try {
                    context.startActivity(launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                    opened = true;
                } catch (RuntimeException e) {
                    DebugLog.e("Inspection: could not open " + pkg, e);
                }
            }
        }
        Bundle event = new Bundle();
        event.putString("package", pkg);
        event.putInt("minutes", minutes);
        Api.workEvent("guide_inspect", event);
        Bundle r = PlusCommands.ok();
        r.putString("package", pkg);
        r.putInt("minutes", minutes);
        r.putBoolean("opened", opened);
        return r;
    }

    // ---- trips (idea 88): apps that wake abroad and sleep at home ----

    static final String ACTION_TRIP = "net.typeblog.shelter.plus.GUIDE.TRIP";
    private static final long TRIP_CHECK_EVERY = 3 * 3600_000L;
    // After a restart, an update or a change of the clock or time zone (FeatGuide.onReschedule)
    static final long TRIP_CHECK_SOON = 60_000L;

    static String tripActiveKey(String id) {
        return "guide_trip_active_" + id;
    }

    private static String tripAutoKey(String id) {
        return "plus_guide_trip_auto_" + id;
    }

    private static String tripCountryKey(String id) {
        return "plus_guide_trip_country_" + id;
    }

    private static final String PREF_HOME = "plus_guide_home_country";

    static String networkCountry(Context context) {
        try {
            android.telephony.TelephonyManager tm = context.getSystemService(android.telephony.TelephonyManager.class);
            String c = tm == null ? null : tm.getNetworkCountryIso();
            return c == null ? "" : c.toLowerCase(Locale.ROOT);
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static String tripCountry(Pack pack) {
        String c = Plus.store().getString(tripCountryKey(pack.id), "");
        return c.isEmpty() ? pack.trip : c;
    }

    private static void putTrip(Context context, Pack pack, Bundle r) {
        r.putBoolean("tripActive", Plus.store().getBoolean(tripActiveKey(pack.id), false));
        r.putBoolean("tripAuto", Plus.store().getBoolean(tripAutoKey(pack.id), false));
        r.putString("tripCountry", tripCountry(pack));
        r.putString("homeCountry", Plus.store().getString(PREF_HOME, ""));
        r.putString("networkCountry", networkCountry(context));
    }

    // Switched by the user (or an automation app): the automatic switching leaves the trip alone
    // until the phone is in another country
    private static String manualKey(String id) {
        return "guide_trip_manual_" + id;
    }

    static Bundle tripByUser(Context context, String id, boolean start) {
        Bundle r = trip(context, id, start);
        if (r.getBoolean("ok")) Plus.store().setString(manualKey(id), networkCountry(context));
        return r;
    }

    static Bundle trip(Context context, String id, boolean start) {
        Pack pack = find(id);
        if (pack == null || pack.trip == null) return PlusCommands.error("Not a trip pack: " + id);
        List<String> pkgs = new ArrayList<>();
        for (String[] m : members(context, pack, Lookup.work(context))) pkgs.add(m[0]);
        List<String> changed = Plus.setFrozen(context, pkgs, !start);
        Plus.store().setBoolean(tripActiveKey(id), start);
        Bundle event = new Bundle();
        event.putString("pack", id);
        event.putString("state", start ? "started" : "ended");
        event.putStringArray("packages", pkgs.toArray(new String[0]));
        Api.workEvent("guide_trip", event);
        Bundle r = PlusCommands.ok();
        r.putInt("count", changed.size());
        r.putStringArray("packages", pkgs.toArray(new String[0]));
        return r;
    }

    static Bundle tripAuto(Context context, String id, boolean on, String country, String home) {
        Pack pack = find(id);
        if (pack == null || pack.trip == null) return PlusCommands.error("Not a trip pack: " + id);
        // Check everything before changing anything: a refused command changes nothing
        String c = country == null ? "" : country.trim().toLowerCase(Locale.ROOT);
        String h = home == null ? "" : home.trim().toLowerCase(Locale.ROOT);
        if (!c.isEmpty() && !c.matches("[a-z]{2}")) return PlusCommands.error("country must be a two-letter code such as cn");
        if (!h.isEmpty() && !h.matches("[a-z]{2}")) return PlusCommands.error("home must be a two-letter code");
        if (on && c.isEmpty() && tripCountry(pack).isEmpty()) {
            return PlusCommands.error("Choose the country of the trip first (argument country)");
        }
        // The same country for both would start and end the trip at every look
        String newCountry = c.isEmpty() ? tripCountry(pack) : c;
        String newHome = h.isEmpty() ? Plus.store().getString(PREF_HOME, "") : h;
        if ((on || !c.isEmpty() || !h.isEmpty()) && !newHome.isEmpty() && newHome.equals(newCountry)) {
            return PlusCommands.error("home and the trip country must be different");
        }
        if (!c.isEmpty()) Plus.store().setString(tripCountryKey(id), c);
        if (!h.isEmpty()) {
            Plus.store().setString(PREF_HOME, h);
        } else if (on && Plus.store().getString(PREF_HOME, "").isEmpty()) {
            // Home is where the phone is when this is switched on (unless that is the trip country)
            String here = networkCountry(context);
            if (!here.isEmpty() && !here.equals(tripCountry(pack))) Plus.store().setString(PREF_HOME, here);
        }
        boolean wasOn = Plus.store().getBoolean(tripAutoKey(id), false);
        Plus.store().setBoolean(tripAutoKey(id), on);
        // Switching it on means: decide by the country from now on. A new country or home while
        // it is on keeps a trip the user switched by hand, and waits for the next regular check.
        boolean switchedOn = on && !wasOn;
        if (switchedOn) Plus.store().remove(manualKey(id));
        scheduleTrips(context);
        if (switchedOn) checkTrips(context);
        Bundle r = PlusCommands.ok();
        putTrip(context, pack, r);
        return r;
    }

    static boolean anyTripAuto() {
        for (Pack p : PACKS) if (p.trip != null && Plus.store().getBoolean(tripAutoKey(p.id), false)) return true;
        return false;
    }

    static void scheduleTrips(Context context) {
        scheduleTrips(context, TRIP_CHECK_EVERY);
    }

    // The next look in "delay" milliseconds (replaces the one planned)
    static void scheduleTrips(Context context, long delay) {
        PendingIntent pi = Plus.alarmIntent(context, ACTION_TRIP, null, 0);
        AlarmManager am = context.getSystemService(AlarmManager.class);
        if (am == null) return;
        am.cancel(pi);
        // A few hours late does not matter; no exact alarm needed
        if (anyTripAuto()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + delay, pi);
    }

    // Where is the phone? Start a trip in its country, end it back home.
    static void checkTrips(Context context) {
        String here = networkCountry(context);
        if (here.isEmpty()) return;  // no signal, flight mode: decide later
        String home = Plus.store().getString(PREF_HOME, "");
        for (Pack pack : PACKS) {
            if (pack.trip == null || !Plus.store().getBoolean(tripAutoKey(pack.id), false)) continue;
            // Switched by hand in this country: leave it as the user wants it
            String manual = Plus.store().getString(manualKey(pack.id), "");
            if (!manual.isEmpty()) {
                if (manual.equals(here)) continue;
                Plus.store().remove(manualKey(pack.id));
            }
            boolean active = Plus.store().getBoolean(tripActiveKey(pack.id), false);
            String country = tripCountry(pack);
            if (!active && here.equals(country)) {
                trip(context, pack.id, true);
                PlusNotify.post(context, ID_TRIP + Math.abs(pack.id.hashCode() % 64),
                        context.getString(R.string.guide_trip_started_title, context.getString(pack.title)),
                        context.getString(R.string.guide_trip_started_desc), null);
            } else if (active && !home.isEmpty() && here.equals(home)) {
                trip(context, pack.id, false);
                PlusNotify.post(context, ID_TRIP + Math.abs(pack.id.hashCode() % 64),
                        context.getString(R.string.guide_trip_ended_title, context.getString(pack.title)),
                        context.getString(R.string.guide_trip_ended_desc), null);
            }
        }
    }

    static final int ID_TRIP = 0x5e6140;
}
