package net.typeblog.shelter.plus;

import android.app.Notification;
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
