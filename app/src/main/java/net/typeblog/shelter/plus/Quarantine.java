package net.typeblog.shelter.plus;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.services.AutomationService;
import net.typeblog.shelter.services.BlockVpnService;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Walls for apps you do not trust. Everything here runs inside the work profile, where Shelter is
// the profile owner and may refuse permissions on the apps' behalf.
public final class Quarantine {
    private Quarantine() {
    }

    static final String PREF_QUARANTINE = "plus_quarantine";          // apps under quarantine
    static final String PREF_FG_NET = "plus_fg_net";                  // internet only while on screen
    static final String PREF_INCOGNITO = "plus_incognito";            // data wiped on leaving
    static final String PREF_DISPOSABLE = "plus_disposable";          // pkg -> expiry (ms)
    static final String PREF_DENIED_GROUPS = "plus_denied_groups";    // profile-wide switches
    static final String PREF_STRICT = "plus_strict_new";              // strict start for new apps
    static final String PREF_SEEN = "plus_seen_apps";                 // apps strict start has handled
    static final String PREF_INCOGNITO_LEFT = "plus_incognito_left";  // pkg -> when it was left (ms)
    static final String ACTION_DISPOSABLE = "net.typeblog.shelter.plus.DISPOSABLE";
    static final String ACTION_INCOGNITO = "net.typeblog.shelter.plus.INCOGNITO_WIPE";

    // Permission groups, by the names the pages use
    public static final Map<String, String[]> GROUPS = new LinkedHashMap<>();

    static {
        GROUPS.put("camera", new String[]{"android.permission.CAMERA"});
        GROUPS.put("microphone", new String[]{"android.permission.RECORD_AUDIO"});
        GROUPS.put("location", new String[]{"android.permission.ACCESS_FINE_LOCATION",
                "android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION"});
        GROUPS.put("contacts", new String[]{"android.permission.READ_CONTACTS",
                "android.permission.WRITE_CONTACTS", "android.permission.GET_ACCOUNTS"});
        GROUPS.put("phone", new String[]{"android.permission.READ_PHONE_STATE", "android.permission.CALL_PHONE",
                "android.permission.READ_CALL_LOG", "android.permission.WRITE_CALL_LOG",
                "android.permission.READ_PHONE_NUMBERS", "android.permission.ANSWER_PHONE_CALLS"});
        GROUPS.put("sms", new String[]{"android.permission.SEND_SMS", "android.permission.RECEIVE_SMS",
                "android.permission.READ_SMS"});
        GROUPS.put("nearby", new String[]{"android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT",
                "android.permission.BLUETOOTH_ADVERTISE", "android.permission.NEARBY_WIFI_DEVICES",
                "android.permission.UWB_RANGING"});
        GROUPS.put("sensors", new String[]{"android.permission.BODY_SENSORS",
                "android.permission.BODY_SENSORS_BACKGROUND"});
        GROUPS.put("activity", new String[]{"android.permission.ACTIVITY_RECOGNITION"});
        GROUPS.put("calendar", new String[]{"android.permission.READ_CALENDAR", "android.permission.WRITE_CALENDAR"});
        GROUPS.put("media", new String[]{"android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO",
                "android.permission.READ_MEDIA_AUDIO", "android.permission.READ_EXTERNAL_STORAGE",
                "android.permission.WRITE_EXTERNAL_STORAGE"});
        GROUPS.put("notifications", new String[]{"android.permission.POST_NOTIFICATIONS"});
    }

    // What quarantine refuses
    static final String[] QUARANTINE_GROUPS = {"camera", "microphone", "location", "contacts", "phone", "sms",
            "nearby", "sensors", "activity", "calendar"};

    // ---- permission states ----

    private static String[] requested(Context context, String pkg) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(pkg,
                    PackageManager.GET_PERMISSIONS | PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return info.requestedPermissions == null ? new String[0] : info.requestedPermissions;
        } catch (PackageManager.NameNotFoundException e) {
            return new String[0];
        }
    }

    private static Set<String> permissionsOf(String[] groups) {
        Set<String> perms = new HashSet<>();
        for (String g : groups) {
            String[] p = GROUPS.get(g);
            if (p != null) for (String s : p) perms.add(s);
        }
        return perms;
    }

    // Refuse (or give back to the app's own asking) the given groups for one app
    static int setGroups(Context context, String pkg, String[] groups, boolean deny) {
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        Set<String> wanted = permissionsOf(groups);
        int changed = 0;
        for (String perm : requested(context, pkg)) {
            if (!wanted.contains(perm)) continue;
            try {
                int state = deny ? DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED
                        : DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT;
                if (dpm.getPermissionGrantState(admin, pkg, perm) == state) continue;
                if (dpm.setPermissionGrantState(admin, pkg, perm, state)) changed++;
            } catch (RuntimeException e) {
                DebugLog.e("Could not change " + perm + " for " + pkg, e);
            }
        }
        return changed;
    }

    // Groups refused for this app by any rule: profile-wide switches, quarantine and country packs
    static Set<String> deniedGroupsFor(String pkg) {
        Set<String> groups = new HashSet<>(Plus.getSet(PREF_DENIED_GROUPS));
        if (Plus.getSet(PREF_QUARANTINE).contains(pkg)) {
            for (String g : QUARANTINE_GROUPS) groups.add(g);
        }
        groups.addAll(GuidePacks.refusedByPacks(pkg));
        return groups;
    }

    // Groups of which the app asked for at least one permission that is refused right now
    static Set<String> refusedNow(Context context, String pkg, Set<String> groups) {
        Set<String> out = new HashSet<>();
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        Set<String> requested = Plus.setOf(requested(context, pkg));
        for (String g : groups) {
            String[] perms = GROUPS.get(g);
            if (perms == null) continue;
            for (String perm : perms) {
                if (!requested.contains(perm)) continue;
                try {
                    if (dpm.getPermissionGrantState(admin, pkg, perm) == DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED) {
                        out.add(g);
                        break;
                    }
                } catch (RuntimeException e) {
                    // Unknown on this phone
                }
            }
        }
        return out;
    }

    // Bring one app in line with all rules: refuse what is refused, give back what is not
    static void enforce(Context context, String pkg) {
        Set<String> denied = deniedGroupsFor(pkg);
        Set<String> allowed = new HashSet<>(GROUPS.keySet());
        allowed.removeAll(denied);
        // Only hand back what one of our rules took; a refusal set elsewhere stays
        Set<String> ours = Plus.getSet("plus_touched_" + pkg);
        // Refused already, and not by a rule of ours: by the user, by strict start or by the
        // template for new apps. A rule that refuses them too did not take them, so it must not
        // hand them back when it is lifted (a profile-wide switch, quarantine).
        Set<String> before = refusedNow(context, pkg, denied);
        before.removeAll(ours);
        setGroups(context, pkg, Plus.toArray(denied), true);
        Set<String> giveBack = new HashSet<>(allowed);
        giveBack.retainAll(ours);
        setGroups(context, pkg, Plus.toArray(giveBack), false);
        Set<String> touched = new HashSet<>(ours);
        touched.addAll(denied);
        touched.removeAll(before);
        touched.removeAll(giveBack);
        if (!touched.equals(ours)) Plus.putSet("plus_touched_" + pkg, touched);
    }

    // Once, in the work profile: strict start and the template used to mark their refusals as
    // held by a rule of ours (plus_touched_), so enforce() handed them back. A group still marked
    // that no rule holds can only be one of theirs (lifting a rule hands its groups back at once
    // and unmarks them), or one given back already. Unmark those, so that they stay refused.
    private static final String PREF_KEPT_V1 = "plus_strict_kept_v1";

    static void keepOldStrictRefusals(Context context) {
        if (!net.typeblog.shelter.util.Utility.isProfileOwner(context)) return;
        if (Plus.store().getBoolean(PREF_KEPT_V1, false)) return;
        Plus.store().setBoolean(PREF_KEPT_V1, true);
        int kept = 0;
        for (String key : new ArrayList<>(Plus.store().getAll().keySet())) {
            if (!key.startsWith("plus_touched_")) continue;
            String pkg = key.substring("plus_touched_".length());
            Set<String> touched = Plus.getSet(key);
            Set<String> loose = new HashSet<>(touched);
            loose.removeAll(deniedGroupsFor(pkg));
            if (loose.isEmpty()) continue;
            touched.removeAll(loose);
            Plus.putSet(key, touched);
            kept++;
        }
        if (kept > 0) DebugLog.d("Strict start: kept the earlier refusals of " + kept + " app(s)");
    }

    static void enforceAll(Context context) {
        for (ApplicationInfo info : Plus.userApps(context)) enforce(context, info.packageName);
    }

    // Strict start: apps that appeared since the last look start with the strict set refused
    static int handleNewApps(Context context) {
        Set<String> seen = Plus.getSet(PREF_SEEN);
        boolean strict = Plus.store().getBoolean(PREF_STRICT, false);
        int handled = 0;
        Set<String> now = new HashSet<>();
        for (ApplicationInfo info : Plus.userApps(context)) {
            now.add(info.packageName);
            if (seen.contains(info.packageName)) continue;
            // A built-in app copied before 2.1.1 listed such apps is not new
            if (Plus.builtInCopiedEarlier(context, info.packageName)) continue;
            if (strict) {
                // Refused the way the user would refuse them, not as a rule of ours: enforce()
                // only hands back what a rule took (plus_touched_), so these stay refused when a
                // profile-wide switch or quarantine changes later. The user gives them back
                // one by one (plus.appGroup).
                String[] strictGroups = {"camera", "microphone", "location", "contacts"};
                setGroups(context, info.packageName, strictGroups, true);
                Set<String> touched = Plus.getSet("plus_touched_" + info.packageName);
                // An app installed again may still have them from the last time
                if (touched.removeAll(java.util.Arrays.asList(strictGroups))) {
                    Plus.putSet("plus_touched_" + info.packageName, touched);
                }
                handled++;
            }
            // Profile-wide switches apply to new apps too
            if (!Plus.getSet(PREF_DENIED_GROUPS).isEmpty()) enforce(context, info.packageName);
        }
        Plus.putSet(PREF_SEEN, now);
        if (handled > 0) DebugLog.d("Strict start applied to " + handled + " new app(s)");
        return handled;
    }

    // ---- commands ----

    static Bundle get(Context context) {
        Bundle result = PlusCommands.ok();
        result.putStringArray("quarantine", Plus.toArray(Plus.getSet(PREF_QUARANTINE)));
        result.putStringArray("fgNet", Plus.toArray(Plus.getSet(PREF_FG_NET)));
        result.putStringArray("incognito", Plus.toArray(Plus.getSet(PREF_INCOGNITO)));
        result.putStringArray("deniedGroups", Plus.toArray(Plus.getSet(PREF_DENIED_GROUPS)));
        result.putBoolean("strict", Plus.store().getBoolean(PREF_STRICT, false));
        result.putBoolean("shake", Shake.enabled());
        result.putBoolean("undo", Undo.enabled());
        result.putBoolean("usageAccess", net.typeblog.shelter.util.Utility.checkUsageStatsPermission(context));
        JSONObject disposable = Plus.getObject(PREF_DISPOSABLE);
        Bundle d = new Bundle();
        for (Iterator<String> it = disposable.keys(); it.hasNext(); ) {
            String pkg = it.next();
            d.putLong(pkg, disposable.optLong(pkg));
        }
        result.putBundle("disposable", d);
        return result;
    }

    static Bundle setQuarantined(Context context, String pkg, boolean on) {
        Set<String> set = Plus.getSet(PREF_QUARANTINE);
        if (on) set.add(pkg);
        else set.remove(pkg);
        Plus.putSet(PREF_QUARANTINE, set);
        enforce(context, pkg);
        // Quarantined apps lose the internet in the background and freeze when left
        Set<String> fg = Plus.getSet(PREF_FG_NET);
        if (on) fg.add(pkg);
        else fg.remove(pkg);
        Plus.putSet(PREF_FG_NET, fg);
        if (on) {
            if (FreezeAutomation.getRule(pkg) == FreezeAutomation.RULE_DEFAULT) {
                FreezeAutomation.setRule(context, pkg, 0);
            }
            Stats.count(Stats.QUARANTINED, 1);
        } else if (FreezeAutomation.getRule(pkg) == 0) {
            FreezeAutomation.setRule(context, pkg, FreezeAutomation.RULE_DEFAULT);
        }
        Watch.sync(context);
        BlockVpnService.apply(context);
        return PlusCommands.ok();
    }

    static Bundle setInSet(Context context, String pref, String pkg, boolean on) {
        Set<String> set = Plus.getSet(pref);
        if (on) set.add(pkg);
        else set.remove(pkg);
        Plus.putSet(pref, set);
        Watch.sync(context);
        if (PREF_FG_NET.equals(pref)) BlockVpnService.apply(context);
        return PlusCommands.ok();
    }

    static Bundle setDeniedGroup(Context context, String group, boolean denied) {
        if (!GROUPS.containsKey(group)) return PlusCommands.error("Unknown group " + group);
        Set<String> set = Plus.getSet(PREF_DENIED_GROUPS);
        if (denied) set.add(group);
        else set.remove(group);
        Plus.putSet(PREF_DENIED_GROUPS, set);
        enforceAll(context);
        return PlusCommands.ok();
    }

    // Every user app with the permissions it asked for, and their state
    static Bundle overview(Context context) {
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        PackageManager pm = context.getPackageManager();
        ArrayList<Bundle> apps = new ArrayList<>();
        // The apps the user put there, as the Plus tab counts them: refusing permissions of the
        // profile's own Device Policy or Play Store in one tap could break the profile. Those are
        // listed only while something is refused for them (an older version offered it), so that
        // the refusal stays visible and can be taken back.
        for (ApplicationInfo info : Plus.userApps(context)) {
            Bundle app = new Bundle();
            app.putString("package", info.packageName);
            app.putString("label", net.typeblog.shelter.util.AppLocales.label(pm, info).toString());
            ArrayList<String> granted = new ArrayList<>(), refused = new ArrayList<>(), ask = new ArrayList<>();
            Set<String> requested = Plus.setOf(requested(context, info.packageName));
            for (Map.Entry<String, String[]> group : GROUPS.entrySet()) {
                boolean any = false, isGranted = false, isRefused = false;
                for (String perm : group.getValue()) {
                    if (!requested.contains(perm)) continue;
                    any = true;
                    if (pm.checkPermission(perm, info.packageName) == PackageManager.PERMISSION_GRANTED) isGranted = true;
                    try {
                        if (dpm.getPermissionGrantState(admin, info.packageName, perm)
                                == DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED) isRefused = true;
                    } catch (RuntimeException e) {
                        // Unknown
                    }
                }
                if (!any) continue;
                if (isRefused) refused.add(group.getKey());
                else if (isGranted) granted.add(group.getKey());
                else ask.add(group.getKey());
            }
            if (Plus.comesWithProfile(info.packageName) && refused.isEmpty()) continue;
            app.putStringArrayList("granted", granted);
            app.putStringArrayList("refused", refused);
            app.putStringArrayList("ask", ask);
            apps.add(app);
        }
        Bundle result = PlusCommands.ok();
        result.putParcelableArrayList("apps", apps);
        return result;
    }

    // ---- disposable apps ----

    static Bundle setDisposable(Context context, String pkg, long expiry) {
        JSONObject map = Plus.getObject(PREF_DISPOSABLE);
        try {
            if (expiry <= 0) map.remove(pkg);
            else map.put(pkg, expiry);
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }
        Plus.putObject(PREF_DISPOSABLE, map);
        scheduleDisposable(context);
        return PlusCommands.ok();
    }

    static void scheduleDisposable(Context context) {
        JSONObject map = Plus.getObject(PREF_DISPOSABLE);
        long next = Long.MAX_VALUE;
        for (Iterator<String> it = map.keys(); it.hasNext(); ) next = Math.min(next, map.optLong(it.next()));
        android.app.PendingIntent pi = Plus.alarmIntent(context, ACTION_DISPOSABLE, null, 0);
        Plus.cancelAlarm(context, pi);
        if (next != Long.MAX_VALUE) Plus.setAlarm(context, Math.max(next, System.currentTimeMillis() + 1000), pi);
    }

    static void checkDisposable(Context context) {
        JSONObject map = Plus.getObject(PREF_DISPOSABLE);
        long now = System.currentTimeMillis();
        List<String> expired = new ArrayList<>();
        for (Iterator<String> it = map.keys(); it.hasNext(); ) {
            String pkg = it.next();
            if (map.optLong(pkg) <= now) expired.add(pkg);
        }
        for (String pkg : expired) {
            map.remove(pkg);
            String label = Plus.label(context, pkg);
            Plus.store().setString("plus_disposable_label_" + pkg, label);
            if (uninstallSilently(context, pkg)) {
                // The answer comes to PlusReceiver
                DebugLog.d("Disposable: asked to remove " + pkg);
            } else {
                // Could not remove it without asking: freeze it and say so
                Plus.setFrozen(context, java.util.Collections.singletonList(pkg), true);
                DebugLog.d("Disposable: froze " + pkg + " (could not uninstall without asking)");
                PlusNotify.post(context, PlusNotify.ID_DISPOSABLE + pkg.hashCode(),
                        context.getString(net.typeblog.shelter.R.string.disposable_frozen_title, label),
                        context.getString(net.typeblog.shelter.R.string.disposable_frozen_desc), null);
            }
        }
        Plus.putObject(PREF_DISPOSABLE, map);
        scheduleDisposable(context);
    }

    // The profile owner may remove apps from its own profile without a confirmation on recent
    // Android versions; where it may not, the system answers with "pending user action"
    static boolean uninstallSilently(Context context, String pkg) {
        try {
            PackageInstaller installer = context.getPackageManager().getPackageInstaller();
            Intent intent = new Intent(context, PlusReceiver.class).setAction(PlusReceiver.ACTION_UNINSTALL_RESULT);
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(context, pkg.hashCode(), intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT
                            | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? android.app.PendingIntent.FLAG_MUTABLE : 0));
            installer.uninstall(pkg, pi.getIntentSender());
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Disposable: could not uninstall " + pkg, e);
            return false;
        }
    }

    // ---- what the watcher calls ----

    // Apps whose internet is cut right now: the "only while open" ones that are not on screen
    public static Set<String> backgroundBlocked(Set<String> onScreen) {
        Set<String> set = Plus.getSet(PREF_FG_NET);
        set.removeAll(onScreen);
        return set;
    }

    // ---- incognito: wipe an app's data once it has been left ----
    // A permission dialog, a share sheet, a file picker or a sign-in page in the browser take the
    // app off the screen for a moment. So leaving only starts a countdown; the data goes when the
    // app has stayed away that long (the screen going off counts as leaving too).

    static final long INCOGNITO_GRACE = 2 * 60_000L;

    static void onAppLeft(Context context, String pkg) {
        if (Plus.getSet(PREF_INCOGNITO).contains(pkg) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            long now = System.currentTimeMillis();
            JSONObject left = Plus.getObject(PREF_INCOGNITO_LEFT);
            try {
                left.put(pkg, now);
            } catch (JSONException e) {
                // Cannot happen with a string key
            }
            Plus.putObject(PREF_INCOGNITO_LEFT, left);
            // Left again before an earlier countdown ran out: this replaces it
            Plus.setAlarm(context, now + INCOGNITO_GRACE, Plus.alarmIntent(context, ACTION_INCOGNITO, pkg, 0));
            DebugLog.d("Incognito: " + pkg + " left, wiping it in " + INCOGNITO_GRACE / 1000 + " s unless it comes back");
        }
        // Countdowns whose alarm went missing
        checkIncognito(context);
    }

    // Wipe the apps that have stayed away long enough; forget the ones that came back
    static void checkIncognito(Context context) {
        JSONObject left = Plus.getObject(PREF_INCOGNITO_LEFT);
        if (left.length() == 0) return;
        Set<String> incognito = Plus.getSet(PREF_INCOGNITO);
        long now = System.currentTimeMillis();
        boolean changed = false;
        List<String> pkgs = new ArrayList<>();
        for (Iterator<String> it = left.keys(); it.hasNext(); ) pkgs.add(it.next());
        for (String pkg : pkgs) {
            long at = left.optLong(pkg);
            if (!incognito.contains(pkg) || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                // No longer incognito
                left.remove(pkg);
                changed = true;
                continue;
            }
            if (at > now) {
                // The clock went back: count from now
                try {
                    left.put(pkg, now);
                } catch (JSONException e) {
                    // As above
                }
                changed = true;
                continue;
            }
            if (now - at < INCOGNITO_GRACE - 1000) continue;
            left.remove(pkg);
            changed = true;
            if (isOnScreen(context, pkg)) {
                DebugLog.d("Incognito: " + pkg + " came back, nothing to wipe");
                continue;
            }
            wipe(context, pkg);
        }
        if (changed) Plus.putObject(PREF_INCOGNITO_LEFT, left);
    }

    // After a restart or a clock change the alarms are gone: set them again
    static void scheduleIncognito(Context context) {
        checkIncognito(context);
        JSONObject left = Plus.getObject(PREF_INCOGNITO_LEFT);
        long now = System.currentTimeMillis();
        for (Iterator<String> it = left.keys(); it.hasNext(); ) {
            String pkg = it.next();
            Plus.setAlarm(context, Math.max(left.optLong(pkg) + INCOGNITO_GRACE, now + 1000),
                    Plus.alarmIntent(context, ACTION_INCOGNITO, pkg, 0));
        }
    }

    private static boolean isOnScreen(Context context, String pkg) {
        // The watcher's own view, and a fresh look at the usage log in case this process has
        // just started. Both say "no" while the screen is off.
        return Watch.onScreen().contains(pkg) || AutomationService.isOnScreen(context, pkg);
    }

    private static void wipe(Context context, String pkg) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        try {
            Plus.dpm(context).clearApplicationUserData(Plus.admin(context), pkg, context.getMainExecutor(),
                    (p, ok) -> DebugLog.d("Incognito: wiped " + p + ": " + ok));
        } catch (RuntimeException e) {
            DebugLog.e("Incognito: could not wipe " + pkg, e);
        }
    }
}
