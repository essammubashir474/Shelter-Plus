package net.typeblog.shelter.plus;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

// The way back to a hidden Shelter if the dial code ever stops working (a new phone app, say):
// installing the same version of Shelter over itself brings the icon back. A real update keeps
// it hidden, so updates do not give it away.
public class SafetyUpdateReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        try {
            if (Utility.isProfileOwner(context)) return;
            SafetyMain.onReplaced(context);
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not check the hidden icon after an update", e);
        }
    }
}
