package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.ChangedPackages;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Work profile: a template for new apps. Every app newly installed into the profile gets the
// chosen settings at once: permissions refused, internet only while open, quarantine, a freeze
// rule, muted notifications. It extends "strict start", which only refuses permissions.
final class AppCareTemplate {
    private AppCareTemplate() {
    }

    // Settings (kept in backups)
    static final String PREF_ON = "plus_appcare_tpl_on";
    static final String PREF_GROUPS = "plus_appcare_tpl_groups";     // permission groups to refuse
    static final String PREF_FG_NET = "plus_appcare_tpl_fgnet";
    static final String PREF_QUARANTINE = "plus_appcare_tpl_quarantine";
    static final String PREF_FREEZE = "plus_appcare_tpl_freeze";     // -1 none, -2 never, N minutes
    static final String PREF_MUTE = "plus_appcare_tpl_mute";
    // State (not in backups)
    static final String PREF_SEEN = "appcare_tpl_seen";              // apps that are not new
    static final String PREF_LAST = "appcare_tpl_last";              // the last apps it was applied to

    // Sequence number of the package manager's change log; it starts again after every boot
    private static int sSequence = -1;
    private static long sLastFullLook = 0;

    static boolean on() {
        return Plus.store().getBoolean(PREF_ON, false);
    }

    static Bundle get(Context context) {
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", on());
        r.putStringArray("groups", Plus.toArray(Plus.getSet(PREF_GROUPS)));
        r.putBoolean("fgNet", Plus.store().getBoolean(PREF_FG_NET, false));
        r.putBoolean("quarantine", Plus.store().getBoolean(PREF_QUARANTINE, false));
        r.putInt("freezeAfter", Plus.store().getInt(PREF_FREEZE, FreezeAutomation.RULE_DEFAULT));
        r.putBoolean("mute", Plus.store().getBoolean(PREF_MUTE, false));
        r.putBoolean("strictStart", Plus.store().getBoolean(Quarantine.PREF_STRICT, false));
        r.putStringArray("last", Plus.toArray(Plus.getSet(PREF_LAST)));
        return r;
    }

    // Only the arguments given are changed
    static Bundle set(Context context, Bundle args) {
        if (args.containsKey("groups")) {
            Set<String> groups = new HashSet<>();
            for (String g : list(args, "groups")) {
                if (!Quarantine.GROUPS.containsKey(g)) return PlusCommands.error("Unknown permission group " + g);
                groups.add(g);
            }
            Plus.putSet(PREF_GROUPS, groups);
        }
        if (args.containsKey("fgNet")) Plus.store().setBoolean(PREF_FG_NET, args.getBoolean("fgNet"));
        if (args.containsKey("quarantine")) Plus.store().setBoolean(PREF_QUARANTINE, args.getBoolean("quarantine"));
        if (args.containsKey("mute")) Plus.store().setBoolean(PREF_MUTE, args.getBoolean("mute"));
        if (args.containsKey("freezeAfter")) {
            int f = args.getInt("freezeAfter", FreezeAutomation.RULE_DEFAULT);
            if (f < FreezeAutomation.RULE_NEVER || f > 24 * 60) {
                return PlusCommands.error("freezeAfter: -1 (no rule), -2 (never freeze) or minutes after leaving");
            }
            Plus.store().setInt(PREF_FREEZE, f);
        }
        if (args.containsKey("on")) {
            boolean on = args.getBoolean("on");
            // The apps already there are not new
            if (on && !on()) seed(context);
            Plus.store().setBoolean(PREF_ON, on);
            Watch.sync(context);
        }
        return get(context);
    }

    // A list argument: an array, or one text with commas
    static List<String> list(Bundle args, String key) {
        List<String> out = new ArrayList<>();
        Object v = args.get(key);
        if (v instanceof String[]) {
            for (String s : (String[]) v) if (s != null && !s.trim().isEmpty()) out.add(s.trim());
        } else if (v instanceof String) {
            for (String s : ((String) v).split("[,\\s]+")) if (!s.isEmpty()) out.add(s);
        } else if (v instanceof ArrayList) {
            for (Object o : (ArrayList<?>) v) if (o != null) out.add(String.valueOf(o));
        }
        return out;
    }

    private static void seed(Context context) {
        Set<String> seen = new HashSet<>();
        for (ApplicationInfo info : Plus.userApps(context)) seen.add(info.packageName);
        Plus.putSet(PREF_SEEN, seen);
    }

    // Apply the template to one app (a new one, or one the user picks)
    static Bundle apply(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) return PlusCommands.error("Missing argument: package");
        try {
            context.getPackageManager().getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
        } catch (PackageManager.NameNotFoundException e) {
            return PlusCommands.error("Not in the work profile: " + pkg);
        }
        List<String> done = new ArrayList<>();
        Set<String> groups = Plus.getSet(PREF_GROUPS);
        if (!groups.isEmpty()) {
            Quarantine.setGroups(context, pkg, Plus.toArray(groups), true);
            // Remember them as refused by a rule of ours, so that lifting the rule gives them back
            Set<String> touched = Plus.getSet("plus_touched_" + pkg);
            touched.addAll(groups);
            Plus.putSet("plus_touched_" + pkg, touched);
            done.add("permissions");
        }
        if (Plus.store().getBoolean(PREF_QUARANTINE, false)) {
            Quarantine.setQuarantined(context, pkg, true);
            done.add("quarantine");
        }
        if (Plus.store().getBoolean(PREF_FG_NET, false)) {
            Quarantine.setInSet(context, Quarantine.PREF_FG_NET, pkg, true);
            done.add("fgNet");
        }
        int freeze = Plus.store().getInt(PREF_FREEZE, FreezeAutomation.RULE_DEFAULT);
        if (freeze != FreezeAutomation.RULE_DEFAULT) {
            FreezeAutomation.setRule(context, pkg, freeze);
            done.add("freezeAfter");
        }
        if (Plus.store().getBoolean(PREF_MUTE, false)) {
            Quarantine.setInSet(context, WorkNotificationService.PREF_MUTED, pkg, true);
            done.add("mute");
        }
        Set<String> last = new HashSet<>();
        last.add(pkg);
        Plus.putSet(PREF_LAST, last);
        DebugLog.d("Template applied to " + pkg + ": " + done);
        Bundle ev = new Bundle();
        ev.putString("package", pkg);
        ev.putStringArray("applied", Plus.toArray(done));
        Api.workEvent("template_applied", ev);
        Bundle r = PlusCommands.ok();
        r.putStringArray("applied", Plus.toArray(done));
        return r;
    }

    // ---- noticing new apps (the watcher ticks every few seconds while the screen is on) ----

    static void onTick(Context context, long now) {
        if (!on()) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // The package manager keeps a log of changed packages: cheap to ask every tick
            PackageManager pm = context.getPackageManager();
            ChangedPackages changed = pm.getChangedPackages(Math.max(sSequence, 0));
            boolean first = sSequence < 0;
            if (changed != null) sSequence = changed.getSequenceNumber();
            else if (first) sSequence = 0;
            if (first) {
                lookAtAll(context);
            } else if (changed != null) {
                lookAt(context, changed.getPackageNames());
            }
        } else if (now - sLastFullLook > 60_000L) {
            lookAtAll(context);
        }
    }

    static void lookAtAll(Context context) {
        sLastFullLook = System.currentTimeMillis();
        List<String> all = new ArrayList<>();
        for (ApplicationInfo info : Plus.userApps(context)) all.add(info.packageName);
        lookAt(context, all);
        // Forget removed apps, so that installing one again counts as new
        Set<String> seen = Plus.getSet(PREF_SEEN);
        if (seen.retainAll(all)) Plus.putSet(PREF_SEEN, seen);
    }

    private static void lookAt(Context context, List<String> packages) {
        if (packages == null || packages.isEmpty()) return;
        String raw = Plus.store().getString(PREF_SEEN, null);
        if (raw == null || raw.isEmpty()) {
            // Switched on by a restored backup: what is there now is not new
            seed(context);
            return;
        }
        Set<String> seen = Plus.getSet(PREF_SEEN);
        Set<String> userApps = null;
        boolean changed = false;
        for (String pkg : packages) {
            if (seen.contains(pkg) || pkg.equals(context.getPackageName())) continue;
            if (userApps == null) {
                userApps = new HashSet<>();
                for (ApplicationInfo info : Plus.userApps(context)) userApps.add(info.packageName);
            }
            // Removed again, or a preinstalled app that changed
            if (!userApps.contains(pkg)) continue;
            seen.add(pkg);
            changed = true;
            try {
                apply(context, pkg);
            } catch (RuntimeException e) {
                DebugLog.e("Template: could not apply to " + pkg, e);
            }
        }
        if (changed) Plus.putSet(PREF_SEEN, seen);
    }
}
