package net.typeblog.shelter.plus;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Settings Shelter keeps for single apps (muted, quarantine, internet only while open, Auto
// Freeze rules, daily limits...) are forgotten once the app is uninstalled from the profile they
// belong to, data and all. Otherwise they would come back, unseen, if the app is installed again.
// An app that is only frozen (hidden) or paused is still installed and keeps them. So does an app
// whose data Android kept: archived (Android 15+, by Settings or the Play Store) or uninstalled
// with "keep app data". It comes back with its data when it is restored, and with its settings.
// Each profile cleans its own settings about its own apps: the work profile those of work apps,
// the personal side those of personal apps (settings the personal side keeps about work apps,
// like the Auto Freeze list or app groups, are not touched here).
public final class AppLeftovers {
    private AppLeftovers() {
    }

    // Work profile: Shelter's own settings for single work apps. The feature groups add theirs
    // (FeatureGroup.appSettings). A JSON list of packages, a JSON object keyed by package, or a
    // prefix ending with "*" ("<prefix><package>").
    private static final String[] WORK = {
            Quarantine.PREF_QUARANTINE, Quarantine.PREF_FG_NET, Quarantine.PREF_INCOGNITO,
            Quarantine.PREF_DISPOSABLE, Quarantine.PREF_INCOGNITO_LEFT,
            // Apps strict start has seen: an app installed again counts as new
            Quarantine.PREF_SEEN,
            // Permission groups a rule of ours refused (Quarantine.enforce)
            "plus_touched_*",
            Focus.PREF_LIMITS, Focus.PREF_OPEN_LIMITS, Focus.PREF_FRICTION, Focus.PREF_LIMITED,
            WorkNotificationService.PREF_MUTED, NetSchedule.PREF_APPS,
    };

    private static Set<String> names(Context context) {
        Set<String> names = new HashSet<>(Features.appSettings(context));
        if (Utility.isProfileOwner(context)) {
            names.addAll(Arrays.asList(WORK));
            // Auto Freeze rules and pending freezes of single apps
            for (String prefix : FreezeAutomation.APP_PREFIXES) names.add(prefix + "*");
        }
        return names;
    }

    // ---- an app was removed ----

    // PlusReceiver: ACTION_PACKAGE_FULLY_REMOVED, in the profile the app was removed from. Android
    // sends it only when the app and its data are gone (never for an update or for freezing).
    // Main thread; only reads and writes Shelter's settings.
    static void onPackageFullyRemoved(Context context, Intent intent) {
        try {
            if (intent.getData() == null) return;
            String pkg = intent.getData().getSchemeSpecificPart();
            if (pkg == null || pkg.isEmpty() || pkg.equals(context.getPackageName())) return;
            if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            // Installed again meanwhile, its data kept after all, or Android cannot tell: keep
            // everything
            if (stateHere(context, pkg) != GONE) return;
            Set<String> gone = new HashSet<>();
            gone.add(pkg);
            List<String> changed = forget(names(context), gone);
            if (!changed.isEmpty()) DebugLog.d("Leftovers: " + pkg + " was uninstalled, forgot it in " + changed);
            watcherFollows(context, changed);
        } catch (RuntimeException e) {
            DebugLog.e("Leftovers: could not forget an uninstalled app", e);
        }
    }

    // The last app of a setting is gone: the work profile's watcher may have nothing left to do,
    // or something less to name in its notification
    private static void watcherFollows(Context context, List<String> changed) {
        if (changed.isEmpty() || !Utility.isProfileOwner(context)) return;
        Watch.sync(context);
        // "Internet only while open": the block goes with its last app. The watcher did that in
        // its next look around, but with nothing left to watch it has just stopped.
        if (changed.contains(Quarantine.PREF_FG_NET)) net.typeblog.shelter.services.BlockVpnService.apply(context);
    }

    // ---- once: what was left before Shelter knew how to forget ----

    private static final String PREF_SWEPT = "plus_leftovers_swept";   // when the look last ran (ms)
    // The apps these settings named that this profile had when the look was done. Set once the
    // look is done. (Never in a backup: SettingsBackup.)
    private static final String PREF_KNOWN = "plus_leftovers_known";
    private static final long SWEEP_EVERY = 12 * 60 * 60_000L;
    private static volatile boolean sSweeping = false;

    // Once, in the background: forget the apps named in these settings that this profile no
    // longer has, uninstalled before this version of Shelter forgot them itself. If Android cannot
    // be trusted at that moment, it is tried again at most every 12 hours.
    // Only once: later, only Android's word that an app went with its data
    // (onPackageFullyRemoved) makes Shelter forget it. An archived app, or one uninstalled with
    // "keep app data", does not count as installed and Android may even hide it from Shelter
    // (stateHere), but it comes back with its data, and must come back with its settings
    // (quarantine, Auto Freeze, limits...).
    // Cheap to call: it returns at once when there is nothing to do. Any thread.
    public static void sweepSoon(Context context) {
        try {
            if (sSweeping || Plus.store().contains(PREF_KNOWN)) return;
            long now = System.currentTimeMillis();
            long last = Plus.store().getLong(PREF_SWEPT, 0);
            if (last <= now && now - last < SWEEP_EVERY) return;
            sSweeping = true;
        } catch (RuntimeException e) {
            return;
        }
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                // Android is asked here; the settings are changed on the main thread, where the
                // rest of Shelter changes them, from what they hold at that moment
                Set<String> names = names(app);
                Set<String> named = named(names);
                Map<String, Integer> states = statesOf(app, named);
                main.post(() -> {
                    try {
                        Plus.store().setLong(PREF_SWEPT, System.currentTimeMillis());
                        if (states == null || Plus.store().contains(PREF_KNOWN)) return;
                        Set<String> here = new HashSet<>();
                        Set<String> gone = new HashSet<>();
                        for (Map.Entry<String, Integer> e : states.entrySet()) {
                            if (e.getValue() == GONE) gone.add(e.getKey());
                            else here.add(e.getKey());
                        }
                        Plus.putSet(PREF_KNOWN, here);
                        if (gone.isEmpty()) return;
                        List<String> changed = forget(names, gone);
                        DebugLog.d("Leftovers: forgot " + gone.size() + " uninstalled app(s) in " + changed);
                        // Later: this runs while the process starts, where a service may just have
                        // been asked for. Stopping it before it came up crashes the process.
                        main.postDelayed(() -> watcherFollows(app, changed), 10_000);
                    } catch (RuntimeException e) {
                        DebugLog.e("Leftovers: could not forget uninstalled apps", e);
                    } finally {
                        sSweeping = false;
                    }
                });
            } catch (RuntimeException e) {
                DebugLog.e("Leftovers: could not look for uninstalled apps", e);
                sSweeping = false;
            }
        }, "Shelter leftovers").start();
    }

    // Every package these settings name
    private static Set<String> named(Set<String> names) {
        Set<String> out = new HashSet<>();
        Map<String, ?> all = LocalStorageManager.getInstance().getAll();
        for (String name : names) {
            if (name.endsWith("*")) {
                String prefix = name.substring(0, name.length() - 1);
                if (prefix.isEmpty()) continue;
                for (String key : all.keySet()) {
                    if (key.startsWith(prefix) && key.length() > prefix.length()) out.add(key.substring(prefix.length()));
                }
                continue;
            }
            Object value = all.get(name);
            if (!(value instanceof String)) continue;
            String raw = ((String) value).trim();
            try {
                if (raw.startsWith("[")) {
                    JSONArray a = new JSONArray(raw);
                    for (int i = 0; i < a.length(); i++) {
                        Object o = a.opt(i);
                        if (o instanceof String) out.add((String) o);
                    }
                } else if (raw.startsWith("{")) {
                    for (Iterator<String> it = new JSONObject(raw).keys(); it.hasNext(); ) out.add(it.next());
                }
            } catch (JSONException e) {
                // Not ours to judge
            }
        }
        return out;
    }

    // What this profile has of each named package (stateHere), or null when the answer cannot be
    // trusted (storage locked, Android could not tell, or no app is installed, which points at
    // Android hiding them rather than at their removal)
    private static Map<String, Integer> statesOf(Context context, Set<String> named) {
        UserManager um = context.getSystemService(UserManager.class);
        if (um != null && !um.isUserUnlocked()) return null;
        Map<String, Integer> states = new HashMap<>();
        int installed = 0;
        for (String pkg : named) {
            if (!looksLikePackage(pkg)) continue;
            int state = stateHere(context, pkg);
            if (state == UNKNOWN) return null;
            if (state == INSTALLED) installed++;
            states.put(pkg, state);
        }
        if (states.size() >= 3 && installed == 0) {
            DebugLog.d("Leftovers: every app in Shelter's settings looks uninstalled, not forgetting any");
            return null;
        }
        return states;
    }

    private static boolean looksLikePackage(String s) {
        return s != null && s.indexOf('.') > 0 && s.matches("[A-Za-z0-9_.]+");
    }

    // What this profile has of an app (stateHere)
    private static final int UNKNOWN = 0;    // Android could not tell
    private static final int INSTALLED = 1;  // installed; frozen (hidden), paused and switched-off apps are
    private static final int KEPT = 2;       // not installed, its data kept: archived, or uninstalled with "keep app data"
    private static final int GONE = 3;       // not installed, as far as Shelter can see

    // The app as this profile knows it: also uninstalled with its data kept, disabled, and
    // (Android 15+) archived. MATCH_DIRECT_BOOT_AWARE and _UNAWARE are missing from the flags
    // getApplicationInfo lists (so lint calls them wrong), but Android honours them there
    // (PackageManagerService's updateFlags): with both, an app is found whether or not this
    // profile's storage is unlocked.
    @SuppressLint("WrongConstant")
    private static ApplicationInfo applicationInfo(PackageManager pm, String pkg)
            throws PackageManager.NameNotFoundException {
        int flags = PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS
                | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS
                | PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;
        if (Build.VERSION.SDK_INT >= 35) {
            // Archived apps (Android 15+) are only shown when asked for
            return pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(
                    flags | PackageManager.MATCH_ARCHIVED_PACKAGES));
        }
        return pm.getApplicationInfo(pkg, flags);
    }

    // GONE is not proof that the app's data went too. Android may hide an archived app, or one
    // uninstalled with "keep app data", from Shelter (which does not hold QUERY_ALL_PACKAGES)
    // when no user has it installed; and for an app still installed for another user (a clone
    // whose copy here was removed) it does not say whether the data here was kept.
    private static int stateHere(Context context, String pkg) {
        ApplicationInfo info;
        try {
            info = applicationInfo(context.getPackageManager(), pkg);
        } catch (PackageManager.NameNotFoundException e) {
            return GONE;
        } catch (RuntimeException e) {
            return UNKNOWN;
        }
        if ((info.flags & ApplicationInfo.FLAG_INSTALLED) != 0) return INSTALLED;
        if (Build.VERSION.SDK_INT >= 35 && info.isArchived) return KEPT;
        // Installed for another user, the app's APK is still on the device. An app Android keeps
        // only the data of has none.
        String apk = info.sourceDir;
        try {
            if (apk == null || !new File(apk).exists()) return KEPT;
        } catch (SecurityException e) {
            return KEPT;
        }
        return GONE;
    }

    // ---- forgetting ----

    // Takes the gone packages out of the named settings. Main thread. Returns the settings that
    // changed.
    private static List<String> forget(Set<String> names, Set<String> gone) {
        LocalStorageManager store = LocalStorageManager.getInstance();
        Map<String, ?> all = new HashMap<>(store.getAll());
        List<String> changed = new ArrayList<>();
        for (String name : names) {
            if (name.endsWith("*")) {
                String prefix = name.substring(0, name.length() - 1);
                if (prefix.isEmpty()) continue;
                for (String key : all.keySet()) {
                    if (key.startsWith(prefix) && gone.contains(key.substring(prefix.length()))) {
                        store.remove(key);
                        changed.add(key);
                    }
                }
                continue;
            }
            Object value = all.get(name);
            if (!(value instanceof String)) continue;
            String raw = ((String) value).trim();
            try {
                if (raw.startsWith("[")) {
                    JSONArray a = new JSONArray(raw);
                    JSONArray kept = new JSONArray();
                    for (int i = 0; i < a.length(); i++) {
                        Object o = a.opt(i);
                        if (o instanceof String && gone.contains(o)) continue;
                        kept.put(o);
                    }
                    if (kept.length() != a.length()) {
                        store.setString(name, kept.toString());
                        changed.add(name);
                    }
                } else if (raw.startsWith("{")) {
                    JSONObject o = new JSONObject(raw);
                    boolean any = false;
                    for (String pkg : gone) {
                        if (o.has(pkg)) {
                            o.remove(pkg);
                            any = true;
                        }
                    }
                    if (any) {
                        store.setString(name, o.toString());
                        changed.add(name);
                    }
                }
            } catch (JSONException e) {
                // Not a list or object of apps after all: leave it
            }
        }
        return changed;
    }
}
