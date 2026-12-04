package net.typeblog.shelter.ui;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;

// The settings of the work profile itself, gathered in one place
public class WorkHubPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_work_settings;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_work;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.work_hub_intro));
        PreferenceCategory cat = section(screen, R.string.settings_work_profile);
        SettingsActivity a = (SettingsActivity) requireActivity();
        item(cat, R.string.settings_page_sharing, R.string.settings_page_sharing_desc, R.drawable.ic_p_sharing,
                () -> a.openPage(new WorkSettingsFragments.SharingFragment()));
        item(cat, R.string.settings_page_privacy, R.string.settings_page_privacy_desc, R.drawable.ic_p_privacy,
                () -> a.openPage(new WorkSettingsFragments.PrivacyFragment()));
        item(cat, R.string.settings_page_security, R.string.settings_page_security_desc, R.drawable.ic_p_lock,
                () -> a.openPage(new WorkSettingsFragments.SecurityFragment()));
        item(cat, R.string.settings_page_network, R.string.settings_page_network_desc, R.drawable.ic_p_network,
                () -> a.openPage(new WorkSettingsFragments.NetworkFragment()));
        item(cat, R.string.settings_page_tools, R.string.settings_page_tools_desc, R.drawable.ic_p_tune,
                () -> a.openPage(new ToolsFragment()));
    }
}
