package net.typeblog.shelter.ui;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.preference.CheckBoxPreference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.plus.Seasons;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

// Look and feel (features 48-56, 59-63)
public class LookPage extends PlusPage {
    public static final String PREF_THEME = "plus_theme"; // 0 system, 1 light, 2 dark
    public static final String PREF_DECOY = "plus_decoy";

    @Override
    protected int getTitle() {
        return R.string.hub_look;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_look;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_theme;
    }

    // Theme and lists are what people come for; fun extras and the disguise are a tap away
    @Override
    protected int[] openSections() {
        return new int[]{R.string.look_theme, R.string.look_lists};
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.look_disguise) {
            return getString(store().getBoolean(Utility.PREF_WORKING_CALCULATOR, false)
                    ? R.string.look_status_calculator_on : R.string.plus_off);
        }
        return null;
    }

    public static void applyTheme() {
        int t = LocalStorageManager.getInstance().getInt(PREF_THEME, 0);
        AppCompatDelegate.setDefaultNightMode(t == 1 ? AppCompatDelegate.MODE_NIGHT_NO
                : t == 2 ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
    }

    private static LocalStorageManager store() {
        return LocalStorageManager.getInstance();
    }

    private BoolAction local(String key) {
        return value -> {
            store().setBoolean(key, value);
            return true;
        };
    }

    @Override
    protected void build(PreferenceScreen screen) {
        hero(screen, R.string.look_intro, 0);

        // ---- theme ----
        PreferenceCategory theme = section(screen, R.string.look_theme);
        String[] themes = getResources().getStringArray(R.array.look_themes);
        int current = store().getInt(PREF_THEME, 0);
        item(theme, getString(R.string.look_theme_mode), themes[current], R.drawable.ic_p_theme, () ->
                chooseOne(getString(R.string.look_theme_mode), themes, current, which -> {
                    store().setInt(PREF_THEME, which);
                    applyTheme();
                    refresh();
                }));
        note(theme, getString(R.string.look_theme_note));

        // ---- lists, the Plus tab and the pages ----
        PreferenceCategory lists = section(screen, R.string.look_lists, R.string.look_lists_short);
        // Simple view: the app lists show names only and the Plus tab's groups start folded.
        // The old description (fewer cards) is not kept as the details where the new one is shown.
        CheckBoxPreference simple = toggle(lists, R.string.look_simple, R.string.look_simple_desc,
                R.string.look_simple_desc_v2, R.drawable.ic_p_home, ListStyle.simple(), local(ListStyle.PREF_SIMPLE));
        if (ShortText.pickRes(requireContext(), R.string.look_simple_desc_v2, R.string.look_simple_desc)
                == R.string.look_simple_desc_v2) {
            details(simple, (CharSequence) null);
        }
        // Fold long pages: the main settings of a page first, the rest listed under it
        toggle(lists, R.string.look_fold, R.string.look_fold_desc, R.drawable.ic_p_list,
                store().getBoolean(PREF_FOLD, true), value -> {
                    store().setBoolean(PREF_FOLD, value);
                    // This page folds too: show it the new way once the switch has moved
                    getListView().post(this::rearrange);
                    return true;
                });
        toggle(lists, R.string.look_grid, R.string.look_grid_desc, R.drawable.ic_p_grid, ListStyle.grid(), local(ListStyle.PREF_GRID));
        toggle(lists, R.string.look_compact, R.string.look_compact_desc, R.drawable.ic_p_density, ListStyle.compact(), local(ListStyle.PREF_COMPACT));
        toggle(lists, R.string.look_swipe, R.string.look_swipe_desc, R.drawable.ic_p_swipe, ListStyle.swipe(), local(ListStyle.PREF_SWIPE));
        toggle(lists, R.string.look_grey, R.string.look_grey_desc, R.drawable.ic_p_palette, ListStyle.grey(), local(ListStyle.PREF_GREY));
        retitle(item(lists, R.string.look_banners, R.string.look_banners_desc, R.drawable.ic_p_help, () -> {
            store().setBoolean(ListStyle.PREF_BANNER_MAIN, false);
            store().setBoolean(ListStyle.PREF_BANNER_WORK, false);
            message(getString(R.string.look_banners), getString(R.string.look_banners_done));
        }), R.string.look_banners_short);
        note(lists, getString(R.string.look_lists_note));

        // ---- fun ----
        PreferenceCategory fun = section(screen, R.string.look_fun);
        toggle(fun, R.string.look_egg, R.string.look_egg_desc, R.drawable.ic_p_sparkle, ListStyle.egg(), local(ListStyle.PREF_EGG));
        toggle(fun, R.string.look_haptics, R.string.look_haptics_desc, R.drawable.ic_p_vibration,
                store().getBoolean(ListStyle.PREF_HAPTICS, true), local(ListStyle.PREF_HAPTICS));
        toggle(fun, R.string.look_sounds, R.string.look_sounds_desc, R.drawable.ic_p_volume,
                store().getBoolean(ListStyle.PREF_SOUNDS, false), local(ListStyle.PREF_SOUNDS));
        toggle(fun, R.string.look_seasonal, R.string.look_seasonal_desc, R.string.look_seasonal_desc_short,
                R.drawable.ic_p_celebration, store().getBoolean(Seasons.PREF, true), local(Seasons.PREF));
        Bundle q = workQuiet(PlusCommands.Q_GET, null);
        toggle(fun, R.string.look_shake, R.string.look_shake_desc, R.string.look_shake_desc_short, R.drawable.ic_p_freeze,
                q != null && q.getBoolean("shake"), value -> {
                    Bundle r = work(PlusCommands.SET_BOOL, args("key", "plus_shake", "value", value));
                    return r != null && r.getBoolean("ok");
                });

        // ---- disguise ----
        PreferenceCategory disguise = section(screen, R.string.look_disguise);
        CheckBoxPreference calculator = toggle(disguise, R.string.look_calculator, R.string.look_calculator_desc,
                R.string.look_calculator_desc_short, R.drawable.ic_p_calculator,
                store().getBoolean(Utility.PREF_WORKING_CALCULATOR, false), value -> {
                    if (value && store().getString(CalculatorActivity.PREF_CODE, "").isEmpty()) {
                        input(getString(R.string.look_calc_code), getString(R.string.look_calc_code_hint), "", true,
                                CalculatorActivity.MAX_DIGITS, code -> {
                            if (code.length() < 3) {
                                message(getString(R.string.look_calc_code), getString(R.string.look_calc_code_short));
                                return;
                            }
                            store().setString(CalculatorActivity.PREF_CODE, code);
                            store().setBoolean(Utility.PREF_WORKING_CALCULATOR, true);
                            if (Utility.isDisguised(requireContext())) Utility.setDisguised(requireContext(), true);
                            refresh();
                        });
                        return false;
                    }
                    store().setBoolean(Utility.PREF_WORKING_CALCULATOR, value);
                    if (Utility.isDisguised(requireContext())) Utility.setDisguised(requireContext(), true);
                    return true;
                });
        retitle(calculator, R.string.look_calculator_short);
        if (!store().getString(CalculatorActivity.PREF_CODE, "").isEmpty()) {
            item(disguise, R.string.look_calc_code, R.string.look_calc_code_change, R.string.look_calc_code_change_short,
                    R.drawable.ic_p_lock, () ->
                    input(getString(R.string.look_calc_code), getString(R.string.look_calc_code_hint), "", true,
                            CalculatorActivity.MAX_DIGITS, code -> {
                        if (code.length() >= 3) store().setString(CalculatorActivity.PREF_CODE, code);
                    }));
        }
        toggle(disguise, R.string.look_decoy, R.string.look_decoy_desc, R.string.look_decoy_desc_short, R.drawable.ic_p_hidden,
                store().getBoolean(PREF_DECOY, false), local(PREF_DECOY));
        note(disguise, getString(R.string.look_disguise_note));
    }
}
