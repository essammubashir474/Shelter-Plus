package net.typeblog.shelter.debug;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import net.typeblog.shelter.services.ServiceCommands;

// Debug builds only. Runs a ServiceCommands method inside whichever profile the broadcast is sent
// to and prints the result to logcat:
//   adb shell am broadcast --user 10 -n net.typeblog.shelter/.debug.TestReceiver \
//       --es method setPolicy --es key block_camera --ez value true
public class TestReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String method = intent.getStringExtra("method");
        Bundle args = intent.getExtras() != null ? new Bundle(intent.getExtras()) : new Bundle();
        // "am broadcast" cannot pass a String array with one element conveniently
        if (args.containsKey("package_list")) {
            args.putStringArray("packages", args.getString("package_list").split(","));
        }
        if ("codeFind".equals(method)) {
            setResultData("code=" + net.typeblog.shelter.plus.CodeRelay.find(args.getString("text"))
                    + " enabled=" + net.typeblog.shelter.plus.CodeRelay.enabled()
                    + " access=" + net.typeblog.shelter.plus.CodeRelay.hasAccess(context));
            return;
        }
        if ("dropWidget".equals(method)) {
            // Like the system dropping a sharing setting: the sharing keeper is not told
            setResultData("removed=" + net.typeblog.shelter.plus.Plus.dpm(context).removeCrossProfileWidgetProvider(
                    net.typeblog.shelter.plus.Plus.admin(context), args.getString("package")));
            return;
        }
        if ("prefRemove".equals(method) || "prefString".equals(method) || "prefLong".equals(method)) {
            // Put a stored value back as it was before a test, without stopping Shelter
            net.typeblog.shelter.util.LocalStorageManager store = net.typeblog.shelter.util.LocalStorageManager.getInstance();
            String key = args.getString("key");
            if ("prefRemove".equals(method)) store.remove(key);
            else if ("prefString".equals(method)) store.setString(key, args.getString("value"));
            else store.setLong(key, Long.parseLong(args.getString("value")));
            setResultData("done " + key);
            return;
        }
        if ("pluginFire".equals(method)) {
            // What an automation app sends when a Shelter plugin action runs
            Bundle bundle = new Bundle();
            for (String key : new String[]{"action", "package", "group"}) {
                if (args.containsKey(key)) bundle.putString(key, args.getString(key));
            }
            if (args.containsKey("minutes")) bundle.putInt("minutes", args.getInt("minutes"));
            context.sendBroadcast(new Intent("com.twofortyfouram.locale.intent.action.FIRE_SETTING")
                    .setClassName(context, "net.typeblog.shelter.receivers.PluginFireReceiver")
                    .putExtra("com.twofortyfouram.locale.intent.extra.BUNDLE", bundle));
            setResultData("sent");
            return;
        }
        Bundle result = ServiceCommands.handle(context, method, args);
        StringBuilder sb = new StringBuilder();
        for (String key : result.keySet()) {
            Object value = result.get(key);
            if (value instanceof Bundle) {
                Bundle inner = (Bundle) value;
                StringBuilder isb = new StringBuilder("{");
                for (String k : new java.util.TreeSet<>(inner.keySet())) isb.append(k).append('=').append(inner.get(k)).append(' ');
                value = isb.append('}').toString();
            } else if (value instanceof String[]) {
                value = java.util.Arrays.toString((String[]) value);
            }
            sb.append(key).append('=').append(value).append("; ");
        }
        Log.i("ShelterTest", method + " -> " + sb);
        setResultData(sb.toString());
    }
}
