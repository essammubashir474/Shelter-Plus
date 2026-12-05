package net.typeblog.shelter.plus;

import android.Manifest;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.UserManager;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.ProfilePolicies;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Work-profile checks of the "Second phone life" page: bank and UPI apps that verify the SIM by
// SMS (idea 60), the driver set-up (62), games in both spaces (63), Quick Share (58) and the
// assisted space for older relatives (68).
//
// The assisted space and the team kit (LifeKit) switch some of the same restrictions on. Each
// remembers which ones it switched on itself and lifts only those, and only when the other one
// does not want them any more; a restriction that was already on (the user's) is never lifted.
public final class LifeChecks {
    private LifeChecks() {
    }

    // ---- SIM binding (idea 60) ----

    // UPI, wallet and bank apps known to bind the account to the SIM with an SMS sent from the
    // phone. Any other app that asks to send SMS is listed as well.
    static final Set<String> SIM_BOUND = new HashSet<>(Arrays.asList(
            "com.google.android.apps.nbu.paisa.user",   // Google Pay (India)
            "com.phonepe.app",                          // PhonePe
            "net.one97.paytm",                          // Paytm
            "in.org.npci.upiapp",                       // BHIM
            "com.dreamplug.androidapp",                 // CRED
            "com.mobikwik_new",                         // MobiKwik
            "com.sbi.lotusintouch",                     // YONO SBI
            "com.csam.icici.bank.imobile",              // iMobile Pay (ICICI)
            "com.snapwork.hdfc",                        // HDFC Bank
            "com.axis.mobile",                          // Axis Mobile
            "com.msf.kbank.mobile",                     // Kotak
            "com.techlogix.mobilinkcustomer",           // JazzCash
            "pk.com.telenor.phoenix",                   // Easypaisa
            "com.safaricom.mpesa.lifestyle"));          // M-PESA

    private static boolean requests(PackageInfo info, String permission) {
        if (info.requestedPermissions == null) return false;
        for (String p : info.requestedPermissions) if (permission.equals(p)) return true;
        return false;
    }

    private static boolean granted(PackageManager pm, String pkg, String permission) {
        return pm.checkPermission(permission, pkg) == PackageManager.PERMISSION_GRANTED;
    }

    static Bundle simCheck(Context context) {
        PackageManager pm = context.getPackageManager();
        ArrayList<String> pkgs = new ArrayList<>(), labels = new ArrayList<>();
        List<Boolean> known = new ArrayList<>(), sms = new ArrayList<>(), smsOk = new ArrayList<>(), phoneOk = new ArrayList<>();
        for (ApplicationInfo app : Plus.userApps(context)) {
            PackageInfo info;
            try {
                info = pm.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS);
            } catch (PackageManager.NameNotFoundException e) {
                continue;
            }
            boolean wantsSms = requests(info, Manifest.permission.SEND_SMS);
            boolean isKnown = SIM_BOUND.contains(app.packageName);
            if (!wantsSms && !isKnown) continue;
            pkgs.add(app.packageName);
            labels.add(net.typeblog.shelter.util.AppLocales.label(pm, app).toString());
            known.add(isKnown);
            sms.add(wantsSms);
            smsOk.add(wantsSms && granted(pm, app.packageName, Manifest.permission.SEND_SMS));
            phoneOk.add(granted(pm, app.packageName, Manifest.permission.READ_PHONE_STATE));
        }
        Bundle r = PlusCommands.ok();
        r.putStringArrayList("packages", pkgs);
        r.putStringArrayList("labels", labels);
        r.putBooleanArray("known", toArray(known));
        r.putBooleanArray("requestsSms", toArray(sms));
        r.putBooleanArray("smsAllowed", toArray(smsOk));
        r.putBooleanArray("phoneAllowed", toArray(phoneOk));
        UserManager um = context.getSystemService(UserManager.class);
        r.putBoolean("smsBlocked", um != null && um.hasUserRestriction(UserManager.DISALLOW_SMS));
        r.putBoolean("telephony", pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY));
        return r;
    }

    private static boolean[] toArray(List<Boolean> list) {
        boolean[] out = new boolean[list.size()];
        for (int i = 0; i < out.length; i++) out[i] = list.get(i);
        return out;
    }

    // Give one app the SMS and phone-state permissions it asks for (only those). Android may still
    // refuse SMS inside a work profile, or keep SMS permissions for apps it did not install itself.
    static Bundle simAllow(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) return PlusCommands.error("Missing argument: package");
        PackageManager pm = context.getPackageManager();
        PackageInfo info;
        try {
            info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
        } catch (PackageManager.NameNotFoundException e) {
            return PlusCommands.error("Not in the work profile: " + pkg);
        }
        List<String> wanted = new ArrayList<>(Arrays.asList(Manifest.permission.SEND_SMS,
                Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS, Manifest.permission.READ_PHONE_STATE));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) wanted.add(Manifest.permission.READ_PHONE_NUMBERS);
        ArrayList<String> given = new ArrayList<>(), refused = new ArrayList<>();
        for (String p : wanted) {
            if (!requests(info, p)) continue;
            boolean ok = false;
            try {
                ok = Plus.dpm(context).setPermissionGrantState(Plus.admin(context), pkg, p,
                        DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
            } catch (RuntimeException e) {
                DebugLog.e("SIM helper: could not allow " + p + " for " + pkg, e);
            }
            (ok ? given : refused).add(p.substring(p.lastIndexOf('.') + 1));
        }
        Bundle r = PlusCommands.ok();
        r.putStringArrayList("allowed", given);
        r.putStringArrayList("refused", refused);
        return r;
    }

    // ---- driver set-up (idea 62) ----

    static Bundle driverCheck(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) return PlusCommands.error("Missing argument: package");
        PackageManager pm = context.getPackageManager();
        PackageInfo info;
        try {
            info = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS | PackageManager.MATCH_UNINSTALLED_PACKAGES);
        } catch (PackageManager.NameNotFoundException e) {
            return PlusCommands.error("Not in the work profile: " + pkg);
        }
        Bundle r = PlusCommands.ok();
        r.putString("label", Plus.label(context, pkg));
        r.putBoolean("frozen", Plus.isFrozen(context, pkg));
        r.putBoolean("paused", Plus.isPaused(context, pkg));
        r.putBoolean("autoFreeze", Arrays.asList(FreezeAutomation.autoPackages(context)).contains(pkg));
        r.putBoolean("limited", Focus.minuteLimits().containsKey(pkg) || Focus.openLimits().containsKey(pkg));
        r.putBoolean("internetOnlyOpen", Plus.getSet(Quarantine.PREF_FG_NET).contains(pkg));
        r.putBoolean("location", granted(pm, pkg, Manifest.permission.ACCESS_FINE_LOCATION)
                || granted(pm, pkg, Manifest.permission.ACCESS_COARSE_LOCATION));
        boolean wantsBackground = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && requests(info, Manifest.permission.ACCESS_BACKGROUND_LOCATION);
        r.putBoolean("wantsBackgroundLocation", wantsBackground);
        r.putBoolean("backgroundLocation", wantsBackground
                && granted(pm, pkg, Manifest.permission.ACCESS_BACKGROUND_LOCATION));
        // An app that does not ask for notifications (Android 13 and later) has nothing to allow:
        // fine, and nothing Shelter or the user could change
        boolean wantsNotifications = Build.VERSION.SDK_INT < 33
                || requests(info, Manifest.permission.POST_NOTIFICATIONS);
        r.putBoolean("wantsNotifications", wantsNotifications);
        r.putBoolean("notifications", Build.VERSION.SDK_INT < 33 || !wantsNotifications
                || granted(pm, pkg, Manifest.permission.POST_NOTIFICATIONS));
        PowerManager power = context.getSystemService(PowerManager.class);
        r.putBoolean("batteryUnrestricted", power != null && power.isIgnoringBatteryOptimizations(pkg));
        return r;
    }

    // What the profile owner can do for a driver app: wake it, lift Shelter's own limits on it,
    // let it reach the internet in the background and allow its notifications. Location "all the
    // time" and the battery exemption are the user's to switch on (Android 12 and later refuse
    // them to a profile owner); the page sends the user there. With Shizuku, the personal side
    // lifts battery saving itself (FeatLife.driverBattery, main.driverBattery).
    static Bundle driverSetup(Context context, String pkg) {
        Bundle check = driverCheck(context, pkg);
        if (!check.getBoolean("ok")) return check;
        List<String> one = Collections.singletonList(pkg);
        Plus.setFrozen(context, one, false);
        Plus.setPaused(context, one, false);
        if (Focus.minuteLimits().containsKey(pkg)) Focus.setLimit(context, pkg, 0);
        if (Focus.openLimits().containsKey(pkg)) Focus.setOpenLimit(context, pkg, 0);
        if (check.getBoolean("internetOnlyOpen")) Quarantine.setInSet(context, Quarantine.PREF_FG_NET, pkg, false);
        // Never frozen by Shelter's automation (screen off, leaving the app, focus sessions)
        if (check.getBoolean("autoFreeze")) FreezeAutomation.setRule(context, pkg, FreezeAutomation.RULE_NEVER);
        if (Build.VERSION.SDK_INT >= 33 && check.getBoolean("wantsNotifications")) {
            try {
                Plus.dpm(context).setPermissionGrantState(Plus.admin(context), pkg,
                        Manifest.permission.POST_NOTIFICATIONS, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
            } catch (RuntimeException e) {
                DebugLog.e("Driver set-up: could not allow notifications for " + pkg, e);
            }
        }
        DebugLog.d("Driver set-up done for " + pkg);
        return driverCheck(context, pkg);
    }

    // ---- games in both spaces (idea 63) ----

    @SuppressWarnings("deprecation")
    static Bundle games(Context context) {
        PackageManager pm = context.getPackageManager();
        ArrayList<String> pkgs = new ArrayList<>(), labels = new ArrayList<>();
        for (ApplicationInfo app : Plus.userApps(context)) {
            boolean game = (app.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) game |= app.category == ApplicationInfo.CATEGORY_GAME;
            if (!game) continue;
            pkgs.add(app.packageName);
            labels.add(net.typeblog.shelter.util.AppLocales.label(pm, app).toString());
        }
        Bundle r = PlusCommands.ok();
        r.putStringArrayList("packages", pkgs);
        r.putStringArrayList("labels", labels);
        return r;
    }

    // ---- Quick Share through the personal side (idea 58) ----

    static final String QUICK_SHARE_ACTIVITY = "net.typeblog.shelter.ui.QuickShareActivity";

    static Bundle quickShare(Context context, Bundle args) {
        ComponentName c = new ComponentName(context.getPackageName(), QUICK_SHARE_ACTIVITY);
        PackageManager pm = context.getPackageManager();
        if (args.containsKey("on")) {
            // Anything else than true or false is refused, not read as "hide"
            if (!(args.get("on") instanceof Boolean)) return PlusCommands.error("on must be true or false");
            boolean on = args.getBoolean("on");
            try {
                pm.setComponentEnabledSetting(c, on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
            } catch (RuntimeException e) {
                return PlusCommands.error(e.toString());
            }
        }
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", pm.getComponentEnabledSetting(c) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED);
        r.putString("target", quickSharePackage(context));
        return r;
    }

    // The Quick Share of this phone: Samsung's own, or Google's (part of Play services)
    public static String quickSharePackage(Context context) {
        PackageManager pm = context.getPackageManager();
        for (String p : new String[]{"com.samsung.android.app.sharelive", "com.google.android.gms"}) {
            try {
                pm.getApplicationInfo(p, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                return p;
            } catch (PackageManager.NameNotFoundException e) {
                // Not on this phone
            }
        }
        return "";
    }

    // ---- assisted space for older relatives (idea 68) ----

    // The work-profile part: no apps from unknown sources, and no screenshots or screen sharing of
    // work apps (scammers ask people to share their screen while they open the bank). Installing
    // from the store stays allowed on purpose: Android's "no installing" also stops every update,
    // and a banking app that cannot update soon stops working or keeps its security holes.
    static final String[] ASSISTED_POLICIES = {ProfilePolicies.BLOCK_UNKNOWN_SOURCES,
            ProfilePolicies.BLOCK_SCREENSHOTS};
    static final String PREF_ASSISTED = "life_assisted";                    // the assisted space is on
    static final String PREF_ASSISTED_POLICIES = "life_assisted_policies";  // restrictions it switched on itself

    static Bundle assisted(Context context, boolean on) {
        Set<String> mine = Plus.getSet(PREF_ASSISTED_POLICIES);
        ArrayList<String> failed = new ArrayList<>();
        if (on) {
            for (String key : ASSISTED_POLICIES) {
                // Already on (the user's own choice, or a team kit's): not ours, never lifted by us
                if (ProfilePolicies.get(key)) continue;
                String error = ProfilePolicies.set(context, key, true);
                if (error == null) mine.add(key);
                else failed.add(key + ": " + error);
            }
            Plus.store().setBoolean(PREF_ASSISTED, true);
        } else {
            // Lift only what the assisted space switched on itself. If the team kit wants it too,
            // it stays on and becomes the kit's (lifted when the job is left).
            Set<String> kitWants = LifeKit.wantedPolicies();
            Set<String> kitOwns = Plus.getSet(LifeKit.PREF_KIT_POLICIES);
            for (String key : new ArrayList<>(mine)) {
                if (kitWants.contains(key)) {
                    kitOwns.add(key);
                    mine.remove(key);
                    continue;
                }
                String error = ProfilePolicies.set(context, key, false);
                if (error == null) mine.remove(key);
                else failed.add(key + ": " + error);
            }
            Plus.putSet(LifeKit.PREF_KIT_POLICIES, kitOwns);
            // Stays on while something could not be lifted, so that turning it off can be tried again
            Plus.store().setBoolean(PREF_ASSISTED, !mine.isEmpty());
        }
        Plus.putSet(PREF_ASSISTED_POLICIES, mine);
        Bundle r = failed.isEmpty() ? PlusCommands.ok() : PlusCommands.error(String.join("; ", failed));
        r.putBoolean("on", assistedOn());
        r.putStringArrayList("missing", assistedMissing());
        return r;
    }

    static boolean assistedOn() {
        return Plus.store().getBoolean(PREF_ASSISTED, false);
    }

    // Restrictions of the assisted space that are off right now (switched off elsewhere since)
    static ArrayList<String> assistedMissing() {
        ArrayList<String> out = new ArrayList<>();
        for (String key : ASSISTED_POLICIES) if (!ProfilePolicies.get(key)) out.add(key);
        return out;
    }

    // The team kit is leaving: the assisted space keeps what it wants of the kit's restrictions
    // (they become its own, lifted when it is turned off). Returns the ones it took over.
    static Set<String> takeOver(Set<String> keys) {
        Set<String> taken = new HashSet<>();
        if (!assistedOn()) return taken;
        for (String key : ASSISTED_POLICIES) if (keys.contains(key)) taken.add(key);
        if (taken.isEmpty()) return taken;
        Set<String> mine = Plus.getSet(PREF_ASSISTED_POLICIES);
        mine.addAll(taken);
        Plus.putSet(PREF_ASSISTED_POLICIES, mine);
        return taken;
    }
}
