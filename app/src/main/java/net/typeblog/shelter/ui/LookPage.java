package net.typeblog.shelter.ui;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatDelegate;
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
        text(screen, getString(R.string.look_intro));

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
        text(theme, getString(R.string.look_theme_note));

        // ---- lists ----
        PreferenceCategory lists = section(screen, R.string.look_lists);
        toggle(lists, R.string.look_simple, R.string.look_simple_desc, R.drawable.ic_p_home, ListStyle.simple(),
                local(ListStyle.PREF_SIMPLE));
        toggle(lists, R.string.look_grid, R.string.look_grid_desc, R.drawable.ic_p_grid, ListStyle.grid(), local(ListStyle.PREF_GRID));
        toggle(lists, R.string.look_compact, R.string.look_compact_desc, R.drawable.ic_p_list, ListStyle.compact(), local(ListStyle.PREF_COMPACT));
        toggle(lists, R.string.look_swipe, R.string.look_swipe_desc, R.drawable.ic_p_tune, ListStyle.swipe(), local(ListStyle.PREF_SWIPE));
        toggle(lists, R.string.look_grey, R.string.look_grey_desc, R.drawable.ic_p_freeze, ListStyle.grey(), local(ListStyle.PREF_GREY));
        item(lists, R.string.look_banners, R.string.look_banners_desc, R.drawable.ic_p_help, () -> {
            store().setBoolean(ListStyle.PREF_BANNER_MAIN, false);
            store().setBoolean(ListStyle.PREF_BANNER_WORK, false);
            message(getString(R.string.look_banners), getString(R.string.look_banners_done));
        });
        text(lists, getString(R.string.look_lists_note));

        // ---- fun ----
        PreferenceCategory fun = section(screen, R.string.look_fun);
        toggle(fun, R.string.look_egg, R.string.look_egg_desc, R.drawable.ic_p_sparkle, ListStyle.egg(), local(ListStyle.PREF_EGG));
        toggle(fun, R.string.look_haptics, R.string.look_haptics_desc, R.drawable.ic_p_tune,
                store().getBoolean(ListStyle.PREF_HAPTICS, true), local(ListStyle.PREF_HAPTICS));
        toggle(fun, R.string.look_sounds, R.string.look_sounds_desc, R.drawable.ic_p_tune,
                store().getBoolean(ListStyle.PREF_SOUNDS, false), local(ListStyle.PREF_SOUNDS));
        toggle(fun, R.string.look_seasonal, R.string.look_seasonal_desc, R.drawable.ic_p_sparkle,
                store().getBoolean(Seasons.PREF, true), local(Seasons.PREF));
        Bundle q = workQuiet(PlusCommands.Q_GET, null);
        toggle(fun, R.string.look_shake, R.string.look_shake_desc, R.drawable.ic_p_freeze,
                q != null && q.getBoolean("shake"), value -> {
                    Bundle r = work(PlusCommands.SET_BOOL, args("key", "plus_shake", "value", value));
                    return r != null && r.getBoolean("ok");
                });

        // ---- disguise ----
        PreferenceCategory disguise = section(screen, R.string.look_disguise);
        toggle(disguise, R.string.look_calculator, R.string.look_calculator_desc, R.drawable.ic_p_calculator,
                store().getBoolean(Utility.PREF_WORKING_CALCULATOR, false), value -> {
                    if (value && store().getString(CalculatorActivity.PREF_CODE, "").isEmpty()) {
                        input(getString(R.string.look_calc_code), getString(R.string.look_calc_code_hint), "", true, code -> {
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
        if (!store().getString(CalculatorActivity.PREF_CODE, "").isEmpty()) {
            item(disguise, R.string.look_calc_code, R.string.look_calc_code_change, R.drawable.ic_p_lock, () ->
                    input(getString(R.string.look_calc_code), getString(R.string.look_calc_code_hint), "", true, code -> {
                        if (code.length() >= 3) store().setString(CalculatorActivity.PREF_CODE, code);
                    }));
        }
        toggle(disguise, R.string.look_decoy, R.string.look_decoy_desc, R.drawable.ic_p_hidden,
                store().getBoolean(PREF_DECOY, false), local(PREF_DECOY));
        text(disguise, getString(R.string.look_disguise_note));
    }
}
