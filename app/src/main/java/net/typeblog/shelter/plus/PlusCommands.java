package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// The commands of the Shelter Plus features, reached through IShelterService.call() like the
// ones in ServiceCommands (which hands everything it does not know over to this class).
public final class PlusCommands {
    private PlusCommands() {
    }

    public static final String GET_SUMMARY = "plus.summary";
    public static final String LIST_APPS = "plus.listApps";
    public static final String SET_BOOL = "plus.setBool";
    public static final String STATS = "plus.stats";
    public static final String EXPORT = "plus.export";          // -> json (string)
    public static final String INSTALLED = "plus.installed";    // packages -> those installed here (system apps too)
    public static final String IMPORT = "plus.import";          // json (string) -> count

    public static final String MODES_LIST = "plus.modes";
    public static final String MODE_PUT = "plus.modePut";
    public static final String MODE_DELETE = "plus.modeDelete";
    public static final String MODE_APPLY = "plus.modeApply";

    public static final String Q_GET = "plus.quarantine";
    public static final String Q_SET = "plus.quarantineSet";
    public static final String Q_SET_IN = "plus.quarantineSetIn";      // args: list (fgNet|incognito|friction), package, on
    public static final String Q_GROUP = "plus.deniedGroup";
    public static final String Q_APP_GROUP = "plus.appGroup";          // one app, one group, deny or give back
    public static final String Q_OVERVIEW = "plus.permissionOverview";
    public static final String Q_DISPOSABLE = "plus.disposable";

    public static final String F_GET = "plus.focus";
    public static final String F_LIMIT = "plus.limit";
    public static final String F_START = "plus.focusStart";
    public static final String F_END = "plus.focusEnd";
    public static final String F_BEDTIME_SKIP = "plus.bedtimeSkip";
    public static final String F_UNUSED = "plus.unused";
    public static final String F_USAGE = "plus.usage";
    public static final String F_CALENDAR = "plus.calendarMode";

    public static final String T_SCAN = "plus.trackers";
    public static final String T_SCAN_ONE = "plus.trackersOne";

    public static final String N_GET = "plus.notifications";
    public static final String N_SET = "plus.notificationsSet";        // key (relay|history), value
    public static final String N_MUTE = "plus.mute";
    public static final String N_CLEAR = "plus.notificationsClear";
    public static final String N_COUNTS = "plus.notificationCounts";

    public static final String D_HANDLERS = "plus.handlers";
    public static final String D_SET = "plus.setDefault";

    public static final String NET_DNS = "plus.dnsFilter";          // on
    public static final String NET_LOG = "plus.dnsLog";
    public static final String NET_RULE = "plus.dnsRule";           // domain, rule (allow|block|clear)
    public static final String NET_SCHEDULE = "plus.netSchedule";   // packages, from, to (minutes); get if none
    public static final String NET_CHECK = "plus.vpnCheck";
    public static final String NET_LOCKDOWN = "plus.vpnLockdown";   // on

    public static final String R_LIST = "plus.rules";
    public static final String R_PUT = "plus.rulePut";
    public static final String R_DELETE = "plus.ruleDelete";

    // Switches the pages may set with SET_BOOL
    private static final Set<String> BOOLS = new HashSet<>(Arrays.asList(
            Shake.PREF, Undo.PREF_ENABLED, Focus.PREF_WEEKLY, Quarantine.PREF_STRICT,
            // Read by the share entry inside the work profile, for photos sent out of it
            net.typeblog.shelter.ui.QuarantinePage.PREF_STRIP_LOCATION));

    public static Bundle ok() {
        Bundle bundle = new Bundle();
        bundle.putBoolean("ok", true);
        return bundle;
    }

    public static Bundle error(String message) {
        Bundle bundle = new Bundle();
        bundle.putBoolean("ok", false);
        bundle.putString("error", message);
        return bundle;
    }

    // Commands that only make sense inside the work profile. Returns null for unknown ones.
    public static Bundle handleWork(Context context, String method, Bundle args) {
        switch (method) {
            case INSTALLED: {
                java.util.ArrayList<String> here = new java.util.ArrayList<>();
                String[] asked = args.getStringArray("packages");
                if (asked != null) {
                    for (String p : asked) {
                        try {
                            context.getPackageManager().getApplicationInfo(p, 0);
                            here.add(p);
                        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                            // Not in the work profile
                        }
                    }
                }
                Bundle r = ok();
                r.putStringArray("packages", here.toArray(new String[0]));
                return r;
            }
            case EXPORT:
                try {
                    // Shelter's own backup screens get everything; other apps get the settings
                    // without the private ones (see SettingsBackup.exportPlusWork)
                    Bundle r = ok();
                    r.putString("json", net.typeblog.shelter.util.SettingsBackup.exportPlusWork(
                            args.getBoolean("fromUi", false)).toString());
                    return r;
                } catch (org.json.JSONException e) {
                    return error(e.toString());
                }
            case IMPORT:
                // Could replace the kids mode itself, its rules and the filter's settings
                Bundle importRefused = kidsLocked(context, args, R.string.modes_kids_locked_change);
                if (importRefused != null) return importRefused;
                try {
                    int count = net.typeblog.shelter.util.SettingsBackup.importPlusWork(
                            new org.json.JSONObject(args.getString("json", "{}")));
                    // Bring alarms, the watcher and the VPN in line with what was restored, and
                    // let the groups put their policies in place (lists of apps, for one)
                    PlusReceiver.rescheduleAll(context);
                    Watch.sync(context);
                    Features.onPoliciesEnforced(context);
                    Bundle r = ok();
                    r.putInt("count", count);
                    return r;
                } catch (org.json.JSONException e) {
                    return error(e.toString());
                }
            case GET_SUMMARY:
                return summary(context);
            case LIST_APPS:
                return listApps(context);
            case SET_BOOL: {
                String key = args.getString("key");
                if (!BOOLS.contains(key)) return error("Unknown switch " + key);
                Plus.store().setBoolean(key, args.getBoolean("value"));
                if (Focus.PREF_WEEKLY.equals(key)) Focus.scheduleWeekly(context);
                if (Quarantine.PREF_STRICT.equals(key) && args.getBoolean("value")) {
                    // Apps already there are not "new"
                    Set<String> seen = new HashSet<>();
                    for (ApplicationInfo info : Plus.userApps(context)) seen.add(info.packageName);
                    Plus.putSet(Quarantine.PREF_SEEN, seen);
                }
                Watch.sync(context);
                return ok();
            }
            case STATS: {
                Bundle result = ok();
                result.putBundle("stats", Stats.all());
                return result;
            }

            case MODES_LIST:
                return Modes.list();
            case MODE_PUT:
            case MODE_DELETE: {
                // While a kids mode is on, only the owner may change or delete modes: taking the
                // kids mark off, deleting the kids mode, giving it more apps, or giving another
                // mode a time of day would all end the kids mode without the owner
                Bundle refused = kidsLocked(context, args, R.string.modes_kids_locked_change);
                if (refused != null) return refused;
                return MODE_PUT.equals(method) ? Modes.put(context, args)
                        : Modes.delete(context, args.getString("id", ""));
            }
            case MODE_APPLY: {
                // By name (links, automation apps) or by id (Shelter's own pages)
                String id = args.getString("id", "");
                String name = args.getString("name");
                if (name != null) {
                    id = "";
                    for (Modes.Mode m : Modes.all()) if (m.name.equalsIgnoreCase(name)) id = m.id;
                    if (!name.isEmpty() && id.isEmpty()) return error("No mode called " + name);
                }
                // Only the owner (who unlocked the phone in Shelter) may leave a kids mode; a
                // tile, widget, link or automation app cannot
                Modes.Mode current = Modes.find(Modes.current());
                if (current != null && current.kids && !current.id.equals(id) && !args.getBoolean("owner", false)) {
                    Bundle refused = error(context.getString(net.typeblog.shelter.R.string.modes_kids_locked));
                    refused.putBoolean("kidsLocked", true);
                    return refused;
                }
                return Modes.apply(context, id, args.getBoolean("automation", false), !args.getBoolean("fromUi", false));
            }

            case Q_GET:
                return Quarantine.get(context);
            case Q_SET:
                return Quarantine.setQuarantined(context, args.getString("package"), args.getBoolean("on"));
            case Q_SET_IN: {
                String list = args.getString("list");
                String pref = "fgNet".equals(list) ? Quarantine.PREF_FG_NET
                        : "incognito".equals(list) ? Quarantine.PREF_INCOGNITO
                        : "friction".equals(list) ? Focus.PREF_FRICTION : null;
                if (pref == null) return error("Unknown list " + list);
                return Quarantine.setInSet(context, pref, args.getString("package"), args.getBoolean("on"));
            }
            case Q_GROUP: {
                Bundle r = Quarantine.setDeniedGroup(context, args.getString("group"), args.getBoolean("denied"));
                // New apps are handled by the watcher while any profile-wide switch is on
                Watch.sync(context);
                return r;
            }
            case Q_APP_GROUP: {
                String pkg = args.getString("package");
                String group = args.getString("group");
                if (pkg == null || !Quarantine.GROUPS.containsKey(group)) return error("Invalid arguments");
                Quarantine.setGroups(context, pkg, new String[]{group}, args.getBoolean("deny"));
                return ok();
            }
            case Q_OVERVIEW:
                return Quarantine.overview(context);
            case Q_DISPOSABLE:
                return Quarantine.setDisposable(context, args.getString("package"), args.getLong("expiry"));

            case F_GET:
                return Focus.get(context);
            case F_LIMIT:
                return Focus.setLimit(context, args.getString("package"), args.getInt("minutes"));
            case F_START:
                return Focus.startSession(context, args.getInt("minutes"), args.getStringArray("packages"));
            case F_END:
                return Focus.endSession(context, false);
            case F_BEDTIME_SKIP: {
                if (!args.getBoolean("skip")) {
                    Plus.store().remove(Focus.S_BEDTIME_SKIP_AT);
                    return ok();
                }
                long next = FreezeAutomation.nextScheduledFreeze();
                if (next < 0) return error("No bedtime is set");
                // Tonight's freeze has run already (it is after bedtime): skipping would skip
                // tomorrow's
                if (next - System.currentTimeMillis() > 12 * 60 * 60 * 1000L) {
                    return error("Tonight's bedtime freeze has already run");
                }
                Plus.store().setLong(Focus.S_BEDTIME_SKIP_AT, next);
                return ok();
            }
            case F_UNUSED:
                return Focus.unused(context, args.getInt("days", 30));
            case F_USAGE:
                return Focus.usage(context, args.getInt("days", 1));
            case F_CALENDAR: {
                // The calendar switches modes by itself: in a kids mode, only the owner may set it
                Bundle refused = kidsLocked(context, args, R.string.modes_kids_locked_change);
                if (refused != null) return refused;
                return Focus.setCalendarMode(context, args.getString("mode"));
            }

            case T_SCAN:
                return Trackers.scanAll(context);
            case T_SCAN_ONE: {
                Bundle result = ok();
                result.putStringArrayList("trackers", Trackers.scanPackage(context, args.getString("package")));
                return result;
            }

            case N_GET: {
                Bundle result = ok();
                result.putBoolean("relay", Plus.store().getBoolean(WorkNotificationService.PREF_RELAY, false));
                result.putBoolean("history", Plus.store().getBoolean(WorkNotificationService.PREF_HISTORY_ON, true));
                result.putStringArray("muted", Plus.toArray(Plus.getSet(WorkNotificationService.PREF_MUTED)));
                result.putBoolean("access", hasListenerAccess(context));
                result.putBoolean("link", Link.available());
                result.putString("items", Plus.getArray(WorkNotificationService.PREF_HISTORY).toString());
                return result;
            }
            case N_SET: {
                String key = "relay".equals(args.getString("key")) ? WorkNotificationService.PREF_RELAY
                        : "history".equals(args.getString("key")) ? WorkNotificationService.PREF_HISTORY_ON : null;
                if (key == null) return error("Unknown switch");
                Plus.store().setBoolean(key, args.getBoolean("value"));
                return ok();
            }
            case N_MUTE:
                return Quarantine.setInSet(context, WorkNotificationService.PREF_MUTED, args.getString("package"),
                        args.getBoolean("on"));
            case N_CLEAR:
                Plus.putArray(WorkNotificationService.PREF_HISTORY, new org.json.JSONArray());
                return ok();
            case N_COUNTS: {
                Bundle result = ok();
                result.putBundle("counts", WorkNotificationService.activeCounts());
                return result;
            }

            case D_HANDLERS:
                return Defaults.handlers(context, args.getString("kind", "browser"));
            case D_SET:
                return Defaults.set(context, args.getString("kind", "browser"), args.getString("package"),
                        args.getString("activity"));

            case NET_DNS: {
                boolean filterOn = Plus.store().getBoolean(DnsFilter.PREF_ON, false);
                if (args.containsKey("soft")) {
                    // Only the choice of how cut-off apps are blocked. Either way weakens something
                    // while the filter is on: "soft" lets cut-off apps reach servers they know the
                    // address of, "not soft" pauses the filter (and SafeSearch) while apps are cut
                    // off. So in a kids mode only the owner may change it.
                    boolean soft = args.getBoolean("soft");
                    if (filterOn && soft != Plus.store().getBoolean(DnsFilter.PREF_SOFT_CUTOFF, false)) {
                        Bundle refused = kidsLocked(context, args);
                        if (refused != null) return refused;
                    }
                    Plus.store().setBoolean(DnsFilter.PREF_SOFT_CUTOFF, soft);
                    String err = net.typeblog.shelter.services.BlockVpnService.apply(context);
                    return err != null ? error(err) : ok();
                }
                // Switching the filter off also ends SafeSearch and the adult lists
                if (filterOn && !args.getBoolean("on")) {
                    Bundle refused = kidsLocked(context, args);
                    if (refused != null) return refused;
                }
                Plus.store().setBoolean(DnsFilter.PREF_ON, args.getBoolean("on"));
                String err = net.typeblog.shelter.services.BlockVpnService.apply(context);
                if (err != null) {
                    Plus.store().setBoolean(DnsFilter.PREF_ON, false);
                    return error(err);
                }
                Bundle r = ok();
                r.putBoolean("on", args.getBoolean("on"));
                return r;
            }
            case NET_LOG: {
                Bundle r = DnsFilter.logBundle();
                r.putBoolean("on", Plus.store().getBoolean(DnsFilter.PREF_ON, false));
                r.putBoolean("soft", Plus.store().getBoolean(DnsFilter.PREF_SOFT_CUTOFF, false));
                r.putStringArray("allow", Plus.toArray(Plus.getSet(DnsFilter.PREF_ALLOW)));
                r.putStringArray("block", Plus.toArray(Plus.getSet(DnsFilter.PREF_BLOCK)));
                return r;
            }
            case NET_RULE: {
                String domain = args.getString("domain", "").toLowerCase();
                String rule = args.getString("rule", "clear");
                java.util.Set<String> allow = Plus.getSet(DnsFilter.PREF_ALLOW), block = Plus.getSet(DnsFilter.PREF_BLOCK);
                // Letting a domain through, or taking away one the user blocked, could open an
                // adult site: in a kids mode only the owner may
                boolean opens = "allow".equals(rule) ? !allow.contains(domain)
                        : !"block".equals(rule) && block.contains(domain);
                if (opens) {
                    Bundle refused = kidsLocked(context, args);
                    if (refused != null) return refused;
                }
                allow.remove(domain);
                block.remove(domain);
                if ("allow".equals(rule)) allow.add(domain);
                if ("block".equals(rule)) block.add(domain);
                Plus.putSet(DnsFilter.PREF_ALLOW, allow);
                Plus.putSet(DnsFilter.PREF_BLOCK, block);
                return ok();
            }
            case NET_SCHEDULE:
                return NetSchedule.handle(context, args);
            case NET_CHECK: {
                Bundle r = ok();
                try {
                    String pkg = Plus.dpm(context).getAlwaysOnVpnPackage(Plus.admin(context));
                    r.putString("alwaysOn", pkg == null ? "" : pkg);
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        r.putBoolean("lockdown", Plus.dpm(context).isAlwaysOnVpnLockdownEnabled(Plus.admin(context)));
                    }
                } catch (RuntimeException e) {
                    r.putString("alwaysOn", "");
                }
                // Shelter's own filter or block included (Shelter is left out of its own VPN, so
                // its own network does not show it)
                r.putBoolean("vpnActive", net.typeblog.shelter.services.ServiceCommands.isVpnActive(context));
                r.putString("shelterVpn", net.typeblog.shelter.services.BlockVpnService.ownVpn());
                return r;
            }
            case NET_LOCKDOWN: {
                String pkg = Plus.dpm(context).getAlwaysOnVpnPackage(Plus.admin(context));
                if (pkg == null) return error(context.getString(net.typeblog.shelter.R.string.vpn_check_no_always_on));
                try {
                    // Keeps the apps allowed around the lockdown (FeatNet's VPN exceptions)
                    net.typeblog.shelter.services.ServiceCommands.setAlwaysOnVpn(context, Plus.dpm(context),
                            Plus.admin(context), pkg, args.getBoolean("on"));
                } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                    return error(e.toString());
                }
                return ok();
            }

            case R_LIST:
                return Rules.list();
            case R_PUT: {
                // A rule can switch modes and unfreeze apps later: in a kids mode, owner only
                Bundle refused = kidsLocked(context, args, R.string.modes_kids_locked_change);
                if (refused != null) return refused;
                return Rules.put(context, args);
            }
            case R_DELETE: {
                // Deleting the rule that switches the kids mode on each morning would end it
                // without the owner: in a kids mode, owner only (as for plus.rulePut)
                Bundle refused = kidsLocked(context, args, R.string.modes_kids_locked_change);
                if (refused != null) return refused;
                return Rules.delete(context, args.getString("id", ""));
            }

            default:
                // The feature groups (Features.java)
                return Features.handleWork(context, method, args);
        }
    }

    // Commands the main profile answers itself
    public static Bundle handleMain(Context context, String method, Bundle args) {
        switch (method) {
            case T_SCAN:
                return Trackers.scanAll(context);
            case STATS: {
                Bundle result = ok();
                result.putBundle("stats", Stats.all());
                return result;
            }
            default:
                return Features.handleMain(context, method, args);
        }
    }

    // As in FeatNet: while a kids mode is on, only the owner may weaken the filter. "owner" is set
    // only by Shelter's own pages after the screen lock (Api.argsFrom strips it from other apps).
    // Returns the refusal (ok=false, kidsLocked=true), or null if the change may go ahead.
    private static Bundle kidsLocked(Context context, Bundle args) {
        return kidsLocked(context, args, R.string.net_kids_locked);
    }

    // The same with another message. Work profile only.
    public static Bundle kidsLocked(Context context, Bundle args, int message) {
        if (!Modes.kidsOn() || (args != null && args.getBoolean("owner", false))) return null;
        Bundle refused = error(context.getString(message));
        refused.putBoolean("kidsLocked", true);
        return refused;
    }

    static boolean hasListenerAccess(Context context) {
        String flat = android.provider.Settings.Secure.getString(context.getContentResolver(),
                "enabled_notification_listeners");
        return flat != null && flat.contains(new android.content.ComponentName(context,
                WorkNotificationService.class).flattenToString());
    }

    private static Bundle summary(Context context) {
        Bundle result = ok();
        try {
            // A backstop for the watcher, which normally handles new apps as they are installed
            if (Watch.watchesNewApps()) Quarantine.handleNewApps(context);
        } catch (RuntimeException e) {
            DebugLog.e("Plus: could not look at new apps", e);
        }
        // The apps the user put there: a new profile's own Device Policy and Play Store do not count
        List<ApplicationInfo> apps = Plus.addedApps(context);
        int frozen = 0, paused = 0;
        for (ApplicationInfo info : apps) {
            if (Plus.isFrozen(context, info.packageName)) frozen++;
            else if (Plus.isPaused(context, info.packageName)) paused++;
        }
        result.putInt("apps", apps.size());
        result.putInt("frozen", frozen);
        result.putInt("paused", paused);
        Modes.Mode mode = Modes.find(Modes.current());
        result.putString("mode", mode == null ? "" : mode.name);
        result.putLong("focusUntil", Focus.sessionUntil());
        result.putInt("quarantined", Plus.getSet(Quarantine.PREF_QUARANTINE).size());
        result.putInt("limits", Focus.limits().size());
        result.putInt("autoFreeze", FreezeAutomation.autoPackages(context).length);
        // Whether one of the work profile's own triggers is on (the Plus tab card shows the count
        // only then, or with the classic screen-lock switch, which the personal profile keeps)
        result.putBoolean("autoFreezeOn", FreezeAutomation.anyTrigger(FreezeAutomation.getSettings()));
        // The goal of the set-up guide and how far its steps are (Plus tab: the big cards and
        // the progress card). Read-only, like the rest of the summary.
        String goal = Plus.store().getString(GuideChecks.PREF_GOAL, "");
        result.putString("goal", goal);
        if (!goal.isEmpty()) {
            try {
                result.putBundle("guide", GuideChecks.goalStatus(context));
            } catch (RuntimeException e) {
                DebugLog.e("Plus: could not read the goal's steps", e);
            }
        }
        return result;
    }

    private static Bundle listApps(Context context) {
        PackageManager pm = context.getPackageManager();
        List<Object[]> rows = new ArrayList<>();
        for (ApplicationInfo info : Plus.userApps(context)) {
            // Android Device Policy stays in the list (as in 2.0.0): settings made for it earlier
            // (a mode, internet hours) must stay visible, or OK in a picker would drop them unseen
            rows.add(new Object[]{info.packageName, net.typeblog.shelter.util.AppLocales.label(pm, info).toString(),
                    Plus.isFrozen(context, info.packageName), Plus.isPaused(context, info.packageName)});
        }
        rows.sort((a, b) -> ((String) a[1]).compareToIgnoreCase((String) b[1]));
        String[] pkgs = new String[rows.size()], labels = new String[rows.size()];
        boolean[] frozen = new boolean[rows.size()], paused = new boolean[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            pkgs[i] = (String) rows.get(i)[0];
            labels[i] = (String) rows.get(i)[1];
            frozen[i] = (Boolean) rows.get(i)[2];
            paused[i] = (Boolean) rows.get(i)[3];
        }
        Bundle result = ok();
        result.putStringArray("packages", pkgs);
        result.putStringArray("labels", labels);
        result.putBooleanArray("frozen", frozen);
        result.putBooleanArray("paused", paused);
        return result;
    }

    // ---- texts of the Plus tab's status card ----

    public static String headerTitle(Context context, Bundle summary) {
        String greeting = Seasons.greeting(context);
        return greeting != null ? greeting : context.getString(R.string.hub_title);
    }

    public static String headerStatus(Context context, Bundle s) {
        if (s == null || !s.getBoolean("ok")) return context.getString(R.string.hub_status_unknown);
        StringBuilder b = new StringBuilder();
        b.append(context.getResources().getQuantityString(R.plurals.hub_status_apps_n, s.getInt("apps"),
                s.getInt("apps"), s.getInt("frozen")));
        if (s.getInt("paused") > 0) b.append(" · ").append(context.getString(R.string.hub_status_paused, s.getInt("paused")));
        String mode = s.getString("mode", "");
        if (!mode.isEmpty()) b.append("\n").append(context.getString(R.string.hub_status_mode, mode));
        long until = s.getLong("focusUntil");
        if (until > 0) {
            b.append("\n").append(context.getString(R.string.hub_status_focus,
                    android.text.format.DateFormat.getTimeFormat(context).format(new java.util.Date(until))));
        }
        if (s.getInt("quarantined") > 0) {
            int q = s.getInt("quarantined");
            b.append("\n").append(context.getResources().getQuantityString(R.plurals.quarantine_status_n, q, q));
        }
        return b.toString();
    }
}
