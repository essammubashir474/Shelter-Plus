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
            default:
                return error("Only available inside the work profile: " + method);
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
                    if (packages.contains(pkg)) continue;
                    packages.add(pkg);
                    labels.add(info.serviceInfo.applicationInfo.loadLabel(pm).toString());
                }
                Bundle result = ok();
                result.putStringArrayList("packages", packages);
                result.putStringArrayList("labels", labels);
                result.putString("current", dpm.getAlwaysOnVpnPackage(admin));
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    result.putBoolean("lockdown", dpm.isAlwaysOnVpnLockdownEnabled(admin));
                }
                return result;
            }

            case SET_ALWAYS_ON_VPN: {
                String pkg = args.getString("package");
                try {
                    dpm.setAlwaysOnVpnPackage(admin, pkg, pkg != null && args.getBoolean("lockdown"));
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
                ArrayList<String> failed = new ArrayList<>();
                for (String pkg : packages) {
                    if (pkg.equals(context.getPackageName())) continue;
                    try {
                        if (frozen) net.typeblog.shelter.util.FreezeAutomation.cancelTimed(context, pkg);
                        if (!dpm.setApplicationHidden(admin, pkg, frozen)) failed.add(pkg);
                    } catch (RuntimeException e) {
                        failed.add(pkg);
                    }
                }
                Bundle result = ok();
                result.putStringArray("failed", failed.toArray(new String[0]));
                return result;
            }

            case UNFREEZE_ALL: {
                int count = 0;
                for (ApplicationInfo info : pm.getInstalledApplications(
                        PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS)) {
                    try {
                        if (dpm.isApplicationHidden(admin, info.packageName)
                                && dpm.setApplicationHidden(admin, info.packageName, false)) {
                            count++;
                        }
                    } catch (RuntimeException e) {
                        // Skip what cannot be changed
                    }
                }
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
                return result;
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
                result.putBoolean("allFiles", Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                        && android.os.Environment.isExternalStorageManager());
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
                return null;
        }
    }

    private static Bundle getAppDetails(Context context, DevicePolicyManager dpm, ComponentName admin,
                                        PackageManager pm, String pkg) throws Exception {
        if (pkg == null) return error("No package");
        Bundle result = ok();
        PackageInfo info = pm.getPackageInfo(pkg,
                PackageManager.GET_PERMISSIONS | PackageManager.MATCH_UNINSTALLED_PACKAGES);
        result.putString("versionName", info.versionName);
        result.putBoolean("hidden", dpm.isApplicationHidden(admin, pkg));
        result.putBoolean("suspended", (info.applicationInfo.flags & ApplicationInfo.FLAG_SUSPENDED) != 0);
        result.putBoolean("system", (info.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0);
        result.putBoolean("uninstallBlocked", dpm.isUninstallBlocked(admin, pkg));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Set<String> calendar = dpm.getCrossProfileCalendarPackages(admin);
            result.putBoolean("calendarAllowed", calendar != null && calendar.contains(pkg));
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
