package net.typeblog.shelter.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;

import androidx.preference.Preference;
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

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_help;
    }

    // Getting started and the guides; tips, recipes and the community are a tap away
    @Override
    protected int[] openSections() {
        return new int[]{R.string.help_start, R.string.help_guides};
    }

    // The folded sections say what is in them (not their first row's text)
    @Override
    protected CharSequence sectionStatus(int section, androidx.preference.PreferenceCategory category) {
        if (section == R.string.help_community) return getString(R.string.help_community_status);
        if (section == R.string.help_recipes) return getString(R.string.help_recipes_status);
        return null;
    }

    // Today's tip for the Plus tab, or null
    static String tipOfTheDay(android.content.Context context) {
        if (!LocalStorageManager.getInstance().getBoolean(PREF_TIPS, true)) return null;
        String[] tips = context.getResources().getStringArray(R.array.plus_tips);
        int day = (int) (System.currentTimeMillis() / (24 * 3600 * 1000L));
        return tips[day % tips.length];
    }

    // The words of the glossary and what they mean (spec 5.1)
    private static final int[][] TERMS = {
            {R.string.term_work_profile, R.string.term_work_profile_desc},
            {R.string.term_freeze, R.string.term_freeze_desc},
            {R.string.term_pause, R.string.term_pause_desc},
            {R.string.term_copy, R.string.term_copy_desc},
            {R.string.term_mode, R.string.term_mode_desc},
            {R.string.term_shizuku, R.string.term_shizuku_desc},
            {R.string.term_usage, R.string.term_usage_desc},
    };

    // "Words Shelter uses": each word in bold, its meaning under it. Shown in a window that
    // scrolls (longMessage(getString(R.string.term_title), glossary(context))).
    static CharSequence glossary(Context c) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        for (int[] term : TERMS) {
            if (b.length() > 0) b.append("\n\n");
            int start = b.length();
            b.append(c.getText(term[0]));
            b.setSpan(new StyleSpan(Typeface.BOLD), start, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            b.append("\n");
            b.append(c.getText(term[1]));
        }
        return b;
    }

    // A guide in a window that scrolls
    private Runnable guide(int title, int text) {
        return () -> longMessage(getString(title), getText(text));
    }

    @Override
    protected void build(PreferenceScreen screen) {
        hero(screen, R.string.help_intro, 0).art(R.drawable.art_pip_think);

        PreferenceCategory start = section(screen, R.string.help_start);
        item(start, R.string.guide_goal, R.string.guide_goal_help_desc, R.string.guide_goal_help_desc_short, R.drawable.ic_p_sparkle,
                () -> ((SettingsActivity) requireActivity()).openPage(new GuideGoalPage()));
        // The tabs are called Personal, Work and Plus now: the text that names them so goes
        // with them, and the old one is not kept as the details
        boolean newTabs = ShortText.pickRes(requireContext(), R.string.help_tabs_desc_v2, R.string.help_tabs_desc)
                == R.string.help_tabs_desc_v2;
        Preference tabs = item(start, R.string.help_tabs, R.string.help_tabs_desc, R.string.help_tabs_desc_v2, R.drawable.ic_p_home,
                guide(R.string.help_tabs, newTabs ? R.string.help_tabs_text_v2 : R.string.help_tabs_text));
        if (newTabs) details(tabs, (CharSequence) null);
        item(start, R.string.help_freezing, R.string.help_freezing_desc, R.drawable.ic_p_freeze,
                guide(R.string.help_freezing, R.string.help_freezing_text));
        item(start, R.string.help_cloning, R.string.help_cloning_desc, R.drawable.ic_p_dual,
                guide(R.string.help_cloning, R.string.help_cloning_text));
        item(start, R.string.term_title, R.string.term_title_desc, R.drawable.ic_p_about,
                () -> longMessage(getString(R.string.term_title), glossary(requireContext())));

        PreferenceCategory guides = section(screen, R.string.help_guides);
        item(guides, R.string.help_keyboard, R.string.help_keyboard_desc, R.drawable.ic_p_keyboard,
                guide(R.string.help_keyboard, R.string.help_keyboard_text));
        item(guides, R.string.help_shizuku, R.string.help_shizuku_desc, R.drawable.ic_p_android,
                guide(R.string.help_shizuku, R.string.help_shizuku_text));
        retitle(item(guides, R.string.help_screenshots, R.string.help_screenshots_desc, R.drawable.ic_p_files,
                guide(R.string.help_screenshots, R.string.help_screenshots_text)), R.string.help_screenshots_short);
        retitle(item(guides, R.string.modes_private_space, R.string.modes_private_space_desc, R.drawable.ic_p_hidden,
                guide(R.string.modes_private_space, R.string.modes_private_space_text)), R.string.help_private_space_short);
        item(guides, R.string.notif_battery, R.string.notif_battery_desc, R.drawable.ic_p_battery,
                () -> ((SettingsActivity) requireActivity()).openPage(new BatteryGuidePage()));
        item(guides, R.string.help_switching, R.string.help_switching_desc, R.drawable.ic_p_history,
                guide(R.string.help_switching, R.string.help_switching_text));
        item(guides, R.string.help_limits, R.string.help_limits_desc, R.drawable.ic_p_help,
                guide(R.string.help_limits, R.string.help_limits_text));

        PreferenceCategory tips = section(screen, R.string.help_tips);
        toggle(tips, R.string.help_tips_show, R.string.help_tips_show_desc, R.drawable.ic_p_sparkle,
                LocalStorageManager.getInstance().getBoolean(PREF_TIPS, true), value -> {
                    LocalStorageManager.getInstance().setBoolean(PREF_TIPS, value);
                    return true;
                });
        StringBuilder all = new StringBuilder();
        for (String t : getResources().getStringArray(R.array.plus_tips)) all.append("• ").append(t).append("\n\n");
        item(tips, R.string.help_tips_all, 0, R.drawable.ic_p_help, () -> longMessage(getString(R.string.help_tips), all.toString().trim()));

        PreferenceCategory recipes = section(screen, R.string.help_recipes);
        item(recipes, R.string.help_recipes_more, R.string.help_recipes_more_desc, R.drawable.ic_p_automation,
                () -> longMessage(getString(R.string.help_recipes), getText(R.string.help_recipes_text)));

        PreferenceCategory community = section(screen, R.string.help_community);
        item(community, R.string.health_report_issue, R.string.help_report_desc, R.drawable.ic_p_link,
                () -> ((SettingsActivity) requireActivity()).openPage(new HealthPage()));
        item(community, R.string.guide_report, R.string.guide_report_desc, R.string.help_report_app_desc_short, R.drawable.ic_p_apps,
                () -> GuideUi.reportApp(this));
        item(community, R.string.guide_translate, R.string.guide_translate_desc, R.string.help_translate_desc_short,
                R.drawable.ic_p_language, () -> GuideUi.openUrl(this, GuidePage.TRANSLATE_URL));
        item(community, R.string.guide_self, R.string.guide_self_desc, R.drawable.ic_p_privacy,
                () -> ((SettingsActivity) requireActivity()).openPage(new GuideSelfPage()));
        item(community, R.string.help_contributors, R.string.help_contributors_desc, R.drawable.ic_p_support,
                guide(R.string.help_contributors, R.string.help_contributors_text));
    }
}
