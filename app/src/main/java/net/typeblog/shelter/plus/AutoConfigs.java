package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.RestrictionEntry;
import android.content.RestrictionsManager;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;

import net.typeblog.shelter.util.DebugLog;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

// App settings ("managed configurations"): the settings an app publishes for whoever manages it
// (Chrome: incognito, SafeSearch, blocked sites; Brave, Edge, Gboard...). Shelter owns the work
// profile, so it may set them for work apps. Each app decides which settings it honours.
// Also "mode filters": settings a mode changes while it is on, put back when it ends.
// Work profile only.
public final class AutoConfigs {
    private AutoConfigs() {
    }

    private static final String META = "android.content.APP_RESTRICTIONS";
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    // package -> the settings it had before a mode filter changed them (JSON)
    private static final String PREF_SAVED = "plus_auto_cfg_saved";

    // ---- which apps have settings, and what they are ----

    static Bundle apps(Context context) {
        PackageManager pm = context.getPackageManager();
        List<Object[]> rows = new ArrayList<>();
        int flags = PackageManager.GET_META_DATA | PackageManager.MATCH_UNINSTALLED_PACKAGES
                | PackageManager.MATCH_DISABLED_COMPONENTS;
        for (ApplicationInfo info : pm.getInstalledApplications(flags)) {
            if (info.packageName.equals(context.getPackageName())) continue;
            if ((info.flags & ApplicationInfo.FLAG_INSTALLED) == 0) continue;
            if (info.metaData == null || !info.metaData.containsKey(META)) continue;
            boolean set = false;
            try {
                Bundle current = Plus.dpm(context).getApplicationRestrictions(Plus.admin(context), info.packageName);
                set = current != null && !current.isEmpty();
            } catch (RuntimeException e) {
                // Unknown
            }
            rows.add(new Object[]{info.packageName, net.typeblog.shelter.util.AppLocales.label(pm, info).toString(), set});
        }
        rows.sort((a, b) -> ((String) a[1]).compareToIgnoreCase((String) b[1]));
        String[] pkgs = new String[rows.size()], labels = new String[rows.size()];
        boolean[] set = new boolean[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            pkgs[i] = (String) rows.get(i)[0];
            labels[i] = (String) rows.get(i)[1];
            set[i] = (Boolean) rows.get(i)[2];
        }
        Bundle r = PlusCommands.ok();
        r.putStringArray("packages", pkgs);
        r.putStringArray("labels", labels);
        r.putBooleanArray("configured", set);
        return r;
    }

    // The settings an app declares, as JSON: a list of {key, type, title, description, choices,
    // default, children}. type: bool, int, string, choice, multi, bundle, bundle_array, hidden.
    static JSONArray schema(Context context, String pkg) {
        try {
            RestrictionsManager rm = context.getSystemService(RestrictionsManager.class);
            List<RestrictionEntry> entries = rm == null ? null : rm.getManifestRestrictions(pkg);
            if (entries != null) return entriesToJson(entries);
        } catch (RuntimeException | JSONException e) {
            // A frozen app is "not installed" for RestrictionsManager: read its file ourselves
        }
        try {
            return readManifestRestrictions(context, pkg);
        } catch (Exception e) {
            DebugLog.e("App settings: could not read the settings of " + pkg, e);
            return new JSONArray();
        }
    }

    private static String typeName(int type) {
        switch (type) {
            case RestrictionEntry.TYPE_BOOLEAN:
                return "bool";
            case RestrictionEntry.TYPE_CHOICE:
            case 3: // TYPE_CHOICE_LEVEL (hidden)
                return "choice";
            case RestrictionEntry.TYPE_MULTI_SELECT:
                return "multi";
            case RestrictionEntry.TYPE_INTEGER:
                return "int";
            case RestrictionEntry.TYPE_STRING:
                return "string";
            case 7: // RestrictionEntry.TYPE_BUNDLE (Android 6)
                return "bundle";
            case 8: // RestrictionEntry.TYPE_BUNDLE_ARRAY (Android 6)
                return "bundle_array";
            default:
                return "hidden";
        }
    }

    private static JSONArray entriesToJson(List<RestrictionEntry> entries) throws JSONException {
        JSONArray out = new JSONArray();
        for (RestrictionEntry e : entries) {
            JSONObject o = new JSONObject();
            o.put("key", e.getKey());
            String type = typeName(e.getType());
            o.put("type", type);
            o.put("title", e.getTitle() == null ? e.getKey() : e.getTitle());
            if (e.getDescription() != null) o.put("description", e.getDescription());
            String[] labels = e.getChoiceEntries(), values = e.getChoiceValues();
            if (values != null) {
                JSONArray choices = new JSONArray();
                for (int i = 0; i < values.length; i++) {
                    choices.put(new JSONObject().put("value", values[i])
                            .put("label", labels != null && i < labels.length ? labels[i] : values[i]));
                }
                o.put("choices", choices);
            }
            switch (type) {
                case "bool":
                    o.put("default", e.getSelectedState());
                    break;
                case "int":
                    o.put("default", e.getIntValue());
                    break;
                case "string":
                case "choice":
                    if (e.getSelectedString() != null) o.put("default", e.getSelectedString());
                    break;
                case "multi":
                    if (e.getAllSelectedStrings() != null) o.put("default", new JSONArray(e.getAllSelectedStrings()));
                    break;
                default:
                    break;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && e.getRestrictions() != null) {
                o.put("children", entriesToJson(java.util.Arrays.asList(e.getRestrictions())));
            }
            out.put(o);
        }
        return out;
    }

    // The same as RestrictionsManager.getManifestRestrictions, for apps it cannot see (frozen)
    private static JSONArray readManifestRestrictions(Context context, String pkg) throws Exception {
        PackageManager pm = context.getPackageManager();
        ApplicationInfo info = pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA
                | PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS);
        if (info.metaData == null || !info.metaData.containsKey(META)) return new JSONArray();
        Resources res = pm.getResourcesForApplication(info);
        try (XmlResourceParser xml = res.getXml(info.metaData.getInt(META))) {
            int event;
            while ((event = xml.next()) != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && "restrictions".equals(xml.getName())) {
                    return readChildren(xml, res);
                }
            }
        }
        return new JSONArray();
    }

    // Reads the <restriction> elements inside the current element, up to its end
    private static JSONArray readChildren(XmlResourceParser xml, Resources res) throws Exception {
        JSONArray out = new JSONArray();
        int depth = xml.getDepth();
        int event;
        while ((event = xml.next()) != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.END_TAG && xml.getDepth() == depth) break;
            if (event == XmlPullParser.START_TAG && "restriction".equals(xml.getName())) {
                out.put(readRestriction(xml, res));
            }
        }
        return out;
    }

    private static JSONObject readRestriction(XmlResourceParser xml, Resources res) throws Exception {
        String key = null, title = null, description = null;
        int type = 0, entriesId = 0, valuesId = 0, defaultIndex = -1;
        for (int i = 0; i < xml.getAttributeCount(); i++) {
            int attr = xml.getAttributeNameResource(i);
            String name = xml.getAttributeName(i);
            if (attr == android.R.attr.key || "key".equals(name)) key = text(xml, i, res);
            else if (attr == android.R.attr.title || "title".equals(name)) title = text(xml, i, res);
            else if (attr == android.R.attr.description || "description".equals(name)) description = text(xml, i, res);
            else if (attr == android.R.attr.restrictionType || "restrictionType".equals(name)) type = xml.getAttributeIntValue(i, 0);
            else if (attr == android.R.attr.entries || "entries".equals(name)) entriesId = xml.getAttributeResourceValue(i, 0);
            else if (attr == android.R.attr.entryValues || "entryValues".equals(name)) valuesId = xml.getAttributeResourceValue(i, 0);
            else if (attr == android.R.attr.defaultValue || "defaultValue".equals(name)) defaultIndex = i;
        }
        JSONObject o = new JSONObject();
        String typeName = typeName(type);
        o.put("key", key == null ? "" : key);
        o.put("type", typeName);
        o.put("title", title == null ? key : title);
        if (description != null) o.put("description", description);
        if (valuesId != 0) {
            String[] values = res.getStringArray(valuesId);
            String[] labels = entriesId != 0 ? res.getStringArray(entriesId) : values;
            JSONArray choices = new JSONArray();
            for (int i = 0; i < values.length; i++) {
                choices.put(new JSONObject().put("value", values[i]).put("label", i < labels.length ? labels[i] : values[i]));
            }
            o.put("choices", choices);
        }
        if (defaultIndex >= 0) {
            int ref = xml.getAttributeResourceValue(defaultIndex, 0);
            switch (typeName) {
                case "bool":
                    o.put("default", ref != 0 ? res.getBoolean(ref) : xml.getAttributeBooleanValue(defaultIndex, false));
                    break;
                case "int":
                    o.put("default", ref != 0 ? res.getInteger(ref) : xml.getAttributeIntValue(defaultIndex, 0));
                    break;
                case "multi":
                    if (ref != 0) o.put("default", new JSONArray(java.util.Arrays.asList(res.getStringArray(ref))));
                    break;
                default:
                    String v = text(xml, defaultIndex, res);
                    if (v != null) o.put("default", v);
                    break;
            }
        }
        if ("bundle".equals(typeName) || "bundle_array".equals(typeName)) {
            o.put("children", readChildren(xml, res));
        }
        return o;
    }

    private static String text(XmlResourceParser xml, int i, Resources res) {
        int ref = xml.getAttributeResourceValue(i, 0);
        if (ref != 0) {
            try {
                return res.getString(ref);
            } catch (Resources.NotFoundException e) {
                return null;
            }
        }
        return xml.getAttributeValue(i);
    }

    // ---- values: Bundle <-> JSON ----

    public static JSONObject toJson(Bundle b) {
        JSONObject o = new JSONObject();
        if (b == null) return o;
        for (String key : b.keySet()) {
            try {
                Object v = b.get(key);
                if (v instanceof Bundle) {
                    o.put(key, toJson((Bundle) v));
                } else if (v instanceof Parcelable[]) {
                    JSONArray a = new JSONArray();
                    for (Parcelable p : (Parcelable[]) v) if (p instanceof Bundle) a.put(toJson((Bundle) p));
                    o.put(key, a);
                } else if (v instanceof String[]) {
                    o.put(key, new JSONArray(java.util.Arrays.asList((String[]) v)));
                } else if (v instanceof Boolean || v instanceof Integer || v instanceof String || v instanceof Long) {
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

    private static JSONObject find(JSONArray schema, String key) {
        if (schema == null) return null;
        for (int i = 0; i < schema.length(); i++) {
            JSONObject e = schema.optJSONObject(i);
            if (e != null && key.equals(e.optString("key"))) return e;
        }
        return null;
    }

    // JSON to the Bundle the app expects, with the types its settings declare
    public static Bundle fromJson(JSONObject o, JSONArray schema) throws JSONException {
        Bundle b = new Bundle();
        Iterator<String> keys = o.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            Object v = o.get(key);
            if (v == JSONObject.NULL) continue;
            JSONObject entry = find(schema, key);
            String type = entry == null ? guess(v) : entry.optString("type");
            JSONArray children = entry == null ? null : entry.optJSONArray("children");
            switch (type) {
                case "bool":
                    b.putBoolean(key, v instanceof Boolean ? (Boolean) v : Boolean.parseBoolean(String.valueOf(v)));
                    break;
                case "int":
                    b.putInt(key, v instanceof Number ? ((Number) v).intValue() : Integer.parseInt(String.valueOf(v).trim()));
                    break;
                case "multi": {
                    JSONArray a = v instanceof JSONArray ? (JSONArray) v : new JSONArray().put(String.valueOf(v));
                    String[] s = new String[a.length()];
                    for (int i = 0; i < s.length; i++) s[i] = a.optString(i);
                    b.putStringArray(key, s);
                    break;
                }
                case "bundle":
                    if (v instanceof JSONObject) b.putBundle(key, fromJson((JSONObject) v, children));
                    break;
                case "bundle_array": {
                    if (!(v instanceof JSONArray)) break;
                    JSONArray a = (JSONArray) v;
                    // The items are described by the one bundle inside the array's entry
                    JSONArray itemSchema = null;
                    if (children != null && children.length() > 0 && children.optJSONObject(0) != null) {
                        itemSchema = children.optJSONObject(0).optJSONArray("children");
                    }
                    List<Bundle> items = new ArrayList<>();
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject item = a.optJSONObject(i);
                        // An item may arrive as the text of a JSON object (lists in "args" of
                        // the automation API become lists of text)
                        if (item == null && a.opt(i) instanceof String) item = objectOrNull((String) a.opt(i));
                        if (item != null) items.add(fromJson(item, itemSchema));
                    }
                    b.putParcelableArray(key, items.toArray(new Bundle[0]));
                    break;
                }
                default:
                    b.putString(key, String.valueOf(v));
                    break;
            }
        }
        return b;
    }

    // The JSON object written in a text, or null if the text is not one
    static JSONObject objectOrNull(String s) {
        String t = s == null ? "" : s.trim();
        if (!t.startsWith("{") || !t.endsWith("}")) return null;
        try {
            return new JSONObject(t);
        } catch (JSONException e) {
            return null;
        }
    }

    // The type of a value no declared setting describes
    private static String guess(Object v) {
        if (v instanceof Boolean) return "bool";
        if (v instanceof Integer || v instanceof Long) return "int";
        if (v instanceof JSONObject) return "bundle";
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v;
            return a.length() > 0 && a.opt(0) instanceof JSONObject ? "bundle_array" : "multi";
        }
        return "string";
    }

    // ---- reading and writing ----

    static Bundle current(Context context, String pkg) {
        try {
            Bundle b = Plus.dpm(context).getApplicationRestrictions(Plus.admin(context), pkg);
            return b == null ? new Bundle() : b;
        } catch (RuntimeException e) {
            DebugLog.e("App settings: could not read " + pkg, e);
            return new Bundle();
        }
    }

    private static boolean write(Context context, String pkg, Bundle settings) {
        try {
            Plus.dpm(context).setApplicationRestrictions(Plus.admin(context), pkg, settings);
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("App settings: could not set " + pkg, e);
            return false;
        }
    }

    static Bundle get(Context context, String pkg) {
        Bundle r = PlusCommands.ok();
        r.putString("config", toJson(current(context, pkg)).toString());
        r.putBoolean("modeFilterActive", Plus.getObject(PREF_SAVED).has(pkg));
        return r;
    }

    // The settings a mode gives one app (plus.appConfigGet with "mode")
    static Bundle getModeFilter(Modes.Mode mode, String pkg) {
        Bundle r = PlusCommands.ok();
        JSONObject f = filterOf(mode, pkg);
        r.putString("config", f == null ? "{}" : f.toString());
        r.putString("mode", mode.id);
        return r;
    }

    // Set an app's settings (merge: only the keys given change). While a mode filter holds some
    // of them, the filtered ones stay as the mode wants them, and the values to go back to
    // afterwards are updated too, except the filtered ones.
    static Bundle set(Context context, String pkg, String json, boolean merge) {
        try {
            JSONObject wanted = new JSONObject(json == null || json.trim().isEmpty() ? "{}" : json);
            JSONObject result = merge ? merged(toJson(current(context, pkg)), wanted) : wanted;
            JSONArray schema = schema(context, pkg);
            JSONObject saved = Plus.getObject(PREF_SAVED);
            JSONObject before = saved.optJSONObject(pkg);
            JSONObject filter = before == null ? null : filterOf(Modes.find(Modes.current()), pkg);
            // The mode that is on keeps its settings on top (also after "Clear all" or a paste)
            JSONObject live = filter == null ? result : merged(result, filter);
            if (!write(context, pkg, fromJson(live, schema))) return PlusCommands.error("Android refused the settings");
            if (before != null) {
                JSONObject keep = new JSONObject(result.toString());
                if (filter != null) {
                    Iterator<String> keys = filter.keys();
                    while (keys.hasNext()) {
                        String k = keys.next();
                        if (before.has(k)) keep.put(k, before.get(k));
                        else keep.remove(k);
                    }
                }
                saved.put(pkg, keep);
                Plus.putObject(PREF_SAVED, saved);
            }
            return PlusCommands.ok();
        } catch (JSONException | NumberFormatException e) {
            return PlusCommands.error("config is not valid JSON: " + e.getMessage());
        }
    }

    private static JSONObject merged(JSONObject base, JSONObject top) throws JSONException {
        JSONObject out = new JSONObject(base.toString());
        Iterator<String> keys = top.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            if (top.get(k) == JSONObject.NULL) out.remove(k);
            else out.put(k, top.get(k));
        }
        return out;
    }

    // ---- mode filters ----

    private static JSONObject filterOf(Modes.Mode mode, String pkg) {
        if (mode == null || mode.filters.isEmpty()) return null;
        try {
            JSONObject f = new JSONObject(mode.filters).optJSONObject(pkg);
            return f == null || f.length() == 0 ? null : f;
        } catch (JSONException e) {
            return null;
        }
    }

    // A mode was switched on (target; null = no mode): its filters take effect, and the apps it
    // does not filter get back the settings they had before a filter changed them
    static void applyModeFilters(Context context, Modes.Mode target) {
        JSONObject saved = Plus.getObject(PREF_SAVED);
        JSONObject filters;
        try {
            filters = target == null || target.filters.isEmpty() ? new JSONObject() : new JSONObject(target.filters);
        } catch (JSONException e) {
            filters = new JSONObject();
        }
        if (saved.length() == 0 && filters.length() == 0) return;
        Set<String> pkgs = new HashSet<>();
        for (Iterator<String> it = saved.keys(); it.hasNext(); ) pkgs.add(it.next());
        for (Iterator<String> it = filters.keys(); it.hasNext(); ) pkgs.add(it.next());
        boolean changed = false;
        for (String pkg : pkgs) {
            try {
                JSONObject filter = filters.optJSONObject(pkg);
                JSONArray schema = schema(context, pkg);
                if (filter != null && filter.length() > 0) {
                    if (!saved.has(pkg)) {
                        saved.put(pkg, toJson(current(context, pkg)));
                        changed = true;
                    }
                    write(context, pkg, fromJson(merged(saved.getJSONObject(pkg), filter), schema));
                } else if (saved.has(pkg)) {
                    write(context, pkg, fromJson(saved.getJSONObject(pkg), schema));
                    saved.remove(pkg);
                    changed = true;
                }
            } catch (JSONException | RuntimeException e) {
                DebugLog.e("Mode filters: could not handle " + pkg, e);
            }
        }
        if (changed) Plus.putObject(PREF_SAVED, saved);
        DebugLog.d("Mode filters: " + filters.length() + " app(s) changed by the mode");
    }

    // Set (json) or remove (empty) the settings a mode gives one app
    static Bundle setModeFilter(Context context, String modeId, String pkg, String json) {
        Modes.Mode mode = Modes.find(modeId);
        if (mode == null) return PlusCommands.error("Unknown mode");
        try {
            JSONObject filters = mode.filters.isEmpty() ? new JSONObject() : new JSONObject(mode.filters);
            JSONObject filter = json == null || json.trim().isEmpty() ? new JSONObject() : new JSONObject(json);
            if (filter.length() == 0) filters.remove(pkg);
            else filters.put(pkg, filter);
            Bundle m = mode.toBundle();
            m.putString("filters", filters.length() == 0 ? "" : filters.toString());
            Bundle args = new Bundle();
            args.putBundle("mode", m);
            return Modes.put(context, args, true);
        } catch (JSONException e) {
            return PlusCommands.error("config is not valid JSON: " + e.getMessage());
        }
    }
}
