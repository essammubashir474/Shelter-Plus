package net.typeblog.shelter.plus;

import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.Utility;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// Work-profile checks and screens of the "Set-up and trust" group: set-up by goal (idea 94), the
// Android 17 check (95), reporting how an app behaves (97) and the profile's own settings (99)
final class GuideChecks {
    private GuideChecks() {
    }

    // ---- set-up by goal ----

    static final String PREF_GOAL = "plus_guide_goal";
    // "explore": just looking around; it switches nothing on. "none": on my own, no steps at all.
    static final Set<String> GOALS = new HashSet<>(Arrays.asList("second", "untrusted", "kids", "work", "privacy",
            "explore", "none"));
    // Steps the user marked as done by hand (or skips). They count for every goal that has them.
    static final String PREF_TICKED = "plus_guide_ticked";
    static final Set<String> STEPS = new java.util.TreeSet<>(Arrays.asList("dual", "codes", "keyboard", "passwords", "notify",
            "battery", "apps", "quarantine", "strict", "usage", "kids", "limits", "lock", "modes", "filter",
            "permissions", "freeze"));

    static Bundle setStep(Context context, String step, boolean done) {
        if (!STEPS.contains(step)) return PlusCommands.error("step must be one of " + String.join(", ", STEPS));
        Set<String> ticked = new HashSet<>(Plus.getSet(PREF_TICKED));
        if (done ? ticked.add(step) : ticked.remove(step)) Plus.putSet(PREF_TICKED, ticked);
        return goalStatus(context);
    }

    static Bundle setGoal(Context context, String goal) {
        if (goal == null || !GOALS.contains(goal)) {
            return PlusCommands.error("goal must be one of second, untrusted, kids, work, privacy, explore, none");
        }
        Plus.store().setString(PREF_GOAL, goal);
        ArrayList<String> applied = new ArrayList<>();
        // Untrusted apps and privacy: new apps start with camera, microphone, location and
        // contacts refused ("strict start"). The rest of a goal needs the user's own choices.
        // Not when the user has skipped that step.
        if (("untrusted".equals(goal) || "privacy".equals(goal)) && !Plus.store().getBoolean(Quarantine.PREF_STRICT, false)
                && !Plus.getSet(PREF_TICKED).contains("strict")) {
            Plus.store().setBoolean(Quarantine.PREF_STRICT, true);
            Set<String> seen = new HashSet<>();
            for (ApplicationInfo info : Plus.userApps(context)) seen.add(info.packageName);
            Plus.putSet(Quarantine.PREF_SEEN, seen);
            Watch.sync(context);
            applied.add("strictStart");
        }
        Bundle r = goalStatus(context);
        r.putStringArrayList("applied", applied);
        return r;
    }

    static Bundle goalStatus(Context context) {
        Bundle r = PlusCommands.ok();
        r.putString("goal", Plus.store().getString(PREF_GOAL, ""));
        r.putStringArrayList("ticked", new ArrayList<>(Plus.getSet(PREF_TICKED)));
        // Only the apps the user put there count as "apps in the work profile"
        List<ApplicationInfo> apps = Plus.addedApps(context);
        r.putInt("apps", apps.size());
        int frozen = 0;
        for (ApplicationInfo info : apps) if (Plus.isFrozen(context, info.packageName)) frozen++;
        r.putInt("frozen", frozen);
        String ime = "";
        try {
            String s = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (s != null && s.contains("/")) ime = s.substring(0, s.indexOf('/'));
        } catch (RuntimeException e) {
            // Unknown
        }
        r.putString("keyboard", ime);
        r.putString("keyboardLabel", ime.isEmpty() ? "" : Plus.label(context, ime));
        r.putString("passwords", passwordManager(context));
        r.putBoolean("strictStart", Plus.store().getBoolean(Quarantine.PREF_STRICT, false));
        r.putInt("quarantined", Plus.getSet(Quarantine.PREF_QUARANTINE).size());
        r.putInt("deniedGroups", Plus.getSet(Quarantine.PREF_DENIED_GROUPS).size());
        r.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
        r.putBoolean("relay", Plus.store().getBoolean(WorkNotificationService.PREF_RELAY, false));
        r.putInt("muted", Plus.getSet(WorkNotificationService.PREF_MUTED).size());
        r.putBoolean("listener", PlusCommands.hasListenerAccess(context));
        r.putBoolean("link", Link.available());
        r.putBoolean("filter", Plus.store().getBoolean(DnsFilter.PREF_ON, false));
        int modes = 0;
        boolean kids = false;
        for (Modes.Mode m : Modes.all()) {
            modes++;
            if (m.kids) kids = true;
        }
        r.putInt("modes", modes);
        r.putBoolean("kidsMode", kids);
        r.putInt("limits", Focus.limits().size());
        r.putInt("autoFreeze", FreezeAutomation.autoPackages(context).length);
        int separate = -1;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                separate = Plus.dpm(context).isUsingUnifiedPassword(Plus.admin(context)) ? 0 : 1;
            } catch (RuntimeException e) {
                // Unknown on this phone
            }
        }
        r.putInt("separateLock", separate);   // 1 yes, 0 no, -1 unknown
        return r;
    }

    // The password manager (autofill service) of this profile, as a package name, or ""
    private static String passwordManager(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                android.view.autofill.AutofillManager af = context.getSystemService(android.view.autofill.AutofillManager.class);
                ComponentName c = af == null ? null : af.getAutofillServiceComponentName();
                if (c != null) return c.getPackageName();
            } catch (RuntimeException e) {
                // Not told on this phone; try the setting
            }
        }
        try {
            String s = Settings.Secure.getString(context.getContentResolver(), "autofill_service");
            if (s != null && s.contains("/")) return s.substring(0, s.indexOf('/'));
        } catch (RuntimeException e) {
            // Not readable
        }
        return "";
    }

    // ---- the Android 17 check ----

    static final String LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK";

    static Bundle android17(Context context) {
        Bundle r = PlusCommands.ok();
        r.putInt("sdk", Build.VERSION.SDK_INT);
        PackageManager pm = context.getPackageManager();
        DevicePolicyManager dpm = Plus.dpm(context);
        ArrayList<String> lanApps = new ArrayList<>(), lanLabels = new ArrayList<>();
        ArrayList<String> lanRefused = new ArrayList<>();
        int targets37 = 0;
        for (ApplicationInfo info : Plus.userApps(context)) {
            if (info.targetSdkVersion >= 37) targets37++;
            try {
                PackageInfo p = pm.getPackageInfo(info.packageName,
                        PackageManager.GET_PERMISSIONS | PackageManager.MATCH_UNINSTALLED_PACKAGES);
                if (p.requestedPermissions == null || !Arrays.asList(p.requestedPermissions).contains(LOCAL_NETWORK)) continue;
                lanApps.add(info.packageName);
                lanLabels.add(net.typeblog.shelter.util.AppLocales.label(pm, info).toString());
                // A frozen app's permissions cannot be judged until it is unfrozen
                if (Plus.isFrozen(context, info.packageName)) continue;
                boolean granted = pm.checkPermission(LOCAL_NETWORK, info.packageName) == PackageManager.PERMISSION_GRANTED;
                if (!granted) lanRefused.add(info.packageName);
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                // Gone meanwhile
            }
        }
        r.putStringArrayList("localNetworkApps", lanApps);
        r.putStringArrayList("localNetworkLabels", lanLabels);
        r.putStringArrayList("localNetworkMissing", lanRefused);
        r.putInt("appsTargeting17", targets37);
        int certs = 0;
        try {
            List<byte[]> installed = dpm.getInstalledCaCerts(Plus.admin(context));
            certs = installed == null ? 0 : installed.size();
        } catch (RuntimeException e) {
            // Unknown
        }
        r.putInt("caCerts", certs);
        return r;
    }

    // ---- the profile's own settings screens ----

    static final String[] SCREENS = {"accounts", "keyboard", "passwords", "notifications", "defaults", "storage",
            "apps", "location", "google", "lock", "privacy", "usage", "notificationAccess", "battery", "connected",
            "workProfile", "home"};

    // Which screens can be asked for, with candidates in order; the first one this phone has wins
    private static List<Intent> candidates(Context context, String screen, String pkg) {
        List<Intent> c = new ArrayList<>();
        switch (screen) {
            case "accounts":
                c.add(new Intent(Settings.ACTION_SYNC_SETTINGS));
                c.add(new Intent(Settings.ACTION_ADD_ACCOUNT));
                break;
            case "keyboard":
                c.add(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
                break;
            case "passwords":
                // Android 14: "Passwords, passkeys and accounts"; before: the autofill service
                if (Build.VERSION.SDK_INT >= 34) c.add(new Intent("android.settings.CREDENTIAL_PROVIDER"));
                c.add(new Intent("android.settings.AUTOFILL_SETTINGS"));
                // Work profiles often cannot open those two; since Android 14 the accounts page
                // is the same page ("Passwords, passkeys and accounts")
                if (Build.VERSION.SDK_INT >= 34) c.add(new Intent(Settings.ACTION_SYNC_SETTINGS));
                break;
            case "notifications":
                if (pkg != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    c.add(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, pkg));
                }
                c.add(new Intent("android.settings.ALL_APPS_NOTIFICATION_SETTINGS"));
                c.add(new Intent("android.settings.NOTIFICATION_SETTINGS"));
                break;
            case "defaults":
                c.add(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
                break;
            case "storage":
                c.add(new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
                break;
            case "apps":
                if (pkg != null) c.add(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
                c.add(new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS));
                break;
            case "location":
                c.add(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                break;
            case "google":
                c.addAll(googleSettings(context));
                break;
            case "lock":
                c.add(new Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD));
                c.add(new Intent(Settings.ACTION_SECURITY_SETTINGS));
                break;
            case "privacy":
                c.add(new Intent(Settings.ACTION_PRIVACY_SETTINGS));
                break;
            case "usage":
                c.add(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
                break;
            case "notificationAccess":
                c.add(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                break;
            case "battery":
                c.add(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                break;
            case "connected":
                // "Connected work and personal apps" (Android 11)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    if (pkg != null) {
                        c.add(new Intent("android.settings.MANAGE_CROSS_PROFILE_ACCESS", Uri.parse("package:" + pkg)));
                    }
                    c.add(new Intent("android.settings.MANAGE_CROSS_PROFILE_ACCESS"));
                }
                break;
            case "workProfile":
                // The work profile's own page (with "show work calendar events" on many phones)
                c.add(new Intent("android.settings.MANAGED_PROFILE_SETTINGS"));
                c.add(new Intent(Settings.ACTION_SYNC_SETTINGS));
                break;
            case "home":
                c.add(new Intent(Settings.ACTION_SETTINGS));
                break;
            default:
                break;
        }
        // Whatever the screen, the profile's settings app is better than nothing
        if (!"home".equals(screen) && !c.isEmpty()) c.add(new Intent(Settings.ACTION_SETTINGS));
        return c;
    }

    // Google's settings in this profile: the entry Google adds to the Settings app, Google's own
    // settings screen, and at least the app info of Google Play services
    private static List<Intent> googleSettings(Context context) {
        List<Intent> c = new ArrayList<>();
        final String gms = "com.google.android.gms";
        try {
            Intent q = new Intent("com.android.settings.action.EXTRA_SETTINGS").setPackage(gms);
            for (ResolveInfo ri : context.getPackageManager().queryIntentActivities(q, PackageManager.GET_META_DATA)) {
                if (ri.activityInfo == null || ri.activityInfo.metaData == null) continue;
                String category = ri.activityInfo.metaData.getString("com.android.settings.category");
                if (category != null && category.endsWith("ia.homepage")) {
                    c.add(new Intent().setClassName(ri.activityInfo.packageName, ri.activityInfo.name));
                }
            }
        } catch (RuntimeException e) {
            // Not listed; the fallbacks follow
        }
        c.add(new Intent().setClassName(gms, gms + ".app.settings.GoogleSettingsLink"));
        c.add(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + gms)));
        return c;
    }

    // Opens a settings screen of this profile. Needs a screen in front: it works when the
    // command arrives through Shelter's command screen (Shelter's pages and automation apps).
    static Bundle openSettings(Context context, String screen, String pkg) {
        if (screen == null || !Arrays.asList(SCREENS).contains(screen)) {
            return PlusCommands.error("screen must be one of " + String.join(", ", SCREENS));
        }
        if (!(context instanceof Activity)) {
            return PlusCommands.error("This command opens a screen; send it from Shelter or an automation app");
        }
        // Settings pages with a Personal and a Work tab read the user from these arguments. Without
        // them a page that opens inside the work profile shows the Personal tab.
        Bundle tab = new Bundle();
        tab.putInt("android.intent.extra.USER_ID", android.os.Process.myUserHandle().hashCode());
        for (Intent intent : candidates(context, screen, pkg)) {
            intent.putExtra(":settings:show_fragment_args", tab);
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                Bundle r = PlusCommands.ok();
                r.putString("opened", intent.getAction() != null ? intent.getAction()
                        : intent.getComponent() == null ? "" : intent.getComponent().flattenToShortString());
                return r;
            } catch (RuntimeException e) {
                // Not on this phone (or not open to other apps); try the next
            }
        }
        Toast.makeText(context, R.string.guide_settings_missing, Toast.LENGTH_LONG).show();
        return PlusCommands.error("This phone has no such screen in the work profile: " + screen);
    }

    // Opens an app's page in the work profile's app store, to install it there
    static Bundle openStore(Context context, String pkg) {
        if (pkg == null || !pkg.matches("[A-Za-z0-9_.]+")) return PlusCommands.error("Missing argument: package");
        if (!(context instanceof Activity)) {
            return PlusCommands.error("This command opens a screen; send it from Shelter or an automation app");
        }
        Intent[] tries = {
                new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg)),
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + pkg))};
        for (Intent intent : tries) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return PlusCommands.ok();
            } catch (RuntimeException e) {
                // No store, no browser: try the next
            }
        }
        Toast.makeText(context, R.string.guide_store_missing, Toast.LENGTH_LONG).show();
        return PlusCommands.error(context.getString(R.string.guide_store_missing));
    }

    // ---- "Report how an app behaves" (idea 97) ----

    static final Set<String> RESULTS = new HashSet<>(Arrays.asList("works", "fails", "fix"));

    static String deviceInfo(Context context) {
        String version = "?";
        try {
            version = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            // Unknown
        }
        return "Shelter Plus " + version + "\nAndroid " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                + Build.MANUFACTURER + " " + Build.MODEL;
    }

    // A ready GitHub issue for the compatibility list. Shelter sends nothing itself. Two ways to
    // hand it over: "url" carries the text in the link (so opening it sends the text to GitHub
    // and into the browser's history, though it is only published when submitted); "formUrl" is
    // the empty form, for the text pasted from the clipboard ("text").
    static Bundle reportUrl(Context context, String pkg, String result, String note) {
        if (pkg == null || pkg.isEmpty()) return PlusCommands.error("Missing argument: package");
        if (result == null || !RESULTS.contains(result)) return PlusCommands.error("result must be works, fails or fix");
        PackageManager pm = context.getPackageManager();
        PackageInfo info;
        try {
            info = pm.getPackageInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
        } catch (PackageManager.NameNotFoundException e) {
            return PlusCommands.error("Not in the work profile: " + pkg);
        }
        String label = Plus.label(context, pkg);
        String installer = null;
        try {
            installer = pm.getInstallerPackageName(pkg);
        } catch (RuntimeException e) {
            // Unknown
        }
        long code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? info.getLongVersionCode() : info.versionCode;
        String word = "works".equals(result) ? "Works" : "fails".equals(result) ? "Fails" : "Works with a fix";
        String title = "[Compatibility] " + label + ": " + word.toLowerCase(Locale.ROOT) + " in the work profile";
        StringBuilder body = new StringBuilder();
        body.append("**App:** ").append(label).append(" (`").append(pkg).append("`)\n");
        // Some apps have no version name
        body.append("**App version:** ").append(info.versionName == null ? "unknown" : info.versionName)
                .append(" (").append(code).append(")\n");
        body.append("**Installed from:** ").append(installer == null ? "unknown" : installer).append('\n');
        body.append("**Result:** ").append(word).append("\n\n");
        body.append("**What happens, or the fix:**\n").append(note == null || note.trim().isEmpty() ? "\n" : note.trim()).append("\n\n");
        body.append("**Phone:**\n").append(deviceInfo(context)).append('\n');
        String form = "https://github.com/" + Updater.REPO + "/issues/new";
        Uri uri = Uri.parse(form).buildUpon()
                .appendQueryParameter("title", title)
                .appendQueryParameter("body", body.toString()).build();
        Bundle r = PlusCommands.ok();
        r.putString("url", uri.toString());
        r.putString("formUrl", form);
        r.putString("text", title + "\n\n" + body);
        r.putString("title", title);
        r.putString("body", body.toString());
        r.putString("label", label);
        return r;
    }
}
