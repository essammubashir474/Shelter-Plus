package net.typeblog.shelter.plus;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// Work profile: the preinstalled apps Android copies into a new profile, and fix-ups for apps
// that misbehave because something is missing (or in the way) inside the profile.
// Hiding a preinstalled app is the same as freezing it: reversible at any time.
final class AppCareClean {
    private AppCareClean() {
    }

    static final String PREF_HIDDEN = "appcare_clean_hidden";        // hidden by this feature
    static final String PREF_TEXT_FIX = "appcare_fix_text_hidden";   // the HyperOS fix is on

    // HyperOS and MIUI 14: long-pressing text in a work app crashes it, because this text
    // toolbar helper reaches into the personal profile. Hiding it in the profile fixes it
    // (Island issue 468).
    static final String MIUI_TEXT_ACTION = "com.miuix.editor";

    // Extras that the phone maker or Google copy into a new profile, worth hiding there
    private static final Set<String> KNOWN_EXTRAS = new HashSet<>(Arrays.asList(
            // Google's media and add-on apps
            "com.google.android.youtube", "com.google.android.apps.youtube.music",
            "com.google.android.apps.youtube.kids", "com.google.android.videos", "com.google.android.music",
            "com.google.android.apps.tachyon", "com.google.android.apps.magazines",
            "com.google.android.apps.podcasts", "com.google.android.apps.subscriptions.red",
            "com.google.android.apps.books", "com.google.android.apps.fitness",
            "com.google.android.apps.chromecast.app", "com.google.android.apps.googleassistant",
            "com.google.android.apps.messaging",
            // Meta's hidden preinstall services, and preinstalled Facebook
            "com.facebook.appmanager", "com.facebook.services", "com.facebook.system", "com.facebook.katana",
            // Paid-for preinstalls
            "com.microsoft.skydrive", "com.microsoft.office.officehubrow", "com.microsoft.appmanager",
            "com.linkedin.android", "com.netflix.mediaclient", "com.netflix.partner.activation",
            "com.spotify.music", "com.amazon.mShop.android.shopping", "com.amazon.appmanager", "com.booking",
            // Xiaomi's ad and analytics services
            "com.miui.msa.global", "com.miui.analytics"));

    // Package prefixes of the phone makers' own apps
    private static final String[] BRAND_PREFIXES = {
            "com.hihonor.", "com.honor.", "com.huawei.", "com.miui.", "com.xiaomi.", "com.mi.", "com.duokan.",
            "com.samsung.", "com.sec.", "com.oppo.", "com.coloros.", "com.heytap.", "com.oplus.", "com.nearme.",
            "com.oneplus.", "com.realme.", "com.vivo.", "com.bbk.", "com.iqoo.", "com.motorola.", "com.transsion.",
            "com.hmdglobal.", "com.evenwell.", "com.sonymobile.", "com.asus.", "com.lenovo.", "com.zte.",
            "cn.nubia.", "com.lge."};

    // Apps people need in the profile too: offered, never suggested
    private static final String[] KEEP_WORDS = {"contacts", "dialer", "incall", "phone", "telecom", "camera",
            "gallery", "photo", "file", "document", "keyboard", "input", "launcher", "home", "clock", "calculator",
            "calendar", "mms", "messag", "browser", "chrome", "wallet", "pay", "nfc", "backup", "cloud", "account",
            "hwid", ".id", "hms", "store", "market", "update", "email", "mail", "scanner", "weather"};

    // Never offered and never hidden: the profile, or other apps, stop working without them
    private static final String[] NEVER_WORDS = {"permission", "installer", "securitycenter", "safecenter",
            "lbe.security", "systemmanager", "systemui", "settings", "provider", "webview", "inputmethod",
            "launcher"};
    private static final Set<String> NEVER = new HashSet<>(Arrays.asList(
            "android", "com.google.android.gms", "com.google.android.gsf", "com.android.vending.billing",
            "com.android.shell", "com.android.documentsui", "com.google.android.documentsui",
            "com.android.externalstorage", "com.android.phone", "com.android.server.telecom",
            "com.android.managedprovisioning", "com.google.android.apps.work.clouddpc",
            "moe.shizuku.privileged.api"));

    static boolean never(Context context, String pkg) {
        if (pkg.equals(context.getPackageName()) || NEVER.contains(pkg)) return true;
        String p = pkg.toLowerCase(Locale.ROOT);
        for (String w : NEVER_WORDS) if (p.contains(w)) return true;
        return false;
    }

    private static boolean brandApp(String pkg) {
        for (String prefix : BRAND_PREFIXES) if (pkg.startsWith(prefix)) return true;
        return false;
    }

    private static boolean keep(String pkg) {
        String p = pkg.toLowerCase(Locale.ROOT);
        for (String w : KEEP_WORDS) if (p.contains(w)) return true;
        return false;
    }

    static String brand() {
        String b = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        if (b.isEmpty()) return "Android";
        return b.substring(0, 1).toUpperCase(Locale.ROOT) + b.substring(1);
    }

    private static boolean isSystem(ApplicationInfo info) {
        return (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
    }

    // ---- commands ----

    // The preinstalled apps of this profile worth a look: the ones with an icon, the known extras
    // without one, and whatever this feature hid
    static Bundle list(Context context) {
        PackageManager pm = context.getPackageManager();
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        Set<String> withIcon = new HashSet<>();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(main, PackageManager.MATCH_DISABLED_COMPONENTS)) {
            withIcon.add(ri.activityInfo.packageName);
        }
        Set<String> ours = Plus.getSet(PREF_HIDDEN);
        List<Object[]> rows = new ArrayList<>();
        for (ApplicationInfo info : pm.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES
                | PackageManager.MATCH_DISABLED_COMPONENTS)) {
            String pkg = info.packageName;
            if (!isSystem(info) || (info.flags & ApplicationInfo.FLAG_INSTALLED) == 0) continue;
            if (never(context, pkg)) continue;
            boolean byUs = ours.contains(pkg);
            boolean known = KNOWN_EXTRAS.contains(pkg);
            if (!known && !withIcon.contains(pkg) && !byUs) continue;
            if (MIUI_TEXT_ACTION.equals(pkg)) continue;   // a fix-up of its own
            if (!byUs && Utility.isInputMethod(context, pkg)) continue;
            boolean hidden;
            try {
                hidden = dpm.isApplicationHidden(admin, pkg);
            } catch (RuntimeException e) {
                hidden = false;
            }
            boolean recommended = known || (brandApp(pkg) && !keep(pkg));
            rows.add(new Object[]{pkg, net.typeblog.shelter.util.AppLocales.label(pm, info).toString(), recommended, hidden, byUs});
        }
        // Suggestions first, then by name
        rows.sort((a, b) -> {
            boolean ra = (Boolean) a[2], rb = (Boolean) b[2];
            if (ra != rb) return ra ? -1 : 1;
            return ((String) a[1]).compareToIgnoreCase((String) b[1]);
        });
        int n = rows.size();
        String[] pkgs = new String[n], labels = new String[n];
        boolean[] recommended = new boolean[n], hidden = new boolean[n], byUs = new boolean[n];
        for (int i = 0; i < n; i++) {
            Object[] row = rows.get(i);
            pkgs[i] = (String) row[0];
            labels[i] = (String) row[1];
            recommended[i] = (Boolean) row[2];
            hidden[i] = (Boolean) row[3];
            byUs[i] = (Boolean) row[4];
        }
        Bundle r = PlusCommands.ok();
        r.putString("brand", brand());
        r.putStringArray("packages", pkgs);
        r.putStringArray("labels", labels);
        r.putBooleanArray("recommended", recommended);
        r.putBooleanArray("hidden", hidden);
        r.putBooleanArray("hiddenByShelter", byUs);
        return r;
    }

    static Bundle hide(Context context, String[] packages) {
        if (packages == null || packages.length == 0) return PlusCommands.error("Missing argument: packages");
        PackageManager pm = context.getPackageManager();
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        Set<String> ours = Plus.getSet(PREF_HIDDEN);
        List<String> done = new ArrayList<>(), refused = new ArrayList<>();
        for (String pkg : packages) {
            try {
                ApplicationInfo info = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                // Only preinstalled apps; the user's own apps are frozen the usual way
                if (!isSystem(info) || never(context, pkg) || Utility.isInputMethod(context, pkg)) {
                    refused.add(pkg);
                    continue;
                }
                if (dpm.isApplicationHidden(admin, pkg) || dpm.setApplicationHidden(admin, pkg, true)) {
                    done.add(pkg);
                    ours.add(pkg);
                } else {
                    refused.add(pkg);
                }
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                DebugLog.e("Clean-up: could not hide " + pkg, e);
                refused.add(pkg);
            }
        }
        Plus.putSet(PREF_HIDDEN, ours);
        Bundle r = PlusCommands.ok();
        r.putStringArray("hidden", Plus.toArray(done));
        r.putStringArray("refused", Plus.toArray(refused));
        return r;
    }

    // Show again: the given apps, or (all=true) everything this feature hid
    static Bundle show(Context context, String[] packages, boolean all) {
        Set<String> ours = Plus.getSet(PREF_HIDDEN);
        List<String> wanted = all ? new ArrayList<>(ours)
                : packages == null ? new ArrayList<>() : Arrays.asList(packages);
        if (wanted.isEmpty() && !all) return PlusCommands.error("Missing argument: packages (or all=true)");
        PackageManager pm = context.getPackageManager();
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        List<String> done = new ArrayList<>(), refused = new ArrayList<>();
        for (String pkg : wanted) {
            try {
                ApplicationInfo info = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                if (!isSystem(info)) {
                    refused.add(pkg);
                    continue;
                }
                if (!dpm.isApplicationHidden(admin, pkg) || dpm.setApplicationHidden(admin, pkg, false)) {
                    done.add(pkg);
                    ours.remove(pkg);
                } else {
                    refused.add(pkg);
                }
            } catch (PackageManager.NameNotFoundException e) {
                // Gone (removed with an update): forget it
                ours.remove(pkg);
                refused.add(pkg);
            } catch (RuntimeException e) {
                DebugLog.e("Clean-up: could not show " + pkg, e);
                refused.add(pkg);
            }
        }
        Plus.putSet(PREF_HIDDEN, ours);
        Bundle r = PlusCommands.ok();
        r.putStringArray("shown", Plus.toArray(done));
        r.putStringArray("refused", Plus.toArray(refused));
        return r;
    }

    // ---- fix-ups ----

    // Things a work app may ask Android for. Each is answered by an app of the phone that may be
    // missing from the profile; Android then hands the request over to the personal side (or says
    // that no app can do it), which some apps do not survive.
    static Intent[] intentsFor(String kind) {
        switch (kind) {
            case "camera":
                return new Intent[]{new Intent(MediaStore.ACTION_IMAGE_CAPTURE), new Intent(MediaStore.ACTION_VIDEO_CAPTURE)};
            case "gallery":
                return new Intent[]{new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI),
                        new Intent(Intent.ACTION_VIEW).setType("image/*")};
            case "browser":
                return new Intent[]{new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.org/"))
                        .addCategory(Intent.CATEGORY_BROWSABLE)};
            case "dialer":
                return new Intent[]{new Intent(Intent.ACTION_DIAL, Uri.parse("tel:123"))};
            default:
                return null;
        }
    }

    static final String[] KINDS = {"camera", "gallery", "browser", "dialer"};
    static final String[] PLAY = {"com.android.vending", "com.google.android.gms", "com.google.android.gsf"};

    // "inside" (an app of the profile answers), "personal" (handed over to the personal side) or
    // "none" (no app at all)
    static String state(Context context, String kind) {
        Intent[] intents = intentsFor(kind);
        if (intents == null) return "none";
        PackageManager pm = context.getPackageManager();
        List<ResolveInfo> found = pm.queryIntentActivities(intents[0], 0);
        boolean inside = false, forwarded = false;
        for (ResolveInfo ri : found) {
            // The system's forwarder to the other profile belongs to "android"
            if ("android".equals(ri.activityInfo.packageName) || ri.activityInfo.name.contains("IntentForwarder")) {
                forwarded = true;
            } else if (!ri.activityInfo.packageName.equals(context.getPackageName())) {
                inside = true;
            }
        }
        return inside ? "inside" : forwarded ? "personal" : "none";
    }

    static boolean playInside(Context context) {
        PackageManager pm = context.getPackageManager();
        for (String pkg : PLAY) {
            try {
                ApplicationInfo info = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                if ((info.flags & ApplicationInfo.FLAG_INSTALLED) == 0 || !info.enabled) return false;
                if (Plus.isFrozen(context, pkg)) return false;
            } catch (PackageManager.NameNotFoundException e) {
                return false;
            }
        }
        return true;
    }

    // Is the Play Store on this phone at all (on the personal side it shows in the profile too)?
    static boolean playOnPhone(Context context) {
        try {
            context.getPackageManager().getApplicationInfo("com.android.vending", PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static boolean textActionPresent(Context context) {
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(MIUI_TEXT_ACTION,
                    PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return (info.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static Bundle fixups(Context context) {
        Bundle r = PlusCommands.ok();
        for (String kind : KINDS) r.putString(kind, state(context, kind));
        r.putBoolean("playInside", playInside(context));
        r.putBoolean("playOnPhone", playOnPhone(context));
        boolean text = textActionPresent(context);
        r.putBoolean("textActionPresent", text);
        r.putBoolean("textFixOn", text && Plus.isFrozen(context, MIUI_TEXT_ACTION));
        return r;
    }

    // Turn on, inside the profile, the phone's own app for one kind of request
    static Bundle fixSystemApps(Context context, String kind) {
        if (kind == null) return PlusCommands.error("Missing argument: kind");
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        int count = 0;
        if ("play".equals(kind)) {
            List<String> failed = new ArrayList<>();
            for (String pkg : PLAY) {
                try {
                    dpm.enableSystemApp(admin, pkg);
                } catch (RuntimeException e) {
                    // Not a system app on this phone, or there already: unfreezing may still help
                    DebugLog.e("Fix-up: could not turn on " + pkg, e);
                }
                try {
                    if (dpm.isApplicationHidden(admin, pkg)) dpm.setApplicationHidden(admin, pkg, false);
                    if (Plus.isFrozen(context, pkg)) failed.add(pkg);
                    else count++;
                } catch (RuntimeException e) {
                    DebugLog.e("Fix-up: could not unfreeze " + pkg, e);
                    failed.add(pkg);
                }
            }
            Bundle r = PlusCommands.ok();
            r.putInt("count", count);
            r.putStringArray("failed", Plus.toArray(failed));
            r.putBoolean("fixed", playInside(context));
            return r;
        }
        Intent[] intents = intentsFor(kind);
        if (intents == null) return PlusCommands.error("Unknown kind " + kind + " (camera, gallery, browser, dialer, play)");
        for (Intent intent : intents) {
            try {
                count += dpm.enableSystemApp(admin, intent);
            } catch (RuntimeException e) {
                DebugLog.e("Fix-up: could not turn on the apps for " + intent, e);
            }
        }
        // Apps that were there but frozen by hand count too
        for (Intent intent : intents) {
            for (ResolveInfo ri : context.getPackageManager().queryIntentActivities(intent,
                    PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS)) {
                String pkg = ri.activityInfo.packageName;
                if ("android".equals(pkg) || pkg.equals(context.getPackageName())) continue;
                try {
                    if (dpm.isApplicationHidden(admin, pkg) && isSystem(ri.activityInfo.applicationInfo)) {
                        dpm.setApplicationHidden(admin, pkg, false);
                        count++;
                    }
                } catch (RuntimeException e) {
                    // Leave it
                }
            }
        }
        Bundle r = PlusCommands.ok();
        r.putInt("count", count);
        String state = state(context, kind);
        r.putString("state", state);
        r.putBoolean("fixed", "inside".equals(state));
        return r;
    }

    static Bundle fixTextSelection(Context context, boolean on) {
        if (!textActionPresent(context)) {
            return PlusCommands.error(context.getString(net.typeblog.shelter.R.string.appcare_fix_text_absent));
        }
        try {
            boolean done = Plus.dpm(context).setApplicationHidden(Plus.admin(context), MIUI_TEXT_ACTION, on);
            Plus.store().setBoolean(PREF_TEXT_FIX, on && done);
            Bundle r = done ? PlusCommands.ok() : PlusCommands.error("Android refused");
            r.putBoolean("on", Plus.isFrozen(context, MIUI_TEXT_ACTION));
            return r;
        } catch (RuntimeException e) {
            return PlusCommands.error(e.toString());
        }
    }
}
