package net.typeblog.shelter.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import net.typeblog.shelter.ui.ActionActivity;
import net.typeblog.shelter.ui.PluginEditActivity;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

// Runs an action that was set up in PluginEditActivity, when the automation app (MacroDroid,
// Tasker, ...) says it is time. Everything ends up in ActionActivity, the same place the tiles
// and shortcuts use.
public class PluginFireReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        try {
            if (!PluginEditActivity.ACTION_FIRE.equals(intent.getAction())) return;
            if (Utility.isProfileOwner(context)) return;
            Bundle bundle = intent.getBundleExtra(PluginEditActivity.EXTRA_BUNDLE);
            String action = bundle == null ? null : bundle.getString(PluginEditActivity.KEY_ACTION);
            // Only the actions other apps may ask for; never Shelter's internal ones
            if (action == null || !action.startsWith("net.typeblog.shelter.api.")) return;
            if (!LocalStorageManager.getInstance().getBoolean(ActionActivity.PREF_EXTERNAL_CONTROL, false)) {
                DebugLog.d("Plugin: refused " + action + " (other apps are not allowed to control Shelter)");
                return;
            }
            DebugLog.d("Plugin: " + action);
            Intent start = ActionActivity.intent(context, action)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            if (bundle.containsKey(PluginEditActivity.KEY_PACKAGE)) {
                start.putExtra(ActionActivity.EXTRA_PACKAGE, bundle.getString(PluginEditActivity.KEY_PACKAGE));
            }
            if (bundle.containsKey(PluginEditActivity.KEY_GROUP)) {
                start.putExtra(ActionActivity.EXTRA_GROUP, bundle.getString(PluginEditActivity.KEY_GROUP));
            }
            if (bundle.containsKey(PluginEditActivity.KEY_MINUTES)) {
                start.putExtra(ActionActivity.EXTRA_MINUTES, bundle.getInt(PluginEditActivity.KEY_MINUTES));
            }
            context.startActivity(start);
        } catch (RuntimeException e) {
            DebugLog.e("Plugin: could not run the action", e);
        }
    }
}
