package net.typeblog.shelter.ui;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.LocalStorageManager;

// Help and tips inside the app (features 25, 95-99)
public class HelpPage extends PlusPage {
    public static final String PREF_TIPS = "plus_tips";

    @Override
    protected int getTitle() {
        return R.string.hub_help;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_help;
    }

    // Today's tip for the Plus tab, or null
    static String tipOfTheDay(android.content.Context context) {
        if (!LocalStorageManager.getInstance().getBoolean(PREF_TIPS, true)) return null;
        String[] tips = context.getResources().getStringArray(R.array.plus_tips);
        int day = (int) (System.currentTimeMillis() / (24 * 3600 * 1000L));
        return tips[day % tips.length];
    }

    @Override
    protected void build(PreferenceScreen screen) {
        screen.addPreference(new ArtPreference(requireContext(), R.drawable.art_pip_think, 96));
        text(screen, getString(R.string.help_intro));

        PreferenceCategory start = section(screen, R.string.help_start);
        item(start, R.string.guide_goal, R.string.guide_goal_help_desc, R.drawable.ic_p_sparkle,
                () -> ((SettingsActivity) requireActivity()).openPage(new GuideGoalPage()));
        item(start, R.string.help_tabs, R.string.help_tabs_desc, R.drawable.ic_p_home,
                () -> message(getString(R.string.help_tabs), getString(R.string.help_tabs_text)));
        item(start, R.string.help_freezing, R.string.help_freezing_desc, R.drawable.ic_p_freeze,
                () -> message(getString(R.string.help_freezing), getString(R.string.help_freezing_text)));
        item(start, R.string.help_cloning, R.string.help_cloning_desc, R.drawable.ic_p_dual,
                () -> message(getString(R.string.help_cloning), getString(R.string.help_cloning_text)));

        PreferenceCategory guides = section(screen, R.string.help_guides);
        item(guides, R.string.help_keyboard, R.string.help_keyboard_desc, R.drawable.ic_p_tune,
                () -> message(getString(R.string.help_keyboard), getString(R.string.help_keyboard_text)));
        item(guides, R.string.help_shizuku, R.string.help_shizuku_desc, R.drawable.ic_p_android,
                () -> message(getString(R.string.help_shizuku), getString(R.string.help_shizuku_text)));
        item(guides, R.string.help_screenshots, R.string.help_screenshots_desc, R.drawable.ic_p_files,
                () -> message(getString(R.string.help_screenshots), getString(R.string.help_screenshots_text)));
        item(guides, R.string.modes_private_space, R.string.modes_private_space_desc, R.drawable.ic_p_hidden,
                () -> message(getString(R.string.modes_private_space), getString(R.string.modes_private_space_text)));
        item(guides, R.string.notif_battery, R.string.notif_battery_desc, R.drawable.ic_p_battery,
                () -> ((SettingsActivity) requireActivity()).openPage(new BatteryGuidePage()));
        item(guides, R.string.help_switching, R.string.help_switching_desc, R.drawable.ic_p_history,
                () -> message(getString(R.string.help_switching), getString(R.string.help_switching_text)));
        item(guides, R.string.help_limits, R.string.help_limits_desc, R.drawable.ic_p_help,
                () -> message(getString(R.string.help_limits), getString(R.string.help_limits_text)));

        PreferenceCategory tips = section(screen, R.string.help_tips);
        toggle(tips, R.string.help_tips_show, R.string.help_tips_show_desc, R.drawable.ic_p_sparkle,
                LocalStorageManager.getInstance().getBoolean(PREF_TIPS, true), value -> {
                    LocalStorageManager.getInstance().setBoolean(PREF_TIPS, value);
                    return true;
                });
        StringBuilder all = new StringBuilder();
        for (String t : getResources().getStringArray(R.array.plus_tips)) all.append("• ").append(t).append("\n\n");
        item(tips, R.string.help_tips_all, 0, R.drawable.ic_p_help, () -> message(getString(R.string.help_tips), all.toString().trim()));

        PreferenceCategory recipes = section(screen, R.string.help_recipes);
        item(recipes, R.string.help_recipes_more, R.string.help_recipes_more_desc, R.drawable.ic_p_automation,
                () -> message(getString(R.string.help_recipes), getString(R.string.help_recipes_text)));

        PreferenceCategory community = section(screen, R.string.help_community);
        item(community, R.string.health_report_issue, R.string.help_report_desc, R.drawable.ic_p_link,
                () -> ((SettingsActivity) requireActivity()).openPage(new HealthPage()));
        item(community, R.string.guide_report, R.string.guide_report_desc, R.drawable.ic_p_apps,
                () -> GuideUi.reportApp(this));
        item(community, R.string.guide_translate, R.string.guide_translate_desc, R.drawable.ic_p_language,
                () -> GuideUi.openUrl(this, GuidePage.TRANSLATE_URL));
        item(community, R.string.guide_self, R.string.guide_self_desc, R.drawable.ic_p_privacy,
                () -> ((SettingsActivity) requireActivity()).openPage(new GuideSelfPage()));
        item(community, R.string.help_contributors, R.string.help_contributors_desc, R.drawable.ic_p_support,
                () -> message(getString(R.string.help_contributors), getString(R.string.help_contributors_text)));
    }
}
