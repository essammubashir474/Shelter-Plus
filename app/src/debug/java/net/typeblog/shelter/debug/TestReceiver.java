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
        if ("openPage".equals(method)) {
            // Open any page of the settings window (tools/ui_sweep.py). Main profile only:
            //   --es page LookPage          a class in net.typeblog.shelter.ui (or a full name;
            //                               nested ones as 'ExposurePage$CheckPage')
            //   --es arg_pack cn            becomes the String "pack" in the page's arguments
            //   --es page manage --es package <app> [--es label <name>]   the page of one work app
            //   --ei tab 2                  the main screen's tab (0 Personal, 1 Work, 2 Plus)
            // With neither page nor tab it just brings the main screen up.
            Intent open = new Intent(context, net.typeblog.shelter.ui.MainScreenActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String page = args.getString("page");
            if (page != null) {
                if (!"manage".equals(page) && !page.contains(".")) page = "net.typeblog.shelter.ui." + page;
                open.putExtra("plusPage", page).putExtra("debugAnyPage", true);
                Bundle pageArgs = new Bundle();
                for (String key : args.keySet()) {
                    if (key.startsWith("arg_")) pageArgs.putString(key.substring(4), args.getString(key));
                }
                if (!pageArgs.isEmpty()) open.putExtra("args", pageArgs);
                if (args.containsKey("package")) open.putExtra("package", args.getString("package"));
                if (args.containsKey("label")) open.putExtra("label", args.getString("label"));
            }
            if (args.containsKey("tab")) open.putExtra("debugTab", args.getInt("tab"));
            context.startActivity(open);
            setResultData("opened " + (page != null ? page : "main"));
            return;
        }
        if ("prefBool".equals(method)) {
            // Read (no "value") or set a stored on/off setting; tells what it was before, so a
            // test can put it back ("unset": remove it again with prefRemove)
            net.typeblog.shelter.util.LocalStorageManager store = net.typeblog.shelter.util.LocalStorageManager.getInstance();
            String key = args.getString("key");
            String before = store.contains(key) ? String.valueOf(store.getBoolean(key, false)) : "unset";
            if (args.containsKey("value")) store.setBoolean(key, Boolean.parseBoolean(args.getString("value")));
            setResultData("done " + key + " before=" + before);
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
