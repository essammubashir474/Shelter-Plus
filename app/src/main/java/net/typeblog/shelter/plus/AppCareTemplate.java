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

import net.typeblog.shelter.util.AppGroups;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// Work profile: a template for new apps. Every app newly installed into the profile gets the
// chosen settings at once: permissions refused, internet only while open, quarantine, a freeze
// rule, muted notifications, and a place in one of the app groups of Shelter's main list. It
// extends "strict start", which only refuses permissions.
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
    static final String PREF_APP_GROUP = "plus_appcare_tpl_appgroup"; // app group of the main list
    // State (not in backups)
    static final String PREF_SEEN = "appcare_tpl_seen";              // apps that are not new
    static final String PREF_LAST = "appcare_tpl_last";              // the last apps it was applied to
    static final String PREF_GROUP_QUEUE = "appcare_tpl_group_queue"; // group -> apps not yet sent

    // The longest app group name the template takes
    private static final int MAX_GROUP_NAME = 60;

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
        r.putString("appGroup", appGroup());
        r.putInt("appGroupWaiting", waitingForGroup());
        r.putBoolean("strictStart", Plus.store().getBoolean(Quarantine.PREF_STRICT, false));
        r.putStringArray("last", Plus.toArray(Plus.getSet(PREF_LAST)));
        // A good moment to hand waiting apps to their group
        sendLater(context);
        return r;
    }

    static String appGroup() {
        return Plus.store().getString(PREF_APP_GROUP, "");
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
        if (args.containsKey("appGroup")) {
            Object v = args.get("appGroup");
            String name = AppGroups.cleanName(v == null ? "" : String.valueOf(v));
            if (name.length() > MAX_GROUP_NAME) {
                return PlusCommands.error("appGroup: at most " + MAX_GROUP_NAME + " characters");
            }
            Plus.store().setString(PREF_APP_GROUP, name);
        }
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
            // Refused once, the way the user would, like strict start does: not marked as held
            // by a rule of ours (plus_touched_), which Quarantine.enforce would hand back at the
            // next change of a profile-wide switch or of quarantine
            Set<String> touched = Plus.getSet("plus_touched_" + pkg);
            if (touched.removeAll(groups)) Plus.putSet("plus_touched_" + pkg, touched);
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
        String group = appGroup();
        if (!group.isEmpty()) {
            queueForGroup(group, pkg);
            sendLater(context);
            done.add("appGroup");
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
    // No usage access is needed. The receiver is registered as soon as the process starts
    // (FeatAppCare.onProcessStart), and the apps that came while no process ran get the template
    // then. A reboot, an update, a watcher tick and a check every 15 minutes while the phone is in
    // use make sure of it too.
    // Shelter's own install hook (FeatureGroup.onPackageAdded) is not used for this: it only
    // fires while the watcher service runs, and this receiver also works when the process runs
    // without it (the watcher could not start, or was stopped). Both would cover the same
    // installs otherwise.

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
                        unqueue(pkg);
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
            // A built-in app copied before 2.1.1 listed such apps is not new: known from now on
            if (Plus.builtInCopiedEarlier(context, pkg)) {
                seen.add(pkg);
                changed = true;
                continue;
            }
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

    // ---- the app group of new apps ----
    // App groups belong to Shelter's main app list, on the personal side. The work side hands new
    // apps over through the link (Link.send), which needs "Sync Work Screenshots". Until the link
    // is open the apps wait here, and they are sent when it is: on the watcher's tick, at the
    // next command of the template, or when the process starts.

    private static final Object GROUP_LOCK = new Object();

    private static void queueForGroup(String group, String pkg) {
        synchronized (GROUP_LOCK) {
            JSONObject queue = Plus.getObject(PREF_GROUP_QUEUE);
            JSONArray apps = queue.optJSONArray(group);
            if (apps == null) apps = new JSONArray();
            for (int i = 0; i < apps.length(); i++) if (pkg.equals(apps.optString(i))) return;
            apps.put(pkg);
            try {
                queue.put(group, apps);
            } catch (JSONException e) {
                // Cannot happen with a text key
            }
            Plus.putObject(PREF_GROUP_QUEUE, queue);
        }
    }

    // An app that is gone again need not join a group
    private static void unqueue(String pkg) {
        synchronized (GROUP_LOCK) {
            JSONObject queue = Plus.getObject(PREF_GROUP_QUEUE);
            JSONObject kept = new JSONObject();
            boolean changed = false;
            for (Iterator<String> it = queue.keys(); it.hasNext(); ) {
                String group = it.next();
                JSONArray apps = queue.optJSONArray(group);
                if (apps == null) continue;
                JSONArray left = new JSONArray();
                for (int i = 0; i < apps.length(); i++) {
                    if (pkg.equals(apps.optString(i))) changed = true;
                    else left.put(apps.optString(i));
                }
                if (left.length() == 0) continue;
                try {
                    kept.put(group, left);
                } catch (JSONException e) {
                    // Cannot happen with a text key
                }
            }
            if (changed) Plus.putObject(PREF_GROUP_QUEUE, kept);
        }
    }

    static int waitingForGroup() {
        JSONObject queue = Plus.getObject(PREF_GROUP_QUEUE);
        int n = 0;
        for (Iterator<String> it = queue.keys(); it.hasNext(); ) {
            JSONArray apps = queue.optJSONArray(it.next());
            if (apps != null) n += apps.length();
        }
        return n;
    }

    // Hands the waiting apps over if the link is open. Quick to call: the sending (a call into
    // the personal side) happens on this class's own thread.
    static void sendLater(Context context) {
        String raw = Plus.store().getString(PREF_GROUP_QUEUE, "");
        if (raw == null || raw.isEmpty() || raw.equals("{}") || !Link.available()) return;
        later(AppCareTemplate::sendWaiting);
    }

    // Runs on sWorker
    private static void sendWaiting() {
        synchronized (GROUP_LOCK) {
            JSONObject queue = Plus.getObject(PREF_GROUP_QUEUE);
            List<String> sent = new ArrayList<>();
            for (Iterator<String> it = queue.keys(); it.hasNext(); ) {
                String group = it.next();
                JSONArray apps = queue.optJSONArray(group);
                List<String> pkgs = new ArrayList<>();
                if (apps != null) for (int i = 0; i < apps.length(); i++) pkgs.add(apps.optString(i));
                Bundle data = new Bundle();
                data.putString("group", group);
                data.putStringArray("packages", pkgs.toArray(new String[0]));
                if (!Link.send(FeatAppCare.LINK_GROUP, data)) break;
                DebugLog.d("Template: " + pkgs.size() + " app(s) handed to the group " + group);
                sent.add(group);
            }
            if (sent.isEmpty()) return;
            for (String group : sent) queue.remove(group);
            Plus.putObject(PREF_GROUP_QUEUE, queue);
        }
    }

    // Personal side (the link, FeatAppCare.handleLinkEvent): new work apps join their group
    static void joinGroup(Bundle data) {
        String group = AppGroups.cleanName(data.getString("group", ""));
        String[] packages = data.getStringArray("packages");
        if (group.isEmpty() || group.length() > MAX_GROUP_NAME || packages == null) return;
        List<String> valid = new ArrayList<>();
        for (String p : packages) {
            if (p != null && PACKAGE_NAME.matcher(p).matches() && valid.size() < 500) valid.add(p);
        }
        if (valid.isEmpty()) return;
        AppGroups.add(group, valid);
        DebugLog.d("Template: " + valid.size() + " new work app(s) joined the group " + group);
    }

    private static final java.util.regex.Pattern PACKAGE_NAME =
            java.util.regex.Pattern.compile("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+");

    // ---- process start (FeatAppCare.onProcessStart) ----

    // Work side: listen at once, catch up with what came while no process ran, and hand waiting
    // apps to their group. Cheap: the looking happens on sWorker.
    static void onProcessStart(Context context) {
        ensureListening(context);
        sendLater(context);
    }
}
