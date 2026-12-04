package net.typeblog.shelter.plus;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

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
            // The watcher keeps the process running, so that the receiver stays
            Watch.sync(context);
            sync(context);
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

    // ---- noticing new apps ----
    // Android announces a new app only to processes that are running. While the template is on,
    // Shelter's watcher keeps the work profile's process running (FeatAppCare.wantsWatcher), and
    // the receiver below hears of the app the moment it is installed, before it is first opened.
    // No usage access is needed. If the process was restarted in between, listening starts again
    // at the next reboot, update, command, watcher tick or check (every 15 minutes while the
    // phone is in use), and the apps that came in the meantime get the template then.

    static final String ACTION_CHECK = "net.typeblog.shelter.plus.APPCARE.TPL_CHECK";

    private static BroadcastReceiver sReceiver = null;
    // One app after the other, and never on the main thread
    private static final ExecutorService sWorker = Executors.newSingleThreadExecutor();

    // Listen or stop listening, as the setting says (after a change, a reboot or an update)
    static void sync(Context context) {
        Context app = context.getApplicationContext();
        if (on()) {
            ensureListening(app);
            scheduleCheck(app, true);
        } else {
            stopListening(app);
            scheduleCheck(app, false);
        }
    }

    // Make sure the receiver is there. Returns true if it had to be registered again; then apps
    // may have come while nobody listened, and they are looked at now.
    static boolean ensureListening(Context context) {
        if (!on()) return false;
        Context app = context.getApplicationContext();
        synchronized (AppCareTemplate.class) {
            if (sReceiver != null) return false;
            IntentFilter filter = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
            filter.addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED);
            filter.addDataScheme("package");
            BroadcastReceiver receiver = new NewApps();
            try {
                // Only the system sends these, so the receiver need not be open to other apps
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
                } else {
                    app.registerReceiver(receiver, filter);
                }
                sReceiver = receiver;
            } catch (RuntimeException e) {
                DebugLog.e("Template: could not listen for new apps", e);
                return false;
            }
        }
        DebugLog.d("Template: listening for new apps");
        later(() -> lookAtAll(app));
        return true;
    }

    private static void stopListening(Context app) {
        synchronized (AppCareTemplate.class) {
            if (sReceiver == null) return;
            try {
                app.unregisterReceiver(sReceiver);
            } catch (RuntimeException e) {
                // Was not registered any more
            }
            sReceiver = null;
        }
    }

    // A check every 15 minutes, only while the phone is in use (it does not wake the phone)
    private static void scheduleCheck(Context app, boolean on) {
        AlarmManager am = app.getSystemService(AlarmManager.class);
        if (am == null) return;
        PendingIntent pi = Plus.alarmIntent(app, ACTION_CHECK, null, 0);
        am.cancel(pi);
        if (on) {
            am.setInexactRepeating(AlarmManager.RTC, System.currentTimeMillis() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                    AlarmManager.INTERVAL_FIFTEEN_MINUTES, pi);
        }
    }

    private static void later(Runnable work) {
        sWorker.execute(() -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                DebugLog.e("Template: could not look at new apps", e);
            }
        });
    }

    private static final class NewApps extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent.getData() == null) return;
            String pkg = intent.getData().getSchemeSpecificPart();
            if (pkg == null || pkg.isEmpty()) return;
            boolean removed = Intent.ACTION_PACKAGE_FULLY_REMOVED.equals(intent.getAction());
            // An update of an app that is already there is not a new app
            if (!removed && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            Context app = context.getApplicationContext();
            PendingResult result = goAsync();
            sWorker.execute(() -> {
                try {
                    if (removed) {
                        // Installing it again later counts as new
                        Set<String> seen = Plus.getSet(PREF_SEEN);
                        if (seen.remove(pkg)) Plus.putSet(PREF_SEEN, seen);
                    } else if (on()) {
                        // Unfreezing an app also arrives as "added"; lookAt skips apps it knows
                        lookAt(app, Collections.singletonList(pkg));
                    }
                } catch (RuntimeException e) {
                    DebugLog.e("Template: could not handle " + pkg, e);
                } finally {
                    result.finish();
                }
            });
        }
    }

    // Runs on sWorker
    private static void lookAtAll(Context context) {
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
