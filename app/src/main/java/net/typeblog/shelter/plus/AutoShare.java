package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// "Share a set-up": a mode, a rule or a work folder as a short text (and a QR code of it) that a
// friend can import into their own Shelter. Nothing leaves the phone by itself: the user shares
// the text however they like. Modes and rules live in the work profile, folders on the personal
// side; codes say which kind they are.
//
//   SHELTER-SETUP:1:<base64url of {"kind": "mode" | "rule" | "folder", "data": {...}}>
public final class AutoShare {
    private AutoShare() {
    }

    static final String PREFIX = "SHELTER-SETUP:1:";

    static String encode(String kind, JSONObject data) throws JSONException {
        JSONObject o = new JSONObject().put("kind", kind).put("data", data);
        return PREFIX + Base64.encodeToString(o.toString().getBytes(StandardCharsets.UTF_8),
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    // The code's {"kind", "data"}, or null if it is not a set-up code
    public static JSONObject decode(String code) {
        if (code == null) return null;
        String t = code.trim();
        int at = t.indexOf(PREFIX);
        if (at < 0) return null;
        t = t.substring(at + PREFIX.length()).split("\\s")[0];
        try {
            JSONObject o = new JSONObject(new String(Base64.decode(t, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING),
                    StandardCharsets.UTF_8));
            if (!o.has("kind") || o.optJSONObject("data") == null) return null;
            return o;
        } catch (IllegalArgumentException | JSONException e) {
            return null;
        }
    }

    private static String modeName(String id) {
        Modes.Mode m = Modes.find(id);
        return m == null ? "" : m.name;
    }

    private static String modeId(String name) {
        for (Modes.Mode m : Modes.all()) if (m.name.equalsIgnoreCase(name)) return m.id;
        return null;
    }

    // ---- work profile: modes and rules ----

    // withFilters: also the app settings a mode changes (they can hold accounts or server
    // addresses, so only when the user chose it on Shelter's screen)
    static Bundle export(Context context, String kind, String id, boolean withFilters) {
        try {
            if ("mode".equals(kind)) {
                Modes.Mode m = Modes.find(id);
                if (m == null) {
                    String byName = modeId(id == null ? "" : id);
                    m = byName == null ? null : Modes.find(byName);
                }
                if (m == null) return PlusCommands.error("Unknown mode");
                JSONObject d = new JSONObject();
                d.put("name", m.name);
                d.put("apps", new JSONArray(m.apps));
                d.put("kids", m.kids);
                d.put("minute", m.minute);
                d.put("days", m.days);
                if (!m.phone.isEmpty()) d.put("phone", m.phone);
                if (withFilters && !m.filters.isEmpty()) d.put("filters", m.filters);
                Bundle r = code(encode("mode", d), m.name);
                r.putBoolean("filtersLeftOut", !withFilters && !m.filters.isEmpty());
                return r;
            }
            if ("rule".equals(kind)) {
                Rules.Rule r = Rules.find(id);
                if (r == null) return PlusCommands.error("No rule with the id " + id);
                JSONObject d = new JSONObject();
                d.put("trigger", r.trigger);
                d.put("arg", r.arg);
                d.put("minute", r.minute);
                // Modes are named in a code: their ids mean nothing on another phone
                String action = r.action == null ? "" : r.action;
                if (action.startsWith("mode:")) action = "mode-name:" + modeName(action.substring(5));
                d.put("action", action);
                JSONArray conditions = new JSONArray();
                for (String c : r.conditions) {
                    boolean not = c.startsWith("!");
                    String s = not ? c.substring(1) : c;
                    if (s.startsWith("mode:") && s.length() > 5) s = "mode-name:" + modeName(s.substring(5));
                    conditions.put((not ? "!" : "") + s);
                }
                d.put("conditions", conditions);
                return code(encode("rule", d), ruleTitle(context, r));
            }
            return PlusCommands.error("kind must be mode or rule (folders: main.setupExport)");
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }
    }

    // The rule as the Rules page shows it: When the phone starts charging: switch to the mode "Work"
    private static String ruleTitle(Context context, Rules.Rule r) {
        try {
            Bundle b = new Bundle();
            b.putString("trigger", r.trigger);
            b.putString("arg", r.arg == null ? "" : r.arg);
            b.putInt("minute", r.minute);
            b.putString("action", r.action);
            ArrayList<Bundle> modes = new ArrayList<>();
            for (Modes.Mode m : Modes.all()) {
                Bundle mb = new Bundle();
                mb.putString("id", m.id);
                mb.putString("name", m.name);
                modes.add(mb);
            }
            return net.typeblog.shelter.ui.RulesPage.ruleTitle(context, b, modes, pkg -> Plus.label(context, pkg));
        } catch (RuntimeException e) {
            return r.trigger + ": " + r.action;
        }
    }

    private static Bundle code(String code, String title) {
        Bundle r = PlusCommands.ok();
        r.putString("code", code);
        r.putString("title", title);
        return r;
    }

    private static boolean installed(Context context, String pkg) {
        try {
            ApplicationInfo info = context.getPackageManager().getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            return (info.flags & ApplicationInfo.FLAG_INSTALLED) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // A mode's code may bring a schedule, kids mode, phone settings and app settings besides its
    // apps. Each is only added when asked for (Shelter's import screen shows them all first),
    // the way imported rules start paused: nothing a stranger's code holds runs by itself.
    static Bundle importWork(Context context, String code, boolean withSchedule, boolean withKids,
                             boolean withPhone, boolean withFilters) {
        JSONObject o = decode(code);
        if (o == null) return PlusCommands.error("Not a set-up code");
        String kind = o.optString("kind");
        JSONObject d = o.optJSONObject("data");
        try {
            if ("mode".equals(kind)) {
                String name = d.optString("name", "?");
                Set<String> names = new HashSet<>();
                for (Modes.Mode m : Modes.all()) names.add(m.name.toLowerCase(java.util.Locale.ROOT));
                String unique = name;
                for (int i = 2; names.contains(unique.toLowerCase(java.util.Locale.ROOT)); i++) unique = name + " " + i;
                // Only the apps this work profile has
                JSONArray apps = d.optJSONArray("apps");
                List<String> found = new ArrayList<>();
                int total = apps == null ? 0 : apps.length();
                for (int i = 0; i < total; i++) if (installed(context, apps.optString(i))) found.add(apps.optString(i));
                // What the code holds besides the apps, and what of it is left out
                List<String> leftOut = new ArrayList<>();
                int minute = d.optInt("minute", -1), days = d.optInt("days", 0x7f);
                boolean hasSchedule = minute >= 0 && minute < 24 * 60 && days != 0;
                if (hasSchedule && !withSchedule) leftOut.add("schedule");
                boolean kids = d.optBoolean("kids", false);
                if (kids && !withKids) leftOut.add("kids");
                String phone = d.optString("phone", "");
                if (!phone.isEmpty() && !withPhone) leftOut.add("phone");
                String filters = d.optString("filters", "");
                JSONObject filterObject = AutoConfigs.objectOrNull(filters);
                if (filterObject == null || filterObject.length() == 0) filters = "";
                if (!filters.isEmpty() && !withFilters) leftOut.add("filters");
                Bundle mode = new Bundle();
                mode.putString("name", unique);
                mode.putStringArray("apps", found.toArray(new String[0]));
                mode.putBoolean("kids", kids && withKids);
                mode.putInt("minute", hasSchedule && withSchedule ? minute : -1);
                mode.putInt("days", hasSchedule && withSchedule ? days : 0x7f);
                mode.putString("phone", withPhone ? phone : "");
                mode.putString("filters", withFilters ? filters : "");
                Bundle args = new Bundle();
                args.putBundle("mode", mode);
                Bundle r = Modes.put(context, args, true);
                if (!r.getBoolean("ok")) return r;
                r.putString("kind", "mode");
                r.putString("name", unique);
                r.putInt("apps", found.size());
                r.putInt("appsInCode", total);
                r.putStringArray("leftOut", leftOut.toArray(new String[0]));
                return r;
            }
            if ("rule".equals(kind)) {
                Bundle rule = new Bundle();
                rule.putString("trigger", d.optString("trigger"));
                rule.putString("arg", d.optString("arg", ""));
                if (d.optInt("minute", -1) >= 0) rule.putInt("minute", d.optInt("minute"));
                String action = d.optString("action");
                if (action.startsWith("mode-name:")) {
                    String id = modeId(action.substring(10));
                    if (id == null) return PlusCommands.error("This rule switches to the mode \""
                            + action.substring(10) + "\": import or create that mode first");
                    action = "mode:" + id;
                }
                rule.putString("action", action);
                JSONArray c = d.optJSONArray("conditions");
                List<String> conditions = new ArrayList<>();
                if (c != null) {
                    for (int i = 0; i < c.length(); i++) {
                        String s = c.optString(i);
                        boolean not = s.startsWith("!");
                        String t = not ? s.substring(1) : s;
                        if (t.startsWith("mode-name:")) {
                            String id = modeId(t.substring(10));
                            if (id == null) return PlusCommands.error("This rule looks at the mode \""
                                    + t.substring(10) + "\": import or create that mode first");
                            t = "mode:" + id;
                        }
                        conditions.add((not ? "!" : "") + t);
                    }
                }
                rule.putStringArray("conditions", conditions.toArray(new String[0]));
                // Imported rules start paused: the user looks at them first
                rule.putBoolean("enabled", false);
                Bundle r = Rules.put(context, rule);
                if (r.getBoolean("ok")) r.putString("kind", "rule");
                return r;
            }
            return PlusCommands.error("This code is for the personal side (main.setupImport)");
        } catch (RuntimeException e) {
            return PlusCommands.error(e.toString());
        }
    }

    // ---- personal side: folders ----

    static Bundle exportFolder(Context context, String id) {
        if (AutoFolders.ALL.equals(id)) return PlusCommands.error("The folder of all work apps needs no sharing");
        JSONObject f = AutoFolders.folder(id);
        if (f == null) return PlusCommands.error("No folder with the id " + id);
        try {
            JSONObject d = new JSONObject();
            d.put("name", f.optString("name"));
            d.put("apps", f.optJSONArray("apps") == null ? new JSONArray() : f.optJSONArray("apps"));
            return code(encode("folder", d), f.optString("name"));
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }
    }

    static Bundle importMain(Context context, String code) {
        JSONObject o = decode(code);
        if (o == null) return PlusCommands.error("Not a set-up code");
        if (!"folder".equals(o.optString("kind"))) {
            return PlusCommands.error("This code is for the work profile (plus.setupImport)");
        }
        JSONObject d = o.optJSONObject("data");
        JSONArray apps = d.optJSONArray("apps");
        String[] pkgs = new String[apps == null ? 0 : apps.length()];
        for (int i = 0; i < pkgs.length; i++) pkgs[i] = apps.optString(i);
        // A name that is taken gets " 2" (" 3"...), as an imported mode does
        String name = d.optString("name", "?").trim();
        if (name.isEmpty()) name = "?";
        Set<String> names = new HashSet<>();
        names.add(context.getString(net.typeblog.shelter.R.string.auto_folder_all).toLowerCase(java.util.Locale.ROOT));
        JSONArray folders = AutoFolders.folders();
        for (int i = 0; i < folders.length(); i++) {
            JSONObject f = folders.optJSONObject(i);
            if (f != null) names.add(f.optString("name").trim().toLowerCase(java.util.Locale.ROOT));
        }
        String unique = name;
        for (int i = 2; names.contains(unique.toLowerCase(java.util.Locale.ROOT)); i++) unique = name + " " + i;
        Bundle r = AutoFolders.put(null, unique, pkgs, null);
        if (r.getBoolean("ok")) {
            r.putString("kind", "folder");
            r.putString("name", unique);
        }
        return r;
    }
}
