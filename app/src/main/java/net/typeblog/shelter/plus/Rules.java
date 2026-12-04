package net.typeblog.shelter.plus;

import android.content.Context;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

// "When this happens, do that", without another app. Runs inside the work profile, where the
// actions take effect; the triggers are things the work profile's watcher can see.
public final class Rules {
    private Rules() {
    }

    static final String PREF = "plus_rules";
    static final String ACTION_TIME = "net.typeblog.shelter.plus.RULE_TIME";

    public static final String[] TRIGGERS = {"charging_on", "charging_off", "wifi_on", "wifi_off",
            "bt_on", "bt_off", "headset_on", "headset_off", "time", "screen_on"};
    // Actions: freeze_auto, freeze_all, unfreeze_all, mode:<id>, focus:<minutes>

    public static final class Rule {
        public String id, trigger, action;
        public int minute = -1;
        public boolean enabled = true;

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("id", id).put("trigger", trigger).put("action", action)
                    .put("minute", minute).put("enabled", enabled);
        }

        static Rule fromJson(JSONObject o) {
            Rule r = new Rule();
            r.id = o.optString("id");
            r.trigger = o.optString("trigger");
            r.action = o.optString("action");
            r.minute = o.optInt("minute", -1);
            r.enabled = o.optBoolean("enabled", true);
            return r;
        }
    }

    public static List<Rule> all() {
        List<Rule> rules = new ArrayList<>();
        JSONArray array = Plus.getArray(PREF);
        for (int i = 0; i < array.length(); i++) {
            JSONObject o = array.optJSONObject(i);
            if (o != null) rules.add(Rule.fromJson(o));
        }
        return rules;
    }

    static void save(List<Rule> rules) {
        JSONArray array = new JSONArray();
        for (Rule r : rules) {
            try {
                array.put(r.toJson());
            } catch (JSONException e) {
                DebugLog.e("Could not save a rule", e);
            }
        }
        Plus.putArray(PREF, array);
    }

    public static boolean anyInWork() {
        for (Rule r : all()) if (r.enabled && !"time".equals(r.trigger)) return true;
        return false;
    }

    static Bundle list() {
        Bundle result = PlusCommands.ok();
        ArrayList<Bundle> rules = new ArrayList<>();
        for (Rule r : all()) {
            Bundle b = new Bundle();
            b.putString("id", r.id);
            b.putString("trigger", r.trigger);
            b.putString("action", r.action);
            b.putInt("minute", r.minute);
            b.putBoolean("enabled", r.enabled);
            rules.add(b);
        }
        result.putParcelableArrayList("rules", rules);
        return result;
    }

    static Bundle put(Context context, Bundle b) {
        Rule r = new Rule();
        r.id = b.getString("id");
        if (r.id == null || r.id.isEmpty()) r.id = Long.toString(System.currentTimeMillis(), 36);
        r.trigger = b.getString("trigger");
        r.action = b.getString("action");
        r.minute = b.getInt("minute", -1);
        r.enabled = b.getBoolean("enabled", true);
        List<Rule> rules = all();
        boolean replaced = false;
        for (int i = 0; i < rules.size(); i++) {
            if (rules.get(i).id.equals(r.id)) {
                rules.set(i, r);
                replaced = true;
            }
        }
        if (!replaced) rules.add(r);
        save(rules);
        // Hearing about Bluetooth devices needs this permission; as the owner of its profile
        // Shelter may give it to itself
        if (r.trigger != null && r.trigger.startsWith("bt_") && android.os.Build.VERSION.SDK_INT >= 31) {
            try {
                Plus.dpm(context).setPermissionGrantState(Plus.admin(context), context.getPackageName(),
                        "android.permission.BLUETOOTH_CONNECT", android.app.admin.DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
            } catch (RuntimeException e) {
                DebugLog.e("Rules: could not allow Bluetooth", e);
            }
        }
        schedule(context);
        Watch.sync(context);
        Bundle result = PlusCommands.ok();
        result.putString("id", r.id);
        return result;
    }

    static Bundle delete(Context context, String id) {
        List<Rule> kept = new ArrayList<>();
        for (Rule r : all()) if (!r.id.equals(id)) kept.add(r);
        save(kept);
        schedule(context);
        Watch.sync(context);
        return PlusCommands.ok();
    }

    static void schedule(Context context) {
        for (Rule r : all()) {
            android.app.PendingIntent pi = Plus.alarmIntent(context, ACTION_TIME, r.id, 0);
            Plus.cancelAlarm(context, pi);
            if (r.enabled && "time".equals(r.trigger) && r.minute >= 0) {
                Plus.setAlarm(context, Plus.nextTimeOfDay(r.minute), pi);
            }
        }
    }

    static void onTimeAlarm(Context context, String id) {
        for (Rule r : all()) if (r.id.equals(id) && r.enabled) run(context, r);
        schedule(context);
    }

    // Something happened that rules may wait for
    public static void fire(Context context, String trigger) {
        for (Rule r : all()) {
            if (r.enabled && trigger.equals(r.trigger)) run(context, r);
        }
    }

    static void run(Context context, Rule r) {
        DebugLog.d("Rules: " + r.trigger + " -> " + r.action);
        String action = r.action == null ? "" : r.action;
        if (action.startsWith("mode:")) {
            Modes.apply(context, action.substring(5), true);
        } else if (action.startsWith("focus:")) {
            try {
                Focus.startSession(context, Integer.parseInt(action.substring(6)), null);
            } catch (NumberFormatException e) {
                DebugLog.e("Rules: broken focus time", e);
            }
        } else if ("freeze_auto".equals(action)) {
            List<String> frozen = Plus.setFrozen(context, Plus.setOf(FreezeAutomation.autoPackages(context)), true);
            Undo.offer(context, frozen, Collections.emptyList());
        } else if ("freeze_all".equals(action)) {
            List<String> frozen = Plus.setFrozen(context, Plus.setOf(FreezeAutomation.allUserApps(context)), true);
            Undo.offer(context, frozen, Collections.emptyList());
        } else if ("unfreeze_all".equals(action)) {
            List<String> unfrozen = Plus.setFrozen(context, Plus.setOf(FreezeAutomation.allUserApps(context)), false);
            Undo.offer(context, Collections.emptyList(), unfrozen);
        }
    }
}
