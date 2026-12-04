package net.typeblog.shelter.util;

import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Map;

// Shelter's own settings as one JSON document: the preferences of the main profile (Auto Freeze
// list, groups, switches) and what the work profile holds (policies, automation, sync options).
// Never contains the key the two Shelter instances trust each other with, and no lock settings.
public class SettingsBackup {
    public static final int FORMAT = 1;

    // Shelter Plus keys that are private (notification texts), secret (the calculator code),
    // or only describe the moment (caches, running sessions, what the other profile reported)
    private static final String[] PLUS_PRIVATE = {
            "plus_notification_history", "plus_calc_code", "plus_state_", "plus_tracker_cache",
            "plus_update_last_check", "plus_update_seen", "plus_mode_cache", "plus_known_personal_apps",
            "plus_focus_until", "plus_focus_start", "plus_focus_frozen", "plus_limited_today",
            "plus_calendar_active", "plus_calendar_previous", "plus_seen_apps", "plus_touched_",
            "plus_banner_", "plus_disposable", "plus_mode_current", "plus_working_calculator"};

    public static boolean isExportable(String key) {
        for (String p : PLUS_PRIVATE) if (key.startsWith(p)) return false;
        return !(key.equals(LocalStorageManager.PREF_AUTH_KEY)
                || key.equals(LocalStorageManager.PREF_IS_SETTING_UP)
                || key.equals(LocalStorageManager.PREF_HAS_SETUP)
                || key.equals(LocalStorageManager.PREF_SCREENSHOT_SYNC_LAST_ID)
                || key.equals(LocalStorageManager.PREF_SCREENSHOT_SYNC_SINCE)
                || key.equals(AppLock.PREF_LOCK_SHELTER)
                || key.equals(AppLock.PREF_LOCK_LAUNCH)
                || key.startsWith("whats_new"));
    }

    // ---- export ----
    public static JSONObject exportMain() throws JSONException {
        JSONObject main = new JSONObject();
        for (Map.Entry<String, ?> entry : LocalStorageManager.getInstance().getAll().entrySet()) {
            if (!isExportable(entry.getKey())) continue;
            Object value = entry.getValue();
            JSONObject item = new JSONObject();
            if (value instanceof Boolean) {
                item.put("t", "b");
            } else if (value instanceof Integer) {
                item.put("t", "i");
            } else if (value instanceof Long) {
                item.put("t", "l");
            } else if (value instanceof String) {
                item.put("t", "s");
            } else {
                continue;
            }
            item.put("v", value);
            main.put(entry.getKey(), item);
        }
        return main;
    }

    public static JSONObject bundleToJson(Bundle bundle) throws JSONException {
        JSONObject json = new JSONObject();
        if (bundle == null) return json;
        for (String key : bundle.keySet()) {
            Object value = bundle.get(key);
            if (value instanceof Boolean || value instanceof Integer || value instanceof String) {
                json.put(key, value);
            } else if (value instanceof String[]) {
                JSONArray array = new JSONArray();
                for (String item : (String[]) value) array.put(item);
                json.put(key, array);
            }
        }
        return json;
    }

    // ---- import ----
    // Returns how many settings were taken over
    public static int importMain(JSONObject main) throws JSONException {
        if (main == null) return 0;
        LocalStorageManager storage = LocalStorageManager.getInstance();
        int count = 0;
        java.util.Iterator<String> keys = main.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (!isExportable(key)) continue;
            JSONObject item = main.optJSONObject(key);
            if (item == null) continue;
            switch (item.optString("t")) {
                case "b":
                    storage.setBoolean(key, item.getBoolean("v"));
                    break;
                case "i":
                    storage.setInt(key, item.getInt("v"));
                    break;
                case "l":
                    storage.setLong(key, item.getLong("v"));
                    break;
                case "s":
                    storage.setString(key, item.getString("v"));
                    break;
                default:
                    continue;
            }
            count++;
        }
        return count;
    }

    // ---- Shelter Plus settings kept inside the work profile (modes, limits, rules, ...) ----
    public static JSONObject exportPlusWork() throws JSONException {
        JSONObject all = exportMain();
        JSONObject plus = new JSONObject();
        java.util.Iterator<String> keys = all.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (key.startsWith("plus_")) plus.put(key, all.get(key));
        }
        return plus;
    }

    public static int importPlusWork(JSONObject plus) throws JSONException {
        if (plus == null) return 0;
        JSONObject only = new JSONObject();
        java.util.Iterator<String> keys = plus.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (key.startsWith("plus_")) only.put(key, plus.get(key));
        }
        return importMain(only);
    }

    public static String[] toStringArray(JSONArray array) {
        if (array == null) return new String[0];
        String[] result = new String[array.length()];
        for (int i = 0; i < result.length; i++) result[i] = array.optString(i);
        return result;
    }
}
