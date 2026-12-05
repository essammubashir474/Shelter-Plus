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
    public void onReceive(Context received, Intent intent) {
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        DebugLog.d("BootReceiver: " + action);
        // The notifications made from here come in Shelter's own language (util/AppLocales)
        final Context context = net.typeblog.shelter.util.AppLocales.appContext(received);
        ScreenshotSyncService.startIfEnabled(context);
        if (net.typeblog.shelter.util.Utility.isProfileOwner(context)) {
            try {
                // New versions may add cross-profile actions; register them before they are used
                net.typeblog.shelter.util.Utility.enforceWorkProfilePolicies(context);
            } catch (RuntimeException e) {
                DebugLog.e("BootReceiver: could not refresh the profile policies", e);
            }
            // Alarms do not survive a restart; this also handles "freeze after a restart"
            net.typeblog.shelter.util.FreezeAutomation.onBoot(context, Intent.ACTION_BOOT_COMPLETED.equals(action));
            if (net.typeblog.shelter.plus.WorkNotificationService.wanted(context)) {
                // The work notification listener, if Android did not bind it again by itself, or
                // left it connected but deaf (WorkNotificationService.rebindIfDeaf). Wait a little
                // first: Android may still be binding it. (Holding the broadcast keeps the next
                // apps waiting for it: only when the listener has access.)
                PendingResult pending = goAsync();
                Context app = context.getApplicationContext();
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    try {
                        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
                            net.typeblog.shelter.plus.WorkNotificationService.rebindIfLost(app);
                        }
                        net.typeblog.shelter.plus.WorkNotificationService.rebindIfDeaf(app);
                    } finally {
                        pending.finish();
                    }
                }, 20_000);
            }
        } else {
            // Shelter Plus in the main profile: the daily update check (if switched on)
            net.typeblog.shelter.plus.PlusReceiver.rescheduleAll(context);
            if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                    && net.typeblog.shelter.plus.CodeRelayService.wanted(context)) {
                // The verification codes listener, if Android did not bind it again by itself
                // (the same remedy as for the work notification listener above). Wait a little
                // first: Android may still be binding it. Only when the code relay is on and has
                // access: holding the broadcast keeps every app after Shelter waiting for it.
                PendingResult pending = goAsync();
                Context app = context.getApplicationContext();
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    try {
                        net.typeblog.shelter.plus.CodeRelayService.rebindIfLost(app);
                    } finally {
                        pending.finish();
                    }
                }, 20_000);
            }
        }
    }
}
