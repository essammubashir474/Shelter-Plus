package net.typeblog.shelter.plus;

import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Feature group: Automation, home screen and power users (ideas 71-85 of list 3).
// Commands of this group are named "plus.<name>" (work profile) or "main.<name>" (personal side).
//
//   Rules (plus/Rules.java): app opens / closes, country, roaming and SIM triggers, several
//     conditions per rule, and rules that fire when their conditions become true
//   Modes (plus/Modes.java): phone settings (AutoPhone) and app settings ("mode filters",
//     AutoConfigs) that go with a mode
//   App settings editor (AutoConfigs), powers handed to other apps (delegation)
//   Work folders and work shortcuts with their own name and colour (AutoFolders)
//   Sharing a set-up as a code or QR code (AutoShare, QrCode)
public final class FeatAuto extends FeatureGroup {
    // Link kind: a mode with phone settings was switched on in the work profile
    public static final String LINK_PHONE = "auto_phone";

    public static final String STATUS = "plus.autoStatus";
    public static final String CFG_APPS = "plus.appConfigApps";
    public static final String CFG_SCHEMA = "plus.appConfigSchema";
    public static final String CFG_GET = "plus.appConfigGet";
    public static final String CFG_SET = "plus.appConfigSet";
    public static final String CFG_CLEAR = "plus.appConfigClear";
    public static final String MODE_FILTER = "plus.modeFilter";
    public static final String MODE_PHONE_SET = "plus.modePhoneSet";
    public static final String DELEGATIONS = "plus.delegations";
    public static final String DELEGATE = "plus.delegate";
    public static final String SETUP_EXPORT = "plus.setupExport";
    public static final String SETUP_IMPORT = "plus.setupImport";

    public static final String M_FOLDERS = "main.folders";
    public static final String M_FOLDER_PUT = "main.folderPut";
    public static final String M_FOLDER_DELETE = "main.folderDelete";
    public static final String M_FOLDER_OPEN = "main.folderOpen";
    public static final String M_FOLDER_PIN = "main.folderPin";
    public static final String M_SHORTCUT = "main.shortcut";
    public static final String M_MODE_PHONE = "main.modePhone";
    public static final String M_PHONE = "main.phone";
    public static final String M_SETUP_EXPORT = "main.setupExport";
    public static final String M_SETUP_IMPORT = "main.setupImport";

    // Powers a profile owner can hand to another app (DevicePolicyManager.DELEGATION_*), with
    // the Android version that has them
    public static final String[] SCOPES = {"delegation-package-access", "delegation-permission-grant",
            "delegation-app-restrictions", "delegation-cert-install", "delegation-block-uninstall",
            "delegation-enable-system-app", "delegation-install-existing-package",
            "delegation-keep-uninstalled-packages", "delegation-cert-selection"};
    private static final int[] SCOPE_SDK = {26, 26, 26, 26, 26, 26, 28, 28, 29};

    public static List<String> availableScopes() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < SCOPES.length; i++) if (Build.VERSION.SDK_INT >= SCOPE_SDK[i]) out.add(SCOPES[i]);
        return out;
    }

    @Override
    public Set<String> dangerousCommands() {
        // App settings can hold secrets (a VPN app's account) and can switch protections off;
        // powers handed to an app can do anything Shelter can in their area; an imported set-up
        // can change app settings and rules
        return new HashSet<>(Arrays.asList(CFG_GET, CFG_SET, CFG_CLEAR, MODE_FILTER, DELEGATE, SETUP_IMPORT));
    }

    @Override
    public Set<String> wakingCommands() {
        // A rule can unfreeze apps (unfreeze:<apps>, unfreeze_all, mode:<id>) at a moment its
        // maker chooses, so making or changing one from another app is behind the app lock,
        // like unfreezing directly. (The hook only sees the command's name, not its action.)
        return Collections.singleton(PlusCommands.R_PUT);
    }

    // ---- the work profile's watcher ----

    @Override
    public boolean wantsWatcher() {
        return Rules.usesApps() || Rules.usesPhone() || Rules.anyStateRule();
    }

    @Override
    public void onScreenChanged(Context context, Set<String> onScreen) {
        if (Rules.usesApps()) Rules.onScreen(context, onScreen);
        // No rule looks at the screen: what was last seen would only get old
        else Rules.forgetScreen();
    }

    @Override
    public boolean onAlarm(Context context, String action, Intent intent) {
        if (Rules.ACTION_EDGE.equals(action)) {
            if (Utility.isProfileOwner(context)) Rules.onEdgeAlarm(context);
            return true;
        }
        return false;
    }

    // Main profile: something the work profile sent over the link. Needs a hook in Link.onEvent
    // (unknown kinds to the feature groups); until then only Shelter's own screens and
    // main.modePhone change the phone for a mode.
    public void onLinkEvent(Context context, String kind, Bundle data) {
        if (LINK_PHONE.equals(kind) && data != null) AutoPhone.apply(context, data.getString("phone"));
    }

    // ---- arguments ----

    private static String text(Bundle args, String key) {
        Object v = args.get(key);
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    // A JSON argument: given as text, or as an object inside "args" (which arrives as a Bundle)
    private static String json(Bundle args, String key) {
        Object v = args.get(key);
        if (v instanceof Bundle) return bundleToJson((Bundle) v).toString();
        return v == null ? null : String.valueOf(v);
    }

    // Like Api.toJson, but the automation API turns a JSON list inside "args" into a list of
    // text, so a list of objects (a "bundle_array" setting such as accounts) arrives as the
    // objects' text: those are made objects again instead of being lost
    private static JSONObject bundleToJson(Bundle b) {
        JSONObject o = new JSONObject();
        for (String key : b.keySet()) {
            Object v = b.get(key);
            try {
                if (v instanceof Bundle) {
                    o.put(key, bundleToJson((Bundle) v));
                } else if (v instanceof String[]) {
                    org.json.JSONArray a = new org.json.JSONArray();
                    for (String s : (String[]) v) {
                        JSONObject item = AutoConfigs.objectOrNull(s);
                        if (item != null) a.put(item);
                        else a.put(s);
                    }
                    o.put(key, a);
                } else if (v instanceof Boolean || v instanceof Number || v instanceof String) {
                    o.put(key, v);
                } else if (v != null) {
                    o.put(key, String.valueOf(v));
                }
            } catch (JSONException e) {
                // Skip what cannot be written
            }
        }
        return o;
    }

    private static Bundle missing(String key) {
        return PlusCommands.error("Missing argument: " + key);
    }

    // A mode by id, or by name
    private static Modes.Mode mode(Bundle args) {
        Modes.Mode m = Modes.find(text(args, "id"));
        if (m != null) return m;
        String name = text(args, "name");
        if (name == null) return null;
        for (Modes.Mode x : Modes.all()) if (x.name.equalsIgnoreCase(name)) return x;
        return null;
    }

    // ---- work profile ----

    @Override
    public Bundle handleWork(Context context, String method, Bundle args) {
        switch (method) {
            case STATUS: {
                Bundle r = Rules.phoneNow(context);
                r.putBoolean("usageAccess", Utility.checkUsageStatsPermission(context));
                return r;
            }
            case CFG_APPS:
                return AutoConfigs.apps(context);
            case CFG_SCHEMA: {
                String pkg = text(args, "package");
                if (pkg == null) return missing("package");
                Bundle r = PlusCommands.ok();
                r.putString("schema", AutoConfigs.schema(context, pkg).toString());
                r.putString("label", Plus.label(context, pkg));
                return r;
            }
            case CFG_GET: {
                String pkg = text(args, "package");
                if (pkg == null) return missing("package");
                // With "mode": the settings that mode gives the app while it is on
                String modeArg = text(args, "mode");
                if (modeArg != null) {
                    Modes.Mode m = Modes.find(modeArg);
                    if (m == null) {
                        for (Modes.Mode x : Modes.all()) if (x.name.equalsIgnoreCase(modeArg)) m = x;
                    }
                    if (m == null) return PlusCommands.error("Unknown mode");
                    return AutoConfigs.getModeFilter(m, pkg);
                }
                return AutoConfigs.get(context, pkg);
            }
            case CFG_SET: {
                String pkg = text(args, "package");
                if (pkg == null) return missing("package");
                String config = json(args, "config");
                if (config == null) return missing("config");
                return AutoConfigs.set(context, pkg, config, args.getBoolean("merge", false));
            }
            case CFG_CLEAR: {
                String pkg = text(args, "package");
                if (pkg == null) return missing("package");
                return AutoConfigs.set(context, pkg, "{}", false);
            }
            case MODE_FILTER: {
                Modes.Mode m = mode(args);
                if (m == null) return text(args, "id") == null && text(args, "name") == null ? missing("id")
                        : PlusCommands.error("Unknown mode");
                String pkg = text(args, "package");
                if (pkg == null) return missing("package");
                return AutoConfigs.setModeFilter(context, m.id, pkg, json(args, "config"));
            }
            case MODE_PHONE_SET:
                return setModePhone(context, args);
            case DELEGATIONS:
                return delegations(context);
            case DELEGATE:
                return delegate(context, args);
            case SETUP_EXPORT: {
                String kind = text(args, "kind");
                if (kind == null) return missing("kind");
                String id = text(args, "id");
                if (id == null) id = text(args, "name");
                if (id == null) return missing("id");
                // A mode's app settings can hold accounts or server addresses: they only go in the
                // code when the user said so on Shelter's own screen ("fromUi" never comes from
                // automation apps: Api.argsFrom removes it)
                boolean withFilters = args.getBoolean("fromUi", false) && args.getBoolean("withFilters", false);
                return AutoShare.export(context, kind, id, withFilters);
            }
            case SETUP_IMPORT: {
                String code = text(args, "code");
                if (code == null) return missing("code");
                // What a mode's code may bring besides its apps is only added when asked for;
                // the phone settings are harmless and come along unless refused
                return AutoShare.importWork(context, code, args.getBoolean("withSchedule", false),
                        args.getBoolean("withKids", false), args.getBoolean("withPhone", true),
                        args.getBoolean("withFilters", false));
            }
            default:
                return null;
        }
    }

    // A mode's phone settings: ringer, dnd, brightness, media, or "phone" (JSON) at once;
    // clear=true removes them all
    private static Bundle setModePhone(Context context, Bundle args) {
        Modes.Mode m = mode(args);
        if (m == null) return text(args, "id") == null && text(args, "name") == null ? missing("id")
                : PlusCommands.error("Unknown mode");
        JSONObject phone;
        try {
            if (args.getBoolean("clear", false)) {
                phone = new JSONObject();
            } else if (json(args, "phone") != null) {
                phone = new JSONObject(json(args, "phone"));
            } else {
                phone = AutoPhone.parse(m.phone);
                String ringer = text(args, "ringer");
                if (ringer != null) {
                    if (!Arrays.asList(AutoPhone.RINGER).contains(ringer) && !"keep".equals(ringer)) {
                        return PlusCommands.error("ringer must be normal, vibrate, silent or keep");
                    }
                    if ("keep".equals(ringer)) phone.remove("ringer");
                    else phone.put("ringer", ringer);
                }
                String dnd = text(args, "dnd");
                if (dnd != null) {
                    if (!Arrays.asList(AutoPhone.DND).contains(dnd) && !"keep".equals(dnd)) {
                        return PlusCommands.error("dnd must be off, priority, alarms, none or keep");
                    }
                    if ("keep".equals(dnd)) phone.remove("dnd");
                    else phone.put("dnd", dnd);
                }
                for (String key : new String[]{"brightness", "media"}) {
                    if (!args.containsKey(key)) continue;
                    Object v = args.get(key);
                    if ("keep".equals(String.valueOf(v))) {
                        phone.remove(key);
                    } else if (v instanceof Integer && (Integer) v >= ("brightness".equals(key) ? -1 : 0) && (Integer) v <= 100) {
                        phone.put(key, (int) (Integer) v);
                    } else {
                        return PlusCommands.error(key + " must be a whole number from "
                                + ("brightness".equals(key) ? "-1 (automatic)" : "0") + " to 100, or keep");
                    }
                }
            }
        } catch (JSONException e) {
            return PlusCommands.error("phone is not valid JSON: " + e.getMessage());
        }
        Bundle mode = m.toBundle();
        mode.putString("phone", phone.length() == 0 ? "" : phone.toString());
        Bundle put = new Bundle();
        put.putBundle("mode", mode);
        Bundle r = Modes.put(context, put);
        if (r.getBoolean("ok")) r.putString("phone", phone.toString());
        return r;
    }

    private static Bundle delegations(Context context) {
        Bundle r = PlusCommands.ok();
        r.putStringArray("scopes", availableScopes().toArray(new String[0]));
        Bundle given = new Bundle();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            DevicePolicyManager dpm = Plus.dpm(context);
            for (ApplicationInfo info : Plus.userApps(context)) {
                try {
                    List<String> scopes = dpm.getDelegatedScopes(Plus.admin(context), info.packageName);
                    if (scopes != null && !scopes.isEmpty()) given.putStringArray(info.packageName, scopes.toArray(new String[0]));
                } catch (RuntimeException e) {
                    // Not for this app
                }
            }
        }
        r.putBundle("delegations", given);
        return r;
    }

    private static Bundle delegate(Context context, Bundle args) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return PlusCommands.error("Needs Android 8 or later");
        String pkg = text(args, "package");
        if (pkg == null) return missing("package");
        if (!args.containsKey("scopes")) return missing("scopes");
        Object v = args.get("scopes");
        String[] scopes = v instanceof String[] ? (String[]) v : Api.splitList(String.valueOf(v));
        List<String> wanted = new ArrayList<>();
        List<String> known = availableScopes();
        for (String s : scopes) {
            if (s == null || s.isEmpty() || "none".equals(s)) continue;
            if (!known.contains(s)) return PlusCommands.error("Unknown or unavailable scope " + s);
            if (!wanted.contains(s)) wanted.add(s);
        }
        if (pkg.equals(context.getPackageName())) return PlusCommands.error("Shelter has these powers already");
        try {
            Plus.dpm(context).setDelegatedScopes(Plus.admin(context), pkg, wanted);
            DebugLog.d("Delegation: " + pkg + " -> " + wanted);
            Bundle r = PlusCommands.ok();
            r.putStringArray("scopes", wanted.toArray(new String[0]));
            return r;
        } catch (RuntimeException e) {
            DebugLog.e("Delegation: refused for " + pkg, e);
            return PlusCommands.error(String.valueOf(e.getMessage()));
        }
    }

    // ---- personal side ----

    @Override
    public Bundle handleMain(Context context, String method, Bundle args) {
        switch (method) {
            case M_FOLDERS:
                return AutoFolders.list(context);
            case M_FOLDER_PUT:
                return AutoFolders.put(text(args, "id"), text(args, "name"), args.getStringArray("packages"),
                        args.getBundle("labels"));
            case M_FOLDER_DELETE: {
                String id = text(args, "id");
                if (id == null) return missing("id");
                return AutoFolders.delete(id);
            }
            case M_FOLDER_OPEN: {
                String id = text(args, "id");
                if (id == null) id = AutoFolders.ALL;
                if (AutoFolders.name(context, id) == null) return PlusCommands.error("No folder with the id " + id);
                try {
                    context.startActivity(AutoFolders.openIntent(context, id));
                    return PlusCommands.ok();
                } catch (RuntimeException e) {
                    return PlusCommands.error(e.toString());
                }
            }
            case M_FOLDER_PIN: {
                String id = text(args, "id");
                if (id == null) id = AutoFolders.ALL;
                if (AutoFolders.name(context, id) == null) return PlusCommands.error("No folder with the id " + id);
                return AutoFolders.pinFolder(context, id) ? PlusCommands.ok()
                        : PlusCommands.error("The home screen app cannot add shortcuts");
            }
            case M_SHORTCUT: {
                String pkg = text(args, "package");
                if (pkg == null) return missing("package");
                String label = text(args, "label");
                if (label == null) label = AutoFolders.label(context, pkg);
                Integer color = AutoFolders.parseColor(text(args, "color"));
                if (color == null) return PlusCommands.error("color must be a colour name ("
                        + String.join(", ", AutoFolders.COLOR_NAMES) + "), #RRGGBB or none");
                return AutoFolders.pinApp(context, pkg, label, color) ? PlusCommands.ok()
                        : PlusCommands.error("The home screen app cannot add shortcuts");
            }
            case M_MODE_PHONE: {
                String id = text(args, "id"), name = text(args, "name");
                if (id == null && name == null) return missing("name");
                String phone = AutoPhone.cached(id, name);
                if (phone == null) return PlusCommands.error("That mode changes nothing on the phone, or "
                        + "Shelter's Modes page has not been opened since it was set");
                return phoneResult(context, AutoPhone.apply(context, phone));
            }
            case M_PHONE: {
                JSONObject o = new JSONObject();
                try {
                    for (String key : new String[]{"ringer", "dnd"}) {
                        String v = text(args, key);
                        if (v != null) o.put(key, v);
                    }
                    for (String key : new String[]{"brightness", "media"}) {
                        if (args.get(key) instanceof Integer) o.put(key, args.getInt(key));
                    }
                } catch (JSONException e) {
                    return PlusCommands.error(e.toString());
                }
                if (o.length() == 0) return missing("ringer, dnd, brightness or media");
                if (o.has("ringer") && !Arrays.asList(AutoPhone.RINGER).contains(o.optString("ringer"))) {
                    return PlusCommands.error("ringer must be normal, vibrate or silent");
                }
                if (o.has("dnd") && !Arrays.asList(AutoPhone.DND).contains(o.optString("dnd"))) {
                    return PlusCommands.error("dnd must be off, priority, alarms or none");
                }
                return phoneResult(context, AutoPhone.apply(context, o.toString()));
            }
            case M_SETUP_EXPORT: {
                String id = text(args, "id");
                if (id == null) return missing("id");
                return AutoShare.exportFolder(context, id);
            }
            case M_SETUP_IMPORT: {
                String code = text(args, "code");
                if (code == null) return missing("code");
                return AutoShare.importMain(context, code);
            }
            default:
                return null;
        }
    }

    private static Bundle phoneResult(Context context, List<String> failed) {
        if (failed.isEmpty()) return PlusCommands.ok();
        Bundle r = PlusCommands.error("Not allowed to change: " + String.join(", ", failed)
                + " (give Shelter the access on its Power tools page)");
        r.putStringArray("failed", failed.toArray(new String[0]));
        return r;
    }
}
