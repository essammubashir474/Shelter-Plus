package net.typeblog.shelter.util;

import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Map;

// Shelter's own settings as one JSON document: the preferences of the main profile (Auto Freeze
// list, groups, switches) and what the work profile holds (policies, automation, sync options).
// Never contains the key the two Shelter instances trust each other with, no lock settings, and
// no secrets (calculator and duress codes, the work PIN recovery code's check value); passphrases
// and tokens are never stored as settings in the first place.
public class SettingsBackup {
    public static final int FORMAT = 1;

    // Shelter Plus keys that are private (notification texts), secret (the calculator code),
    // or only describe the moment (caches, running sessions, what the other profile reported)
    private static final String[] PLUS_PRIVATE = {
            "plus_notification_history", "plus_calc_code", "plus_state_", "plus_tracker_cache",
            "plus_update_last_check", "plus_update_seen", "plus_update_last_try", "plus_update_online", "plus_update_latest",
            "plus_update_notified", "plus_update_event", "plus_update_offered", "plus_update_card_hidden",
            "plus_mode_cache", "plus_known_personal_apps",
            "plus_focus_until", "plus_focus_start", "plus_focus_frozen", "plus_limited_today",
            "plus_calendar_active", "plus_calendar_previous", "plus_seen_apps", "plus_touched_",
            "plus_banner_", "plus_disposable", "plus_mode_current", "plus_working_calculator",
            // When Shelter last looked for settings of uninstalled apps, and which of their apps
            // were installed then (AppLeftovers)
            "plus_leftovers_",
            // Second phone life: today's opens and extra time
            "plus_limits_today",
            // Power tools: what rules last saw, and app settings saved while a mode changed them
            "plus_rules_state", "plus_rules_last_", "plus_auto_cfg_saved",
            // ...and, on the personal side, a copy of each mode's phone settings
            "plus_auto_mode_phone"};

    // Keys of the feature groups (other than plus_) that are secret, private, or only describe
    // the moment. Matched from the start of the key, like PLUS_PRIVATE. Never in a backup.
    private static final String[] GROUP_PRIVATE = {
            // Locking: the recovery code's check value and salt (a secret), its tries, what the
            // policies were set to, and the state of a pause
            "lockrec_", "lockstate_", "lock_work_user", "lock_pause_",
            // Second phone life: caches and what is paused or copied right now
            "life_contacts_map", "life_busy_calendar", "life_contacts_last", "life_busy_last",
            "life_contacts_work_last", "life_busy_work_last", "life_p_limited", "life_p_bonus",
            "life_p_bed_paused", "life_p_bed_skip", "life_p_give_back", "life_kit_label_", "life_job_error_",
            // Who can see in: what the checks found (names apps) and what the shield changed
            "exposure_seen", "exposure_last_check", "exposure_pkg_seq", "exposure_stalker_",
            "exposure_scam_set_", "exposure_scam_cp_before", "exposure_local_network_denied",
            "exposure_local_network_seq", "exposure_watch_by_shield",
            // Notifications: chats answered and notifications held (private), calls seen
            "fn_",
            // Network: the network log's place in Android's batches, list downloads, public address
            "net_activity_", "net_lists_", "net_last_public_ip",
            // App care: what the update window and the template did last
            "appcare_uw_", "appcare_tpl_",
            // Set-up and trust: logs of going online, the overnight test, the sharing keeper's
            // log, and whether a trip is on right now
            "guide_history", "guide_kt_", "guide_keep_last", "guide_keep_log", "guide_trip_active_",
            "guide_trip_manual_"};

    // Keys of the work profile kept by name, beside the plus_ ones
    private static final String[] WORK_KEYS = {
            // Second phone life: the team kit in use, the restrictions it switched on, and the
            // apps that were there before it came (so leaving the job never removes those)
            "life_kit", "life_kit_policies", "life_kit_keep",
            // Who can see in: the banking apps, the apps whose notifications are disguised, and
            // the personal apps that may still search work contacts or show work names on calls.
            // Plain lists of apps: the contact lists are put in place each time Shelter enforces
            // its policies, the others are read when needed. (The scam shield and local network
            // switches are left out: restoring them would not apply their policies.)
            "exposure_banking", "exposure_disguise", "exposure_contacts_apps", "exposure_callerid_apps"};

    private static boolean isWorkKey(String key) {
        if (key.startsWith("plus_")) return true;
        for (String k : WORK_KEYS) if (k.equals(key)) return true;
        return false;
    }

    public static boolean isExportable(String key) {
        for (String p : PLUS_PRIVATE) if (key.startsWith(p)) return false;
        for (String p : GROUP_PRIVATE) if (key.startsWith(p)) return false;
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

    // Work profile keys that Shelter's own backups keep, but other apps do not get through
    // plus.export: reading them on their own needs "delete or expose data" (the people and words
    // that break through, a custom DNS address that is often an account, the home country).
    private static final String[] PLUS_API_PRIVATE = {
            "plus_notify_break", "plus_net_doh_url", "plus_guide_home_country"};
    private static final String PREF_MODES = "plus_modes";   // = Modes.PREF_MODES

    // ---- Shelter Plus settings kept inside the work profile (modes, limits, rules, ...) ----
    // full: everything, for Shelter's own backup screens. Otherwise (automation apps) without the
    // keys above and without the app settings of each mode ("filters": they can hold accounts or
    // server addresses), which Shelter's pages and plus.modes also never show.
    public static JSONObject exportPlusWork(boolean full) throws JSONException {
        JSONObject all = exportMain();
        JSONObject plus = new JSONObject();
        java.util.Iterator<String> keys = all.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (!isWorkKey(key)) continue;
            plus.put(key, all.get(key));
        }
        return full ? plus : withoutApiPrivate(plus);
    }

    // A copy of exported work settings (the json of plus.export, as kept in a travel file)
    // without what other apps do not get: the keys above and each mode's app settings
    public static JSONObject withoutApiPrivate(JSONObject plus) throws JSONException {
        JSONObject out = new JSONObject();
        java.util.Iterator<String> keys = plus.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (apiPrivate(key)) continue;
            out.put(key, plus.get(key));
        }
        JSONObject item = out.optJSONObject(PREF_MODES);
        if (item == null) {
            // Not in the form Shelter writes: left out rather than passed on unchecked
            out.remove(PREF_MODES);
        } else {
            // A copy, so that the one given is not changed
            item = new JSONObject(item.toString());
            JSONArray modes = parseArray(item.optString("v", "[]"));
            for (int i = 0; i < modes.length(); i++) {
                JSONObject m = modes.optJSONObject(i);
                if (m != null) m.remove("filters");
            }
            item.put("v", modes.toString());
            out.put(PREF_MODES, item);
        }
        return out;
    }

    private static boolean apiPrivate(String key) {
        for (String p : PLUS_API_PRIVATE) if (key.startsWith(p)) return true;
        return false;
    }

    private static JSONArray parseArray(String text) {
        try {
            return new JSONArray(text);
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    public static int importPlusWork(JSONObject plus) throws JSONException {
        if (plus == null) return 0;
        JSONObject only = new JSONObject();
        java.util.Iterator<String> keys = plus.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (isWorkKey(key)) only.put(key, plus.get(key));
        }
        keepModeFilters(only);
        return importMain(only);
    }

    // A mode imported without its app settings (an export made by another app leaves them out)
    // keeps the ones the mode with the same id has here
    private static void keepModeFilters(JSONObject only) throws JSONException {
        JSONObject item = only.optJSONObject(PREF_MODES);
        if (item == null || !"s".equals(item.optString("t"))) return;
        JSONArray here = parseArray(LocalStorageManager.getInstance().getString(PREF_MODES, "[]"));
        java.util.Map<String, String> filters = new java.util.HashMap<>();
        for (int i = 0; i < here.length(); i++) {
            JSONObject m = here.optJSONObject(i);
            if (m != null && !m.optString("filters", "").isEmpty()) {
                filters.put(m.optString("id"), m.optString("filters"));
            }
        }
        if (filters.isEmpty()) return;
        JSONArray modes = parseArray(item.optString("v", "[]"));
        for (int i = 0; i < modes.length(); i++) {
            JSONObject m = modes.optJSONObject(i);
            if (m == null || m.has("filters")) continue;
            String kept = filters.get(m.optString("id"));
            if (kept != null) m.put("filters", kept);
        }
        item.put("v", modes.toString());
    }

    public static String[] toStringArray(JSONArray array) {
        if (array == null) return new String[0];
        String[] result = new String[array.length()];
        for (int i = 0; i < result.length; i++) result[i] = array.optString(i);
        return result;
    }
}
