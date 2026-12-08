package net.typeblog.shelter.plus;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

// The automation API: every Shelter Plus command, for MacroDroid, Tasker, Automate and adb.
// Documented in docs/AUTOMATION.md (keep the two in step).
//
//   in:      activity intent  net.typeblog.shelter.api.COMMAND
//            extras: command (string), args (JSON object, optional), request_id (optional),
//                    and/or any other extras, which become arguments as they are
//   out:     broadcast  net.typeblog.shelter.api.RESULT   (command, request_id, ok, error, json, ...)
//   events:  broadcast  net.typeblog.shelter.api.EVENT    (event, ...)
//
// Everything is refused unless "Let other apps control Shelter" is on. Commands that can delete
// data, weaken security or expose private data also need "Allow commands that can delete or
// expose data". A few internal commands are never available.
//
// Answers and events go to everyone (one broadcast any app can receive) or only to the apps the
// user chose ("Who may receive answers and events"). Answers of the delete/expose commands never
// go to everyone. See "who receives answers and events" below.
public final class Api {
    private Api() {
    }

    public static final int VERSION = 1;
    public static final String ACTION_COMMAND = "net.typeblog.shelter.api.COMMAND";
    public static final String ACTION_RESULT = "net.typeblog.shelter.api.RESULT";
    public static final String ACTION_EVENT = "net.typeblog.shelter.api.EVENT";
    public static final String EXTRA_COMMAND = "command";
    public static final String EXTRA_ARGS = "args";
    public static final String EXTRA_REQUEST = "request_id";

    public static final String PREF_EXTERNAL = "allow_external_control";   // = ActionActivity.PREF_EXTERNAL_CONTROL
    public static final String PREF_DANGEROUS = "api_allow_dangerous";
    public static final String PREF_EVENTS = "api_events";
    // Who may receive answers and events (personal profile): true = only the apps in
    // PREF_RECEIVERS, false = everyone (the default, as before)
    public static final String PREF_RECEIVERS_ONLY = "api_receivers_only";
    public static final String PREF_RECEIVERS = "api_receivers";

    // Read and set who may receive answers and events (answered by CommandActivity)
    public static final String CMD_RECEIVERS = "main.apiReceivers";
    public static final String CMD_SET_RECEIVERS = "main.setApiReceivers";

    // Internal plumbing, never from outside
    private static final Set<String> NEVER = new HashSet<>(Arrays.asList(
            ServiceCommands.SET_PREF, ServiceCommands.STORE_FILE, ServiceCommands.GET_SYNC_LINK));

    // Can delete data, weaken the profile's security, or hand out private data
    private static final Set<String> DANGEROUS = new HashSet<>(Arrays.asList(
            ServiceCommands.WIPE_PROFILE, ServiceCommands.CLEAR_DATA, ServiceCommands.SET_MAX_FAILED_FOR_WIPE,
            ServiceCommands.INSTALL_CA_CERT, ServiceCommands.REMOVE_CA_CERTS,
            ServiceCommands.SET_PERMISSION_POLICY, ServiceCommands.SET_UNINSTALL_BLOCKED,
            ServiceCommands.RESCUE_FILES, ServiceCommands.RESCUE_CANCEL, ServiceCommands.SET_LISTENERS,
            PlusCommands.IMPORT, PlusCommands.Q_DISPOSABLE, PlusCommands.N_GET, PlusCommands.N_CLEAR,
            PlusCommands.NET_LOG, PlusCommands.D_SET,
            // Can switch off protections (notification readers, screenshot and clipboard blocks),
            // copy or delete work files, or grant permissions
            ServiceCommands.SET_POLICY, ServiceCommands.SET_SYNC_OPTIONS,
            // Hands out every Plus setting of the work profile (modes, rules, lists of apps...)
            PlusCommands.EXPORT,
            // Takes the profile's one VPN slot (or empties it): ends Shelter's internet block and
            // its ad and tracker filter, or the user's own VPN
            ServiceCommands.SET_ALWAYS_ON_VPN,
            // Decides which apps can read every answer and event
            CMD_SET_RECEIVERS));

    // Arguments that stay text even when they look like a number or a boolean (a PIN or a code
    // can start with 0). The feature groups add their own (FeatureGroup.textArgs).
    private static final Set<String> TEXT_ARGS = new HashSet<>(Arrays.asList(
            "name", "id", "package", "packages", "key", "domain", "group", "label", "activity",
            "list", "permission", "confirm", "title", "text", "previous", "mode_name", "mode",
            "pin", "code", "passphrase", "number", "url", "provider", "country", "home", "note",
            "reason", "response", "keys", "contacts"));

    // Arguments that are switches: they must arrive as true or false
    private static final String[] BOOL_ARGS = {"frozen", "suspended", "enabled", "on", "soft", "all", "value"};

    // Arguments only Shelter's own screens may set
    private static final String[] PRIVATE_ARGS = {"owner", "fromUi"};

    public enum Access {ALLOWED, DANGEROUS, NEVER, UNKNOWN}

    // Checked on the personal side (CommandActivity) and again on the work side (DummyActivity)
    // for work commands. The feature groups can only make a request stricter.
    public static Access access(String command, Bundle args) {
        if (command == null || command.isEmpty()) return Access.UNKNOWN;
        if (args == null) args = new Bundle();
        if (NEVER.contains(command)) return Access.NEVER;
        if (DANGEROUS.contains(command)) return Access.DANGEROUS;
        // Switching the ad and tracker filter off takes its protection away (SafeSearch and the
        // filter lists go with it). Anything but a clear "on" counts as off.
        if (PlusCommands.NET_DNS.equals(command) && args.containsKey("on")
                && !Boolean.TRUE.equals(args.get("on"))) {
            return Access.DANGEROUS;
        }
        // Switching the VPN's lockdown off lets every work app go online outside the VPN while it
        // is down. Anything but a clear "on" counts as off.
        if (PlusCommands.NET_LOCKDOWN.equals(command) && !Boolean.TRUE.equals(args.get("on"))) {
            return Access.DANGEROUS;
        }
        // Letting a domain through the filter, or taking a rule away (which unblocks the domain
        // if it was blocked), removes protection. Only a clear "block" just adds it. Decided from
        // the request alone, so a missing rule (the default is "clear") counts too.
        if (PlusCommands.NET_RULE.equals(command) && !"block".equals(args.get("rule"))) {
            return Access.DANGEROUS;
        }
        // Making an app "incognito" wipes its data each time it is left
        if (PlusCommands.Q_SET_IN.equals(command) && "incognito".equals(args.getString("list"))
                && args.getBoolean("on")) return Access.DANGEROUS;
        // Granting a permission (denying or resetting is fine)
        if (ServiceCommands.SET_PERMISSION.equals(command)
                && args.getInt("state", 0) == android.app.admin.DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED) {
            return Access.DANGEROUS;
        }
        // The feature groups (FeatureGroup.isDangerous), for their commands and the core ones
        if (Features.isDangerous(command, args)) return Access.DANGEROUS;
        if (command.startsWith("main.") || command.startsWith("plus.")) return Access.ALLOWED;
        // The original Shelter commands (all known ones; new ones are allowed by default)
        return Access.ALLOWED;
    }

    // Does the command wake (unfreeze, unpause) work apps? Then it is behind the app lock.
    // The feature groups (FeatureGroup.wakesApps) can add to this, never take away.
    public static boolean wakesApps(String command, Bundle args) {
        if (command == null) return false;
        if (args == null) args = new Bundle();
        return coreWakesApps(command, args) || Features.wakesApps(command, args);
    }

    private static boolean coreWakesApps(String command, Bundle args) {
        switch (command) {
            case ServiceCommands.UNFREEZE_ALL:
            case ServiceCommands.TIMED_UNFREEZE:
            case PlusCommands.MODE_APPLY:
            case PlusCommands.F_END:
                return true;
            case PlusCommands.IMPORT:
                // Saved settings can bring switched-on rules that unfreeze apps or switch modes,
                // and modes with a time of day: they wake apps later without asking
                return true;
            case ServiceCommands.ENABLE_SYSTEM_APPS:
            case "main.launch":
                return true;
            case ServiceCommands.SET_FROZEN:
            case ServiceCommands.FREEZE_SCOPE:
            case "main.group":
                return !args.getBoolean("frozen", false);
            case ServiceCommands.SET_SUSPENDED:
                return !args.getBoolean("suspended", false);
            case PlusCommands.F_LIMIT:
                // No limit (0, or no number of minutes) gives a paused app back at once
                return args.getInt("minutes", 0) <= 0;
            case PlusCommands.MODE_PUT: {
                // A mode with a time of day switches itself on later, waking its apps then. A
                // mode's apps also wake when a rule or the calendar switches to it, and this side
                // cannot see which modes those use: so any list of apps counts too.
                Object mode = args.get("mode");
                if (!(mode instanceof Bundle)) return true;
                Bundle m = (Bundle) mode;
                return m.containsKey("apps") || m.getInt("minute", -1) >= 0;
            }
            case PlusCommands.F_CALENDAR: {
                // The calendar mode is switched on at each work event, waking its apps then.
                // Only switching it off ("" or no mode) needs no lock.
                Object mode = args.get("mode");
                return mode != null && !String.valueOf(mode).trim().isEmpty();
            }
            default:
                return false;
        }
    }

    // Arguments a command cannot do without: a missing one must not quietly mean "false" (which
    // would, for example, unfreeze instead of freeze). Returns an error message or null.
    public static String validate(String command, Bundle args) {
        switch (command) {
            case ServiceCommands.SET_FROZEN:
                return need(args, "packages", "frozen");
            case ServiceCommands.SET_SUSPENDED:
                return need(args, "packages", "suspended");
            case ServiceCommands.FREEZE_SCOPE:
                return need(args, "frozen");
            case ServiceCommands.SET_POLICY:
                return need(args, "key", "value");
            case ServiceCommands.SET_PERMISSION:
                return need(args, "package", "permission", "state");
            case ServiceCommands.SET_QUIET_MODE:
            case "main.setQuietMode":
                return need(args, "enabled");
            case ServiceCommands.WIPE_PROFILE:
                // Deliberately spelled out, so it cannot happen by accident
                return "WIPE".equals(args.getString("confirm")) ? null
                        : "wipeProfile deletes the work profile: add the extra confirm=WIPE";
            case PlusCommands.NET_DNS:
                return args.containsKey("on") || args.containsKey("soft") ? null : "Missing argument: on";
            case PlusCommands.NET_LOCKDOWN:
                // A missing "on" would quietly mean "off"
                return need(args, "on");
            case PlusCommands.NET_SCHEDULE:
                return args.containsKey("packages") && args.getStringArray("packages") != null
                        && args.getStringArray("packages").length > 0 ? need(args, "from", "to") : null;
            case PlusCommands.MODE_PUT:
                return args.getBundle("mode") == null ? "Missing argument: mode (a JSON object in args)" : null;
            case PlusCommands.SET_BOOL:
            case "main.setBool":
                return need(args, "key", "value");
            case "main.group":
                return need(args, "name", "frozen");
            case "main.launch":
                return need(args, "package");
            case CMD_SET_RECEIVERS:
                return args.containsKey("packages") || args.containsKey("only") ? null
                        : "Missing argument: packages";
            default:
                return null;
        }
    }

    private static String need(Bundle args, String... keys) {
        for (String k : keys) {
            if (!args.containsKey(k)) return "Missing argument: " + k;
            for (String b : BOOL_ARGS) {
                if (b.equals(k) && !(args.get(k) instanceof Boolean)) return k + " must be true or false";
            }
        }
        return null;
    }

    public static boolean allowed() {
        return LocalStorageManager.getInstance().getBoolean(PREF_EXTERNAL, false);
    }

    public static boolean dangerousAllowed() {
        return LocalStorageManager.getInstance().getBoolean(PREF_DANGEROUS, false);
    }

    // ---- arguments ----

    // The command's arguments from an intent: every extra except our own, then the "args" JSON
    // object on top. A text extra for a key ending in "packages" may list packages with commas.
    public static Bundle argsFrom(Intent intent) {
        Bundle args = new Bundle();
        Bundle extras = intent.getExtras();
        if (extras != null) {
            for (String key : extras.keySet()) {
                if (key.equals(EXTRA_COMMAND) || key.equals(EXTRA_ARGS) || key.equals(EXTRA_REQUEST)) continue;
                putAny(args, key, extras.get(key));
            }
            String json = extras.getString(EXTRA_ARGS);
            if (json != null && !json.trim().isEmpty()) {
                try {
                    JSONObject o = new JSONObject(json);
                    Iterator<String> keys = o.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        putJson(args, k, o.get(k));
                    }
                } catch (JSONException e) {
                    throw new IllegalArgumentException("args is not a JSON object: " + e.getMessage());
                }
            }
        }
        for (String p : PRIVATE_ARGS) args.remove(p);
        // Automation apps often send everything as text: "true"/"false" become booleans and plain
        // whole numbers become numbers, except for arguments that are names, ids or codes
        Set<String> text = textArgs();
        for (String key : new ArrayList<>(args.keySet())) {
            Object v = args.get(key);
            if (!(v instanceof String) || text.contains(key)) continue;
            String t = ((String) v).trim();
            if (t.equalsIgnoreCase("true") || t.equalsIgnoreCase("false")) {
                args.putBoolean(key, Boolean.parseBoolean(t.toLowerCase()));
            } else if (t.matches("-?\\d{1,9}")) {
                args.putInt(key, Integer.parseInt(t));
            } else if (t.matches("-?\\d{10,18}")) {
                // Times in milliseconds
                args.putLong(key, Long.parseLong(t));
            }
        }
        // Switches: also accept 1/0 and yes/no, so that "frozen=1" cannot be read as false
        for (String key : BOOL_ARGS) {
            if (!args.containsKey(key)) continue;
            Object v = args.get(key);
            if (v instanceof Integer && ((Integer) v == 0 || (Integer) v == 1)) {
                args.putBoolean(key, (Integer) v == 1);
            } else if (v instanceof String) {
                String t = ((String) v).trim().toLowerCase();
                if (t.equals("yes") || t.equals("on")) args.putBoolean(key, true);
                else if (t.equals("no") || t.equals("off")) args.putBoolean(key, false);
            }
        }
        // Lists of packages given as one text
        for (String key : new ArrayList<>(args.keySet())) {
            Object v = args.get(key);
            if (key.toLowerCase().endsWith("packages") && v instanceof String) {
                args.putStringArray(key, splitList((String) v));
            }
        }
        return args;
    }

    // The core's text arguments and the feature groups' (but never a switch: those must become
    // true or false)
    private static Set<String> textArgs() {
        Set<String> text = new HashSet<>(TEXT_ARGS);
        for (String name : Features.textArgs()) {
            if (name != null && !Arrays.asList(BOOL_ARGS).contains(name)) text.add(name);
        }
        return text;
    }

    static String[] splitList(String s) {
        List<String> out = new ArrayList<>();
        for (String part : s.split("[,\\s]+")) if (!part.isEmpty()) out.add(part);
        return out.toArray(new String[0]);
    }

    private static void putAny(Bundle b, String key, Object v) {
        if (v == null) return;
        if (v instanceof String) b.putString(key, (String) v);
        else if (v instanceof Boolean) b.putBoolean(key, (Boolean) v);
        else if (v instanceof Integer) b.putInt(key, (Integer) v);
        else if (v instanceof Long) b.putLong(key, (Long) v);
        else if (v instanceof Float) b.putFloat(key, (Float) v);
        else if (v instanceof Double) b.putDouble(key, (Double) v);
        else if (v instanceof String[]) b.putStringArray(key, (String[]) v);
        else if (v instanceof Bundle) b.putBundle(key, (Bundle) v);
        else b.putString(key, String.valueOf(v));
    }

    private static void putJson(Bundle b, String key, Object v) throws JSONException {
        if (v == null || v == JSONObject.NULL) {
            b.remove(key);
        } else if (v instanceof Boolean) {
            b.putBoolean(key, (Boolean) v);
        } else if (v instanceof Integer) {
            b.putInt(key, (Integer) v);
        } else if (v instanceof Long) {
            long l = (Long) v;
            if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) b.putInt(key, (int) l);
            else b.putLong(key, l);
        } else if (v instanceof Number) {
            b.putDouble(key, ((Number) v).doubleValue());
        } else if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            String[] s = new String[a.length()];
            for (int i = 0; i < s.length; i++) s[i] = a.optString(i);
            b.putStringArray(key, s);
        } else if (v instanceof JSONObject) {
            Bundle inner = new Bundle();
            JSONObject o = (JSONObject) v;
            Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                putJson(inner, k, o.get(k));
            }
            b.putBundle(key, inner);
        } else {
            b.putString(key, String.valueOf(v));
        }
    }

    // ---- results and events ----

    public static JSONObject toJson(Bundle b) {
        JSONObject o = new JSONObject();
        if (b == null) return o;
        for (String key : b.keySet()) {
            try {
                o.put(key, jsonValue(b.get(key)));
            } catch (JSONException e) {
                // Skip what cannot be written
            }
        }
        return o;
    }

    private static Object jsonValue(Object v) throws JSONException {
        if (v == null) return JSONObject.NULL;
        if (v instanceof Bundle) return toJson((Bundle) v);
        if (v instanceof String[]) return new JSONArray(Arrays.asList((String[]) v));
        if (v instanceof long[]) {
            JSONArray a = new JSONArray();
            for (long l : (long[]) v) a.put(l);
            return a;
        }
        if (v instanceof int[]) {
            JSONArray a = new JSONArray();
            for (int i : (int[]) v) a.put(i);
            return a;
        }
        if (v instanceof boolean[]) {
            JSONArray a = new JSONArray();
            for (boolean x : (boolean[]) v) a.put(x);
            return a;
        }
        if (v instanceof List) {
            JSONArray a = new JSONArray();
            for (Object x : (List<?>) v) a.put(jsonValue(x));
            return a;
        }
        if (v instanceof Boolean || v instanceof Number || v instanceof String) return v;
        return String.valueOf(v);
    }

    // Main profile: answer the automation app, judging by the command's name alone whether the
    // answer is private. CommandActivity uses the long form below.
    public static void sendResult(Context context, String command, String requestId, Bundle result) {
        sendResult(context, command, requestId, result, isPrivateAnswer(command, null), null);
    }

    // Main profile: answer the automation app. Simple values are also extras of their own, so
    // that MacroDroid's "Intent received" trigger can put them straight into variables.
    // isPrivate: the answer must not go to everyone (isPrivateAnswer). caller: the package of
    // the app that sent the command, as Android named it, or null when not known.
    public static void sendResult(Context context, String command, String requestId, Bundle result,
                                  boolean isPrivate, String caller) {
        if (result == null) result = PlusCommands.error("No answer");
        if (!isPrivate && !receiversRestricted() && SECRET_ANSWERS.contains(command)) {
            // The Emergencies status would tell every app what the secret events no longer do
            // (an emergency code typed, border mode on, wrong unlocks, the dial code that opens a
            // hidden Shelter): only chosen apps get it; everyone else gets "ok" and "hidden"
            Bundle kept = new Bundle();
            kept.putBoolean("ok", result.getBoolean("ok", false));
            if (result.containsKey("error")) kept.putString("error", result.getString("error"));
            kept.putBoolean("hidden", true);
            result = kept;
        }
        Intent out = new Intent(ACTION_RESULT);
        flatten(out, result);
        out.putExtra(EXTRA_COMMAND, command);
        out.putExtra(EXTRA_REQUEST, requestId == null ? "" : requestId);
        out.putExtra("ok", result.getBoolean("ok", false));
        out.putExtra("error", result.getString("error", ""));
        out.putExtra("json", toJson(result).toString());
        out.putExtra("api_version", VERSION);
        boolean sent = deliver(context, out, isPrivate, caller);
        if (isPrivate && sent && !receiversRestricted()) rememberPrivateCaller(caller);
        // (No need to ask while other apps may not control Shelter at all)
        if (!sent && allowed()) askToChoose(context, command);
        DebugLog.d("API: " + command + " -> " + (result.getBoolean("ok", false) ? "ok" : result.getString("error"))
                + (sent ? "" : " (not sent: private answer, and no app to send it to)"));
    }

    private static void flatten(Intent out, Bundle b) {
        for (String key : b.keySet()) {
            Object v = b.get(key);
            if (v instanceof String) out.putExtra(key, (String) v);
            else if (v instanceof Boolean) out.putExtra(key, (Boolean) v);
            else if (v instanceof Integer) out.putExtra(key, (Integer) v);
            else if (v instanceof Long) out.putExtra(key, (Long) v);
            else if (v instanceof Double) out.putExtra(key, (Double) v);
            // Lists as one text, comma separated
            else if (v instanceof String[]) out.putExtra(key, String.join(",", (String[]) v));
            else if (v instanceof ArrayList && !((ArrayList<?>) v).isEmpty() && ((ArrayList<?>) v).get(0) instanceof String) {
                out.putExtra(key, String.join(",", castStrings((ArrayList<?>) v)));
            }
        }
    }

    private static List<String> castStrings(ArrayList<?> list) {
        List<String> out = new ArrayList<>();
        for (Object o : list) out.add(String.valueOf(o));
        return out;
    }

    // Main profile: tell automation apps that something happened (if they may know). Any thread.
    public static void emit(Context context, String event, Bundle data) {
        if (!allowed() || !LocalStorageManager.getInstance().getBoolean(PREF_EVENTS, true)) return;
        Intent out = new Intent(ACTION_EVENT);
        if (data != null) flatten(out, data);
        out.putExtra("event", event);
        out.putExtra("json", toJson(data).toString());
        out.putExtra("time", System.currentTimeMillis());
        out.putExtra("api_version", VERSION);
        if (SECRET_EVENTS.contains(event) || (data != null && data.getBoolean("secret", false))) {
            // Only to the apps the user chose; otherwise not at all, and without a notice
            if (receiversRestricted()) {
                for (String p : receivers()) context.sendBroadcast(new Intent(out).setPackage(p));
            } else {
                DebugLog.d("API: event " + event + " not sent: only chosen apps get it, and none are chosen");
            }
            return;
        }
        boolean isPrivate = PRIVATE_EVENTS.contains(event);
        if (!deliver(context, out, isPrivate, isPrivate ? recentPrivateCaller() : null)) {
            askToChoose(context, event);
            DebugLog.d("API: event " + event + " not sent: private, and no app to send it to");
        }
    }

    // ---- who receives answers and events ----
    //
    // Everyone (the default, as before): one broadcast that any app can receive.
    // Only the apps the user chose: one broadcast per chosen app, addressed to it (setPackage),
    // and nothing any other app can receive. The "Intent received" triggers of MacroDroid and
    // Tasker (receivers registered while they run) get both kinds alike.
    // Private answers (isPrivateAnswer) and private events never go to everyone. With the
    // "everyone" setting they go only to the app that sent the command, when Android names it;
    // otherwise they are not sent, and a notification asks the user to choose apps.

    // The most apps one can choose: each answer and event is sent once per app
    private static final int MAX_RECEIVERS = 32;

    // Automation apps that can receive answers and events, suggested in the picker when installed
    // (and ticked there while no app is chosen)
    private static final String[] KNOWN_RECEIVERS = {
            "com.arlosoft.macrodroid",              // MacroDroid
            "net.dinglisch.android.taskerm",        // Tasker
            "com.llamalab.automate",                // Automate
            "com.twofortyfouram.locale",            // Locale
            "ch.gridvision.ppam.androidautomagic",  // Automagic
            "com.kebab.Llama",                      // Llama
            "ryey.easer"};                          // Easer
    // Apps that run Locale (Tasker) plug-ins listen for this. Any app may: they are listed in the
    // picker, but never ticked or marked as automation apps for the user (pluginHosts)
    private static final String LOCALE_REQUEST_QUERY = "com.twofortyfouram.locale.intent.action.REQUEST_QUERY";

    // Events that carry the answer of a delete/expose command, sent when the slow part is done
    // (plus.netPublicIp; main.netPublicIp answers with the address itself). They follow the rule
    // of private answers.
    private static final Set<String> PRIVATE_EVENTS = new HashSet<>(Collections.singletonList("net_public_ip"));

    // Events of what happens in secret: the Emergencies page (the emergency code, the panic app,
    // wrong unlocks, border and repair-shop mode, its reactions and wipes) and the spyware alert.
    // A broadcast to everyone reaches any app, also the spyware or the person they are about.
    // These go only to the apps the user chose (receivers), never to everyone, and when no app
    // is chosen they are not sent and nothing shows. (The answers to a check an automation app
    // asked for, exposure_checked and stalkerware_checked, follow the usual rules.)
    // Answers that say the same as those events: with "everyone" they carry only "ok" and
    // "hidden"; the apps chosen under "Only the apps I choose" get the whole answer
    private static final Set<String> SECRET_ANSWERS = new HashSet<>(java.util.Arrays.asList(
            FeatSafety.GET, FeatSafety.M_GET));

    private static final Set<String> SECRET_EVENTS = new HashSet<>(java.util.Arrays.asList(
            "duress_code", "panic", "intruder", "safety_reaction", "safety_wipe", "deadman_warning",
            "border_mode", "repair_mode", "exposure_alert"));

    // The app that last sent a private request that ran, or got a private answer, with the
    // "everyone" setting: a private event that follows within this time goes to it
    private static final long PRIVATE_CALLER_MS = 5 * 60 * 1000L;
    private static String sPrivateCaller = null;
    private static long sPrivateCallerTime = 0;

    // "An answer was not sent" (Shelter Plus core range of PlusNotify, personal side)
    private static final int ID_NOT_SENT = 0x5e1720;

    // Is the user's choice "only the apps I choose"?
    public static boolean receiversRestricted() {
        return LocalStorageManager.getInstance().getBoolean(PREF_RECEIVERS_ONLY, false);
    }

    // The chosen apps (kept also while everyone may receive)
    public static String[] receivers() {
        return LocalStorageManager.getInstance().getStringList(PREF_RECEIVERS);
    }

    // Saves who may receive. only: just the chosen apps (false: everyone). packages: the chosen
    // apps, replacing the list (null keeps it). Returns an error, or null once saved.
    public static String setReceivers(boolean only, String[] packages) {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        if (packages != null) {
            Set<String> clean = new LinkedHashSet<>();
            for (String p : packages) {
                String name = p == null ? "" : p.trim();
                if (name.isEmpty()) continue;
                if (!isPackageName(name)) return "Not a package name: " + name;
                clean.add(name);
            }
            if (clean.size() > MAX_RECEIVERS) return "Choose at most " + MAX_RECEIVERS + " apps";
            storage.setStringList(PREF_RECEIVERS, clean.toArray(new String[0]));
        }
        storage.setBoolean(PREF_RECEIVERS_ONLY, only);
        return null;
    }

    // Android's rule: two or more parts joined by dots, each starting with a letter
    static boolean isPackageName(String name) {
        return name.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+");
    }

    // Must the answer to this request stay away from everyone? Yes for every request of the
    // delete/expose tier (access). args null: judged by the name, and the feature groups then
    // count it as dangerous when in doubt.
    public static boolean isPrivateAnswer(String command, Bundle args) {
        try {
            return access(command, args) == Access.DANGEROUS;
        } catch (RuntimeException e) {
            return true;
        }
    }

    // The answer of main.apiReceivers (and of main.setApiReceivers)
    public static Bundle receiversAnswer(Context context) {
        Bundle r = PlusCommands.ok();
        r.putBoolean("only", receiversRestricted());
        r.putStringArray("packages", receivers());
        r.putStringArray("suggested", suggestedReceivers(context).toArray(new String[0]));
        r.putStringArray("pluginHosts", pluginHosts(context).toArray(new String[0]));
        return r;
    }

    // Installed personal apps that can receive answers and events and that Shelter suggests: the
    // known automation apps, by package name. Without Shelter itself.
    public static List<String> suggestedReceivers(Context context) {
        PackageManager pm = context.getPackageManager();
        Set<String> out = new LinkedHashSet<>();
        for (String p : KNOWN_RECEIVERS) {
            try {
                pm.getApplicationInfo(p, 0);
                out.add(p);
            } catch (PackageManager.NameNotFoundException e) {
                // Not installed (or not visible to Shelter)
            }
        }
        out.remove(context.getPackageName());
        return new ArrayList<>(out);
    }

    // Other installed apps that say they run Locale (Tasker) plug-ins. Any app can say so in its
    // manifest, so these are never suggested or chosen for the user: they get every answer and
    // event once chosen.
    public static List<String> pluginHosts(Context context) {
        Set<String> out = new LinkedHashSet<>();
        try {
            for (ResolveInfo info : context.getPackageManager().queryBroadcastReceivers(new Intent(LOCALE_REQUEST_QUERY), 0)) {
                if (info.activityInfo != null) out.add(info.activityInfo.packageName);
            }
        } catch (RuntimeException e) {
            // Only a hint
        }
        out.removeAll(Arrays.asList(KNOWN_RECEIVERS));
        out.remove(context.getPackageName());
        return new ArrayList<>(out);
    }

    // Sends a result or event to whoever may have it. A private one never goes to everyone: with
    // the "everyone" setting only to caller. Returns false when a private one had nowhere to go.
    // (With "only the apps I choose" and none chosen nothing is sent, as the user chose.)
    private static boolean deliver(Context context, Intent out, boolean isPrivate, String caller) {
        if (receiversRestricted()) {
            for (String p : receivers()) context.sendBroadcast(new Intent(out).setPackage(p));
            return true;
        }
        if (!isPrivate) {
            context.sendBroadcast(out);
            return true;
        }
        if (caller == null || caller.isEmpty()) return false;
        context.sendBroadcast(new Intent(out).setPackage(caller));
        return true;
    }

    // Main profile: a private request (isPrivateAnswer) passed every check and is about to run.
    // Its caller is remembered now, not only once the answer is sent: the work side may send the
    // private event that follows (net_public_ip) before its answer has come back here.
    public static void privateRequestRuns(String caller) {
        if (caller == null || caller.isEmpty() || receiversRestricted()) return;
        rememberPrivateCaller(caller);
    }

    private static synchronized void rememberPrivateCaller(String caller) {
        sPrivateCaller = caller;
        sPrivateCallerTime = System.currentTimeMillis();
    }

    private static synchronized String recentPrivateCaller() {
        long age = System.currentTimeMillis() - sPrivateCallerTime;
        return age >= 0 && age < PRIVATE_CALLER_MS ? sPrivateCaller : null;
    }

    // A private answer or event could go to no app: ask the user to choose their automation apps
    private static void askToChoose(Context context, String what) {
        try {
            Context app = context.getApplicationContext();
            PendingIntent tap = null;
            Intent open = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
            if (open != null) {
                tap = PendingIntent.getActivity(app, 0, open,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            }
            PlusNotify.post(app, ID_NOT_SENT, app.getString(R.string.api_private_title),
                    app.getString(R.string.api_private_text, what == null ? "" : what), tap);
        } catch (RuntimeException e) {
            DebugLog.e("API: could not ask to choose apps", e);
        }
    }

    // Work profile: work apps were frozen or unfrozen, by whatever part of Shelter
    public static void workFrozen(java.util.Collection<String> packages, boolean frozen) {
        workFrozen(packages, frozen, false);
    }

    // secret: the freezing of an emergency feature (Plus.setFrozen): only for the chosen apps
    public static void workFrozen(java.util.Collection<String> packages, boolean frozen, boolean secret) {
        if (packages == null || packages.isEmpty()) return;
        Bundle b = new Bundle();
        b.putStringArray("packages", packages.toArray(new String[0]));
        b.putInt("count", packages.size());
        if (secret) b.putBoolean("secret", true);
        workEvent(frozen ? "apps_frozen" : "apps_unfrozen", b);
    }

    // Work profile: an event for the automation apps on the personal side. Needs the link that
    // "Sync Work Screenshots" keeps open; without it the event is dropped.
    public static void workEvent(String event, Bundle data) {
        Bundle b = data == null ? new Bundle() : new Bundle(data);
        b.putString("event", event);
        Link.send("api_event", b);
    }
}
