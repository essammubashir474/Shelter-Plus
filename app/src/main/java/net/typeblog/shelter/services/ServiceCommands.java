package net.typeblog.shelter.services;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PermissionInfo;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.UserManager;

import net.typeblog.shelter.receivers.ShelterDeviceAdminReceiver;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.ProfilePolicies;
import net.typeblog.shelter.util.Utility;

import java.io.ByteArrayInputStream;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// The many small operations one Shelter instance performs on behalf of the other, reached through
// IShelterService.call(). Keeping them behind one entry point avoids growing the AIDL interface
// by one method per switch.
// Every result carries "ok"; on failure "error" explains why.
public class ServiceCommands {
    public static final String GET_POLICIES = "getPolicies";
    public static final String SET_POLICY = "setPolicy";
    public static final String GET_STATUS = "getStatus";
    public static final String SET_PROFILE_NAME = "setProfileName";
    public static final String LOCK_NOW = "lockNow";
    public static final String SET_MAX_FAILED_FOR_WIPE = "setMaxFailedForWipe";
    public static final String WIPE_PROFILE = "wipeProfile";
    public static final String INSTALL_CA_CERT = "installCaCert";
    public static final String LIST_CA_CERTS = "listCaCerts";
    public static final String REMOVE_CA_CERTS = "removeCaCerts";
    public static final String LIST_VPN_APPS = "listVpnApps";
    public static final String SET_ALWAYS_ON_VPN = "setAlwaysOnVpn";
    public static final String SET_SUSPENDED = "setSuspended";
    public static final String SET_FROZEN = "setFrozen";
    public static final String UNFREEZE_ALL = "unfreezeAll";
    public static final String CLEAR_DATA = "clearData";
    public static final String RESTART_APP = "restartApp";
    public static final String SET_UNINSTALL_BLOCKED = "setUninstallBlocked";
    public static final String GET_APP_DETAILS = "getAppDetails";
    public static final String SET_PERMISSION = "setPermission";
    public static final String SET_CALENDAR_ALLOWED = "setCalendarAllowed";
    public static final String SET_QUIET_MODE = "setQuietMode";
    public static final String SET_PREF = "setPref";
    public static final String GET_INSTALL_STATES = "getInstallStates";
    public static final String ENABLE_SYSTEM_APPS = "enableSystemApps";
    public static final String SET_PERMISSION_POLICY = "setPermissionPolicy";
    public static final String GET_AUTOMATION = "getAutomation";
    public static final String SET_AUTOMATION = "setAutomation";
    public static final String FREEZE_SCOPE = "freezeScope";
    public static final String TIMED_UNFREEZE = "timedUnfreeze";
    public static final String FREEZE_AND_LOCK = "freezeAndLock";
    public static final String SET_SCREENSHOT_SYNC = "setScreenshotSync";
    public static final String SET_TRANSFER_ENTRIES = "setTransferEntries";
    public static final String GET_SYNC_OPTIONS = "getSyncOptions";
    public static final String SET_SYNC_OPTIONS = "setSyncOptions";
    public static final String GET_NET_BLOCK = "getNetBlock";
    public static final String SET_NET_BLOCK = "setNetBlock";
    public static final String GET_DATA_USAGE = "getDataUsage";
    public static final String SET_APP_RULE = "setAppRule";
    public static final String GET_STORAGE = "getStorage";
    public static final String STORE_FILE = "storeFile";
    public static final String RESCUE_FILES = "rescueFiles";
    public static final String RESCUE_CANCEL = "rescueCancel";
    public static final String GET_SYNC_LINK = "getSyncLink";
    public static final String GET_LISTENERS = "getNotificationListeners";
    public static final String SET_LISTENERS = "setNotificationListeners";
    // The personal copy's own language (Android 13+): "tags", language tags, empty for the
    // phone's language. The work copy takes it if it differs; "changed" says whether it did.
    public static final String SET_APP_LOCALES = "setAppLocales";

    // Values of GET_INSTALL_STATES
    public static final int STATE_UNKNOWN = 0;
    public static final int STATE_NOT_INSTALLED = 1;
    public static final int STATE_INSTALLED = 2;
    public static final int STATE_FROZEN = 3;

    public static final String RESTART_NEEDED =
            "Restart your phone once, then try again. Android has not picked up the rights of this Shelter version yet.";

    // After an update that declares new device-admin policies, the system keeps using the old
    // declaration until the next boot and refuses the new ones until then
    public static boolean needsRestart(Throwable e) {
        String message = e.getMessage();
        return e instanceof SecurityException && message != null
                && (message.contains("did not specify uses-policy") || message.contains("No active admin owned by uid"));
    }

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

    // Sets the always-on VPN of the work profile without losing the apps the user allowed around
    // its lockdown ("VPN exceptions", Android 10+). Android's 3-argument call empties that list,
    // so the list in force now is passed on. It is kept when the VPN app changes too: the
    // exceptions name work apps that may go online while the VPN is down, whatever app the VPN is.
    // Never widened: nothing is added that is not allowed right now, the list only applies with
    // lockdown on, apps that are gone and the VPN app itself are left out, and Shelter's own
    // blocking VPN never gets exceptions.
    public static void setAlwaysOnVpn(Context context, DevicePolicyManager dpm, ComponentName admin,
                                      String pkg, boolean lockdown) throws PackageManager.NameNotFoundException {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || pkg == null || !lockdown
                || pkg.equals(context.getPackageName())) {
            dpm.setAlwaysOnVpnPackage(admin, pkg, lockdown);
            return;
        }
        Set<String> keep = new HashSet<>();
        try {
            // null when lockdown is off right now: then there is nothing to keep
            Set<String> now = dpm.getAlwaysOnVpnLockdownWhitelist(admin);
            if (now != null) keep.addAll(now);
        } catch (RuntimeException e) {
            DebugLog.e("VPN: could not read the apps allowed around the lockdown", e);
        }
        keep.remove(pkg);
        // Android refuses the whole call if one of them is not installed here (a frozen app
        // counts as not installed); those drop out, which only makes the lockdown stricter
        PackageManager pm = context.getPackageManager();
        for (java.util.Iterator<String> it = keep.iterator(); it.hasNext(); ) {
            String p = it.next();
            try {
                pm.getApplicationInfo(p, 0);
            } catch (PackageManager.NameNotFoundException e) {
                DebugLog.d("VPN: " + p + " is not installed or frozen, no longer allowed around the lockdown");
                it.remove();
            }
        }
        dpm.setAlwaysOnVpnPackage(admin, pkg, true, keep);
        if (!keep.isEmpty()) DebugLog.d("VPN: kept " + keep.size() + " apps allowed around the lockdown");
    }

    public static Bundle handle(Context context, String method, Bundle args) {
        if (args == null) args = new Bundle();
        try {
            Bundle result = Utility.isProfileOwner(context)
                    ? handleInWorkProfile(context, method, args)
                    : handleInMainProfile(context, method, args);
            if (result == null) result = error("Unknown command " + method);
            if (!result.getBoolean("ok", false)) {
                DebugLog.d("Command " + method + " failed: " + result.getString("error"));
            }
            return result;
        } catch (RuntimeException e) {
            DebugLog.e("Command " + method + " failed", e);
            if (needsRestart(e)) return error(RESTART_NEEDED);
            return error(e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : ""));
        } catch (Exception e) {
            DebugLog.e("Command " + method + " failed", e);
            return error(e.toString());
        }
    }

    // ---------------------------------------------------------------------------------------
    // Main profile: Shelter has no special powers here
    // ---------------------------------------------------------------------------------------
    private static Bundle handleInMainProfile(Context context, String method, Bundle args) {
        switch (method) {
            case GET_STATUS: {
                Bundle result = ok();
                result.putBoolean("profileOwner", false);
                result.putInt("userId", android.os.Process.myUid() / 100000);
                return result;
            }
            case SET_QUIET_MODE:
                return setQuietMode(context, args.getBoolean("enabled"), args.getInt("userId", -1));
            case STORE_FILE:
                return storeFile(context, args);
            default: {
                Bundle plus = net.typeblog.shelter.plus.PlusCommands.handleMain(context, method, args);
                return plus != null ? plus : error("Only available inside the work profile: " + method);
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // Work profile: Shelter is the profile owner
    // ---------------------------------------------------------------------------------------
    private static Bundle handleInWorkProfile(Context context, String method, Bundle args) throws Exception {
        final DevicePolicyManager dpm = context.getSystemService(DevicePolicyManager.class);
        final ComponentName admin = new ComponentName(context.getApplicationContext(), ShelterDeviceAdminReceiver.class);
        final PackageManager pm = context.getPackageManager();

        switch (method) {
            case GET_POLICIES: {
                Bundle result = ok();
                result.putBundle("policies", ProfilePolicies.getAll());
                return result;
            }

            case SET_POLICY: {
                String err = ProfilePolicies.set(context, args.getString("key"), args.getBoolean("value"));
                return err == null ? ok() : error(err);
            }

            case SET_APP_LOCALES: {
                // The same language as the personal copy (util/AppLocales)
                Bundle result = ok();
                boolean changed = net.typeblog.shelter.util.AppLocales.apply(context, args.getString("tags", ""));
                result.putBoolean("changed", changed);
                // The notification that is up right now was written in the old language
                if (changed && context instanceof ShelterService) ((ShelterService) context).languageChanged();
                if (changed) AutomationService.sync(context);
                return result;
            }

            case SET_PREF: {
                // Preferences that have to be known on this side as well (see SettingsManager)
                String name = args.getString("name");
                if (name == null) return error("No name");
                if (args.containsKey("boolean")) {
                    LocalStorageManager.getInstance().setBoolean(name, args.getBoolean("boolean"));
                } else if (args.containsKey("int")) {
                    LocalStorageManager.getInstance().setInt(name, args.getInt("int"));
                } else if (args.containsKey("string")) {
                    LocalStorageManager.getInstance().setString(name, args.getString("string"));
                } else {
                    return error("No value");
                }
                return ok();
            }

            case GET_STATUS: {
                Bundle result = ok();
                result.putBoolean("profileOwner", true);
                result.putInt("userId", android.os.Process.myUid() / 100000);
                int installed = 0, frozen = 0, suspended = 0;
                for (ApplicationInfo info : pm.getInstalledApplications(
                        PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS)) {
                    boolean hidden = dpm.isApplicationHidden(admin, info.packageName);
                    if (hidden) frozen++;
                    if ((info.flags & ApplicationInfo.FLAG_INSTALLED) != 0) installed++;
                    if ((info.flags & ApplicationInfo.FLAG_SUSPENDED) != 0) suspended++;
                }
                result.putInt("installed", installed);
                result.putInt("frozen", frozen);
                result.putInt("suspended", suspended);
                result.putInt("maxFailedForWipe", dpm.getMaximumFailedPasswordsForWipe(admin));
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    try {
                        result.putBoolean("unifiedLock", dpm.isUsingUnifiedPassword(admin));
                    } catch (RuntimeException e) {
                        // Not fatal; simply unknown
                    }
                }
                try {
                    result.putString("alwaysOnVpn", dpm.getAlwaysOnVpnPackage(admin));
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        result.putBoolean("alwaysOnVpnLockdown", dpm.isAlwaysOnVpnLockdownEnabled(admin));
                    }
                } catch (RuntimeException e) {
                    // Unknown
                }
                result.putInt("permissionPolicy", dpm.getPermissionPolicy(admin));
                result.putBundle("policies", ProfilePolicies.getAll());
                return result;
            }

            case SET_PROFILE_NAME: {
                String name = args.getString("name");
                if (name == null || name.trim().isEmpty()) return error("The name is empty");
                dpm.setProfileName(admin, name.trim());
                return ok();
            }

            case LOCK_NOW: {
                dpm.lockNow();
                return ok();
            }

            case SET_MAX_FAILED_FOR_WIPE: {
                int count = Math.max(0, args.getInt("count"));
                dpm.setMaximumFailedPasswordsForWipe(admin, count);
                return ok();
            }

            case WIPE_PROFILE: {
                DebugLog.d("Removing the work profile on request");
                // For the owner of a managed profile this removes the profile, nothing else
                dpm.wipeData(0);
                return ok();
            }

            case INSTALL_CA_CERT: {
                byte[] data = args.getByteArray("data");
                if (data == null || data.length == 0) return error("The file is empty");
                X509Certificate cert;
                try {
                    cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                            .generateCertificate(new ByteArrayInputStream(data));
                } catch (Exception e) {
                    return error("This is not a certificate file (PEM or DER)");
                }
                if (!dpm.installCaCert(admin, cert.getEncoded())) {
                    return error("The system rejected the certificate");
                }
                Bundle result = ok();
                result.putString("subject", cert.getSubjectX500Principal().getName());
                return result;
            }

            case LIST_CA_CERTS: {
                ArrayList<String> subjects = new ArrayList<>();
                CertificateFactory factory = CertificateFactory.getInstance("X.509");
                for (byte[] encoded : dpm.getInstalledCaCerts(admin)) {
                    try {
                        X509Certificate cert = (X509Certificate) factory.generateCertificate(
                                new ByteArrayInputStream(encoded));
                        subjects.add(cert.getSubjectX500Principal().getName());
                    } catch (Exception e) {
                        subjects.add("?");
                    }
                }
                Bundle result = ok();
                result.putStringArrayList("subjects", subjects);
                return result;
            }

            case REMOVE_CA_CERTS: {
                dpm.uninstallAllUserCaCerts(admin);
                return ok();
            }

            case LIST_VPN_APPS: {
                ArrayList<String> packages = new ArrayList<>();
                ArrayList<String> labels = new ArrayList<>();
                List<ResolveInfo> services = pm.queryIntentServices(
                        new Intent("android.net.VpnService"), 0);
                for (ResolveInfo info : services) {
                    String pkg = info.serviceInfo.packageName;
                    // Shelter's own "VPN" only blocks; it has its own switch
                    if (packages.contains(pkg) || pkg.equals(context.getPackageName())) continue;
                    packages.add(pkg);
                    labels.add(info.serviceInfo.applicationInfo.loadLabel(pm).toString());
                }
                Bundle result = ok();
                result.putStringArrayList("packages", packages);
                result.putStringArrayList("labels", labels);
                String currentVpn = dpm.getAlwaysOnVpnPackage(admin);
                boolean ownBlock = context.getPackageName().equals(currentVpn);
                result.putString("current", ownBlock ? null : currentVpn);
                if (currentVpn != null && !ownBlock) {
                    // The name the app shows; frozen apps count too
                    String label = currentVpn;
                    try {
                        label = pm.getApplicationInfo(currentVpn, PackageManager.MATCH_UNINSTALLED_PACKAGES)
                                .loadLabel(pm).toString();
                    } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                        // The package name then
                    }
                    result.putString("currentLabel", label);
                }
                result.putBoolean("blockActive", ownBlock);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    result.putBoolean("lockdown", dpm.isAlwaysOnVpnLockdownEnabled(admin));
                }
                return result;
            }

            case SET_ALWAYS_ON_VPN: {
                String pkg = args.getString("package");
                // In a kids mode, Shelter's ad and tracker filter (with SafeSearch and the adult
                // lists) is the profile's VPN: another VPN, or none, would end it. Owner only.
                if (LocalStorageManager.getInstance().getBoolean(net.typeblog.shelter.plus.DnsFilter.PREF_ON, false)) {
                    Bundle refused = net.typeblog.shelter.plus.PlusCommands.kidsLocked(context, args,
                            net.typeblog.shelter.R.string.net_kids_locked);
                    if (refused != null) return refused;
                }
                // A real VPN replaces Shelter's internet block: the profile has one VPN slot
                if (LocalStorageManager.getInstance().getInt(BlockVpnService.PREF_MODE, BlockVpnService.MODE_OFF)
                        != BlockVpnService.MODE_OFF) {
                    LocalStorageManager.getInstance().setInt(BlockVpnService.PREF_MODE, BlockVpnService.MODE_OFF);
                    context.stopService(new Intent(context, BlockVpnService.class));
                }
                try {
                    setAlwaysOnVpn(context, dpm, admin, pkg, pkg != null && args.getBoolean("lockdown"));
                } catch (PackageManager.NameNotFoundException e) {
                    return error("That app is not installed in the work profile");
                } catch (UnsupportedOperationException e) {
                    return error("That app does not support always-on VPN");
                }
                return ok();
            }

            case SET_SUSPENDED: {
                String[] packages = args.getStringArray("packages");
                if (packages == null) return error("No packages");
                String[] failed = dpm.setPackagesSuspended(admin, packages, args.getBoolean("suspended"));
                Bundle result = ok();
                result.putStringArray("failed", failed);
                return result;
            }

            case SET_FROZEN: {
                String[] packages = args.getStringArray("packages");
                if (packages == null) return error("No packages");
                boolean frozen = args.getBoolean("frozen");
                ArrayList<String> failed = new ArrayList<>(), changed = new ArrayList<>();
                for (String pkg : packages) {
                    if (pkg.equals(context.getPackageName())) continue;
                    try {
                        if (frozen) net.typeblog.shelter.util.FreezeAutomation.cancelTimed(context, pkg);
                        boolean was = dpm.isApplicationHidden(admin, pkg);
                        if (!dpm.setApplicationHidden(admin, pkg, frozen)) failed.add(pkg);
                        else if (was != frozen) changed.add(pkg);
                    } catch (RuntimeException e) {
                        failed.add(pkg);
                    }
                }
                net.typeblog.shelter.plus.Stats.frozen(frozen, changed.size());
                net.typeblog.shelter.plus.Api.workFrozen(changed, frozen);
                Bundle result = ok();
                result.putStringArray("failed", failed.toArray(new String[0]));
                return result;
            }

            case UNFREEZE_ALL: {
                int count = 0;
                ArrayList<String> woken = new ArrayList<>();
                for (ApplicationInfo info : pm.getInstalledApplications(
                        PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS)) {
                    try {
                        if (dpm.isApplicationHidden(admin, info.packageName)
                                && dpm.setApplicationHidden(admin, info.packageName, false)) {
                            count++;
                            woken.add(info.packageName);
                        }
                    } catch (RuntimeException e) {
                        // Skip what cannot be changed
                    }
                }
                net.typeblog.shelter.plus.Stats.frozen(false, count);
                net.typeblog.shelter.plus.Api.workFrozen(woken, false);
                Bundle result = ok();
                result.putInt("count", count);
                return result;
            }

            case CLEAR_DATA: {
                String pkg = args.getString("package");
                if (pkg == null || pkg.equals(context.getPackageName())) return error("Invalid package");
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return error("Needs Android 9 or later");
                dpm.clearApplicationUserData(admin, pkg, context.getMainExecutor(),
                        (packageName, succeeded) ->
                                DebugLog.d("Cleared the data of " + packageName + ": " + succeeded));
                return ok();
            }

            case RESTART_APP: {
                String pkg = args.getString("package");
                if (pkg == null || pkg.equals(context.getPackageName())) return error("Invalid package");
                if (dpm.isApplicationHidden(admin, pkg)) return error("The app is frozen");
                // Hiding a package stops everything it is running; unhiding makes it usable again
                dpm.setApplicationHidden(admin, pkg, true);
                dpm.setApplicationHidden(admin, pkg, false);
                return ok();
            }

            case SET_UNINSTALL_BLOCKED: {
                dpm.setUninstallBlocked(admin, args.getString("package"), args.getBoolean("blocked"));
                return ok();
            }

            case GET_APP_DETAILS:
                return getAppDetails(context, dpm, admin, pm, args.getString("package"));

            case SET_PERMISSION: {
                String pkg = args.getString("package");
                String permission = args.getString("permission");
                int state = args.getInt("state");
                if (state != DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT
                        && state != DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
                        && state != DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED) {
                    return error("Invalid state");
                }
                if (!dpm.setPermissionGrantState(admin, pkg, permission, state)) {
                    // Since Android 12 the owner of a personal work profile may deny, but not
                    // grant, the sensor permissions (camera, microphone, location, body sensors)
                    return error("The system does not let Shelter set this permission");
                }
                return ok();
            }

            case SET_CALENDAR_ALLOWED: {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return error("Needs Android 10 or later");
                String pkg = args.getString("package");
                Set<String> current = dpm.getCrossProfileCalendarPackages(admin);
                // null means "every package"; start an explicit list from nothing in that case
                Set<String> packages = current == null ? new HashSet<>() : new HashSet<>(current);
                if (args.getBoolean("allowed")) {
                    packages.add(pkg);
                } else {
                    packages.remove(pkg);
                }
                dpm.setCrossProfileCalendarPackages(admin, packages);
                // The sharing keeper keeps this choice instead of putting the old one back
                net.typeblog.shelter.plus.FeatGuide.sharingChangedByUser(context,
                        net.typeblog.shelter.plus.FeatGuide.SHARING_CALENDAR, pkg, args.getBoolean("allowed"));
                return ok();
            }

            case SET_QUIET_MODE:
                return setQuietMode(context, args.getBoolean("enabled"), -1);

            case GET_INSTALL_STATES: {
                String[] packages = args.getStringArray("packages");
                if (packages == null) return error("No packages");
                int[] states = new int[packages.length];
                for (int i = 0; i < packages.length; i++) {
                    try {
                        ApplicationInfo info = pm.getApplicationInfo(packages[i],
                                PackageManager.MATCH_UNINSTALLED_PACKAGES);
                        if (dpm.isApplicationHidden(admin, packages[i])) {
                            states[i] = STATE_FROZEN;
                        } else if ((info.flags & ApplicationInfo.FLAG_INSTALLED) != 0) {
                            states[i] = STATE_INSTALLED;
                        } else {
                            states[i] = STATE_NOT_INSTALLED;
                        }
                    } catch (PackageManager.NameNotFoundException e) {
                        states[i] = STATE_UNKNOWN;
                    }
                }
                Bundle result = ok();
                result.putIntArray("states", states);
                return result;
            }

            case ENABLE_SYSTEM_APPS: {
                String[] packages = args.getStringArray("packages");
                if (packages == null) return error("No packages");
                ArrayList<String> failed = new ArrayList<>();
                for (String pkg : packages) {
                    try {
                        dpm.enableSystemApp(admin, pkg);
                        dpm.setApplicationHidden(admin, pkg, false);
                    } catch (RuntimeException e) {
                        DebugLog.e("Could not turn on " + pkg, e);
                        failed.add(pkg);
                    }
                }
                Bundle result = ok();
                result.putStringArray("failed", failed.toArray(new String[0]));
                return result;
            }

            case GET_AUTOMATION: {
                Bundle result = ok();
                result.putBundle("settings", net.typeblog.shelter.util.FreezeAutomation.getSettings());
                result.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
                return result;
            }

            case SET_APP_RULE: {
                String pkg = args.getString("package");
                int rule = args.getInt("rule", net.typeblog.shelter.util.FreezeAutomation.RULE_DEFAULT);
                if (pkg == null || rule < net.typeblog.shelter.util.FreezeAutomation.RULE_NEVER) {
                    return error("Invalid arguments");
                }
                net.typeblog.shelter.util.FreezeAutomation.setRule(context, pkg, rule);
                Bundle result = ok();
                result.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
                return result;
            }

            case GET_STORAGE:
                return getStorage(context, pm, args.getString("package"));

            case STORE_FILE:
                return storeFile(context, args);

            case RESCUE_FILES: {
                android.os.IBinder receiver = args.getBinder("receiver");
                if (receiver == null) return error("No receiver");
                boolean allFiles = net.typeblog.shelter.util.FileStore.hasAllFilesAccess();
                if (!allFiles) {
                    // Without access to all files, pictures and videos are what can be read
                    Utility.grantSelfMediaPermissions(context);
                }
                if (!net.typeblog.shelter.util.FileRescue.start(context,
                        IFileReceiver.Stub.asInterface(receiver), args.getBoolean("countOnly"))) {
                    return error("Already copying");
                }
                Bundle result = ok();
                result.putBoolean("allFiles", allFiles);
                return result;
            }

            case RESCUE_CANCEL:
                net.typeblog.shelter.util.FileRescue.cancel();
                return ok();

            case GET_SYNC_LINK: {
                // The Binder through which the main profile hands pictures to this profile
                Bundle result = ok();
                result.putBinder("link", ScreenshotSyncService.getLink(context));
                return result;
            }

            case GET_LISTENERS: {
                Bundle result = ok();
                result.putBoolean("restricted", ProfilePolicies.get(ProfilePolicies.BLOCK_NOTIFICATION_LISTENERS));
                result.putStringArray("packages",
                        LocalStorageManager.getInstance().getStringList(ProfilePolicies.PREF_LISTENER_ALLOWED));
                return result;
            }

            case SET_LISTENERS: {
                // Which personal apps may read the notifications of work apps: all of them, or
                // only the ones listed (none, if the list is empty)
                String[] packages = args.getStringArray("packages");
                String[] previous = LocalStorageManager.getInstance().getStringList(ProfilePolicies.PREF_LISTENER_ALLOWED);
                LocalStorageManager.getInstance().setStringList(ProfilePolicies.PREF_LISTENER_ALLOWED,
                        packages == null ? new String[0] : packages);
                String err = ProfilePolicies.set(context, ProfilePolicies.BLOCK_NOTIFICATION_LISTENERS,
                        args.getBoolean("restricted"));
                if (err != null) {
                    LocalStorageManager.getInstance().setStringList(ProfilePolicies.PREF_LISTENER_ALLOWED, previous);
                    return error(err);
                }
                return ok();
            }

            case SET_AUTOMATION: {
                net.typeblog.shelter.util.FreezeAutomation.setSettings(context, args);
                return ok();
            }

            case FREEZE_SCOPE: {
                // Freeze or unfreeze what the automation acts on: the Auto Freeze list or every
                // app the user installed, as configured. "all" overrides that for this call.
                String[] packages = args.getBoolean("all")
                        ? net.typeblog.shelter.util.FreezeAutomation.allUserApps(context)
                        : net.typeblog.shelter.util.FreezeAutomation.scopePackages(context);
                Bundle result = ok();
                result.putInt("count", net.typeblog.shelter.util.FreezeAutomation.setFrozen(
                        context, packages, args.getBoolean("frozen", true)));
                return result;
            }

            case TIMED_UNFREEZE: {
                String pkg = args.getString("package");
                int minutes = args.getInt("minutes");
                if (pkg == null || minutes <= 0) return error("Invalid arguments");
                net.typeblog.shelter.util.FreezeAutomation.timedUnfreeze(context, pkg, minutes);
                return ok();
            }

            case FREEZE_AND_LOCK: {
                String[] packages = args.getStringArray("packages");
                if (packages == null) packages = net.typeblog.shelter.util.FreezeAutomation.scopePackages(context);
                Bundle result = ok();
                result.putInt("count", net.typeblog.shelter.util.FreezeAutomation.setFrozen(context, packages, true));
                // With a separate work lock this locks the profile, otherwise the whole phone
                dpm.lockNow();
                return result;
            }

            case SET_SCREENSHOT_SYNC: {
                boolean enabled = args.getBoolean("enabled");
                LocalStorageManager.getInstance().setBoolean(LocalStorageManager.PREF_SCREENSHOT_SYNC, enabled);
                if (enabled) {
                    LocalStorageManager.getInstance().remove(LocalStorageManager.PREF_SCREENSHOT_SYNC_LAST_ID);
                    LocalStorageManager.getInstance().setLong(LocalStorageManager.PREF_SCREENSHOT_SYNC_SINCE,
                            System.currentTimeMillis() / 1000);
                    Utility.enforceWorkProfilePolicies(context);
                    ScreenshotSyncService.startIfEnabled(context);
                } else {
                    ScreenshotSyncService.stop(context);
                }
                DebugLog.d("Screenshot sync is now " + (enabled ? "on" : "off"));
                return ok();
            }

            case SET_TRANSFER_ENTRIES: {
                if (args.containsKey("share"))
                    LocalStorageManager.getInstance().setBoolean(Utility.PREF_SHARE_ENTRY, args.getBoolean("share"));
                if (args.containsKey("links"))
                    LocalStorageManager.getInstance().setBoolean(Utility.PREF_LINK_ENTRY, args.getBoolean("links"));
                Utility.applyTransferEntries(context);
                return ok();
            }

            case GET_SYNC_OPTIONS: {
                LocalStorageManager storage = LocalStorageManager.getInstance();
                Bundle result = ok();
                result.putBoolean("recordings", storage.getBoolean(ScreenshotSyncService.PREF_RECORDINGS, false));
                result.putBoolean("delete", storage.getBoolean(ScreenshotSyncService.PREF_DELETE_ORIGINAL, false));
                result.putStringArray("folders", storage.getStringList(ScreenshotSyncService.PREF_FOLDERS));
                result.putBoolean("allFiles", net.typeblog.shelter.util.FileStore.hasAllFilesAccess());
                // The folders that currently hold pictures or videos in this profile
                java.util.TreeSet<String> available = new java.util.TreeSet<>();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    for (android.net.Uri collection : new android.net.Uri[]{
                            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI}) {
                        try (android.database.Cursor cursor = context.getContentResolver().query(collection,
                                new String[]{android.provider.MediaStore.MediaColumns.RELATIVE_PATH},
                                null, null, null)) {
                            while (cursor != null && cursor.moveToNext()) {
                                String path = cursor.getString(0);
                                if (path != null && !path.isEmpty() && !path.endsWith("/Shelter/")) available.add(path);
                            }
                        } catch (RuntimeException e) {
                            DebugLog.e("Could not list the media folders", e);
                        }
                    }
                }
                result.putStringArray("available", available.toArray(new String[0]));
                return result;
            }

            case SET_SYNC_OPTIONS: {
                LocalStorageManager storage = LocalStorageManager.getInstance();
                if (args.containsKey("recordings"))
                    storage.setBoolean(ScreenshotSyncService.PREF_RECORDINGS, args.getBoolean("recordings"));
                if (args.containsKey("delete"))
                    storage.setBoolean(ScreenshotSyncService.PREF_DELETE_ORIGINAL, args.getBoolean("delete"));
                if (args.containsKey("folders")) {
                    String[] folders = args.getStringArray("folders");
                    storage.setStringList(ScreenshotSyncService.PREF_FOLDERS, folders == null ? new String[0] : folders);
                }
                return ok();
            }

            case GET_NET_BLOCK: {
                Bundle result = ok();
                result.putInt("mode", LocalStorageManager.getInstance()
                        .getInt(BlockVpnService.PREF_MODE, BlockVpnService.MODE_OFF));
                result.putStringArray("packages",
                        LocalStorageManager.getInstance().getStringList(BlockVpnService.PREF_LIST));
                result.putBoolean("vpnActive", isVpnActive(context));
                // "filter", "block" or "": whether that VPN is Shelter's own, and what it does
                result.putString("shelterVpn", BlockVpnService.ownVpn());
                return result;
            }

            case SET_NET_BLOCK: {
                LocalStorageManager storage = LocalStorageManager.getInstance();
                int oldMode = storage.getInt(BlockVpnService.PREF_MODE, BlockVpnService.MODE_OFF);
                String[] oldList = storage.getStringList(BlockVpnService.PREF_LIST);
                if (args.containsKey("mode")) {
                    // "mode" stays text when an automation app sends it as text ("2"): read both.
                    // Anything else is refused, never taken as 0 (which would end the block).
                    int newMode = netBlockMode(args.get("mode"));
                    if (newMode < 0) return error("mode must be 0 (off), 1 (the listed apps) or 2 (all work apps)");
                    storage.setInt(BlockVpnService.PREF_MODE, newMode);
                }
                if (args.containsKey("packages")) {
                    String[] packages = args.getStringArray("packages");
                    storage.setStringList(BlockVpnService.PREF_LIST, packages == null ? new String[0] : packages);
                }
                String err = BlockVpnService.apply(context);
                if (err != null) {
                    // Keep what is stored in line with what is in effect
                    storage.setInt(BlockVpnService.PREF_MODE, oldMode);
                    storage.setStringList(BlockVpnService.PREF_LIST, oldList);
                    return error(err);
                }
                return ok();
            }

            case GET_DATA_USAGE:
                return getDataUsage(context, pm, args.getInt("days", 30));

            case SET_PERMISSION_POLICY: {
                int policy = args.getInt("policy");
                if (policy != DevicePolicyManager.PERMISSION_POLICY_PROMPT
                        && policy != DevicePolicyManager.PERMISSION_POLICY_AUTO_GRANT
                        && policy != DevicePolicyManager.PERMISSION_POLICY_AUTO_DENY) {
                    return error("Invalid policy");
                }
                dpm.setPermissionPolicy(admin, policy);
                return ok();
            }

            default:
                return net.typeblog.shelter.plus.PlusCommands.handleWork(context, method, args);
        }
    }

    private static Bundle getAppDetails(Context context, DevicePolicyManager dpm, ComponentName admin,
                                        PackageManager pm, String pkg) throws Exception {
        if (pkg == null) return error("No package");
        Bundle result = ok();
        PackageInfo info = pm.getPackageInfo(pkg,
                PackageManager.GET_PERMISSIONS | PackageManager.MATCH_UNINSTALLED_PACKAGES);
        result.putString("versionName", info.versionName);
        result.putLong("versionCode", Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? info.getLongVersionCode() : info.versionCode);
        result.putLong("firstInstall", info.firstInstallTime);
        result.putLong("lastUpdate", info.lastUpdateTime);
        result.putBoolean("hidden", dpm.isApplicationHidden(admin, pkg));
        result.putBoolean("suspended", (info.applicationInfo.flags & ApplicationInfo.FLAG_SUSPENDED) != 0);
        result.putBoolean("system", (info.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0);
        result.putBoolean("updatedSystem", (info.applicationInfo.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0);
        result.putBoolean("uninstallBlocked", dpm.isUninstallBlocked(admin, pkg));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Set<String> calendar = dpm.getCrossProfileCalendarPackages(admin);
            result.putBoolean("calendarAllowed", calendar != null && calendar.contains(pkg));
        }
        result.putInt("autoRule", net.typeblog.shelter.util.FreezeAutomation.getRule(pkg));
        result.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
        Bundle storage = getStorage(context, pm, pkg);
        if (storage.getBoolean("ok")) {
            result.putLong("storageApp", storage.getLong("app"));
            result.putLong("storageData", storage.getLong("data"));
            result.putLong("storageCache", storage.getLong("cache"));
        }

        ArrayList<String> names = new ArrayList<>();
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Integer> states = new ArrayList<>();
        ArrayList<Integer> granted = new ArrayList<>();
        if (info.requestedPermissions != null) {
            for (String permission : info.requestedPermissions) {
                try {
                    PermissionInfo pinfo = pm.getPermissionInfo(permission, 0);
                    int protection = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                            ? pinfo.getProtection()
                            : (pinfo.protectionLevel & PermissionInfo.PROTECTION_MASK_BASE);
                    if (protection != PermissionInfo.PROTECTION_DANGEROUS) continue;
                    names.add(permission);
                    CharSequence label = pinfo.loadLabel(pm);
                    labels.add(label != null ? label.toString() : permission);
                    states.add(dpm.getPermissionGrantState(admin, pkg, permission));
                    granted.add(pm.checkPermission(permission, pkg) == PackageManager.PERMISSION_GRANTED ? 1 : 0);
                } catch (PackageManager.NameNotFoundException e) {
                    // A permission this system does not know
                }
            }
        }
        result.putStringArrayList("permissions", names);
        result.putStringArrayList("permissionLabels", labels);
        result.putIntegerArrayList("permissionStates", states);
        result.putIntegerArrayList("permissionGranted", granted);
        return result;
    }

    // Storage used inside this profile: by one app, or (package == null) by every app that
    // takes up a noticeable amount, largest first. Android only tells an app with "usage access".
    private static Bundle getStorage(Context context, PackageManager pm, String onlyPackage) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return error("Needs Android 8 or later");
        if (!Utility.checkUsageStatsPermission(context)) {
            Bundle result = error("Shelter needs usage access inside the work profile for this");
            result.putBoolean("needsUsageAccess", true);
            return result;
        }
        android.app.usage.StorageStatsManager stats =
                context.getSystemService(android.app.usage.StorageStatsManager.class);
        java.util.UUID volume = android.os.storage.StorageManager.UUID_DEFAULT;
        UserHandle user = android.os.Process.myUserHandle();
        try {
            if (onlyPackage != null) {
                android.app.usage.StorageStats one = stats.queryStatsForPackage(volume, onlyPackage, user);
                Bundle result = ok();
                result.putLong("app", one.getAppBytes());
                result.putLong("data", one.getDataBytes() - one.getCacheBytes());
                result.putLong("cache", one.getCacheBytes());
                return result;
            }

            final ArrayList<String> labels = new ArrayList<>();
            final ArrayList<long[]> sizes = new ArrayList<>(); // {app, data, cache}
            for (ApplicationInfo info : pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)) {
                try {
                    android.app.usage.StorageStats one = stats.queryStatsForPackage(volume, info.packageName, user);
                    long data = one.getDataBytes() - one.getCacheBytes();
                    boolean system = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    // The code of an app that also exists in the personal profile is stored once
                    // for the whole phone; what belongs to this profile is its data and cache.
                    // System apps with next to nothing would only pad the list.
                    if (system && data + one.getCacheBytes() < 1024 * 1024) continue;
                    labels.add(net.typeblog.shelter.util.AppLocales.label(pm, info).toString());
                    sizes.add(new long[]{one.getAppBytes(), data, one.getCacheBytes()});
                } catch (PackageManager.NameNotFoundException | java.io.IOException | RuntimeException e) {
                    // Frozen or half-removed apps are not always answered for
                }
            }
            Integer[] order = new Integer[labels.size()];
            for (int i = 0; i < order.length; i++) order[i] = i;
            java.util.Arrays.sort(order, (a, b) -> Long.compare(
                    sizes.get(b)[1] + sizes.get(b)[2], sizes.get(a)[1] + sizes.get(a)[2]));
            ArrayList<String> sortedLabels = new ArrayList<>();
            long[] app = new long[order.length], data = new long[order.length], cache = new long[order.length];
            long totalData = 0;
            for (int i = 0; i < order.length; i++) {
                sortedLabels.add(labels.get(order[i]));
                app[i] = sizes.get(order[i])[0];
                data[i] = sizes.get(order[i])[1];
                cache[i] = sizes.get(order[i])[2];
                totalData += data[i] + cache[i];
            }
            Bundle result = ok();
            result.putStringArrayList("labels", sortedLabels);
            result.putLongArray("app", app);
            result.putLongArray("data", data);
            result.putLongArray("cache", cache);
            result.putLong("total", totalData);
            try {
                // Pictures, downloads and other files in the profile's shared storage
                android.app.usage.ExternalStorageStats files = stats.queryExternalStatsForUser(volume, user);
                result.putLong("files", files.getTotalBytes());
            } catch (java.io.IOException | RuntimeException e) {
                // Unknown
            }
            return result;
        } catch (PackageManager.NameNotFoundException e) {
            return error("That app is not installed in the work profile");
        } catch (java.io.IOException | RuntimeException e) {
            return error(e.toString());
        }
    }

    // A file handed over from the other profile, to be stored in this one
    private static Bundle storeFile(Context context, Bundle args) {
        android.os.IBinder opener = args.getBinder("opener");
        if (opener == null) return error("Nothing to read from");
        try {
            net.typeblog.shelter.util.FileStore.store(context,
                    net.typeblog.shelter.util.IUriOpener.Stub.asInterface(opener),
                    args.getString("name"), args.getString("mime"), args.getString("path"),
                    false, args.getBoolean("skipExisting", true));
            return ok();
        } catch (Exception e) {
            DebugLog.e("Could not store " + args.getString("name"), e);
            return error(e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    // The block mode of setNetBlock (a number, or text holding one), or -1 if it is none of
    // BlockVpnService.MODE_OFF, MODE_LIST, MODE_ALL
    private static int netBlockMode(Object value) {
        int mode;
        if (value instanceof Integer) {
            mode = (Integer) value;
        } else if (value instanceof String) {
            try {
                mode = Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException e) {
                return -1;
            }
        } else {
            return -1;
        }
        return mode == BlockVpnService.MODE_OFF || mode == BlockVpnService.MODE_LIST
                || mode == BlockVpnService.MODE_ALL ? mode : -1;
    }

    // Work profile: is a VPN up in this profile right now, Shelter's own filter or block included?
    // Shelter leaves itself out of its own VPN, so its own network only shows another app's VPN;
    // its own is asked of BlockVpnService.
    public static boolean isVpnActive(Context context) {
        return !BlockVpnService.ownVpn().isEmpty() || isOtherVpnActive(context);
    }

    // A VPN of another app covers Shelter's own traffic right now
    private static boolean isOtherVpnActive(Context context) {
        try {
            android.net.ConnectivityManager cm = context.getSystemService(android.net.ConnectivityManager.class);
            android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
            return caps != null && caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN);
        } catch (RuntimeException e) {
            DebugLog.e("Could not tell whether a VPN is active", e);
            return false;
        }
    }

    // Data used per app of this profile. The owner of a profile may read this for its own
    // profile without any further permission.
    private static Bundle getDataUsage(Context context, PackageManager pm, int days) {
        android.app.usage.NetworkStatsManager stats =
                context.getSystemService(android.app.usage.NetworkStatsManager.class);
        long end = System.currentTimeMillis();
        long start = end - Math.max(1, days) * 24L * 3600 * 1000;
        java.util.HashMap<Integer, long[]> perUid = new java.util.HashMap<>(); // uid -> {wifi, mobile}
        int[] types = new int[]{android.net.ConnectivityManager.TYPE_WIFI, android.net.ConnectivityManager.TYPE_MOBILE};
        for (int t = 0; t < types.length; t++) {
            try {
                android.app.usage.NetworkStats result = stats.querySummary(types[t], null, start, end);
                android.app.usage.NetworkStats.Bucket bucket = new android.app.usage.NetworkStats.Bucket();
                while (result.hasNextBucket()) {
                    result.getNextBucket(bucket);
                    long[] totals = perUid.get(bucket.getUid());
                    if (totals == null) {
                        totals = new long[2];
                        perUid.put(bucket.getUid(), totals);
                    }
                    totals[t] += bucket.getRxBytes() + bucket.getTxBytes();
                }
                result.close();
            } catch (Exception e) {
                DebugLog.e("Could not read the data usage (type " + types[t] + ")", e);
                if (t == 0 && perUid.isEmpty() && e instanceof SecurityException) {
                    return error("The system does not let Shelter read the data usage");
                }
            }
        }

        ArrayList<String> labels = new ArrayList<>();
        ArrayList<String> packages = new ArrayList<>();
        ArrayList<Integer> order = new ArrayList<>(perUid.keySet());
        order.sort((a, b) -> Long.compare(perUid.get(b)[0] + perUid.get(b)[1], perUid.get(a)[0] + perUid.get(a)[1]));
        long[] wifi = new long[order.size()];
        long[] mobile = new long[order.size()];
        int n = 0;
        // The summary also holds buckets of other users (seen on MagicOS / Android 17), and
        // asking the package manager about those throws a SecurityException
        int myUser = android.os.Process.myUid() / 100000;
        for (int uid : order) {
            long[] totals = perUid.get(uid);
            if (totals[0] + totals[1] <= 0) continue;
            if (uid < 0 || uid / 100000 != myUser) continue;
            String[] names;
            try {
                names = pm.getPackagesForUid(uid);
            } catch (RuntimeException e) {
                continue;
            }
            if (names == null || names.length == 0) continue; // system buckets (tethering, removed apps)
            String label = names[0];
            try {
                label = net.typeblog.shelter.util.AppLocales.label(pm, pm.getApplicationInfo(names[0], 0)).toString();
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                // The package name will do
            }
            labels.add(label);
            packages.add(names[0]);
            wifi[n] = totals[0];
            mobile[n] = totals[1];
            n++;
        }
        Bundle result = ok();
        result.putStringArrayList("labels", labels);
        result.putStringArrayList("packages", packages);
        result.putLongArray("wifi", java.util.Arrays.copyOf(wifi, n));
        result.putLongArray("mobile", java.util.Arrays.copyOf(mobile, n));
        return result;
    }

    // Pause or resume a profile ("quiet mode"). Android reserves this for the default launcher
    // and for privileged apps; whether Shelter may do it is decided by the system at run time.
    private static Bundle setQuietMode(Context context, boolean enabled, int userId) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return error("Needs Android 9 or later");
        UserManager um = context.getSystemService(UserManager.class);
        UserHandle target = null;
        if (userId < 0) {
            target = android.os.Process.myUserHandle();
        } else {
            for (UserHandle handle : um.getUserProfiles()) {
                // UserHandle#hashCode() is the numeric id
                if (handle.hashCode() == userId) target = handle;
            }
        }
        if (target == null) return error("No such profile");
        try {
            boolean done = um.requestQuietModeEnabled(enabled, target);
            Bundle result = ok();
            result.putBoolean("done", done);
            return result;
        } catch (SecurityException e) {
            return error("The system does not let Shelter pause the profile: " + e.getMessage());
        }
    }

    // Convenience for callers: every package given as a String array extra
    public static Bundle packages(String... packages) {
        Bundle args = new Bundle();
        args.putStringArray("packages", Arrays.copyOf(packages, packages.length));
        return args;
    }
}
