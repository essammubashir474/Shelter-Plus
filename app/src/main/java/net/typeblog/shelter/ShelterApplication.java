package net.typeblog.shelter;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.UserManager;

import androidx.annotation.NonNull;

import net.typeblog.shelter.services.FileShuttleService;
import net.typeblog.shelter.services.ScreenshotSyncService;
import net.typeblog.shelter.services.ShelterService;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.SettingsManager;

public class ShelterApplication extends Application {
    private ServiceConnection mShelterServiceConnection = null;
    private ServiceConnection mFileShuttleServiceConnection = null;

    @Override
    public void onCreate() {
        super.onCreate();
        net.typeblog.shelter.ui.CrashReport.install(this);
        LocalStorageManager.initialize(this);
        SettingsManager.initialize(this);
        DebugLog.initialize(this);
        // Shelter's own language, for the texts made while no screen is open (see getResources())
        net.typeblog.shelter.util.AppLocales.refresh(this);
        // Whatever woke this process up, make sure the screenshot sync is running if it should be
        ScreenshotSyncService.startIfEnabled(this);
        net.typeblog.shelter.plus.Plus.init(this);
        net.typeblog.shelter.ui.LookPage.applyTheme();
        // Shelter's lock asks again when Shelter comes back after a while (util/AppLock)
        net.typeblog.shelter.util.AppLock.install(this);
        // Shelter Plus: the feature groups, once per process (FeatureGroup.onProcessStart)
        startFeatureGroups();
    }

    // Texts read through the application (notifications, toasts, what the work side answers)
    // come in Shelter's own language where the user gave it one, also while no screen is open
    // and Android has let the process fall back to the phone's language (util/AppLocales)
    @Override
    public Resources getResources() {
        return net.typeblog.shelter.util.AppLocales.resources(this, super.getResources());
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        net.typeblog.shelter.util.AppLocales.refresh(this);
    }

    // The feature groups read their settings, which are only readable once the profile has been
    // unlocked after a reboot: until then, wait for that moment
    private void startFeatureGroups() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                UserManager um = getSystemService(UserManager.class);
                if (um != null && !um.isUserUnlocked()) {
                    BroadcastReceiver unlocked = new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context context, Intent intent) {
                            try {
                                unregisterReceiver(this);
                            } catch (RuntimeException e) {
                                // Gone already
                            }
                            runFeatureGroups();
                        }
                    };
                    IntentFilter filter = new IntentFilter(Intent.ACTION_USER_UNLOCKED);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        registerReceiver(unlocked, filter, Context.RECEIVER_NOT_EXPORTED);
                    } else {
                        registerReceiver(unlocked, filter);
                    }
                    return;
                }
            }
            runFeatureGroups();
        } catch (RuntimeException e) {
            DebugLog.e("Plus: could not start the feature groups", e);
        }
    }

    private boolean mFeatureGroupsStarted = false;

    private void runFeatureGroups() {
        if (mFeatureGroupsStarted) return;
        mFeatureGroupsStarted = true;
        try {
            net.typeblog.shelter.plus.Features.onProcessStart(this);
        } catch (RuntimeException e) {
            DebugLog.e("Plus: could not start the feature groups", e);
        }
    }

    public void bindShelterService(ServiceConnection conn, boolean foreground) {
        unbindShelterService();
        Intent intent = new Intent(getApplicationContext(), ShelterService.class);
        intent.putExtra("foreground", foreground);
        bindService(intent, conn, Context.BIND_AUTO_CREATE);
        mShelterServiceConnection = conn;
    }

    public void bindFileShuttleService(ServiceConnection conn) {
        unbindFileShuttleService();;
        Intent intent = new Intent(getApplicationContext(), FileShuttleService.class);
        bindService(intent, conn, Context.BIND_AUTO_CREATE);
        mFileShuttleServiceConnection = conn;
    }

    public void unbindShelterService() {
        if (mShelterServiceConnection != null) {
            try {
                unbindService(mShelterServiceConnection);
            } catch (Exception e) {
                // This method call might fail if the service is already unbound
                // just ignore anything that might happen.
                // We will be stopping already if this would ever happen.
            }
        }

        mShelterServiceConnection = null;
    }

    public void unbindFileShuttleService() {
        if (mFileShuttleServiceConnection != null) {
            try {
                unbindService(mFileShuttleServiceConnection);
            } catch (Exception e) {
                // ...
            }
        }

        mFileShuttleServiceConnection = null;
    }
}
