package net.typeblog.shelter.util;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.UserManager;

import net.typeblog.shelter.receivers.ShelterDeviceAdminReceiver;

import java.util.ArrayList;
import java.util.Collections;

// The on/off policies Shelter can enforce on the work profile as its owner.
// Each has a key, a default, and a way to apply it. The values live in the preferences of the
// Shelter instance inside the work profile, so they are re-applied whenever that instance starts.
// Everything here runs inside the work profile only.
public class ProfilePolicies {
    // --- data leaving / entering the profile ---
    public static final String BLOCK_CLIPBOARD_OUT = "block_clipboard_out";
    public static final String SHARE_WORK_TO_PERSONAL = "share_work_to_personal";
    public static final String SHARE_PERSONAL_TO_WORK = "share_personal_to_work";
    public static final String LINKS_WORK_TO_PERSONAL_WEB = "links_work_to_personal_web";
    public static final String LINKS_WORK_TO_PERSONAL_OTHER = "links_work_to_personal_other";
    public static final String LINKS_PERSONAL_TO_WORK_OTHER = "links_personal_to_work_other";
    public static final String PICK_WORK_FROM_PERSONAL = "pick_work_from_personal";
    public static final String BLOCK_CALLER_ID = "block_caller_id";
    public static final String ALLOW_BLUETOOTH_SHARING = "allow_bluetooth_sharing";
    public static final String BLOCK_NOTIFICATION_LISTENERS = "block_notification_listeners";

    // --- what apps inside the profile may do ---
    public static final String BLOCK_SCREENSHOTS = "block_screenshots";
    public static final String BLOCK_CAMERA = "block_camera";
    public static final String BLOCK_LOCATION = "block_location";
    public static final String BLOCK_ADD_ACCOUNTS = "block_add_accounts";
    public static final String BLOCK_INSTALL_APPS = "block_install_apps";
    public static final String BLOCK_UNINSTALL_APPS = "block_uninstall_apps";
    public static final String BLOCK_UNKNOWN_SOURCES = "block_unknown_sources";
    public static final String BLOCK_PRINTING = "block_printing";
    public static final String HIDE_LOCKSCREEN_NOTIFICATIONS = "hide_lockscreen_notifications";
    public static final String BACKUP_SERVICE = "backup_service";
    // Shelter Plus: no outgoing calls from work apps. (SMS and USB file transfer were tried too:
    // Android refuses both to the owner of a work profile on a personal phone.)
    public static final String BLOCK_OUTGOING_CALLS = "block_outgoing_calls";

    public static final String[] ALL = new String[]{
            BLOCK_CLIPBOARD_OUT, SHARE_WORK_TO_PERSONAL, SHARE_PERSONAL_TO_WORK,
            LINKS_WORK_TO_PERSONAL_WEB,
            LINKS_WORK_TO_PERSONAL_OTHER, LINKS_PERSONAL_TO_WORK_OTHER, PICK_WORK_FROM_PERSONAL,
            BLOCK_CALLER_ID, ALLOW_BLUETOOTH_SHARING, BLOCK_NOTIFICATION_LISTENERS,
            BLOCK_SCREENSHOTS, BLOCK_CAMERA, BLOCK_LOCATION, BLOCK_ADD_ACCOUNTS,
            BLOCK_INSTALL_APPS, BLOCK_UNINSTALL_APPS, BLOCK_UNKNOWN_SOURCES, BLOCK_PRINTING,
            HIDE_LOCKSCREEN_NOTIFICATIONS, BACKUP_SERVICE,
            BLOCK_OUTGOING_CALLS
    };

    private static final String PREF_PREFIX = "policy_";
    // The personal apps that may still read work notifications while BLOCK_NOTIFICATION_LISTENERS is on
    public static final String PREF_LISTENER_ALLOWED = "notification_listener_allowed";

    private static boolean isKnown(String key) {
        for (String k : ALL) if (k.equals(key)) return true;
        return false;
    }

    // What happened before these became switches: Shelter let sharing and web links go from the
    // work profile to the main profile, and Android itself lets the main profile share into the
    // work profile. Everything else is off.
    public static boolean defaultValue(String key) {
        return SHARE_WORK_TO_PERSONAL.equals(key) || SHARE_PERSONAL_TO_WORK.equals(key)
                || LINKS_WORK_TO_PERSONAL_WEB.equals(key);
    }

    public static boolean get(String key) {
        return LocalStorageManager.getInstance().getBoolean(PREF_PREFIX + key, defaultValue(key));
    }

    public static Bundle getAll() {
        Bundle bundle = new Bundle();
        for (String key : ALL) bundle.putBoolean(key, get(key));
        return bundle;
    }

    // Store a new value and enforce it. Returns an error message, or null on success.
    public static String set(Context context, String key, boolean value) {
        if (!isKnown(key)) return "Unknown policy " + key;
        boolean previous = get(key);
        LocalStorageManager.getInstance().setBoolean(PREF_PREFIX + key, value);
        String error = apply(context, key);
        if (error != null) {
            // Keep what is stored in line with what is actually enforced
            LocalStorageManager.getInstance().setBoolean(PREF_PREFIX + key, previous);
            apply(context, key);
        }
        // Caller ID is written as a whole (Android 14+: one allow or block list), which drops
        // the apps the feature groups let through: let them put theirs back
        // (FeatureGroup.onPoliciesEnforced). The sharing and link switches already do this
        // through Utility.enforceWorkProfilePolicies.
        if (BLOCK_CALLER_ID.equals(key)) net.typeblog.shelter.plus.Features.onPoliciesEnforced(context);
        return error;
    }

    // Enforce every policy; called whenever the Shelter inside the profile starts
    public static void applyAll(Context context) {
        for (String key : ALL) {
            if (isIntentFilterPolicy(key)) {
                // The filters themselves are rebuilt by enforceWorkProfilePolicies()
                if (SHARE_PERSONAL_TO_WORK.equals(key)) applyShareIntoWork(context);
                continue;
            }
            String error = apply(context, key);
            if (error != null) DebugLog.d("Policy " + key + " could not be applied: " + error);
        }
        // Shelter Plus: the feature groups put back what these may have changed
        // (FeatureGroup.onPoliciesEnforced)
        net.typeblog.shelter.plus.Features.onPoliciesEnforced(context);
    }

    // The policies that are implemented as cross-profile intent filters, which can only be
    // rebuilt as a whole (see Utility.enforceWorkProfilePolicies)
    public static boolean isIntentFilterPolicy(String key) {
        return SHARE_WORK_TO_PERSONAL.equals(key) || SHARE_PERSONAL_TO_WORK.equals(key)
                || LINKS_WORK_TO_PERSONAL_WEB.equals(key)
                || LINKS_WORK_TO_PERSONAL_OTHER.equals(key) || LINKS_PERSONAL_TO_WORK_OTHER.equals(key)
                || PICK_WORK_FROM_PERSONAL.equals(key);
    }

    private static void restriction(DevicePolicyManager dpm, ComponentName admin, String restriction, boolean on) {
        if (on) {
            dpm.addUserRestriction(admin, restriction);
        } else {
            dpm.clearUserRestriction(admin, restriction);
        }
    }

    // Android itself forwards "share" from the main profile into the work profile (Android 9 and
    // later), on top of whatever filter Shelter adds, so switching that direction off needs the
    // system restriction. It also stops work apps from picking files of the main profile.
    private static void applyShareIntoWork(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        DevicePolicyManager dpm = context.getSystemService(DevicePolicyManager.class);
        ComponentName admin = new ComponentName(context.getApplicationContext(), ShelterDeviceAdminReceiver.class);
        restriction(dpm, admin, UserManager.DISALLOW_SHARE_INTO_MANAGED_PROFILE, !get(SHARE_PERSONAL_TO_WORK));
    }

    private static String apply(Context context, String key) {
        DevicePolicyManager dpm = context.getSystemService(DevicePolicyManager.class);
        ComponentName admin = new ComponentName(context.getApplicationContext(), ShelterDeviceAdminReceiver.class);
        boolean value = get(key);
        try {
            if (isIntentFilterPolicy(key)) {
                if (SHARE_PERSONAL_TO_WORK.equals(key)) applyShareIntoWork(context);
                Utility.enforceWorkProfilePolicies(context);
                return null;
            }

            switch (key) {
                case BLOCK_CLIPBOARD_OUT:
                    restriction(dpm, admin, UserManager.DISALLOW_CROSS_PROFILE_COPY_PASTE, value);
                    break;
                case ALLOW_BLUETOOTH_SHARING:
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        // Android puts this restriction on every new work profile
                        restriction(dpm, admin, UserManager.DISALLOW_BLUETOOTH_SHARING, !value);
                    }
                    break;
                case BLOCK_LOCATION:
                    restriction(dpm, admin, UserManager.DISALLOW_SHARE_LOCATION, value);
                    break;
                case BLOCK_ADD_ACCOUNTS:
                    restriction(dpm, admin, UserManager.DISALLOW_MODIFY_ACCOUNTS, value);
                    break;
                case BLOCK_INSTALL_APPS:
                    restriction(dpm, admin, UserManager.DISALLOW_INSTALL_APPS, value);
                    break;
                case BLOCK_UNINSTALL_APPS:
                    restriction(dpm, admin, UserManager.DISALLOW_UNINSTALL_APPS, value);
                    break;
                case BLOCK_UNKNOWN_SOURCES:
                    restriction(dpm, admin, UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES, value);
                    break;
                case BLOCK_PRINTING:
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        restriction(dpm, admin, UserManager.DISALLOW_PRINTING, value);
                    } else if (value) {
                        return "Needs Android 9 or later";
                    }
                    break;
                case BLOCK_SCREENSHOTS:
                    dpm.setScreenCaptureDisabled(admin, value);
                    break;
                case BLOCK_OUTGOING_CALLS:
                    restriction(dpm, admin, UserManager.DISALLOW_OUTGOING_CALLS, value);
                    break;

                case BLOCK_CAMERA:
                    dpm.setCameraDisabled(admin, value);
                    break;
                case HIDE_LOCKSCREEN_NOTIFICATIONS: {
                    // Only this switch's own bit: the other lock-screen flags belong to other
                    // features (no fingerprint for work apps, border mode) and must stay as they are
                    int flags = dpm.getKeyguardDisabledFeatures(admin);
                    int bit = DevicePolicyManager.KEYGUARD_DISABLE_UNREDACTED_NOTIFICATIONS;
                    int want = value ? (flags | bit) : (flags & ~bit);
                    if (want != flags) dpm.setKeyguardDisabledFeatures(admin, want);
                    break;
                }
                case BLOCK_CALLER_ID:
                    setCallerIdBlocked(dpm, admin, value);
                    break;
                case BLOCK_NOTIFICATION_LISTENERS:
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        // null allows every personal app; a list allows the apps on it (and the
                        // system's own listeners), so an empty one blocks them all
                        dpm.setPermittedCrossProfileNotificationListeners(admin, value
                                ? new ArrayList<>(java.util.Arrays.asList(LocalStorageManager.getInstance()
                                        .getStringList(PREF_LISTENER_ALLOWED)))
                                : null);
                    } else if (value) {
                        return "Needs Android 8 or later";
                    }
                    break;
                case BACKUP_SERVICE:
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        // Only touch it when asked to; switching it off again is the default state
                        if (value || LocalStorageManager.getInstance().contains(PREF_PREFIX + key)) {
                            dpm.setBackupServiceEnabled(admin, value);
                        }
                    } else if (value) {
                        return "Needs Android 8 or later";
                    }
                    break;
                default:
                    return "Unknown policy " + key;
            }
            return null;
        } catch (RuntimeException e) {
            DebugLog.e("Could not apply policy " + key, e);
            if (net.typeblog.shelter.services.ServiceCommands.needsRestart(e)) {
                return net.typeblog.shelter.services.ServiceCommands.RESTART_NEEDED;
            }
            return e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
        }
    }

    @SuppressWarnings("deprecation")
    private static void setCallerIdBlocked(DevicePolicyManager dpm, ComponentName admin, boolean blocked) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // An allow list with nothing on it blocks everyone; a block list with nothing on it
            // allows everyone
            dpm.setManagedProfileCallerIdAccessPolicy(new android.app.admin.PackagePolicy(
                    blocked ? android.app.admin.PackagePolicy.PACKAGE_POLICY_ALLOWLIST
                            : android.app.admin.PackagePolicy.PACKAGE_POLICY_BLOCKLIST,
                    Collections.emptySet()));
        } else {
            dpm.setCrossProfileCallerIdDisabled(admin, blocked);
        }
    }
}
