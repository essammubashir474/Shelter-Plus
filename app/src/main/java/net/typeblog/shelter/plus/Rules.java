package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;

import net.typeblog.shelter.services.AutomationService;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// "When this happens, do that", without another app. Runs inside the work profile, where the
// actions take effect; the triggers are things the work profile's watcher can see.
//
// A rule has one trigger (an event), an action, and optionally conditions that must all be true
// when the trigger comes ("on Wi-Fi", "between 18:00 and 23:00", "not charging"). The special
// trigger "conditions" fires when its conditions all become true together.
public final class Rules {
    private Rules() {
    }

    static final String PREF = "plus_rules";
    static final String ACTION_TIME = "net.typeblog.shelter.plus.RULE_TIME";
    // Times of day at which a "conditions" rule may change (the ends of its time windows)
    static final String ACTION_EDGE = "net.typeblog.shelter.plus.AUTO.RULE_EDGE";
    // Ids of the "conditions" rules whose conditions were all true at the last look
    private static final String PREF_STATE = "plus_rules_state";
    // What the phone network looked like at the last look (country, roaming, SIM)
    private static final String PREF_LAST_COUNTRY = "plus_rules_last_country";
    private static final String PREF_LAST_ROAMING = "plus_rules_last_roaming";
    private static final String PREF_LAST_SIM = "plus_rules_last_sim";

    public static final String[] TRIGGERS = {"charging_on", "charging_off", "wifi_on", "wifi_off",
            "bt_on", "bt_off", "headset_on", "headset_off", "time", "screen_on",
            // A work app comes on screen or leaves it (arg: the package)
            "app_open", "app_close",
            // The phone network (no permission needed)
            "roaming_on", "roaming_off", "country_changed", "country_in", "country_out", "sim_changed",
            // All conditions of the rule became true
            "conditions"};
    // Triggers that need an argument
    static final Set<String> TRIGGERS_WITH_ARG = new HashSet<>(Arrays.asList(
            "app_open", "app_close", "country_in", "country_out"));
    static final Set<String> PHONE_TRIGGERS = new HashSet<>(Arrays.asList(
            "roaming_on", "roaming_off", "country_changed", "country_in", "country_out", "sim_changed"));
    // Actions: freeze_auto, freeze_all, unfreeze_all, mode:<id>, focus:<minutes>,
    //          freeze:<packages, comma separated>, unfreeze:<packages>
    // Conditions (a "!" in front means "not"): charging, wifi, headset, bt_audio, power_saver,
    //          roaming, battery_below:<percent>, between:<from>-<to> (minutes of the day),
    //          days:<mask> (bit 0 = Monday), country:<iso>, mode:<id> ("mode:" = no mode),
    //          app:<package> (a work app is on screen)

    public static final class Rule {
        public String id, trigger, action;
        // The package of app_open / app_close, the country of country_in / country_out
        public String arg = "";
        public int minute = -1;
        public boolean enabled = true;
        public List<String> conditions = new ArrayList<>();

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject().put("id", id).put("trigger", trigger).put("action", action)
                    .put("minute", minute).put("enabled", enabled);
            if (arg != null && !arg.isEmpty()) o.put("arg", arg);
            if (!conditions.isEmpty()) o.put("conditions", new JSONArray(conditions));
            return o;
        }

        static Rule fromJson(JSONObject o) {
            Rule r = new Rule();
            r.id = o.optString("id");
            r.trigger = o.optString("trigger");
            r.action = o.optString("action");
            r.minute = o.optInt("minute", -1);
            r.enabled = o.optBoolean("enabled", true);
            r.arg = o.optString("arg", "");
            JSONArray c = o.optJSONArray("conditions");
            if (c != null) for (int i = 0; i < c.length(); i++) if (!c.optString(i).isEmpty()) r.conditions.add(c.optString(i));
            return r;
        }

        Bundle toBundle() {
            Bundle b = new Bundle();
            b.putString("id", id);
            b.putString("trigger", trigger);
            b.putString("action", action);
            b.putInt("minute", minute);
            b.putBoolean("enabled", enabled);
            b.putString("arg", arg == null ? "" : arg);
            b.putStringArray("conditions", conditions.toArray(new String[0]));
            return b;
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

    static Rule find(String id) {
        if (id == null) return null;
        for (Rule r : all()) if (r.id.equals(id)) return r;
        return null;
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

    // Does a switched-on rule wait for work apps to open or close, or look at them? (An "only
    // if this app is on screen" condition counts with any trigger: the watcher then keeps the
    // list of what is on screen fresh.)
    public static boolean usesApps() {
        for (Rule r : all()) {
            if (!r.enabled) continue;
            if ("app_open".equals(r.trigger) || "app_close".equals(r.trigger)) return true;
            for (String c : r.conditions) if (strip(c).startsWith("app:")) return true;
        }
        return false;
    }

    // Does a switched-on rule wait for the phone network (country, roaming, SIM)?
    public static boolean usesPhone() {
        for (Rule r : all()) {
            if (!r.enabled) continue;
            if (PHONE_TRIGGERS.contains(r.trigger)) return true;
            if ("conditions".equals(r.trigger)) {
                for (String c : r.conditions) {
                    String s = strip(c);
                    if (s.equals("roaming") || s.startsWith("country:")) return true;
                }
            }
        }
        return false;
    }

    // Is there a switched-on rule that fires when its conditions become true?
    public static boolean anyStateRule() {
        for (Rule r : all()) if (r.enabled && "conditions".equals(r.trigger)) return true;
        return false;
    }

    static Bundle list() {
        Bundle result = PlusCommands.ok();
        ArrayList<Bundle> rules = new ArrayList<>();
        for (Rule r : all()) rules.add(r.toBundle());
        result.putParcelableArrayList("rules", rules);
        return result;
    }

    // The check of a rule before it is saved: returns an error message or null
    static String check(Rule r) {
        if (r.trigger == null || r.trigger.isEmpty()) return "Missing argument: trigger";
        if (!Arrays.asList(TRIGGERS).contains(r.trigger)) return "Unknown trigger " + r.trigger;
        if (r.action == null || r.action.isEmpty()) return "Missing argument: action";
        if ("time".equals(r.trigger) && (r.minute < 0 || r.minute >= 24 * 60)) return "Missing argument: minute";
        if (TRIGGERS_WITH_ARG.contains(r.trigger) && (r.arg == null || r.arg.isEmpty())) {
            return r.trigger.startsWith("app_") ? "Missing argument: package" : "Missing argument: country";
        }
        if ("conditions".equals(r.trigger) && r.conditions.isEmpty()) return "Missing argument: conditions";
        for (String c : r.conditions) {
            if (!validCondition(c)) return "Unknown condition " + c;
        }
        return null;
    }

    static Bundle put(Context context, Bundle b) {
        Rule r = new Rule();
        r.id = b.getString("id");
        if (r.id == null || r.id.isEmpty()) r.id = Long.toString(System.currentTimeMillis(), 36);
        r.trigger = b.getString("trigger");
        r.action = b.getString("action");
        Object minute = b.get("minute");
        r.minute = minute instanceof Integer ? (Integer) minute : -1;
        r.enabled = !b.containsKey("enabled") || b.getBoolean("enabled", true);
        // The trigger's argument, under the name that fits it
        String arg = b.getString("arg");
        if (arg == null) arg = b.getString("package");
        if (arg == null && b.get("country") != null) arg = String.valueOf(b.get("country"));
        r.arg = arg == null ? "" : arg.trim();
        if (r.trigger != null && r.trigger.startsWith("country_")) r.arg = r.arg.toLowerCase(java.util.Locale.ROOT);
        String[] conditions = b.getStringArray("conditions");
        if (conditions == null && b.getString("conditions") != null) conditions = Api.splitList(b.getString("conditions"));
        if (conditions != null) for (String c : conditions) if (c != null && !c.trim().isEmpty()) r.conditions.add(c.trim());
        String invalid = check(r);
        if (invalid != null) return PlusCommands.error(invalid);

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
        if (!usesApps()) forgetScreen();
        // Hearing about Bluetooth devices needs this permission; as the owner of its profile
        // Shelter may give it to itself
        if (r.trigger.startsWith("bt_") && Build.VERSION.SDK_INT >= 31) {
            try {
                Plus.dpm(context).setPermissionGrantState(Plus.admin(context), context.getPackageName(),
                        "android.permission.BLUETOOTH_CONNECT", android.app.admin.DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED);
            } catch (RuntimeException e) {
                DebugLog.e("Rules: could not allow Bluetooth", e);
            }
        }
        // A "conditions" rule fires when its conditions become true, not because they already are
        if ("conditions".equals(r.trigger)) {
            synchronized (LOCK) {
                Set<String> state = Plus.getSet(PREF_STATE);
                if (r.enabled && conditionsMet(context, r)) state.add(r.id);
                else state.remove(r.id);
                Plus.putSet(PREF_STATE, state);
            }
        }
        // Network rules compare with what the network looked like before: start from now
        if (PHONE_TRIGGERS.contains(r.trigger)) rememberPhone(context);
        schedule(context);
        Watch.sync(context);
        Bundle result = PlusCommands.ok();
        result.putString("id", r.id);
        return result;
    }

    static Bundle delete(Context context, String id) {
        if (find(id) == null) return PlusCommands.error("No rule with the id " + id);
        cancelAlarms(context, id);
        List<Rule> kept = new ArrayList<>();
        for (Rule r : all()) if (!r.id.equals(id)) kept.add(r);
        save(kept);
        synchronized (LOCK) {
            Set<String> state = Plus.getSet(PREF_STATE);
            if (state.remove(id)) Plus.putSet(PREF_STATE, state);
        }
        if (!usesApps()) forgetScreen();
        schedule(context);
        Watch.sync(context);
        return PlusCommands.ok();
    }

    // ---- alarms ----

    private static void cancelAlarms(Context context, String id) {
        Plus.cancelAlarm(context, Plus.alarmIntent(context, ACTION_TIME, id, 0));
        for (int i = 0; i < 8; i++) Plus.cancelAlarm(context, Plus.alarmIntent(context, ACTION_EDGE, id + ":" + i, 0));
    }

    static void schedule(Context context) {
        for (Rule r : all()) {
            cancelAlarms(context, r.id);
            if (!r.enabled) continue;
            if ("time".equals(r.trigger) && r.minute >= 0) {
                Plus.setAlarm(context, Plus.nextTimeOfDay(r.minute), Plus.alarmIntent(context, ACTION_TIME, r.id, 0));
            }
            if ("conditions".equals(r.trigger)) {
                // Wake up where a time window opens or closes, and at midnight for weekdays
                List<Integer> edges = new ArrayList<>();
                for (String c : r.conditions) {
                    String s = strip(c);
                    if (s.startsWith("between:")) {
                        int[] w = window(s);
                        if (w != null) {
                            edges.add(w[0]);
                            edges.add(w[1]);
                        }
                    } else if (s.startsWith("days:")) {
                        edges.add(0);
                    }
                }
                for (int i = 0; i < edges.size() && i < 8; i++) {
                    Plus.setAlarm(context, Plus.nextTimeOfDay(edges.get(i)),
                            Plus.alarmIntent(context, ACTION_EDGE, r.id + ":" + i, 0));
                }
            }
        }
    }

    static void onTimeAlarm(Context context, String id) {
        for (Rule r : all()) {
            if (r.id.equals(id) && r.enabled && conditionsMet(context, r)) run(context, r);
        }
        schedule(context);
        checkStates(context);
    }

    // A time window of a "conditions" rule opened or closed
    static void onEdgeAlarm(Context context) {
        checkStates(context);
        schedule(context);
    }

    // ---- events ----

    // Something happened that rules may wait for
    public static void fire(Context context, String trigger) {
        fire(context, trigger, null);
    }

    public static void fire(Context context, String trigger, String arg) {
        for (Rule r : all()) {
            if (!r.enabled || !trigger.equals(r.trigger)) continue;
            // Rules for one app or one country only fire for that one
            if (r.arg != null && !r.arg.isEmpty() && (arg == null || !r.arg.equalsIgnoreCase(arg))) continue;
            if (conditionsMet(context, r)) run(context, r);
        }
        if (!"conditions".equals(trigger)) checkStates(context);
    }

    // ---- work apps on screen (from the watcher) ----

    // What the watcher last saw on screen; only kept up to date while usesApps() is true, so it
    // is forgotten (null: look it up when needed) as soon as no rule looks at the screen
    private static volatile Set<String> sOnScreen = null;

    public static void forgetScreen() {
        sOnScreen = null;
    }

    public static void onScreen(Context context, Set<String> onScreen) {
        Set<String> now = new HashSet<>(onScreen);
        Set<String> before = sOnScreen;
        sOnScreen = now;
        // The first look is where we start from, not a change
        if (before == null || now.equals(before)) return;
        for (String pkg : before) if (!now.contains(pkg)) fire(context, "app_close", pkg);
        for (String pkg : now) if (!before.contains(pkg)) fire(context, "app_open", pkg);
    }

    // ---- the phone network ----

    private static String country(Context context) {
        try {
            android.telephony.TelephonyManager tm = context.getSystemService(android.telephony.TelephonyManager.class);
            String iso = tm == null ? null : tm.getNetworkCountryIso();
            return iso == null ? "" : iso.toLowerCase(java.util.Locale.ROOT);
        } catch (RuntimeException e) {
            return "";
        }
    }

    private static boolean roaming(Context context) {
        try {
            android.telephony.TelephonyManager tm = context.getSystemService(android.telephony.TelephonyManager.class);
            return tm != null && tm.isNetworkRoaming();
        } catch (RuntimeException e) {
            return false;
        }
    }

    // The SIM's operator and country: changes when another SIM goes in (no permission needed)
    private static String sim(Context context) {
        try {
            android.telephony.TelephonyManager tm = context.getSystemService(android.telephony.TelephonyManager.class);
            if (tm == null) return "";
            String op = tm.getSimOperator();
            if (op == null || op.isEmpty()) return "";
            String iso = tm.getSimCountryIso();
            return op + "/" + (iso == null ? "" : iso);
        } catch (RuntimeException e) {
            return "";
        }
    }

    // What the network looks like now, for the next comparison (no events)
    static void rememberPhone(Context context) {
        String c = country(context);
        if (!c.isEmpty()) {
            Plus.store().setString(PREF_LAST_COUNTRY, c);
            Plus.store().setString(PREF_LAST_ROAMING, roaming(context) ? "1" : "0");
        }
        String s = sim(context);
        if (!s.isEmpty()) Plus.store().setString(PREF_LAST_SIM, s);
    }

    // Look at the network and fire what changed since the last look. Without service (airplane
    // mode, no signal) the country is unknown, which is not a change; nor is a missing SIM.
    public static void checkPhone(Context context) {
        String c = country(context);
        if (!c.isEmpty()) {
            String lastCountry = Plus.store().getString(PREF_LAST_COUNTRY, "");
            String roam = roaming(context) ? "1" : "0";
            String lastRoam = Plus.store().getString(PREF_LAST_ROAMING, "");
            if (!c.equals(lastCountry)) Plus.store().setString(PREF_LAST_COUNTRY, c);
            if (!roam.equals(lastRoam)) Plus.store().setString(PREF_LAST_ROAMING, roam);
            if (!lastCountry.isEmpty() && !lastCountry.equals(c)) {
                DebugLog.d("Rules: country " + lastCountry + " -> " + c);
                fire(context, "country_out", lastCountry);
                fire(context, "country_in", c);
                fire(context, "country_changed", c);
            }
            if (!lastRoam.isEmpty() && !lastRoam.equals(roam)) {
                fire(context, "1".equals(roam) ? "roaming_on" : "roaming_off", c);
            }
        }
        String s = sim(context);
        if (!s.isEmpty()) {
            String lastSim = Plus.store().getString(PREF_LAST_SIM, "");
            if (!s.equals(lastSim)) Plus.store().setString(PREF_LAST_SIM, s);
            if (!lastSim.isEmpty() && !lastSim.equals(s)) {
                DebugLog.d("Rules: another SIM");
                fire(context, "sim_changed", null);
            }
        }
    }

    // For the pages: what Shelter sees of the network right now
    static Bundle phoneNow(Context context) {
        Bundle b = PlusCommands.ok();
        b.putString("country", country(context));
        b.putBoolean("roaming", roaming(context));
        b.putBoolean("sim", !sim(context).isEmpty());
        return b;
    }

    // ---- conditions ----

    private static String strip(String condition) {
        return condition.startsWith("!") ? condition.substring(1) : condition;
    }

    // "between:1080-1380" -> {1080, 1380}
    private static int[] window(String c) {
        try {
            String[] parts = c.substring(8).split("-");
            int from = Integer.parseInt(parts[0].trim()), to = Integer.parseInt(parts[1].trim());
            if (from < 0 || from >= 1440 || to < 0 || to >= 1440) return null;
            return new int[]{from, to};
        } catch (RuntimeException e) {
            return null;
        }
    }

    static boolean validCondition(String condition) {
        String c = strip(condition);
        switch (c) {
            case "charging":
            case "wifi":
            case "headset":
            case "bt_audio":
            case "power_saver":
            case "roaming":
                return true;
            default:
                break;
        }
        try {
            if (c.startsWith("between:")) return window(c) != null;
            if (c.startsWith("days:")) {
                int mask = Integer.parseInt(c.substring(5));
                return mask > 0 && mask <= 0x7f;
            }
            if (c.startsWith("battery_below:")) {
                int p = Integer.parseInt(c.substring(14));
                return p > 0 && p <= 100;
            }
        } catch (NumberFormatException e) {
            return false;
        }
        if (c.startsWith("country:")) return c.length() > 8;
        if (c.startsWith("app:")) return c.length() > 4;
        return c.startsWith("mode:");
    }

    static boolean conditionsMet(Context context, Rule r) {
        for (String c : r.conditions) {
            try {
                if (!met(context, c)) return false;
            } catch (RuntimeException e) {
                DebugLog.e("Rules: could not check " + c, e);
                return false;
            }
        }
        return true;
    }

    static boolean met(Context context, String condition) {
        boolean not = condition.startsWith("!");
        boolean value = test(context, strip(condition));
        return not != value;
    }

    private static boolean test(Context context, String c) {
        switch (c) {
            case "charging": {
                Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                return battery != null && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            }
            case "wifi":
                return Triggers.wifiConnected(context.getSystemService(android.net.ConnectivityManager.class));
            case "headset":
                return audioDevice(context, false);
            case "bt_audio":
                return audioDevice(context, true);
            case "power_saver": {
                PowerManager pm = context.getSystemService(PowerManager.class);
                return pm != null && pm.isPowerSaveMode();
            }
            case "roaming":
                return roaming(context);
            default:
                break;
        }
        if (c.startsWith("battery_below:")) {
            Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery == null) return false;
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level < 0 || scale <= 0) return false;
            return level * 100 / scale < Integer.parseInt(c.substring(14));
        }
        if (c.startsWith("between:")) {
            int[] w = window(c);
            if (w == null) return false;
            Calendar cal = Calendar.getInstance();
            int m = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
            // A window may run past midnight (22:00-06:00)
            return w[0] <= w[1] ? (m >= w[0] && m < w[1]) : (m >= w[0] || m < w[1]);
        }
        if (c.startsWith("days:")) return Modes.dayChosen(Integer.parseInt(c.substring(5)), System.currentTimeMillis());
        if (c.startsWith("country:")) return c.substring(8).equalsIgnoreCase(country(context));
        if (c.startsWith("mode:")) return c.substring(5).equals(Modes.current());
        if (c.startsWith("app:")) {
            String pkg = c.substring(4);
            Set<String> seen = sOnScreen;
            if (seen != null) return seen.contains(pkg);
            return AutomationService.isOnScreen(context, pkg);
        }
        return false;
    }

    // Wired headphones (bluetooth = false) or a Bluetooth audio device: no permission needed
    private static boolean audioDevice(Context context, boolean bluetooth) {
        AudioManager am = context.getSystemService(AudioManager.class);
        if (am == null) return false;
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            if (bluetooth) {
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true;
                if (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET) return true;
            } else {
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES) return true;
                if (Build.VERSION.SDK_INT >= 26 && t == AudioDeviceInfo.TYPE_USB_HEADSET) return true;
            }
        }
        return false;
    }

    // "conditions" rules: fire the ones whose conditions have all just become true.
    // LOCK keeps two threads (the main thread and a rule being saved from Shelter's screen)
    // from both reading the old state and running the same rule twice.
    private static final Object LOCK = new Object();
    private static boolean sChecking = false;

    public static void checkStates(Context context) {
        synchronized (LOCK) {
            // A rule's action may change what other rules look at: those wait for the next look
            if (sChecking) return;
            sChecking = true;
            try {
                Set<String> before = Plus.getSet(PREF_STATE);
                Set<String> now = new HashSet<>();
                List<Rule> toRun = new ArrayList<>();
                for (Rule r : all()) {
                    if (!r.enabled || !"conditions".equals(r.trigger)) continue;
                    if (conditionsMet(context, r)) {
                        now.add(r.id);
                        if (!before.contains(r.id)) toRun.add(r);
                    }
                }
                if (!now.equals(before)) Plus.putSet(PREF_STATE, now);
                for (Rule r : toRun) run(context, r);
            } finally {
                sChecking = false;
            }
        }
    }

    // ---- actions ----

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
        } else if (action.startsWith("freeze:")) {
            List<String> frozen = Plus.setFrozen(context, Plus.setOf(Api.splitList(action.substring(7))), true);
            Undo.offer(context, frozen, Collections.emptyList());
        } else if (action.startsWith("unfreeze:")) {
            List<String> unfrozen = Plus.setFrozen(context, Plus.setOf(Api.splitList(action.substring(9))), false);
            Undo.offer(context, Collections.emptyList(), unfrozen);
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
        // For automation apps on the personal side
        Bundle ev = new Bundle();
        ev.putString("id", r.id);
        ev.putString("trigger", r.trigger);
        ev.putString("action", action);
        Api.workEvent("rule_ran", ev);
    }
}
