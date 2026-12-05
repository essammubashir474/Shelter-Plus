package net.typeblog.shelter.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Bundle;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatAuto;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

// The settings one work app offers to whoever manages it ("managed configurations"), to read and
// change (feature 82); or, for a mode, the settings that mode changes while it is on (83).
public class AutoConfigPage extends PlusPage {
    private static final String ARG_PACKAGE = "package", ARG_LABEL = "label", ARG_MODE = "mode", ARG_MODE_NAME = "modeName";

    static AutoConfigPage of(String pkg, String label, String modeId, String modeName) {
        AutoConfigPage page = new AutoConfigPage();
        Bundle b = new Bundle();
        b.putString(ARG_PACKAGE, pkg);
        b.putString(ARG_LABEL, label);
        b.putString(ARG_MODE, modeId);
        b.putString(ARG_MODE_NAME, modeName);
        page.setArguments(b);
        return page;
    }

    @Override
    protected int getTitle() {
        return R.string.auto_cfg_title;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_power;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_tune;
    }

    @Override
    protected int[] openSections() {
        return new int[]{R.string.auto_cfg_quick, R.string.auto_cfg_settings};
    }

    // Settings listed before "Show all" (the whole list on its own screen)
    private static final int SETTINGS_SHOWN = 5;

    private String mPkg, mLabel, mMode, mModeName;
    private JSONArray mSchema = new JSONArray();
    // The values shown: the app's settings, or the ones the mode changes
    private JSONObject mValues = new JSONObject();

    @Override
    protected void build(PreferenceScreen screen) {
        Bundle a = getArguments() == null ? new Bundle() : getArguments();
        mPkg = a.getString(ARG_PACKAGE);
        mLabel = a.getString(ARG_LABEL, mPkg);
        mMode = a.getString(ARG_MODE);
        mModeName = a.getString(ARG_MODE_NAME, "");
        // The app in one line; what a change does behind Learn more
        HeroPreference hero = hero(screen,
                mMode == null ? getString(R.string.auto_cfg_lead, mLabel) : getString(R.string.auto_cfg_mode_lead, mLabel, mModeName),
                mMode == null ? getString(R.string.auto_cfg_intro, mLabel)
                        : getString(R.string.auto_cfg_mode_intro, mLabel, mModeName));
        Bundle s = work(FeatAuto.CFG_SCHEMA, args("package", mPkg));
        if (s == null || !s.getBoolean("ok")) {
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        try {
            mSchema = new JSONArray(s.getString("schema", "[]"));
        } catch (JSONException e) {
            mSchema = new JSONArray();
        }
        boolean filterActive = false;
        if (mMode == null) {
            Bundle v = work(FeatAuto.CFG_GET, args("package", mPkg));
            mValues = parse(v == null ? null : v.getString("config"));
            filterActive = v != null && v.getBoolean("modeFilterActive");
        } else {
            mValues = modeFilter();
        }

        // An app with no settings: say only that (not "Nothing set yet" as well)
        if (mSchema.length() == 0) {
            hero.status(getString(R.string.auto_cfg_status_empty), HeroPreference.TONE_NORMAL);
            text(screen, getString(R.string.auto_cfg_empty));
            return;
        }
        hero.status(mValues.length() == 0 ? getString(R.string.auto_cfg_status_none)
                : getResources().getQuantityString(R.plurals.auto_cfg_status_n, mValues.length(), mValues.length()),
                HeroPreference.TONE_NORMAL);
        if (filterActive) text(screen, getString(R.string.auto_cfg_filter_active));

        JSONObject preset = saferBrowsing();
        if (preset.length() > 0) {
            PreferenceCategory quick = section(screen, R.string.auto_cfg_quick);
            item(quick, R.string.auto_cfg_safer, R.string.auto_cfg_safer_desc, R.string.auto_cfg_safer_desc_short,
                    R.drawable.ic_p_kids, () ->
                    confirm(getString(R.string.auto_cfg_safer), getString(R.string.auto_cfg_safer_confirm, mLabel),
                            getString(R.string.auto_cfg_apply), () -> setValues(preset, true)));
        }

        // Each setting: its value first; the app's description of it on a long press and the
        // section's (i). On the page itself the ones set come first, then "Show all".
        PreferenceCategory list = section(screen, R.string.auto_cfg_settings);
        List<JSONObject> entries = new ArrayList<>();
        for (int i = 0; i < mSchema.length(); i++) {
            JSONObject e = mSchema.optJSONObject(i);
            if (e == null || e.optString("key").isEmpty()) continue;
            entries.add(e);
        }
        boolean whole = mOnly == R.string.auto_cfg_settings || entries.size() <= SETTINGS_SHOWN + 1;
        List<JSONObject> shown = entries;
        if (!whole) {
            shown = new ArrayList<>();
            for (JSONObject e : entries) if (mValues.has(e.optString("key"))) shown.add(e);
            for (JSONObject e : entries) if (!mValues.has(e.optString("key"))) shown.add(e);
            shown = shown.subList(0, SETTINGS_SHOWN);
        }
        for (JSONObject e : shown) {
            androidx.preference.Preference row = item(list, e.optString("title", e.optString("key")), describe(e),
                    R.drawable.ic_p_tune, () -> edit(e));
            if (!e.optString("description").isEmpty()) details(row, e.optString("description"));
        }
        if (!whole) {
            item(list, getResources().getQuantityString(R.plurals.plus_show_all_n, entries.size(), entries.size()), null,
                    R.drawable.ic_p_list, () -> openSection(R.string.auto_cfg_settings));
        }

        PreferenceCategory more = section(screen, R.string.auto_cfg_more);
        item(more, R.string.auto_cfg_copy, R.string.auto_cfg_copy_desc, R.drawable.ic_p_sharing, () -> {
            ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
            clipboard.setPrimaryClip(ClipData.newPlainText("Shelter", mValues.toString()));
            toast(getString(R.string.auto_share_copied));
        });
        item(more, R.string.auto_cfg_paste, R.string.auto_cfg_paste_desc, R.drawable.ic_p_download, this::paste);
        item(more, mMode == null ? R.string.auto_cfg_clear : R.string.auto_cfg_clear_mode,
                mMode == null ? R.string.auto_cfg_clear_desc : R.string.auto_cfg_clear_mode_desc, R.drawable.ic_p_delete,
                () -> confirmDanger(getString(mMode == null ? R.string.auto_cfg_clear : R.string.auto_cfg_clear_mode),
                        getString(mMode == null ? R.string.auto_cfg_clear_confirm : R.string.auto_cfg_clear_mode_confirm, mLabel),
                        getString(R.string.auto_cfg_apply), () -> {
                            if (mMode == null) {
                                // While a kids mode is on, only the owner may change app
                                // settings (asOwner asks)
                                asOwner(FeatAuto.CFG_CLEAR, args("package", mPkg), r -> refresh());
                            } else {
                                // While a kids mode is on, only the owner may change a mode's
                                // app settings (asOwner asks)
                                asOwner(FeatAuto.MODE_FILTER, args("id", mMode, "package", mPkg, "config", ""),
                                        r -> refresh());
                            }
                        }));
        // Behind the hero's Learn more
        note(screen, getString(R.string.auto_cfg_note));
    }

    private static JSONObject parse(String json) {
        try {
            return json == null || json.isEmpty() ? new JSONObject() : new JSONObject(json);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    // The settings the mode gives this app (plus.modes only says which apps a mode changes)
    private JSONObject modeFilter() {
        Bundle r = work(FeatAuto.CFG_GET, args("package", mPkg, "mode", mMode));
        return parse(r == null || !r.getBoolean("ok") ? null : r.getString("config"));
    }

    // Chrome and the browsers built on it (Brave, Edge, Vivaldi...) share these setting names
    private JSONObject saferBrowsing() {
        JSONObject out = new JSONObject();
        try {
            for (int i = 0; i < mSchema.length(); i++) {
                JSONObject e = mSchema.optJSONObject(i);
                if (e == null) continue;
                switch (e.optString("key")) {
                    case "IncognitoModeAvailability": // 1 = incognito off
                    case "ForceYouTubeRestrict":       // 1 = moderate restricted mode
                    case "SafeSitesFilterBehavior":    // 1 = filter adult sites
                        out.put(e.optString("key"), 1);
                        break;
                    case "ForceGoogleSafeSearch":
                    case "ForceSafeSearch":
                        out.put(e.optString("key"), true);
                        break;
                    default:
                        break;
                }
            }
        } catch (JSONException e) {
            // Leave out
        }
        return out;
    }

    // ---- showing values ----

    private String choiceLabel(JSONObject entry, String value) {
        JSONArray choices = entry.optJSONArray("choices");
        if (choices != null) {
            for (int i = 0; i < choices.length(); i++) {
                JSONObject c = choices.optJSONObject(i);
                if (c != null && value.equals(c.optString("value"))) return c.optString("label", value);
            }
        }
        return value;
    }

    private String show(JSONObject entry, Object v) {
        String type = entry.optString("type");
        if (v instanceof Boolean) return getString((Boolean) v ? R.string.auto_cfg_on : R.string.auto_cfg_off);
        if (v instanceof JSONArray && "multi".equals(type)) {
            JSONArray a = (JSONArray) v;
            List<String> names = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) names.add(choiceLabel(entry, a.optString(i)));
            return names.isEmpty() ? getString(R.string.auto_cfg_nothing) : ShortText.join(requireContext(), names);
        }
        if (v instanceof JSONArray) return getResources().getQuantityString(R.plurals.auto_cfg_items, ((JSONArray) v).length(),
                ((JSONArray) v).length());
        if (v instanceof JSONObject) return getString(R.string.auto_cfg_group);
        return choiceLabel(entry, String.valueOf(v));
    }

    private String describe(JSONObject entry) {
        String key = entry.optString("key");
        if (mValues.has(key)) return getString(mMode == null ? R.string.auto_cfg_now : R.string.auto_cfg_mode_sets,
                show(entry, mValues.opt(key)));
        if (mMode != null) return getString(R.string.auto_cfg_mode_unchanged);
        if (entry.has("default")) return getString(R.string.auto_cfg_default, show(entry, entry.opt("default")));
        return getString(R.string.auto_cfg_not_set);
    }

    // ---- changing values ----

    private void setValues(JSONObject values, boolean merge) {
        if (mMode == null) {
            // While a kids mode is on, only the owner may change app settings (asOwner asks)
            asOwner(FeatAuto.CFG_SET, args("package", mPkg, "config", values.toString(), "merge", merge),
                    r -> refresh());
            return;
        }
        // A copy: if the owner's unlock is not given, the page keeps what is really set
        JSONObject filter;
        try {
            filter = merge ? new JSONObject(mValues.toString()) : new JSONObject();
            java.util.Iterator<String> keys = values.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (values.get(k) == JSONObject.NULL) filter.remove(k);
                else filter.put(k, values.get(k));
            }
        } catch (JSONException e) {
            return;
        }
        // While a kids mode is on, only the owner may change a mode's app settings (asOwner asks)
        asOwner(FeatAuto.MODE_FILTER, args("id", mMode, "package", mPkg, "config", filter.toString()),
                r -> refresh());
    }

    private void setValue(String key, Object value) {
        try {
            setValues(new JSONObject().put(key, value == null ? JSONObject.NULL : value), true);
        } catch (JSONException e) {
            // Not possible for these values
        }
    }

    private void edit(JSONObject entry) {
        String key = entry.optString("key");
        String title = entry.optString("title", key);
        String type = entry.optString("type");
        Object current = mValues.opt(key);
        String unset = getString(mMode == null ? R.string.auto_cfg_unset : R.string.auto_cfg_mode_leave);
        switch (type) {
            case "bool": {
                String[] options = {getString(R.string.auto_cfg_on), getString(R.string.auto_cfg_off), unset};
                int checked = current instanceof Boolean ? ((Boolean) current ? 0 : 1) : 2;
                chooseOne(title, options, checked, which -> setValue(key, which == 2 ? null : (Object) (which == 0)));
                break;
            }
            case "choice": {
                JSONArray choices = entry.optJSONArray("choices");
                int n = choices == null ? 0 : choices.length();
                String[] options = new String[n + 1];
                int checked = n;
                for (int i = 0; i < n; i++) {
                    JSONObject c = choices.optJSONObject(i);
                    options[i] = c == null ? "?" : c.optString("label", c.optString("value"));
                    if (c != null && current != null && c.optString("value").equals(String.valueOf(current))) checked = i;
                }
                options[n] = unset;
                chooseOne(title, options, checked, which -> setValue(key,
                        which == n ? null : choices.optJSONObject(which).optString("value")));
                break;
            }
            case "multi": {
                JSONArray choices = entry.optJSONArray("choices");
                int n = choices == null ? 0 : choices.length();
                if (n == 0) {
                    editAsText(entry, current);
                    break;
                }
                String[] options = new String[n];
                boolean[] checked = new boolean[n];
                List<String> now = new ArrayList<>();
                if (current instanceof JSONArray) {
                    for (int i = 0; i < ((JSONArray) current).length(); i++) now.add(((JSONArray) current).optString(i));
                }
                for (int i = 0; i < n; i++) {
                    JSONObject c = choices.optJSONObject(i);
                    options[i] = c == null ? "?" : c.optString("label", c.optString("value"));
                    checked[i] = c != null && now.contains(c.optString("value"));
                }
                new AlertDialog.Builder(requireContext())
                        .setCustomTitle(dialogTitle(title))
                        .setMultiChoiceItems(options, checked, (d, which, isChecked) -> checked[which] = isChecked)
                        .setPositiveButton(android.R.string.ok, (d, w) -> {
                            JSONArray chosen = new JSONArray();
                            for (int i = 0; i < n; i++) if (checked[i]) chosen.put(choices.optJSONObject(i).optString("value"));
                            setValue(key, chosen);
                        })
                        .setNeutralButton(unset, (d, w) -> setValue(key, null))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                break;
            }
            case "int":
                input(title, getString(R.string.auto_cfg_number_hint), current == null ? "" : String.valueOf(current), true, t -> {
                    if (t.isEmpty()) {
                        setValue(key, null);
                        return;
                    }
                    try {
                        setValue(key, Integer.parseInt(t));
                    } catch (NumberFormatException e) {
                        toast(getString(R.string.auto_cfg_bad_number));
                    }
                });
                break;
            case "string":
                input(title, getString(R.string.auto_cfg_text_hint), current == null ? "" : String.valueOf(current), false,
                        t -> setValue(key, t.isEmpty() ? null : t));
                break;
            default:
                // Groups, lists of groups and hidden settings: as JSON
                editAsText(entry, current);
                break;
        }
    }

    private void editAsText(JSONObject entry, Object current) {
        String key = entry.optString("key");
        input(entry.optString("title", key), getString(R.string.auto_cfg_json_hint), current == null ? "" : String.valueOf(current),
                false, t -> {
                    if (t.isEmpty()) {
                        setValue(key, null);
                        return;
                    }
                    String type = entry.optString("type");
                    try {
                        Object v = t.startsWith("{") ? new JSONObject(t) : t.startsWith("[") ? new JSONArray(t) : t;
                        if (("bundle".equals(type) && !(v instanceof JSONObject))
                                || ("bundle_array".equals(type) && !(v instanceof JSONArray))) {
                            toast(getString(R.string.auto_cfg_bad_json));
                            return;
                        }
                        setValue(key, v);
                    } catch (JSONException e) {
                        toast(getString(R.string.auto_cfg_bad_json));
                    }
                });
    }

    private void paste() {
        String text = null;
        try {
            ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
            ClipData data = clipboard.getPrimaryClip();
            if (data != null && data.getItemCount() > 0 && data.getItemAt(0).getText() != null) {
                text = data.getItemAt(0).getText().toString().trim();
            }
        } catch (RuntimeException e) {
            // Nothing to paste
        }
        JSONObject values;
        try {
            values = new JSONObject(text == null ? "" : text);
        } catch (JSONException e) {
            message(getString(R.string.auto_cfg_paste), getString(R.string.auto_cfg_paste_none));
            return;
        }
        confirm(getString(R.string.auto_cfg_paste), getResources().getQuantityString(R.plurals.auto_cfg_paste_confirm_n,
                        values.length(), values.length(), mLabel),
                getString(R.string.auto_cfg_apply), () -> setValues(values, false));
    }
}
