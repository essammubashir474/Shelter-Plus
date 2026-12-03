package net.typeblog.shelter.services;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

// Runs inside the work profile while "freeze after the screen has been off for N minutes" is
// switched on. Screen on / off is only announced to apps that are running, so something has to
// be: this service does nothing but listen for those two events.
public class AutomationService extends Service {
    private static final int NOTIFICATION_ID = 0xe49c3;

    // Start or stop the service so that it matches the setting
    public static void sync(Context context) {
        try {
            if (!Utility.isProfileOwner(context)) return;
            boolean wanted = LocalStorageManager.getInstance()
                    .getInt(FreezeAutomation.PREF_SCREEN_OFF_MINUTES, -1) >= 0;
            Intent intent = new Intent(context, AutomationService.class);
            if (!wanted) {
                context.stopService(intent);
                FreezeAutomation.cancelScreenOff(context);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Could not start the screen watcher", e);
        }
    }

    private final BroadcastReceiver mScreenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                FreezeAutomation.armScreenOff(context);
            } else {
                // Back in use before the time was up
                FreezeAutomation.cancelScreenOff(context);
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        android.app.Notification notification = Utility.buildNotification(this,
                getString(R.string.app_name),
                getString(R.string.automation_notification_title),
                getString(R.string.automation_notification_desc),
                R.drawable.ic_notification_white_24dp);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(mScreenReceiver, filter);
        DebugLog.d("Automation: watching the screen");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(mScreenReceiver);
        } catch (RuntimeException e) {
            // Was never registered
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
