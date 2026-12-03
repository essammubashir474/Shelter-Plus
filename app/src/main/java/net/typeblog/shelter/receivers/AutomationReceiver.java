package net.typeblog.shelter.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.Utility;

// Receives the alarms set by FreezeAutomation inside the work profile
public class AutomationReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (!Utility.isProfileOwner(context)) return;
            FreezeAutomation.onAlarm(context, intent);
        } catch (RuntimeException e) {
            DebugLog.e("Automation alarm failed", e);
        }
    }
}
