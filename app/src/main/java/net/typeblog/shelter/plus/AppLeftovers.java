package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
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
// belong to. Otherwise they would come back, unseen, if the app is installed again. An app that
// is only frozen (hidden) or paused is still installed and keeps them.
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
            // Installed again meanwhile (or Android cannot tell): keep everything
            if (!Boolean.FALSE.equals(installedHere(context, pkg))) return;
            Set<String> gone = new HashSet<>();
            gone.add(pkg);
            List<String> changed = forget(names(context), gone);
            if (!changed.isEmpty()) DebugLog.d("Leftovers: " + pkg + " was uninstalled, forgot it in " + changed);
        } catch (RuntimeException e) {
            DebugLog.e("Leftovers: could not forget an uninstalled app", e);
        }
    }

    // ---- now and then: apps whose removal Shelter missed ----

    private static final String PREF_SWEPT = "plus_leftovers_swept";   // when the last look ran (ms)
    // The apps these settings named that were installed at the last look. Only an app Shelter saw
    // installed is forgotten when it is gone: settings brought back from a backup wait for their
    // apps to be installed. (Never in a backup itself: SettingsBackup.)
    private static final String PREF_KNOWN = "plus_leftovers_known";
    private static final long SWEEP_EVERY = 12 * 60 * 60_000L;
    private static volatile boolean sSweeping = false;

    // At most every 12 hours, in the background: forget the apps named in these settings that are
    // no longer installed in this profile (Shelter was not running, or older, when they went).
    // Cheap to call: it returns at once when it is not time yet. Any thread.
    public static void sweepSoon(Context context) {
        try {
            long now = System.currentTimeMillis();
            long last = Plus.store().getLong(PREF_SWEPT, 0);
            if (sSweeping || (last <= now && now - last < SWEEP_EVERY)) return;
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
                // The very first look (no list yet) also clears what was left before Shelter
                // knew how to
                boolean first = !Plus.store().contains(PREF_KNOWN);
                Set<String> known = Plus.getSet(PREF_KNOWN);
                Set<String> installed = installedOf(app, named);
                main.post(() -> {
                    try {
                        Plus.store().setLong(PREF_SWEPT, System.currentTimeMillis());
                        if (installed == null) return;
                        Set<String> gone = new HashSet<>();
                        for (String pkg : named) {
                            if (looksLikePackage(pkg) && !installed.contains(pkg) && (first || known.contains(pkg))) {
                                gone.add(pkg);
                            }
                        }
                        Plus.putSet(PREF_KNOWN, installed);
                        if (gone.isEmpty()) return;
                        List<String> changed = forget(names, gone);
                        DebugLog.d("Leftovers: forgot " + gone.size() + " uninstalled app(s) in " + changed);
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

    // The named packages that are installed in this profile, or null when the answer cannot be
    // trusted (storage locked, Android could not tell, or every app looks gone, which points at
    // Android hiding them rather than at their removal)
    private static Set<String> installedOf(Context context, Set<String> named) {
        UserManager um = context.getSystemService(UserManager.class);
        if (um != null && !um.isUserUnlocked()) return null;
        Set<String> installed = new HashSet<>();
        int apps = 0;
        for (String pkg : named) {
            if (!looksLikePackage(pkg)) continue;
            apps++;
            Boolean here = installedHere(context, pkg);
            if (here == null) return null;
            if (here) installed.add(pkg);
        }
        if (apps >= 3 && installed.isEmpty()) {
            DebugLog.d("Leftovers: every app in Shelter's settings looks uninstalled, not forgetting any");
            return null;
        }
        return installed;
    }

    private static boolean looksLikePackage(String s) {
        return s != null && s.indexOf('.') > 0 && s.matches("[A-Za-z0-9_.]+");
    }

    // Installed for this profile? Frozen (hidden), paused and switched-off apps are. null: could
    // not tell.
    private static Boolean installedHere(Context context, String pkg) {
        try {
            int flags = PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS
                    | PackageManager.MATCH_DISABLED_UNTIL_USED_COMPONENTS
                    | PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(pkg, flags);
            return (info.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (RuntimeException e) {
            return null;
        }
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
