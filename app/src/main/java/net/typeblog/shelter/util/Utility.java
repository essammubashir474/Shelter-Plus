package net.typeblog.shelter.util;

import android.annotation.TargetApi;
import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Environment;
import android.os.UserManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.widget.Toast;

import androidx.activity.result.contract.ActivityResultContract;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.receivers.ShelterDeviceAdminReceiver;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.ScreenshotSyncService;
import net.typeblog.shelter.ui.DummyActivity;
import net.typeblog.shelter.ui.MainActivity;

import java.io.BufferedReader;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

public class Utility {
    // Not part of AOSP. Vendor ROMs that implement it return an (almost) empty list from
    // PackageManager.getInstalledApplications() until the user grants this runtime permission.
    public static final String PERMISSION_GET_INSTALLED_APPS = "com.android.permission.GET_INSTALLED_APPS";

    // Does this system know the given permission at all?
    public static boolean isPermissionDefined(Context context, String permission) {
        try {
            context.getPackageManager().getPermissionInfo(permission, 0);
            return true;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    // Whether the list of installed apps is hidden from us until the user allows it
    public static boolean needsInstalledAppsPermission(Context context) {
        return isPermissionDefined(context, PERMISSION_GET_INSTALLED_APPS)
                && context.checkSelfPermission(PERMISSION_GET_INSTALLED_APPS) != PackageManager.PERMISSION_GRANTED;
    }

    // As the owner of the work profile, Shelter may grant runtime permissions to itself there.
    // The part of Shelter inside the profile mostly runs without any UI, so it has no good
    // opportunity to ask the user.
    private static void grantSelfPermission(Context context, DevicePolicyManager manager,
                                            ComponentName adminComponent, String permission) {
        try {
            if (!isPermissionDefined(context, permission)) return;
            if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return;
            boolean ok = manager.setPermissionGrantState(adminComponent, context.getPackageName(),
                    permission, DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
            DebugLog.d("Granting " + permission + " to ourselves inside the profile: " + ok);
        } catch (RuntimeException e) {
            DebugLog.e("Could not grant " + permission + " to ourselves", e);
        }
    }
    // Reading the pictures and videos of the work profile (profile owner only)
    public static void grantSelfMediaPermissions(Context context) {
        DevicePolicyManager manager = context.getSystemService(DevicePolicyManager.class);
        ComponentName adminComponent = new ComponentName(context.getApplicationContext(), ShelterDeviceAdminReceiver.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            grantSelfPermission(context, manager, adminComponent, android.Manifest.permission.READ_MEDIA_IMAGES);
            grantSelfPermission(context, manager, adminComponent, android.Manifest.permission.READ_MEDIA_VIDEO);
        } else {
            grantSelfPermission(context, manager, adminComponent, android.Manifest.permission.READ_EXTERNAL_STORAGE);
        }
    }

    // Determine if the current app is the owner of the current profile
    // TODO: Replace all occurrences of duplicated code to call this function instead
    public static boolean isProfileOwner(Context context) {
        return context.getSystemService(DevicePolicyManager.class)
                .isProfileOwnerApp(context.getPackageName());
    }

    // Polyfill for String.join
    public static String stringJoin(String delimiter, String[] list) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return String.join(delimiter, list);
        } else {
            if (list.length == 0) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < list.length - 1; i++) {
                sb.append(list[i]).append(delimiter);
            }
            sb.append(list[list.length - 1]);
            return sb.toString();
        }
    }

    // Affiliate an Intent to another profile (i.e. the Work profile that we manage)
    // This method cares nothing about if the other profile even exists.
    // When there is no other profile, this method would just simply throw
    // an IndexOutOfBoundException
    // which can be caught and resolved.
    public static void transferIntentToProfile(Context context, Intent intent) {
        transferIntentToProfileUnsigned(context, intent);
        // Add signature
        AuthenticationUtility.signIntent(intent);
    }

    public static void transferIntentToProfileUnsigned(Context context, Intent intent) {
        PackageManager pm = context.getPackageManager();
        List<ResolveInfo> info = pm.queryIntentActivities(intent, 0);
        Optional<ResolveInfo> i = info.stream()
                .filter((r) -> !r.activityInfo.packageName.equals(context.getPackageName()))
                .findFirst();
        if (i.isPresent()) {
            intent.setComponent(new ComponentName(i.get().activityInfo.packageName, i.get().activityInfo.name));
        } else {
            throw new IllegalStateException("Cannot find an intent in other profile");
        }
    }

    // Determine if the work profile is already available
    // If so, return true and set all the corresponding flags to true
    // This is for scenarios where the asynchronous part of the
    // setup process might be finished before the synchronous part
    // The work profile when it is switched on but still locked: after a restart a work profile
    // with its own work PIN keeps its apps closed until that PIN is entered, so Shelter cannot
    // reach its copy there. Null when it is unlocked, paused or not there.
    public static android.os.UserHandle lockedWorkProfile(Context context) {
        try {
            android.os.UserManager um = context.getSystemService(android.os.UserManager.class);
            for (android.os.UserHandle profile : um.getUserProfiles()) {
                if (profile.equals(android.os.Process.myUserHandle())) continue;
                if (!um.isQuietModeEnabled(profile) && !um.isUserUnlocked(profile)) return profile;
            }
        } catch (RuntimeException e) {
            DebugLog.e("Could not tell whether the work profile is locked", e);
        }
        return null;
    }

    // Opens an app of the locked work profile the way the launcher does: Android first asks for
    // the work PIN, which unlocks the profile. The profile's own Files or Contacts if it has them
    // (they come with every work profile), any app with an icon otherwise. False: none to open.
    public static boolean openWorkAppToUnlock(Context context, android.os.UserHandle work) {
        try {
            android.content.pm.LauncherApps launcher = context.getSystemService(android.content.pm.LauncherApps.class);
            java.util.List<android.content.pm.LauncherActivityInfo> apps = launcher.getActivityList(null, work);
            if (apps == null || apps.isEmpty()) return false;
            android.content.pm.LauncherActivityInfo pick = apps.get(0);
            String[] preferred = {"com.google.android.documentsui", "com.android.documentsui",
                    "com.google.android.contacts", "com.android.contacts"};
            outer:
            for (String pkg : preferred) {
                for (android.content.pm.LauncherActivityInfo app : apps) {
                    if (pkg.equals(app.getComponentName().getPackageName())) {
                        pick = app;
                        break outer;
                    }
                }
            }
            launcher.startMainActivity(pick.getComponentName(), work, null, null);
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Could not open a work app to unlock the work profile", e);
            return false;
        }
    }

    public static boolean isWorkProfileAvailable(Context context) {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        Intent intent = new Intent(DummyActivity.TRY_START_SERVICE);
        try {
            // DO NOT sign this request, because this won't be actually sent to work profile
            // If this is signed, and is the first request to be signed,
            // then the other side would never receive the auth_key
            Utility.transferIntentToProfileUnsigned(context, intent);
            storage.setBoolean(LocalStorageManager.PREF_IS_SETTING_UP, false);
            storage.setBoolean(LocalStorageManager.PREF_HAS_SETUP, true);
            return true;
        } catch (IllegalStateException e) {
            // If any exception is thrown, this means that the profile is not available
            return false;
        }
    }

    // Enforce policies and configurations in the work profile
    public static void enforceWorkProfilePolicies(Context context) {
        DevicePolicyManager manager = context.getSystemService(DevicePolicyManager.class);
        ComponentName adminComponent = new ComponentName(context.getApplicationContext(), ShelterDeviceAdminReceiver.class);

        // Hide this app in the work profile
        context.getPackageManager().setComponentEnabledSetting(
                new ComponentName(context.getApplicationContext(), MAIN_LAUNCHER),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, 0);
        // ...and keep its disguised launcher entry (disabled by default) hidden as well
        context.getPackageManager().setComponentEnabledSetting(
                new ComponentName(context.getApplicationContext(), DISGUISED_LAUNCHER),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);

        // Without these the app list of the profile comes back empty on some vendor ROMs,
        // and the notification that keeps the service alive is not shown
        grantSelfPermission(context, manager, adminComponent, PERMISSION_GET_INSTALLED_APPS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            grantSelfPermission(context, manager, adminComponent, android.Manifest.permission.POST_NOTIFICATIONS);
        }
        // The screenshot sync reads the pictures of this profile
        if (LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_SCREENSHOT_SYNC)) {
            grantSelfPermission(context, manager, adminComponent,
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            ? android.Manifest.permission.READ_MEDIA_IMAGES
                            : android.Manifest.permission.READ_EXTERNAL_STORAGE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Screen recordings and videos, if the user has the sync carry those as well
                grantSelfPermission(context, manager, adminComponent,
                        android.Manifest.permission.READ_MEDIA_VIDEO);
            }
        }

        // Clear everything first to ensure our policies are set properly
        manager.clearCrossProfileIntentFilters(adminComponent);

        // Allow cross-profile intents for START_SERVICE
        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.START_SERVICE),
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);

        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.TRY_START_SERVICE),
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);

        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.UNFREEZE_AND_LAUNCH),
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);

        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.FREEZE_ALL_IN_LIST),
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);

        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.PUBLIC_FREEZE_ALL),
                DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED); // Used by FreezeService in profile

        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.FINALIZE_PROVISION),
                DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED);

        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.START_FILE_SHUTTLE),
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);

        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.START_FILE_SHUTTLE_2),
                DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED);

        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.SYNCHRONIZE_PREFERENCE),
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);

        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.OPEN_OVERLAY_SETTINGS),
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);

        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.RUN_COMMAND),
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);

        // "Send to ..." and "Open in ...": one action per direction (see TransferReceiverActivity)
        for (String action : new String[]{
                net.typeblog.shelter.ui.TransferReceiverActivity.ACTION_RECEIVE_IN_WORK,
                net.typeblog.shelter.ui.TransferReceiverActivity.ACTION_OPEN_LINK_IN_WORK}) {
            manager.addCrossProfileIntentFilter(adminComponent, new IntentFilter(action),
                    DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);
        }
        for (String action : new String[]{
                net.typeblog.shelter.ui.TransferReceiverActivity.ACTION_RECEIVE_IN_PERSONAL,
                net.typeblog.shelter.ui.TransferReceiverActivity.ACTION_OPEN_LINK_IN_PERSONAL}) {
            manager.addCrossProfileIntentFilter(adminComponent, new IntentFilter(action),
                    DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED);
        }
        applyTransferEntries(context);

        // Screenshots travel from this profile to the main one
        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(ScreenshotSyncService.ACTION_SYNC_SCREENSHOT),
                DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED);

        // Needed by ShelterService and has to be proxied by the MainActivity in main profile
        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.INSTALL_PACKAGE),
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);

        manager.addCrossProfileIntentFilter(
                adminComponent,
                new IntentFilter(DummyActivity.UNINSTALL_PACKAGE),
                DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);

        // Sharing (ACTION_SEND / ACTION_SEND_MULTIPLE) across the profile boundary, per direction
        int sendFlags = 0;
        if (ProfilePolicies.get(ProfilePolicies.SHARE_WORK_TO_PERSONAL))
            sendFlags |= DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED;
        if (ProfilePolicies.get(ProfilePolicies.SHARE_PERSONAL_TO_WORK))
            sendFlags |= DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT;
        if (sendFlags != 0) {
            IntentFilter actionSendFilter = new IntentFilter();
            actionSendFilter.addAction(Intent.ACTION_SEND);
            actionSendFilter.addAction(Intent.ACTION_SEND_MULTIPLE);
            try {
                actionSendFilter.addDataType("*/*");
            } catch (IntentFilter.MalformedMimeTypeException ignored) {
                // WTF?
            }
            actionSendFilter.addCategory(Intent.CATEGORY_DEFAULT);
            manager.addCrossProfileIntentFilter(adminComponent, actionSendFilter, sendFlags);
        }

        // Web links, per direction
        int webFlags = 0;
        if (ProfilePolicies.get(ProfilePolicies.LINKS_WORK_TO_PERSONAL_WEB))
            webFlags |= DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED;
        if (webFlags != 0) {
            IntentFilter browsableIntentFilter = new IntentFilter(Intent.ACTION_VIEW);
            browsableIntentFilter.addCategory(Intent.CATEGORY_BROWSABLE);
            browsableIntentFilter.addDataScheme("http");
            browsableIntentFilter.addDataScheme("https");
            manager.addCrossProfileIntentFilter(adminComponent, browsableIntentFilter, webFlags);
            IntentFilter browsableDefaultIntentFilter = new IntentFilter(Intent.ACTION_VIEW);
            browsableDefaultIntentFilter.addCategory(Intent.CATEGORY_BROWSABLE);
            browsableDefaultIntentFilter.addCategory(Intent.CATEGORY_DEFAULT);
            browsableDefaultIntentFilter.addDataScheme("http");
            browsableDefaultIntentFilter.addDataScheme("https");
            manager.addCrossProfileIntentFilter(adminComponent, browsableDefaultIntentFilter, webFlags);
        }

        // Other kinds of links: maps, mail, phone numbers, text messages
        int otherFlags = 0;
        if (ProfilePolicies.get(ProfilePolicies.LINKS_WORK_TO_PERSONAL_OTHER))
            otherFlags |= DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED;
        if (ProfilePolicies.get(ProfilePolicies.LINKS_PERSONAL_TO_WORK_OTHER))
            otherFlags |= DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT;
        if (otherFlags != 0) {
            for (String[] entry : new String[][]{
                    {Intent.ACTION_VIEW, "geo"}, {Intent.ACTION_VIEW, "mailto"},
                    {Intent.ACTION_SENDTO, "mailto"}, {Intent.ACTION_VIEW, "tel"},
                    {Intent.ACTION_DIAL, "tel"}, {Intent.ACTION_VIEW, "sms"},
                    {Intent.ACTION_SENDTO, "sms"}, {Intent.ACTION_SENDTO, "smsto"}}) {
                for (boolean browsable : new boolean[]{false, true}) {
                    IntentFilter filter = new IntentFilter(entry[0]);
                    filter.addCategory(Intent.CATEGORY_DEFAULT);
                    if (browsable) filter.addCategory(Intent.CATEGORY_BROWSABLE);
                    filter.addDataScheme(entry[1]);
                    manager.addCrossProfileIntentFilter(adminComponent, filter, otherFlags);
                }
            }
        }

        // Personal apps picking a file ("attach", "upload"): let the system's picker offer the
        // files of the work profile as well. Work apps can pick personal files by default.
        if (ProfilePolicies.get(ProfilePolicies.PICK_WORK_FROM_PERSONAL)) {
            for (String action : new String[]{Intent.ACTION_GET_CONTENT, Intent.ACTION_OPEN_DOCUMENT}) {
                IntentFilter pickFilter = new IntentFilter(action);
                pickFilter.addCategory(Intent.CATEGORY_DEFAULT);
                pickFilter.addCategory(Intent.CATEGORY_OPENABLE);
                try {
                    pickFilter.addDataType("*/*");
                } catch (IntentFilter.MalformedMimeTypeException ignored) {
                    // Cannot happen for this constant
                }
                manager.addCrossProfileIntentFilter(adminComponent, pickFilter,
                        DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT);
            }
        }

        // Block contacts searching optionally
        manager.setCrossProfileContactsSearchDisabled(adminComponent,
                SettingsManager.getInstance().getBlockContactsSearchingEnabled());

        manager.setProfileEnabled(adminComponent);

        // Shelter Plus: every filter was cleared above, the feature groups' own ones too. Let them
        // put theirs back (FeatureGroup.onPoliciesEnforced).
        net.typeblog.shelter.plus.Features.onPoliciesEnforced(context);
    }

    public static void enforceUserRestrictions(Context context) {
        DevicePolicyManager manager = context.getSystemService(DevicePolicyManager.class);
        ComponentName adminComponent = new ComponentName(context.getApplicationContext(), ShelterDeviceAdminReceiver.class);
        // Installing / uninstalling and the other switches the user controls. By default nothing
        // is restricted, which is what Shelter always enforced here.
        ProfilePolicies.applyAll(context);

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            // Polyfill for UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES
            // Don't use this on Android Oreo and later, it will crash
            manager.setSecureSetting(adminComponent, Settings.Secure.INSTALL_NON_MARKET_APPS, "1");
        }

        manager.addUserRestriction(adminComponent, UserManager.ALLOW_PARENT_PROFILE_APP_LINKING);

        // A managed profile is created with DISALLOW_DEBUGGING_FEATURES, which locks the shell
        // (ADB, and therefore Shizuku) out of the profile. Cloning through Shizuku needs the shell
        // to be able to address this profile, so the restriction follows that setting.
        try {
            if (LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_SHIZUKU_CLONE)) {
                manager.clearUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES);
            } else {
                manager.addUserRestriction(adminComponent, UserManager.DISALLOW_DEBUGGING_FEATURES);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Could not update DISALLOW_DEBUGGING_FEATURES", e);
        }
    }

    // Open a settings screen from inside the work profile (see DummyActivity.OPEN_OVERLAY_SETTINGS
    // for the targets). Must be called from an activity in the main profile.
    public static void openWorkProfileSettings(Context context, String target, @Nullable String pkg) {
        try {
            Intent intent = new Intent(DummyActivity.OPEN_OVERLAY_SETTINGS);
            transferIntentToProfile(context, intent);
            intent.putExtra("target", target);
            if (pkg != null) intent.putExtra("package", pkg);
            context.startActivity(intent);
        } catch (RuntimeException e) {
            DebugLog.e("Could not open the " + target + " settings inside the work profile", e);
            Toast.makeText(context, R.string.work_profile_unreachable, Toast.LENGTH_LONG).show();
        }
    }

    // Shelter Plus: hand the main profile's end of the direct link along with a request, so the
    // work profile can take it again after its process was restarted (see DummyActivity)
    public static void attachLink(Context context, Intent intent) {
        if (!SettingsManager.getInstance().getScreenshotSyncEnabled()) return;
        try {
            android.os.Bundle b = new android.os.Bundle();
            b.putBinder("sink", net.typeblog.shelter.services.ScreenshotSinkService.getSink(context).asBinder());
            intent.putExtra("plus_link", b);
        } catch (RuntimeException e) {
            // Without it the request still works
        }
    }

    // Run one of the ServiceCommands in the work profile from a place that has no bound service.
    // "message" is shown there on success; a %d in it is replaced by the result's count.
    public static boolean runInWorkProfile(Context context, String method, @Nullable android.os.Bundle args,
                                           @Nullable String message) {
        return runInWorkProfile(context, method, args, message, 0);
    }

    // The same, with a message that counts: a plurals resource ("%d apps frozen"), filled in with
    // the result's count, so that one app reads "1 app frozen". Both profiles run the same app,
    // so the resource id is the same there.
    public static boolean runInWorkProfileCounted(Context context, String method, @Nullable android.os.Bundle args,
                                                  @androidx.annotation.PluralsRes int message) {
        return runInWorkProfile(context, method, args, null, message);
    }

    private static boolean runInWorkProfile(Context context, String method, @Nullable android.os.Bundle args,
                                            @Nullable String message, int countedMessage) {
        try {
            Intent intent = new Intent(DummyActivity.RUN_COMMAND);
            transferIntentToProfile(context, intent);
            intent.putExtra("method", method);
            if (args != null) intent.putExtra("args", args);
            attachLink(context, intent);
            if (message != null) intent.putExtra("message", message);
            if (countedMessage != 0) intent.putExtra("countedMessage", countedMessage);
            if (!(context instanceof android.app.Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Could not run " + method + " in the work profile", e);
            return false;
        }
    }

    // The share-menu and link entries: each profile shows the ones pointing at the other profile
    public static final String PREF_SHARE_ENTRY = "transfer_share_entry";   // default on
    public static final String PREF_LINK_ENTRY = "transfer_link_entry";     // default off
    private static final String UI = "net.typeblog.shelter.ui.";

    public static void applyTransferEntries(Context context) {
        try {
            boolean work = isProfileOwner(context);
            boolean share = LocalStorageManager.getInstance().getBoolean(PREF_SHARE_ENTRY, true);
            boolean links = LocalStorageManager.getInstance().getBoolean(PREF_LINK_ENTRY, false);
            setComponent(context, UI + "SendToWork", !work && share);
            setComponent(context, UI + "SendToPersonal", work && share);
            setComponent(context, UI + "OpenInWork", !work && links);
            setComponent(context, UI + "OpenInPersonal", work && links);
            // The widget belongs on the personal home screen only
            setComponent(context, "net.typeblog.shelter.receivers.WorkAppsWidget", !work);
            // ...and so does the plugin for automation apps
            setComponent(context, UI + "PluginEditActivity", !work);
            setComponent(context, "net.typeblog.shelter.receivers.PluginFireReceiver", !work);
        } catch (RuntimeException e) {
            DebugLog.e("Could not update the share menu entries", e);
        }
    }

    private static void setComponent(Context context, String name, boolean enabled) {
        context.getPackageManager().setComponentEnabledSetting(new ComponentName(context, name),
                enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
    }

    // The two launcher entries are aliases in the manifest, not classes: they have to be named
    // by string (a class reference would be renamed by the minifier in release builds)
    public static final String MAIN_LAUNCHER = "net.typeblog.shelter.ui.MainActivity";
    public static final String DISGUISED_LAUNCHER = "net.typeblog.shelter.ui.DisguisedLauncher";

    public static final String CALCULATOR_LAUNCHER = "net.typeblog.shelter.ui.CalculatorLauncher";
    // Shelter Plus: the disguise opens a working calculator instead of Shelter
    public static final String PREF_WORKING_CALCULATOR = "plus_working_calculator";

    public static boolean isDisguised(Context context) {
        PackageManager pm = context.getPackageManager();
        return pm.getComponentEnabledSetting(new ComponentName(context, DISGUISED_LAUNCHER))
                == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                || pm.getComponentEnabledSetting(new ComponentName(context, CALCULATOR_LAUNCHER))
                == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    // Swap the launcher entry between "Shelter" and the disguise. Main profile only.
    // The app is not killed; launchers pick the change up within a few seconds.
    public static void setDisguised(Context context, boolean disguised) {
        PackageManager pm = context.getPackageManager();
        boolean calculator = disguised && LocalStorageManager.getInstance().getBoolean(PREF_WORKING_CALCULATOR, false);
        pm.setComponentEnabledSetting(new ComponentName(context, CALCULATOR_LAUNCHER),
                calculator ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        pm.setComponentEnabledSetting(new ComponentName(context, DISGUISED_LAUNCHER),
                disguised && !calculator ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        pm.setComponentEnabledSetting(new ComponentName(context, MAIN_LAUNCHER),
                disguised ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
    }

    // Marks an icon as belonging to the work profile: a small briefcase like the one Android puts
    // on work apps. It sits in the bottom-left corner: launchers (the Pixel launcher among them)
    // draw the publishing app's own badge on pinned shortcuts in the bottom-right corner, and the
    // share sheet does the same on its direct-share targets, which would hide a briefcase there.
    // The top-right corner is where notification dots go.
    public static android.graphics.Bitmap badgeWorkIcon(Context context, android.graphics.Bitmap icon) {
        if (icon == null) return null;
        try {
            android.graphics.Bitmap result = icon.copy(android.graphics.Bitmap.Config.ARGB_8888, true);
            android.graphics.Canvas canvas = new android.graphics.Canvas(result);
            float size = Math.min(result.getWidth(), result.getHeight());
            float radius = size * 0.19f;
            float cx = radius, cy = result.getHeight() - radius;
            android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            paint.setColor(0xFFFFFFFF);
            canvas.drawCircle(cx, cy, radius, paint);
            paint.setColor(context.getColor(R.color.colorAccent));
            canvas.drawCircle(cx, cy, radius * 0.88f, paint);
            android.graphics.drawable.Drawable briefcase = context.getDrawable(R.drawable.ic_work);
            if (briefcase != null) {
                briefcase = briefcase.mutate();
                briefcase.setTint(0xFFFFFFFF);
                int half = (int) (radius * 0.58f);
                briefcase.setBounds((int) cx - half, (int) cy - half, (int) cx + half, (int) cy + half);
                briefcase.draw(canvas);
            }
            return result;
        } catch (RuntimeException e) {
            return icon;
        }
    }

    // Whether the package offers a keyboard (input method)
    public static boolean isInputMethod(Context context, String pkg) {
        try {
            Intent intent = new Intent("android.view.InputMethod").setPackage(pkg);
            return !context.getPackageManager().queryIntentServices(intent, 0).isEmpty();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Detect if the device is MIUI
    public static boolean isMIUI() {
        try {
            Process proc = Runtime.getRuntime().exec("getprop ro.miui.ui.version.name");
            BufferedReader reader = new BufferedReader(new InputStreamReader(proc.getInputStream()));
            String line = reader.readLine().trim();
            return !line.isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    // From <https://stackoverflow.com/questions/3035692/how-to-convert-a-drawable-to-a-bitmap>
    public static Bitmap drawableToBitmap(Drawable drawable) {
        if (drawable instanceof BitmapDrawable) {
            return ((BitmapDrawable)drawable).getBitmap();
        }

        int width = drawable.getIntrinsicWidth();
        width = width > 0 ? width : 1;
        int height = drawable.getIntrinsicHeight();
        height = height > 0 ? height : 1;

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
        drawable.draw(canvas);

        return bitmap;
    }

    public static void killShelterServices(IShelterService serviceMain, IShelterService serviceWork) {
        // Ensure that all our other services are killed at this point
        try {
            serviceWork.stopShelterService(true);
        } catch (Exception e) {
            // We are stopping anyway
        }

        try {
            serviceMain.stopShelterService(false);
        } catch (Exception e) {
            // We are stopping anyway
        }
    }

    // Delete apps that no longer exist from the auto freeze list
    public static void deleteMissingApps(String pref, List<ApplicationInfoWrapper> apps) {
        List<String> list = new ArrayList<>(
                Arrays.asList(LocalStorageManager.getInstance().getStringList(pref)));
        list.removeIf((it) -> apps.stream().noneMatch((x) -> x.getPackageName().equals(it)));
        LocalStorageManager.getInstance().setStringList(pref, list.toArray(new String[]{}));
    }

    public static void createLauncherShortcut(Context context, Intent launchIntent, Icon icon, String id, String label) {
        createLauncherShortcut(context, launchIntent, icon, id, label, null);
    }

    // onPinned: sent by Android once the home screen app has added the shortcut (not when the
    // user cancels), for example ShortcutKeeper.whenPinned. null: no answer needed.
    public static void createLauncherShortcut(Context context, Intent launchIntent, Icon icon, String id, String label,
                                              android.content.IntentSender onPinned) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ShortcutManager shortcutManager = context.getSystemService(ShortcutManager.class);

            if (shortcutManager.isRequestPinShortcutSupported()) {
                ShortcutInfo info = new ShortcutInfo.Builder(context, id)
                        .setIntent(launchIntent)
                        .setIcon(icon)
                        .setShortLabel(label)
                        .setLongLabel(label)
                        .build();
                if (onPinned == null) {
                    Intent addIntent = shortcutManager.createShortcutResultIntent(info);
                    onPinned = PendingIntent.getBroadcast(context, 0, addIntent, PendingIntent.FLAG_IMMUTABLE).getIntentSender();
                }
                shortcutManager.requestPinShortcut(info, onPinned);
            } else {
                // TODO: Maybe implement this for launchers without pin shortcut support?
                // TODO: Should be the same with the fallback for Android < O
                // for now just show unsupported
                Toast.makeText(context, context.getString(R.string.unsupported_launcher), Toast.LENGTH_LONG).show();
            }
        } else {
            Intent shortcutIntent = new Intent("com.android.launcher.action.INSTALL_SHORTCUT");
            shortcutIntent.putExtra(Intent.EXTRA_SHORTCUT_INTENT, launchIntent);
            shortcutIntent.putExtra(Intent.EXTRA_SHORTCUT_NAME, label);
            shortcutIntent.putExtra(Intent.EXTRA_SHORTCUT_ICON, drawableToBitmap(icon.loadDrawable(context)));
            context.sendBroadcast(shortcutIntent);
            Toast.makeText(context, R.string.shortcut_create_success, Toast.LENGTH_SHORT).show();
        }
    }

    public static int getMediaStoreId(Context context, String path) {
        // The only column asked for is the first; the cursor is closed again
        try (Cursor cursor = context.getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DATA + " LIKE ? ",
                new String[]{path}, null)) {
            if (cursor == null || !cursor.moveToFirst()) return -1;
            return cursor.getInt(0);
        }
    }

    // Functions to load scaled down version of Bitmap
    // from <https://developer.android.com/topic/performance/graphics/load-bitmap?hl=es#java>
    public static int calculateInSampleSize(
            BitmapFactory.Options options, int reqWidth, int reqHeight) {
        // Raw height and width of image
        final int height = options.outHeight;
        final int width = options.outWidth;
        int inSampleSize = 1;

        if (height > reqHeight || width > reqWidth) {

            final int halfHeight = height / 2;
            final int halfWidth = width / 2;

            // Calculate the largest inSampleSize value that is a power of 2 and keeps both
            // height and width larger than the requested height and width.
            while ((halfHeight / inSampleSize) >= reqHeight
                    && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2;
            }
        }

        return inSampleSize;
    }

    public static Bitmap decodeSampledBitmap(String filePath,
                                             int reqWidth, int reqHeight) {
        // First decode with inJustDecodeBounds=true to check dimensions
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(filePath, options);

        // Calculate inSampleSize
        options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight);

        // Decode bitmap with inSampleSize set
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(filePath, options);
    }

    public static Bitmap decodeSampledBitmap(FileDescriptor fd,
                                             int reqWidth, int reqHeight) {
        // First decode with inJustDecodeBounds=true to check dimensions
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFileDescriptor(fd, null, options);

        // Calculate inSampleSize
        options.inSampleSize = calculateInSampleSize(options, reqWidth, reqHeight);

        // Decode bitmap with inSampleSize set
        options.inJustDecodeBounds = false;
        return BitmapFactory.decodeFileDescriptor(fd, null, options);
    }

    // Get file's extension name
    public static String getFileExtension(String filePath) {
        int index = filePath.lastIndexOf(".");
        if (index > 0) {
            return filePath.substring(index + 1);
        } else {
            return null;
        }
    }

    // Check if USAGE_STATS is granted
    public static boolean checkUsageStatsPermission(Context context) {
        return checkSpecialAccessPermission(context, AppOpsManager.OPSTR_GET_USAGE_STATS);
    }

    // Check if SYSTEM_ALERT_WINDOW is granted
    public static boolean checkSystemAlertPermission(Context context) {
        return checkSpecialAccessPermission(context, AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW);
    }

    // Check if all file access r/w is granted
    @TargetApi(Build.VERSION_CODES.R)
    public static boolean checkAllFileAccessPermission() {
        return Environment.isExternalStorageManager();
    }

    // Check special access permission through AppOps
    public static boolean checkSpecialAccessPermission(Context context, String name) {
        AppOpsManager appops = context.getSystemService(AppOpsManager.class);
        int mode = appops.checkOpNoThrow(name, android.os.Process.myUid(), context.getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    // Pipe an InputStream to OutputStream
    public static void pipe(InputStream is, OutputStream os) throws IOException {
        int n;
        byte[] buffer = new byte[65536];
        while ((n = is.read(buffer)) > -1) {
            os.write(buffer, 0, n);
        }
    }

    // Utilities to build notifications for cross-version compatibility
    private static final String NOTIFICATION_CHANNEL_ID = "ShelterService";
    private static final String NOTIFICATION_CHANNEL_IMPORTANT = "ShelterService-Important";
    public static Notification buildNotification(Context context, String ticker, String title, String desc, int icon) {
        return buildNotification(context, false, ticker, title, desc, icon);
    }

    public static Notification buildNotification(Context context, boolean important, String ticker, String title, String desc, int icon) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return buildNotificationOreo(context, important, ticker, title, desc, icon);
        } else {
            return buildNotificationLollipop(context, important, ticker, title, desc, icon);
        }
    }

    @TargetApi(Build.VERSION_CODES.LOLLIPOP)
    private static Notification buildNotificationLollipop(Context context, boolean important, String ticker, String title, String desc, int icon) {
        return new Notification.Builder(context)
                .setTicker(ticker)
                .setContentTitle(title)
                .setContentText(desc)
                .setStyle(new Notification.BigTextStyle().bigText(desc))
                .setSmallIcon(icon)
                .setPriority(important ? Notification.PRIORITY_MAX : Notification.PRIORITY_MIN)
                .build();
    }

    @TargetApi(Build.VERSION_CODES.O)
    private static Notification buildNotificationOreo(Context context, boolean important, String ticker, String title, String desc, int icon) {
        String id = important ? NOTIFICATION_CHANNEL_IMPORTANT : NOTIFICATION_CHANNEL_ID;
        // Android O and later: Notification Channel
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(id) == null) {
            NotificationChannel chan = new NotificationChannel(
                    id,
                    important ? context.getString(R.string.notifications_important)
                            : context.getString(R.string.app_name),
                    important ? NotificationManager.IMPORTANCE_HIGH
                            : NotificationManager.IMPORTANCE_MIN);
            nm.createNotificationChannel(chan);
        }

        // Disable everything: do not disturb the user
        NotificationChannel chan = nm.getNotificationChannel(id);
        if (!important) {
            chan.enableVibration(false);
            chan.enableLights(false);
            chan.setImportance(NotificationManager.IMPORTANCE_MIN);
        } else {
            chan.enableVibration(true);
            chan.setImportance(NotificationManager.IMPORTANCE_HIGH);
        }
        nm.createNotificationChannel(chan);

        // Create foreground notification to keep the service alive
        return new Notification.Builder(context, id)
                .setTicker(ticker)
                .setContentTitle(title)
                .setContentText(desc)
                // Opened, it shows the whole text (one line was cut in the middle)
                .setStyle(new Notification.BigTextStyle().bigText(desc))
                .setSmallIcon(icon)
                .build();
    }

    // A wrapper over arbitrary ActivityResultContract that provides
    // hardcoded input parameters and do not accept input with launch()
    public static class ActivityResultContractInputWrapper<I, O, T extends ActivityResultContract<I, O>>
            extends ActivityResultContract<Void, O> {
        private final T mInner;
        private final I mInput;

        public ActivityResultContractInputWrapper(T inner, I input) {
            mInner = inner;
            mInput = input;
        }

        @NonNull
        @Override
        public Intent createIntent(@NonNull Context context, Void input) {
            return mInner.createIntent(context, mInput);
        }

        @Override
        public O parseResult(int resultCode, @Nullable Intent intent) {
            return mInner.parseResult(resultCode, intent);
        }
    }
}
