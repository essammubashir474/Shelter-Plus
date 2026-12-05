package net.typeblog.shelter.plus;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

// Reads notifications of the personal profile for verification codes (see CodeRelay). Does
// nothing unless the code relay is switched on, and never stores what it reads.
public class CodeRelayService extends NotificationListenerService {
    private String mLastCode = null;
    private long mLastTime = 0;

    // Android has bound this listener (in this process)
    static volatile boolean sConnected = false;

    // The notification that offers a code comes in Shelter's own language where the user gave
    // it one, also while no screen is open (util/AppLocales)
    @Override
    public android.content.res.Resources getResources() {
        return net.typeblog.shelter.util.AppLocales.resources(this, super.getResources());
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        sConnected = true;
    }

    @Override
    public void onListenerDisconnected() {
        sConnected = false;
        super.onListenerDisconnected();
    }

    // After a restart Android does not always bind this listener again (seen on Android 16, as
    // with the work profile's WorkNotificationService), and then no code reaches the work side
    // until Shelter is updated or its access is given again. Asking for a rebind, and turning the
    // component off and on again, makes Android bind it. Personal side only, only when the code
    // relay is on, access is granted and the listener is not connected.
    public static void rebindIfLost(Context context) {
        if (sConnected || !wanted(context)) return;
        ComponentName me = new ComponentName(context, CodeRelayService.class);
        try {
            NotificationListenerService.requestRebind(me);
        } catch (RuntimeException e) {
            DebugLog.d("Code relay: requestRebind failed: " + e);
        }
        PackageManager pm = context.getPackageManager();
        try {
            pm.setComponentEnabledSetting(me, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
            pm.setComponentEnabledSetting(me, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
            DebugLog.d("Code relay: the listener was not bound after the start, asked Android to bind it again");
        } catch (RuntimeException e) {
            DebugLog.e("Code relay: could not ask Android to bind the listener again", e);
        }
    }

    // Whether this listener has anything to do here: personal side, code relay on, access
    // granted. Quick (BootReceiver asks before it waits for Android).
    public static boolean wanted(Context context) {
        try {
            return !Utility.isProfileOwner(context) && CodeRelay.enabled() && CodeRelay.hasAccess(context);
        } catch (RuntimeException e) {
            DebugLog.e("Code relay: could not check the listener", e);
            return false;
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            if (Utility.isProfileOwner(this) || !CodeRelay.enabled()) return;
            if (getPackageName().equals(sbn.getPackageName())) return;
            Notification n = sbn.getNotification();
            if (n == null || n.extras == null) return;
            Bundle e = n.extras;
            StringBuilder text = new StringBuilder();
            for (String key : new String[]{Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT}) {
                CharSequence cs = e.getCharSequence(key);
                if (cs != null) text.append(cs).append(' ');
            }
            String code = CodeRelay.find(text);
            if (code == null) return;
            long now = System.currentTimeMillis();
            if (code.equals(mLastCode) && now - mLastTime < 60_000L) return;
            mLastCode = code;
            mLastTime = now;
            DebugLog.d("Code relay: a code arrived from " + sbn.getPackageName());
            CodeRelay.offer(this, code, Plus.label(this, sbn.getPackageName()));
        } catch (RuntimeException ex) {
            DebugLog.e("Code relay failed", ex);
        }
    }
}
