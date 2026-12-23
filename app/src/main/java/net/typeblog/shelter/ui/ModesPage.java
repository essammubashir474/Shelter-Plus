package net.typeblog.shelter.ui;

import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.AutoPhone;
import net.typeblog.shelter.plus.FeatAuto;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.util.AppLock;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.ShizukuHelper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Modes: sets of apps that switch together (features 20-25 and 46)
public class ModesPage extends PlusPage {
    static final String PREF_MODE_CACHE = "plus_mode_cache"; // names and ids for the tile, main profile

    @Override
    protected int getTitle() {
        return R.string.modes_title;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_modes;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_modes;
    }

    // A short page: your modes and the Private Space note stay open (the hero's button switches)
    @Override
    protected int[] openSections() {
        return new int[]{R.string.modes_yours, R.string.modes_more};
    }

    // A mode's name inside a sentence, whichever way its letters run
    private static String bidi(String name) {
        return androidx.core.text.BidiFormatter.getInstance().unicodeWrap(name == null ? "" : name);
    }

    private ArrayList<Bundle> mModes = new ArrayList<>();
    private String mCurrent = "";
    private boolean mShown = false;

    // Back from a page or screen opened from here (app settings of a mode, an access switch):
    // read the modes again, so that a later change does not save what was there before
    @Override
    public void onResume() {
        super.onResume();
        if (mShown) refresh();
        mShown = true;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        Bundle result = work(PlusCommands.MODES_LIST, null);
        mModes = result == null || result.getParcelableArrayList("modes") == null
                ? new ArrayList<>() : result.getParcelableArrayList("modes");
        mCurrent = result == null ? "" : result.getString("current", "");
        cacheForTile(mModes, mCurrent);
        // For main.modePhone: the phone settings of each mode, readable without the work profile
        AutoPhone.cache(mModes);
        List<App> apps = workApps();

        String currentName = null;
        for (Bundle m : mModes) if (m.getString("id").equals(mCurrent)) currentName = m.getString("name");

        // ---- the card at the top: what modes are, which one is on, switching ----
        HeroPreference hero = hero(screen, R.string.modes_lead, R.string.modes_intro);
        if (result == null) {
            hero.status(getString(R.string.plus_work_unreachable_short), HeroPreference.TONE_ALERT);
        } else if (currentName != null) {
            hero.status(getString(R.string.modes_status_now, bidi(currentName)), HeroPreference.TONE_NORMAL);
        } else {
            hero.status(getString(R.string.modes_status_none), HeroPreference.TONE_NORMAL);
        }
        if (result != null) {
            if (mModes.isEmpty()) hero.button(getString(R.string.modes_new), this::newMode);
            else hero.button(getString(R.string.modes_hero_switch), this::pickAndSwitch);
        }

        PreferenceCategory list = section(screen, R.string.modes_yours);
        if (mModes.isEmpty()) text(list, getString(R.string.modes_none_yet));
        for (Bundle m : mModes) {
            boolean on = m.getString("id").equals(mCurrent);
            Set<String> modeApps = new HashSet<>();
            String[] a = m.getStringArray("apps");
            if (a != null) for (String s : a) modeApps.add(s);
            // Whole texts, one idea each, joined with " · " (the kids text short where it is
            // translated; the long one stays as the row's details)
            List<String> parts = new ArrayList<>();
            // "On now", or the translated "Right now" where this language lacks it
            if (on) parts.add(ShortText.pick(requireContext(), R.string.modes_on_now, R.string.modes_now).toString());
            parts.add(labels(apps, modeApps, 4));
            String[] personal = m.getStringArray("personal");
            if (personal != null && personal.length > 0) {
                parts.add(getResources().getQuantityString(R.plurals.modes_personal_count_n, personal.length, personal.length));
            }
            if (m.getInt("minute", -1) >= 0) {
                parts.add(getString(R.string.modes_scheduled_at, timeOfDay(m.getInt("minute")),
                        days(m.getInt("days", 0x7f))));
            }
            int kidsAt = -1;
            if (m.getBoolean("kids")) {
                kidsAt = parts.size();
                parts.add(ShortText.pick(requireContext(), R.string.modes_kids_on_short, R.string.modes_kids_on).toString());
            }
            String phone = phoneSummary(m.getString("phone", ""));
            if (phone != null) parts.add(getString(R.string.auto_mode_phone_summary, phone));
            String[] filterPackages = m.getStringArray("filterPackages");
            int filtered = filterPackages == null ? 0 : filterPackages.length;
            if (filtered > 0) {
                parts.add(getResources().getQuantityString(R.plurals.auto_mode_filters_summary, filtered, filtered));
            }
            int icon = m.getBoolean("kids") ? R.drawable.ic_p_kids : R.drawable.ic_p_modes;
            androidx.preference.Preference row = item(list, m.getString("name"), String.join(" · ", parts),
                    icon, () -> editMode(m));
            if (kidsAt >= 0 && !parts.get(kidsAt).equals(getString(R.string.modes_kids_on))) {
                List<String> full = new ArrayList<>(parts);
                full.set(kidsAt, getString(R.string.modes_kids_on));
                details(row, String.join(" · ", full));
            }
            // The mode that is on now: a check mark, and "On now" in its summary for screen readers
            if (on) mark(row, MARK_OK);
        }
        item(list, R.string.modes_new, R.string.modes_new_desc, R.drawable.ic_p_sparkle, this::newMode);

        PreferenceCategory more = section(screen, R.string.modes_more);
        note(more, getString(R.string.modes_more_desc));
        retitle(item(more, R.string.modes_private_space, R.string.modes_private_space_desc, R.drawable.ic_p_hidden,
                () -> message(getString(R.string.modes_private_space), getString(R.string.modes_private_space_text))),
                R.string.modes_private_space_short);
    }

    // ---- editing ----

    private void newMode() {
        String[] presets = getResources().getStringArray(R.array.modes_presets);
        // "Something else…" as a short tile label, where this language has it
        if (presets.length > 0 && ShortText.translated(requireContext(), R.string.modes_preset_other_tile)) {
            presets[presets.length - 1] = getString(R.string.modes_preset_other_tile);
        }
        chooseOne(getString(R.string.modes_new), presets, -1, which -> {
            if (which == presets.length - 1) {
                input(getString(R.string.modes_name), getString(R.string.modes_name_hint), "", false, name -> {
                    if (!name.isEmpty()) createMode(name, false);
                });
            } else {
                createMode(presets[which], which == 3);
            }
        });
    }

    private void createMode(String name, boolean kids) {
        Bundle mode = new Bundle();
        mode.putString("name", name);
        mode.putBoolean("kids", kids);
        mode.putInt("minute", -1);
        mode.putInt("days", 0x7f);
        // While a kids mode is on, changing modes needs the owner (asOwner asks)
        asOwner(PlusCommands.MODE_PUT, args("mode", mode), result -> {
            if (result == null || !result.getBoolean("ok")) return;
            mode.putString("id", result.getString("id"));
            refresh();
            // The next step is always choosing the apps
            chooseApps(mode);
        });
    }

    private void save(Bundle mode) {
        asOwner(PlusCommands.MODE_PUT, args("mode", mode), result -> refresh());
    }

    private void chooseApps(Bundle mode) {
        Set<String> current = new HashSet<>();
        String[] a = mode.getStringArray("apps");
        if (a != null) for (String s : a) current.add(s);
        pickWorkApps(getString(R.string.modes_apps_title, mode.getString("name")), current, chosen -> {
            mode.putStringArray("apps", chosen.toArray(new String[0]));
            save(mode);
        });
    }

    private void editMode(Bundle mode) {
        List<String> labels = new ArrayList<>();
        List<Integer> icons = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add(getString(R.string.modes_switch_now));
        icons.add(R.drawable.ic_p_play);
        actions.add(() -> switchTo(this, mode.getString("id")));
        labels.add(getString(R.string.modes_edit_apps));
        icons.add(R.drawable.ic_p_apps);
        actions.add(() -> chooseApps(mode));
        labels.add(getString(R.string.modes_edit_personal));
        icons.add(R.drawable.ic_p_android);
        actions.add(() -> choosePersonal(mode));
        labels.add(getString(R.string.modes_edit_schedule));
        icons.add(R.drawable.ic_p_schedule);
        actions.add(() -> chooseSchedule(mode));
        // Shelter Plus 2.1: what else the mode changes, and sharing it
        labels.add(getString(R.string.auto_mode_phone));
        icons.add(R.drawable.ic_p_notifications);
        actions.add(() -> phoneSettings(mode));
        labels.add(getString(R.string.auto_mode_filters));
        icons.add(R.drawable.ic_p_settings);
        actions.add(() -> PowerPage.chooseConfigApp(this, mode.getString("id"), mode.getString("name")));
        labels.add(getString(mode.getBoolean("kids") ? R.string.modes_kids_turn_off : R.string.modes_kids_turn_on));
        icons.add(R.drawable.ic_p_kids);
        actions.add(() -> {
            mode.putBoolean("kids", !mode.getBoolean("kids"));
            save(mode);
        });
        labels.add(getString(R.string.modes_rename));
        icons.add(R.drawable.ic_p_tune);
        actions.add(() -> input(getString(R.string.modes_rename), getString(R.string.modes_name_hint),
                mode.getString("name"), false, name -> {
                    if (!name.isEmpty()) {
                        mode.putString("name", name);
                        save(mode);
                    }
                }));
        labels.add(getString(R.string.auto_share_this));
        icons.add(R.drawable.ic_p_sharing);
        actions.add(() -> PowerPage.shareModeCode(this, mode));
        // Deleting is red and last, and asks first in red
        int delete = labels.size();
        labels.add(getString(R.string.modes_delete));
        icons.add(R.drawable.ic_p_delete);
        // The new title and text together, or the old translated ones together ("Delete" over
        // "Delete the mode X?"), so the question is asked once, in one language
        final boolean newTexts = ShortText.pickRes(requireContext(), R.string.modes_delete_body,
                R.string.modes_delete_desc) == R.string.modes_delete_body;
        actions.add(() -> confirmDanger(newTexts
                        ? getString(R.string.modes_delete_title, bidi(mode.getString("name")))
                        : getString(R.string.modes_delete),
                newTexts ? getString(R.string.modes_delete_body)
                        : getString(R.string.modes_delete_desc, bidi(mode.getString("name"))),
                getString(R.string.modes_delete), () -> {
                    asOwner(PlusCommands.MODE_DELETE, args("id", mode.getString("id")), result -> refresh());
                }));
        int[] iconIds = new int[icons.size()];
        for (int i = 0; i < iconIds.length; i++) iconIds[i] = icons.get(i);
        actions(mode.getString("name"), labels.toArray(new CharSequence[0]), iconIds, delete,
                which -> actions.get(which).run());
    }

    // ---- what a mode changes on the phone (ringer, Do Not Disturb, brightness, media volume) ----

    private String phoneSummary(String json) {
        return phoneSummary(this, json);
    }

    // What a mode's phone settings change, in words (null: nothing). Also for the import screen.
    static String phoneSummary(Fragment f, String json) {
        org.json.JSONObject o = AutoPhone.parse(json);
        if (o.length() == 0) return null;
        List<String> parts = new ArrayList<>();
        if (o.has("ringer")) parts.add(ringerLabel(f, o.optString("ringer")));
        if (o.has("dnd")) parts.add(f.getString(R.string.auto_phone_dnd_is, dndLabel(f, o.optString("dnd"))));
        if (o.has("brightness")) parts.add(o.optInt("brightness") < 0 ? f.getString(R.string.auto_phone_brightness_auto)
                : f.getString(R.string.auto_phone_brightness_is, o.optInt("brightness")));
        if (o.has("media")) parts.add(f.getString(R.string.auto_phone_media_is, o.optInt("media")));
        return parts.isEmpty() ? null : ShortText.join(f.requireContext(), parts);
    }

    private String ringerLabel(String v) {
        return ringerLabel(this, v);
    }

    private static String ringerLabel(Fragment f, String v) {
        String[] labels = f.getResources().getStringArray(R.array.auto_ringer_choices);
        int i = java.util.Arrays.asList(AutoPhone.RINGER).indexOf(v);
        return i < 0 ? v : labels[i + 1];
    }

    private String dndLabel(String v) {
        return dndLabel(this, v);
    }

    private static String dndLabel(Fragment f, String v) {
        String[] labels = f.getResources().getStringArray(R.array.auto_dnd_choices);
        int i = java.util.Arrays.asList(AutoPhone.DND).indexOf(v);
        return i < 0 ? v : labels[i + 1];
    }

    private void phoneSettings(Bundle mode) {
        org.json.JSONObject o = AutoPhone.parse(mode.getString("phone", ""));
        String keep = getString(R.string.auto_phone_keep);
        String[] rows = {
                getString(R.string.auto_phone_row_ringer, o.has("ringer") ? ringerLabel(o.optString("ringer")) : keep),
                getString(R.string.auto_phone_row_dnd, o.has("dnd") ? dndLabel(o.optString("dnd")) : keep),
                getString(R.string.auto_phone_row_brightness, !o.has("brightness") ? keep : o.optInt("brightness") < 0
                        ? getString(R.string.auto_phone_brightness_auto) : o.optInt("brightness") + "%"),
                getString(R.string.auto_phone_row_media, o.has("media") ? o.optInt("media") + "%" : keep)};
        new AlertDialog.Builder(requireContext())
                .setCustomTitle(dialogTitle(getString(R.string.auto_mode_phone_title, mode.getString("name"))))
                .setItems(rows, (d, which) -> phoneSetting(mode, which))
                .setPositiveButton(R.string.auto_phone_done, null)
                .show();
    }

    private void phoneSetting(Bundle mode, int row) {
        String id = mode.getString("id");
        String key;
        String[] labels;
        Object[] values;
        switch (row) {
            case 0:
                key = "ringer";
                labels = getResources().getStringArray(R.array.auto_ringer_choices);
                values = new Object[]{"keep", "normal", "vibrate", "silent"};
                break;
            case 1:
                key = "dnd";
                labels = getResources().getStringArray(R.array.auto_dnd_choices);
                values = new Object[]{"keep", "off", "priority", "alarms", "none"};
                break;
            case 2:
                key = "brightness";
                labels = getResources().getStringArray(R.array.auto_brightness_choices);
                values = new Object[]{"keep", -1, 10, 25, 50, 75, 100};
                break;
            default:
                key = "media";
                labels = getResources().getStringArray(R.array.auto_media_choices);
                values = new Object[]{"keep", 0, 25, 50, 75, 100};
                break;
        }
        chooseOne(getString(R.string.auto_mode_phone_title, mode.getString("name")), labels, -1, which -> {
                    Bundle r = work(FeatAuto.MODE_PHONE_SET, args("id", id, key, values[which]));
                    if (r == null || !r.getBoolean("ok")) return;
                    String phone = r.getString("phone", "");
                    mode.putString("phone", "{}".equals(phone) ? "" : phone);
                    refresh();
                    // The access this needs on the phone, asked for right away
                    List<String> missing = AutoPhone.missing(requireContext(), phone);
                    if (missing.contains("dnd")) {
                        confirm(getString(R.string.auto_phone_dnd), getString(R.string.auto_phone_dnd_ask),
                                getString(R.string.auto_access_give), () -> PowerPage.openDndAccess(this));
                    } else if (missing.contains("write_settings")) {
                        confirm(getString(R.string.auto_phone_write), getString(R.string.auto_phone_write_ask),
                                getString(R.string.auto_access_give), () -> PowerPage.openWriteSettings(this));
                    } else {
                        phoneSettings(mode);
                    }
                });
    }

    private void choosePersonal(Bundle mode) {
        // Apps of the personal profile; freezing them needs Shizuku (they are disabled for a while)
        android.content.pm.PackageManager pm = requireContext().getPackageManager();
        List<android.content.pm.ApplicationInfo> infos = new ArrayList<>();
        Set<String> current = new HashSet<>();
        String[] p = mode.getStringArray("personal");
        if (p != null) for (String s : p) current.add(s);
        // Not offered, as they are never switched off. One chosen in an older version can be unticked.
        Set<String> never = net.typeblog.shelter.plus.LifePersonal.neverOff(requireContext());
        never.removeAll(current);
        for (android.content.pm.ApplicationInfo info : pm.getInstalledApplications(0)) {
            if (never.contains(info.packageName)) continue;
            if ((info.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                    && (info.flags & android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) continue;
            if (info.packageName.equals(requireContext().getPackageName())) continue;
            infos.add(info);
        }
        infos.sort((x, y) -> pm.getApplicationLabel(x).toString().compareToIgnoreCase(pm.getApplicationLabel(y).toString()));
        String[] names = new String[infos.size()];
        boolean[] checked = new boolean[infos.size()];
        for (int i = 0; i < infos.size(); i++) {
            names[i] = pm.getApplicationLabel(infos.get(i)).toString();
            checked[i] = current.contains(infos.get(i).packageName);
        }
        new AlertDialog.Builder(requireContext())
                .setCustomTitle(dialogTitle(getString(R.string.modes_personal_title, mode.getString("name"))))
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    List<String> chosen = new ArrayList<>();
                    for (int i = 0; i < infos.size(); i++) if (checked[i]) chosen.add(infos.get(i).packageName);
                    mode.putStringArray("personal", chosen.toArray(new String[0]));
                    save(mode);
                    if (!chosen.isEmpty() && !ShizukuHelper.isAvailable()) {
                        message(getString(R.string.modes_personal_title, mode.getString("name")),
                                getString(R.string.modes_personal_needs_shizuku));
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseSchedule(Bundle mode) {
        String[] options = {getString(R.string.modes_schedule_set), getString(R.string.modes_schedule_off)};
        chooseOne(getString(R.string.modes_edit_schedule), options, -1, which -> {
            if (which == 1) {
                mode.putInt("minute", -1);
                save(mode);
                return;
            }
            pickTime(getString(R.string.modes_edit_schedule), Math.max(mode.getInt("minute", -1), 9 * 60), minute -> {
                String[] dayNames = getResources().getStringArray(R.array.weekdays);
                boolean[] checked = new boolean[7];
                int days = mode.getInt("days", 0x7f);
                for (int i = 0; i < 7; i++) checked[i] = (days & (1 << i)) != 0;
                new AlertDialog.Builder(requireContext())
                        .setCustomTitle(dialogTitle(getString(R.string.modes_schedule_days)))
                        .setMultiChoiceItems(dayNames, checked, (d, i, c) -> checked[i] = c)
                        .setPositiveButton(android.R.string.ok, (d, w) -> {
                            int mask = 0;
                            for (int i = 0; i < 7; i++) if (checked[i]) mask |= 1 << i;
                            mode.putInt("minute", minute);
                            mode.putInt("days", mask);
                            save(mode);
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        });
    }

    private String days(int mask) {
        return days(this, mask);
    }

    // "every day", "weekdays", "Mon, Wed" (also for the import screen)
    static String days(Fragment f, int mask) {
        if (mask == 0x7f) return f.getString(R.string.modes_every_day);
        if (mask == 0x1f) return f.getString(R.string.modes_weekdays);
        if (mask == 0x60) return f.getString(R.string.modes_weekends);
        String[] names = f.getResources().getStringArray(R.array.weekdays_short);
        List<String> chosen = new ArrayList<>();
        for (int i = 0; i < 7; i++) if ((mask & (1 << i)) != 0) chosen.add(names[i]);
        return ShortText.join(f.requireContext(), chosen);
    }

    private void pickAndSwitch() {
        String[] labels = new String[mModes.size() + 1];
        int checked = 0;
        // Short, so up to six choices fit as tiles with the current one marked
        labels[0] = ShortText.pick(requireContext(), R.string.modes_none_tile, R.string.modes_none).toString();
        for (int i = 0; i < mModes.size(); i++) {
            labels[i + 1] = mModes.get(i).getString("name");
            if (mModes.get(i).getString("id").equals(mCurrent)) checked = i + 1;
        }
        chooseOne(getString(R.string.modes_switch_title), labels, checked, which ->
                switchTo(this, which == 0 ? "" : mModes.get(which - 1).getString("id")));
    }

    // ---- switching, shared with the Plus tab ----

    static void switchTo(Fragment f, String id) {
        // Leaving a kids mode needs the owner
        Bundle list = QuickActions.call(f, PlusCommands.MODES_LIST, null);
        boolean leavingKids = false;
        if (list != null && list.getParcelableArrayList("modes") != null) {
            String current = list.getString("current", "");
            for (Bundle m : list.<Bundle>getParcelableArrayList("modes")) {
                if (m.getString("id").equals(current) && m.getBoolean("kids") && !current.equals(id)) leavingKids = true;
            }
        }
        if (leavingKids && f.getActivity() != null && AppLock.isAvailable(f.requireContext())) {
            AppLock.authenticate(f.requireActivity(), f.getString(R.string.modes_kids_leave), () -> doSwitch(f, id), () -> { });
        } else {
            doSwitch(f, id);
        }
    }

    private static void doSwitch(Fragment f, String id) {
        // From Shelter's own screens: the person is the owner (leaving a kids mode asked first)
        Bundle result = QuickActions.call(f, PlusCommands.MODE_APPLY, args("id", id, "owner", true, "fromUi", true));
        if (result == null || !result.getBoolean("ok") || f.getContext() == null) return;
        String name = result.getString("name", "");
        Bundle state = new Bundle();
        state.putString("mode", name);
        state.putBoolean("kids", result.getBoolean("kids"));
        state.putLong("focusUntil", net.typeblog.shelter.plus.PlusConditionsMain.focusRunning() ? Long.MAX_VALUE : 0);
        net.typeblog.shelter.plus.PlusConditionsMain.onState(f.requireContext(), state);
        Toast.makeText(f.getContext(), name.isEmpty() ? f.getString(R.string.modes_switched_none)
                : f.getString(R.string.modes_switched, name), Toast.LENGTH_SHORT).show();
        // Kids mode locks Shelter itself
        if (result.getBoolean("kids")) {
            LocalStorageManager.getInstance().setBoolean(AppLock.PREF_LOCK_SHELTER, true);
            AppLock.secureOpenScreens();
        }
        applyPersonal(f, result.getStringArray("personalOn"), result.getStringArray("personalOff"));
        // What the mode changes on the phone (ringer, Do Not Disturb, brightness, media volume)
        List<String> failed = AutoPhone.apply(f.requireContext(), result.getString("phone", ""));
        if (!failed.isEmpty()) Toast.makeText(f.getContext(), R.string.auto_phone_partly, Toast.LENGTH_LONG).show();
        if (f instanceof PlusPage) ((PlusPage) f).refresh();
        if (f.getActivity() instanceof MainActivity) ((MainActivity) f.getActivity()).refreshLists();
    }

    // The personal apps of a mode: enabled and disabled through Shizuku
    static void applyPersonal(Fragment f, String[] on, String[] off) {
        if ((on == null || on.length == 0) && (off == null || off.length == 0)) return;
        if (!ShizukuHelper.isAvailable()) {
            if (off != null && off.length > 0 && f.getContext() != null) {
                Toast.makeText(f.getContext(), R.string.modes_personal_needs_shizuku, Toast.LENGTH_LONG).show();
            }
            return;
        }
        final Set<String> never = f.getContext() == null ? new HashSet<>()
                : net.typeblog.shelter.plus.LifePersonal.neverOff(f.getContext());
        ShizukuHelper.requestPermission(granted -> {
            if (!granted) return;
            final int user = android.os.Process.myUid() / 100000;
            ShizukuHelper.runInShell("mode personal apps", shell -> {
                StringBuilder out = new StringBuilder();
                if (on != null) for (String p : on) out.append(shell.setAppEnabled(p, user, true));
                if (off != null) for (String p : off) if (!never.contains(p)) out.append(shell.setAppEnabled(p, user, false));
                return out.toString();
            }, (success, output) -> DebugLog.d("Modes: personal apps -> " + success + " " + output));
        });
    }

    static void cacheForTile(ArrayList<Bundle> modes, String current) {
        try {
            org.json.JSONArray array = new org.json.JSONArray();
            for (Bundle m : modes) {
                array.put(new org.json.JSONObject().put("id", m.getString("id")).put("name", m.getString("name")));
            }
            LocalStorageManager.getInstance().setString(PREF_MODE_CACHE, array.toString());
        } catch (org.json.JSONException e) {
            // Only a cache
        }
    }
}
