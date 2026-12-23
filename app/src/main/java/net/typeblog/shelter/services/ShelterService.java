package net.typeblog.shelter.services;

import android.app.Activity;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.ShelterApplication;
import net.typeblog.shelter.receivers.ShelterDeviceAdminReceiver;
import net.typeblog.shelter.ui.DummyActivity;
import net.typeblog.shelter.util.ApplicationInfoWrapper;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FileProviderProxy;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.UriForwardProxy;
import net.typeblog.shelter.util.Utility;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

public class ShelterService extends Service {
    public static final int RESULT_CANNOT_INSTALL_SYSTEM_APP = 100001;

    private static final int NOTIFICATION_ID = 0x49a11;
    private static final int MAX_ICON_SIZE = 192;
    private DevicePolicyManager mPolicyManager = null;
    private boolean mIsProfileOwner = false;
    private PackageManager mPackageManager = null;
    private ComponentName mAdminComponent = null;
    // When we need to start an activity, we need something else to do it for us
    // as per background limitation of Android 10
    // We mostly need this for app cloning / installation
    // (we could probably just invoke DummyActivity directly from the other side,
    //  but there are cases where DummyActivity isn't needed, e.g. when cloning
    //  system applications. These cases can be handled without DummyActivity
    //  and without any visual interference.)
    // Note that this proxy can only start activity that is accessible to the
    // main profile and within the application itself.
    private IStartActivityProxy mStartActivityProxy = null;
    private IShelterService.Stub mBinder = new IShelterService.Stub() {
        @Override
        public void ping() {
            // Do nothing, just let the other side know we are alive
        }

        @Override
        public void stopShelterService(boolean kill) {
            // dirty: just wait for some time and kill this service itself
            new Thread(() -> {
                try {
                    Thread.sleep(1);
                } catch (Exception e) {

                }

                ((ShelterApplication) getApplication()).unbindShelterService();

                if (kill && mIsProfileOwner && DummyActivity.isInstallInProgress()) {
                    // The process is in the middle of an installation started from the main profile.
                    // Exiting now would leave the session pending forever.
                    DebugLog.d("stopShelterService: not exiting, an installation is in progress");
                    return;
                }

                if (kill && mIsProfileOwner && (ScreenshotSyncService.isRunning() || ScreenshotSyncService.sink() != null)) {
                    // The screenshot sync lives in this process and is meant to keep running. So
                    // does the link to the main profile: Shelter Plus sends work notifications,
                    // work media and events through it, and a new process has no link until
                    // Shelter is opened again.
                    return;
                }

                if (kill && mIsProfileOwner && AutomationService.isRunning()) {
                    // The watcher is meant to keep running too: Android would only start it again,
                    // blind to what happened in between
                    return;
                }

                if (kill && !(mIsProfileOwner && FreezeService.hasPendingAppToFreeze())) {
                    // Just kill the entire process if this signal is received and the process has nothing to do
                    System.exit(0);
                }
            }).start();
        }

        @Override
        public void getApps(IGetAppsCallback callback, boolean showAll) {
            new Thread(() -> {
                List<ApplicationInfoWrapper> list = new ArrayList<>();
                try {
                    int pmFlags = PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_UNINSTALLED_PACKAGES;
                    for (ApplicationInfo it : mPackageManager.getInstalledApplications(pmFlags)) {
                        if (it.packageName.equals(getPackageName())) continue;
                        try {
                            boolean isSystem = (it.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                            boolean isHidden = isHidden(it.packageName);
                            boolean isInstalled = (it.flags & ApplicationInfo.FLAG_INSTALLED) != 0;

                            if (!(showAll || (!isSystem && isInstalled) || isHidden
                                    || mPackageManager.getLaunchIntentForPackage(it.packageName) != null)) {
                                continue;
                            }

                            // An app of the user that is neither installed nor frozen here only
                            // exists in another profile (or was removed with its data kept).
                            // Listing it would show an app that is not there.
                            if (!isSystem && !isInstalled && !isHidden) continue;

                            String versionName = null;
                            long lastUpdate = 0, firstInstall = 0;
                            try {
                                android.content.pm.PackageInfo pkg = mPackageManager.getPackageInfo(
                                        it.packageName, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                                versionName = pkg.versionName;
                                lastUpdate = pkg.lastUpdateTime;
                                firstInstall = pkg.firstInstallTime;
                            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                                // Not essential
                            }

                            // A built-in app the user copied here (Plus.copiedBuiltIn()): the
                            // widget and the work folders show it, as the Plus tab counts it
                            boolean copied = isSystem && (it.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                                    && net.typeblog.shelter.plus.Plus.cameAfterProfile(ShelterService.this, firstInstall)
                                    && (isHidden || mPackageManager.getLaunchIntentForPackage(it.packageName) != null);
                            list.add(new ApplicationInfoWrapper(it)
                                    .loadLabel(mPackageManager, it)
                                    .setHidden(isHidden)
                                    .setVersion(versionName, lastUpdate)
                                    .setCopiedBuiltIn(copied));
                        } catch (RuntimeException e) {
                            // One misbehaving package must not take the whole list down
                            DebugLog.e("getApps: skipping " + it.packageName, e);
                        }
                    }

                    list.sort((x, y) -> {
                        // Sort hidden apps at the last
                        if (x.isHidden() && !y.isHidden()) {
                            return 1;
                        } else if (!x.isHidden() && y.isHidden()) {
                            return -1;
                        } else {
                            return x.getLabel().compareToIgnoreCase(y.getLabel());
                        }
                    });
                } catch (RuntimeException e) {
                    DebugLog.e("getApps failed", e);
                }

                DebugLog.d("getApps: returning " + list.size() + " apps (showAll=" + showAll + ")");
                try {
                    callback.callback(list);
                } catch (RemoteException | RuntimeException e) {
                    DebugLog.e("getApps: could not deliver the app list", e);
                }
            }).start();
        }

        @Override
        public void loadIcon(ApplicationInfoWrapper info, ILoadIconCallback callback) {
            new Thread(() -> {
                Bitmap icon = null;
                try {
                    ApplicationInfo appInfo = mPackageManager.getApplicationInfo(info.getPackageName(),
                            PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_UNINSTALLED_PACKAGES);
                    icon = Utility.drawableToBitmap(appInfo.loadUnbadgedIcon(mPackageManager));
                    // Icons travel through Binder as well; keep them at a sane size
                    if (icon.getWidth() > MAX_ICON_SIZE || icon.getHeight() > MAX_ICON_SIZE) {
                        icon = Bitmap.createScaledBitmap(icon, MAX_ICON_SIZE, MAX_ICON_SIZE, true);
                    }
                } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                    DebugLog.e("loadIcon failed for " + info.getPackageName(), e);
                }

                if (icon == null) return;

                try {
                    callback.callback(icon);
                } catch (RemoteException | RuntimeException e) {
                    // Do Nothing
                }
            }).start();
        }

        @Override
        public void installApp(ApplicationInfoWrapper app, IAppInstallCallback callback) throws RemoteException {
            if (!app.isSystem()) {
                // Installing a non-system app requires firing up PackageInstaller
                // Delegate this operation to DummyActivity because
                // Only it can receive a result
                Intent intent = new Intent(DummyActivity.INSTALL_PACKAGE);
                intent.setComponent(new ComponentName(ShelterService.this, DummyActivity.class));
                intent.putExtra("package", app.getPackageName());
                intent.putExtra("apk", app.getSourceDir());
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    intent.putExtra("split_apks", app.getSplitApks());

                // Send the callback to the DummyActivity
                Bundle callbackExtra = new Bundle();
                callbackExtra.putBinder("callback", callback.asBinder());
                intent.putExtra("callback", callbackExtra);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                DummyActivity.registerSameProcessRequest(intent);
                if (mStartActivityProxy != null)
                    mStartActivityProxy.startActivity(intent);
            } else {
                if (mIsProfileOwner) {
                    // We can only enable system apps in our own profile
                    mPolicyManager.enableSystemApp(
                            mAdminComponent,
                            app.getPackageName());

                    // Also set the hidden state to false.
                    mPolicyManager.setApplicationHidden(
                            mAdminComponent,
                            app.getPackageName(), false);

                    callback.callback(Activity.RESULT_OK);
                } else {
                    callback.callback(RESULT_CANNOT_INSTALL_SYSTEM_APP);
                }
            }
        }

        @Override
        public void installApk(UriForwardProxy uriForwarder, IAppInstallCallback callback) throws RemoteException {
            // Directly install an APK through a given Fd
            // instead of installing an existing one
            Intent intent = new Intent(DummyActivity.INSTALL_PACKAGE);
            intent.setComponent(new ComponentName(ShelterService.this, DummyActivity.class));
            // Generate a content Uri pointing to the Fd
            // DummyActivity is expected to release the Fd after finishing
            Uri uri = FileProviderProxy.setUriForwardProxy(uriForwarder, "apk");
            intent.putExtra("direct_install_apk", uri);

            // Send the callback to the DummyActivity
            Bundle callbackExtra = new Bundle();
            callbackExtra.putBinder("callback", callback.asBinder());
            intent.putExtra("callback", callbackExtra);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            DummyActivity.registerSameProcessRequest(intent);
            if (mStartActivityProxy != null)
                mStartActivityProxy.startActivity(intent);
        }

        @Override
        public void uninstallApp(ApplicationInfoWrapper app, IAppInstallCallback callback) throws RemoteException {
            if (!app.isSystem()) {
                // Similarly, fire up DummyActivity to do uninstallation for us
                Intent intent = new Intent(DummyActivity.UNINSTALL_PACKAGE);
                intent.setComponent(new ComponentName(ShelterService.this, DummyActivity.class));
                intent.putExtra("package", app.getPackageName());

                // Send the callback to the DummyActivity
                Bundle callbackExtra = new Bundle();
                callbackExtra.putBinder("callback", callback.asBinder());
                intent.putExtra("callback", callbackExtra);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                DummyActivity.registerSameProcessRequest(intent);

                if (mStartActivityProxy != null)
                    mStartActivityProxy.startActivity(intent);
            } else {
                if (mIsProfileOwner) {
                    // This is essentially the same as disabling the system app
                    // There is no way to reverse the "enableSystemApp" operation here
                    mPolicyManager.setApplicationHidden(
                            mAdminComponent,
                            app.getPackageName(), true);
                    callback.callback(Activity.RESULT_OK);
                } else {
                    callback.callback(RESULT_CANNOT_INSTALL_SYSTEM_APP);
                }
            }
        }

        @Override
        public void freezeApp(ApplicationInfoWrapper app) {
            if (!mIsProfileOwner)
                throw new IllegalArgumentException("Cannot freeze app without being profile owner");

            setHiddenCounted(app.getPackageName(), true);
            net.typeblog.shelter.plus.Api.workFrozen(java.util.Collections.singletonList(app.getPackageName()), true);
        }

        @Override
        public void unfreezeApp(ApplicationInfoWrapper app) {
            if (!mIsProfileOwner)
                throw new IllegalArgumentException("Cannot unfreeze app without being profile owner");

            setHiddenCounted(app.getPackageName(), false);
            net.typeblog.shelter.plus.Api.workFrozen(java.util.Collections.singletonList(app.getPackageName()), false);
        }

        @Override
        public boolean hasUsageStatsPermission() {
            return Utility.checkUsageStatsPermission(ShelterService.this);
        }

        @Override
        public boolean hasSystemAlertPermission() {
            return Utility.checkSystemAlertPermission(ShelterService.this);
        }

        @Override
        public boolean hasAllFileAccessPermission() {
            return Utility.checkAllFileAccessPermission();
        }

        @Override
        public List<String> getCrossProfileWidgetProviders() {
            if (!mIsProfileOwner)
                throw new IllegalStateException("Cannot access cross-profile widget providers without being profile owner");
            return mPolicyManager.getCrossProfileWidgetProviders(mAdminComponent);
        }

        @Override
        public boolean setCrossProfileWidgetProviderEnabled(String pkgName, boolean enabled) {
            if (!mIsProfileOwner)
                throw new IllegalStateException("Cannot access cross-profile widget providers without being profile owner");
            boolean changed = enabled
                    ? mPolicyManager.addCrossProfileWidgetProvider(mAdminComponent, pkgName)
                    : mPolicyManager.removeCrossProfileWidgetProvider(mAdminComponent, pkgName);
            // The sharing keeper keeps this choice instead of putting the old one back
            net.typeblog.shelter.plus.FeatGuide.sharingChangedByUser(ShelterService.this,
                    net.typeblog.shelter.plus.FeatGuide.SHARING_WIDGETS, pkgName, enabled);
            return changed;
        }

        @Override
        public void setStartActivityProxy(IStartActivityProxy proxy) {
            mStartActivityProxy = proxy;
        }

        @Override
        public List<String> getCrossProfilePackages() throws RemoteException {
            if (!mIsProfileOwner)
                throw new IllegalStateException("Cannot access cross-profile packages without being profile owner");
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
                throw new IllegalStateException("Cross-profile packages support is only available on Android 11 and later");
            return new ArrayList<>(mPolicyManager.getCrossProfilePackages(mAdminComponent));
        }

        @Override
        public void setCrossProfilePackages(List<String> packages) throws RemoteException {
            if (!mIsProfileOwner)
                throw new IllegalStateException("Cannot access cross-profile packages without being profile owner");
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R)
                throw new IllegalStateException("Cross-profile packages support is only available on Android 11 and later");
            mPolicyManager.setCrossProfilePackages(mAdminComponent, new HashSet<>(packages));
            // The sharing keeper keeps this list instead of putting the old one back
            net.typeblog.shelter.plus.FeatGuide.sharingChangedByUser(ShelterService.this,
                    net.typeblog.shelter.plus.FeatGuide.SHARING_CONNECTED, null, true);
        }

        @Override
        public int getUserId() {
            // There is no public API for the numeric user id; it is the uid divided by the per-user range
            return android.os.Process.myUid() / 100000;
        }

        @Override
        public void setLogSink(ILogSink sink) {
            DebugLog.setSink(sink);
        }

        @Override
        public void setScreenshotSyncEnabled(boolean enabled) {
            if (!mIsProfileOwner)
                throw new IllegalStateException("The screenshot sync runs inside the work profile");
            LocalStorageManager.getInstance().setBoolean(LocalStorageManager.PREF_SCREENSHOT_SYNC, enabled);
            if (enabled) {
                // Start counting from now, not from whenever it was last on
                LocalStorageManager.getInstance().remove(LocalStorageManager.PREF_SCREENSHOT_SYNC_LAST_ID);
                LocalStorageManager.getInstance().setLong(LocalStorageManager.PREF_SCREENSHOT_SYNC_SINCE,
                        System.currentTimeMillis() / 1000);
                // In case the permission to read pictures was not granted yet
                Utility.enforceWorkProfilePolicies(ShelterService.this);
                ScreenshotSyncService.startIfEnabled(ShelterService.this);
            } else {
                ScreenshotSyncService.stop(ShelterService.this);
            }
            DebugLog.d("Screenshot sync is now " + (enabled ? "on" : "off"));
        }

        @Override
        public Bundle call(String method, Bundle args) {
            return ServiceCommands.handle(ShelterService.this, method, args);
        }

        @Override
        public void setScreenshotSink(IScreenshotSink sink) {
            if (!mIsProfileOwner)
                throw new IllegalStateException("The screenshot sync runs inside the work profile");
            ScreenshotSyncService.setSink(sink);
        }

        @Override
        public void setShellAccessAllowed(boolean allowed) {
            if (!mIsProfileOwner)
                throw new IllegalStateException("Cannot change restrictions without being profile owner");
            LocalStorageManager.getInstance().setBoolean(LocalStorageManager.PREF_SHIZUKU_CLONE, allowed);
            Utility.enforceUserRestrictions(ShelterService.this);
            DebugLog.d("Shell access to this profile is now " + (allowed ? "allowed" : "restricted"));
        }
    };

    // Freezes or unfreezes one app, and counts it for "Your stats" when its state really changed.
    // The look at the old state is for the count alone, so it may fail without stopping the freeze.
    private void setHiddenCounted(String pkg, boolean hidden) {
        boolean was = hidden;
        try {
            was = mPolicyManager.isApplicationHidden(mAdminComponent, pkg);
        } catch (RuntimeException e) {
            // Not counted then
        }
        if (mPolicyManager.setApplicationHidden(mAdminComponent, pkg, hidden) && was != hidden) {
            net.typeblog.shelter.plus.Stats.frozen(hidden, 1);
        }
    }

    @Override
    public void onCreate() {
        mPolicyManager = getSystemService(DevicePolicyManager.class);
        mPackageManager = getPackageManager();
        mIsProfileOwner = mPolicyManager.isProfileOwnerApp(getPackageName());
        mAdminComponent = new ComponentName(getApplicationContext(), ShelterDeviceAdminReceiver.class);
        DebugLog.d("ShelterService created (profile owner: " + mIsProfileOwner + ")");
    }

    // What this service says (the names of work apps it lists, the texts it sends to the other
    // side, its notification) comes in Shelter's own language where the user gave it one. With
    // no screen open, Android lets this process fall back to the phone's language (AppLocales).
    @Override
    public Resources getResources() {
        return net.typeblog.shelter.util.AppLocales.resources(this, super.getResources());
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        // Shelter was just opened: the language it should answer in
        net.typeblog.shelter.util.AppLocales.refresh(this);
        if (intent.getBooleanExtra("foreground", false)) {
            setForeground();
        }
        if (mIsProfileOwner) {
            // Shelter was just opened. A moment later, when Shelter's own notification shows:
            // does the work notification listener still hear anything? (Android 16 can leave it
            // connected but deaf.)
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() ->
                    net.typeblog.shelter.plus.WorkNotificationService.rebindIfDeaf(getApplicationContext()), 3000);
        }
        return mBinder;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        // Stop our foreground notification (if it was created at all) when
        // all clients have disconnected.
        // This helps to ensure no notification is left when the Shelter activity
        // is closed.
        mForeground = false;
        stopForeground(true);
        return false;
    }

    private boolean isHidden(String packageName) {
        return mIsProfileOwner && mPolicyManager.isApplicationHidden(mAdminComponent, packageName);
    }

    // True while this service shows its notification
    private volatile boolean mForeground = false;

    private void setForeground() {
        mForeground = true;
        startForeground(NOTIFICATION_ID, foregroundNotification());
    }

    private android.app.Notification foregroundNotification() {
        return Utility.buildNotification(this,
                getString(R.string.app_name),
                getString(R.string.service_title),
                getString(R.string.service_desc),
                R.drawable.ic_notification_white_24dp);
    }

    // Shelter's language changed while the notification is up: write it again in the new one.
    // (It used to keep the old language until Shelter was closed and opened again.)
    void languageChanged() {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            if (!mForeground) return;
            try {
                // The same id replaces the text and keeps the service as it is
                getSystemService(android.app.NotificationManager.class)
                        .notify(NOTIFICATION_ID, foregroundNotification());
            } catch (RuntimeException e) {
                DebugLog.e("Could not show the notification in the new language", e);
            }
        });
    }
}
