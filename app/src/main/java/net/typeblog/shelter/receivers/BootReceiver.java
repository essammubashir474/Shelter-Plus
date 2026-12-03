package net.typeblog.shelter.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import net.typeblog.shelter.services.ScreenshotSyncService;
import net.typeblog.shelter.util.DebugLog;

// Restarts the parts of Shelter that are meant to keep running (currently the screenshot sync
// inside the work profile) after the device has booted or Shelter has been updated.
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        DebugLog.d("BootReceiver: " + action);
        ScreenshotSyncService.startIfEnabled(context);
    }
}
