package net.typeblog.shelter.util;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import net.typeblog.shelter.R;
import net.typeblog.shelter.ui.DummyActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Remembers the "unfreeze and launch" shortcuts the user made, so that Shelter can tell which
// of them have gone missing from the home screen (launchers lose them after some updates and
// restores) and put them back.
public class ShortcutKeeper {
    private static final String PREF = "shortcut_records";

    public static class Record {
        public String id;
        public String packageName;
        public String label;
        public String linked; // comma separated packages that are unfrozen along with it, or null
    }

    public static List<Record> all() {
        List<Record> records = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(LocalStorageManager.getInstance().getString(PREF, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                Record record = new Record();
                record.id = item.getString("id");
                record.packageName = item.getString("p");
                record.label = item.optString("l", record.packageName);
                record.linked = item.has("k") ? item.getString("k") : null;
                records.add(record);
            }
        } catch (Exception e) {
            DebugLog.e("Could not read the shortcut records", e);
        }
        return records;
    }

    private static void save(List<Record> records) {
        try {
            JSONArray array = new JSONArray();
            for (Record record : records) {
                JSONObject item = new JSONObject();
                item.put("id", record.id);
                item.put("p", record.packageName);
                item.put("l", record.label);
                if (record.linked != null) item.put("k", record.linked);
                array.put(item);
            }
            LocalStorageManager.getInstance().setString(PREF, array.toString());
        } catch (Exception e) {
            DebugLog.e("Could not store the shortcut records", e);
        }
    }

    public static void remember(String id, String packageName, String label, String linked) {
        List<Record> records = all();
        for (Record record : records) {
            if (record.id.equals(id)) {
                record.label = label;
                save(records);
                return;
            }
        }
        Record record = new Record();
        record.id = id;
        record.packageName = packageName;
        record.label = label;
        record.linked = linked;
        records.add(record);
        save(records);
    }

    public static void forget(List<Record> gone) {
        Set<String> ids = new HashSet<>();
        for (Record record : gone) ids.add(record.id);
        List<Record> records = all();
        records.removeIf((record) -> ids.contains(record.id));
        save(records);
    }

    public static boolean isSupported(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && context.getSystemService(ShortcutManager.class).isRequestPinShortcutSupported();
    }

    // The remembered shortcuts that are not on the home screen (any more)
    public static List<Record> missing(Context context) {
        List<Record> result = new ArrayList<>();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return result;
        Set<String> pinned = new HashSet<>();
        try {
            for (ShortcutInfo info : context.getSystemService(ShortcutManager.class).getPinnedShortcuts()) {
                if (info.isEnabled()) pinned.add(info.getId());
            }
        } catch (RuntimeException e) {
            DebugLog.e("Could not read the pinned shortcuts", e);
            return result;
        }
        for (Record record : all()) {
            if (!pinned.contains(record.id)) result.add(record);
        }
        return result;
    }

    public static Intent launchIntent(Context context, String packageName, String linked) {
        Intent launchIntent = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH);
        launchIntent.setComponent(new ComponentName(context, DummyActivity.class));
        launchIntent.putExtra("packageName", packageName);
        // PersistableBundle (what a shortcut stores) has no String lists
        if (linked != null) launchIntent.putExtra("linkedPackages", linked);
        launchIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return launchIntent;
    }

    // ---- putting several back, one after another ----
    // The launcher asks about each shortcut on a screen of its own. The next request goes out
    // when the user is back from that (the caller's onResume), or after a moment if the launcher
    // did not ask at all.
    private static final ArrayDeque<Record> sQueue = new ArrayDeque<>();
    private static final Handler sHandler = new Handler(Looper.getMainLooper());
    private static boolean sWaiting = false;
    private static Context sContext = null;
    private static final Runnable sNoPrompt = () -> {
        if (sWaiting && sContext != null) next(sContext);
    };

    public static void recreate(Context context, List<Record> records) {
        sQueue.clear();
        sQueue.addAll(records);
        next(context.getApplicationContext());
    }

    public static void onResume(Context context) {
        if (!sWaiting) return;
        sHandler.removeCallbacks(sNoPrompt);
        // Let the launcher's screen finish closing
        sHandler.postDelayed(sNoPrompt, 400);
    }

    public static void onPause() {
        // The launcher is asking; wait for the user to come back
        sHandler.removeCallbacks(sNoPrompt);
    }

    private static void next(Context context) {
        sContext = context;
        Record record = sQueue.poll();
        if (record == null) {
            sWaiting = false;
            sContext = null;
            return;
        }
        sWaiting = true;
        Bitmap icon = WidgetData.loadIcon(context, record.packageName);
        Icon shortcutIcon = icon != null
                ? Icon.createWithBitmap(Utility.badgeWorkIcon(context, icon))
                : Icon.createWithResource(context, R.mipmap.ic_freeze);
        Utility.createLauncherShortcut(context, launchIntent(context, record.packageName, record.linked),
                shortcutIcon, record.id, record.label);
        sHandler.removeCallbacks(sNoPrompt);
        sHandler.postDelayed(sNoPrompt, 2500);
    }
}
