package net.typeblog.shelter.receivers;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import net.typeblog.shelter.R;
import net.typeblog.shelter.ui.DummyActivity;
import net.typeblog.shelter.util.Utility;

public class ShelterDeviceAdminReceiver extends DeviceAdminReceiver {
    private static final int NOTIFICATION_ID = 114514;

    // Every event below gets the application instead of the bare context Android hands a
    // receiver: the notifications made from here (a wrong unlock, the lock settings) then come
    // in Shelter's own language, also while no screen is open (util/AppLocales)
    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(net.typeblog.shelter.util.AppLocales.appContext(context), intent);
    }

    // When the work profile is created by hand from a computer (pm create-user, dpm
    // set-profile-owner), no provisioning flow ever starts this instance. Becoming the admin is
    // the one event it does get, so set the profile up from here: afterwards the Shelter of the
    // main profile can find and reach it.
    @Override
    public void onEnabled(Context context, Intent intent) {
        super.onEnabled(context, intent);
        final Context appContext = context.getApplicationContext();
        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        final int[] attempts = new int[]{0};
        handler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (Utility.isProfileOwner(appContext)) {
                        Utility.enforceWorkProfilePolicies(appContext);
                        Utility.enforceUserRestrictions(appContext);
                        net.typeblog.shelter.util.DebugLog.d("Admin enabled: the work profile is set up");
                        return;
                    }
                } catch (RuntimeException e) {
                    net.typeblog.shelter.util.DebugLog.e("Admin enabled: could not set up the profile", e);
                    return;
                }
                // The admin is activated a moment before it is made the owner
                if (++attempts[0] < 8) handler.postDelayed(this, 700);
            }
        });
    }

    // Shelter Plus, Safety (intruder alert, too many wrong unlocks): a wrong PIN, pattern or
    // password for the work profile's lock, or for the phone's when both share one lock.
    // (Android 8+ calls the variant with a UserHandle, which by default lands here.)
    @Override
    public void onPasswordFailed(Context context, Intent intent) {
        if (Utility.isProfileOwner(context)) net.typeblog.shelter.plus.FeatSafety.onPasswordFailed(context);
    }

    // Sent after an unlock that followed wrong attempts, from the phone's lock screen. Not from
    // the work PIN prompt: FeatSafety.checkUnlocked() notices that unlock instead.
    @Override
    public void onPasswordSucceeded(Context context, Intent intent) {
        if (Utility.isProfileOwner(context)) net.typeblog.shelter.plus.FeatSafety.onPasswordSucceeded(context);
    }

    // Shelter Plus, Locking: the work profile's lock was set, changed or removed (or the phone's,
    // when both share one lock). Whether the work profile has a lock of its own decides which
    // lock policies apply, so put them in place now instead of at the next check.
    // (Needs <limit-password /> in xml/device_admin.xml; Android 8+ calls the variant with a
    // UserHandle, which by default lands here.)
    @Override
    public void onPasswordChanged(Context context, Intent intent) {
        try {
            if (Utility.isProfileOwner(context)) net.typeblog.shelter.plus.FeatLock.maintain(context, true);
        } catch (RuntimeException e) {
            net.typeblog.shelter.util.DebugLog.e("Lock: could not apply the lock settings after a lock change", e);
        }
    }

    // Shelter Plus, network log (idea 38): Android has a new batch of the work apps' lookups and
    // connections ready (Android 12+ for a work profile). Fetch exactly that batch now instead of
    // waiting for the next check (every 4 hours, for missed announcements). The fetch runs on its
    // own thread and holds this broadcast until it is done; it does nothing if the log is off.
    @Override
    public void onNetworkLogsAvailable(Context context, Intent intent, long batchToken, int networkLogsCount) {
        try {
            if (Utility.isProfileOwner(context)) {
                net.typeblog.shelter.plus.NetActivity.onLogsAvailable(this, context, intent, batchToken);
            }
        } catch (RuntimeException e) {
            net.typeblog.shelter.util.DebugLog.e("Network log: could not start fetching batch " + batchToken, e);
        }
    }

    @Override
    public void onProfileProvisioningComplete(Context context, Intent intent) {
        super.onProfileProvisioningComplete(context, intent);
        // After Oreo, we use the activity intent ACTION_PROVISIONING_SUCCESSFUL for finalization
        // As it is an activity intent, it is way more reliable (and less hacky) than doing
        // it in a BroadcastReceiver
        // This is handled by FinalizeActivity, and thus we should ignore the event here
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) return;
        // Complex logic in a BroadcastReceiver is not reliable
        // Delegate finalization to the DummyActivity
        Intent i = new Intent(context.getApplicationContext(), DummyActivity.class);
        i.setAction(DummyActivity.FINALIZE_PROVISION);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        // Delegate starting activity to notification to work around background limitations
        // And also maybe this will fix bugs on stupid custom OSes like MIUI / EMUI
        Notification notification = Utility.buildNotification(context, true,
                "shelter-finish-provision",
                context.getString(R.string.finish_provision_title),
                context.getString(R.string.finish_provision_desc),
                R.drawable.ic_notification_white_24dp);
        notification.contentIntent = PendingIntent.getActivity(context, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        notification.flags |= Notification.FLAG_AUTO_CANCEL;
        context.getSystemService(NotificationManager.class)
                .notify(NOTIFICATION_ID, notification);
    }
}
