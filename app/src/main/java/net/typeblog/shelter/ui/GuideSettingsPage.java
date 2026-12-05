package net.typeblog.shelter.ui;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;

// The work profile's own settings in one list (idea 99): every row opens the work profile's copy
// of a settings screen, for phones that grey these out or hide them
public class GuideSettingsPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.guide_settings;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_guide;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_settings;
    }

    private void row(PreferenceCategory cat, int title, int desc, int icon, String screen) {
        row(cat, title, desc, 0, icon, screen);
    }

    private void row(PreferenceCategory cat, int title, int desc, int descShort, int icon, String screen) {
        item(cat, title, desc, descShort, icon, () -> GuideUi.openWorkScreen(this, screen, null));
    }

    // Every row is one tap: nothing folds (openSections() stays null)
    @Override
    protected void build(PreferenceScreen screen) {
        hero(screen, R.string.guide_settings_lead, R.string.guide_settings_intro);

        PreferenceCategory you = section(screen, R.string.guide_settings_you);
        row(you, R.string.guide_screen_accounts, R.string.guide_screen_accounts_desc, R.drawable.ic_p_contacts, "accounts");
        row(you, R.string.guide_screen_google, R.string.guide_screen_google_desc, R.drawable.ic_p_android, "google");
        row(you, R.string.guide_screen_passwords, R.string.guide_screen_passwords_desc, R.drawable.ic_p_lock, "passwords");
        row(you, R.string.guide_screen_lock, R.string.guide_screen_lock_desc, R.drawable.ic_p_lock, "lock");

        PreferenceCategory apps = section(screen, R.string.guide_settings_apps);
        row(apps, R.string.guide_screen_apps, R.string.guide_screen_apps_desc, R.drawable.ic_p_apps, "apps");
        row(apps, R.string.guide_screen_defaults, R.string.guide_screen_defaults_desc, R.drawable.ic_p_home, "defaults");
        row(apps, R.string.guide_screen_keyboard, R.string.guide_screen_keyboard_desc, R.drawable.ic_p_tune, "keyboard");
        row(apps, R.string.guide_screen_notifications, R.string.guide_screen_notifications_desc, R.drawable.ic_p_notifications, "notifications");
        row(apps, R.string.guide_screen_storage, R.string.guide_screen_storage_desc, R.drawable.ic_p_files, "storage");
        row(apps, R.string.guide_screen_battery, R.string.guide_screen_battery_desc, R.drawable.ic_p_battery, "battery");

        PreferenceCategory privacy = section(screen, R.string.guide_settings_privacy);
        row(privacy, R.string.guide_screen_location, R.string.guide_screen_location_desc, R.drawable.ic_p_privacy, "location");
        row(privacy, R.string.guide_screen_privacy, R.string.guide_screen_privacy_desc, R.drawable.ic_p_privacy, "privacy");
        row(privacy, R.string.guide_screen_usage, R.string.guide_screen_usage_desc, R.drawable.ic_p_stats, "usage");
        row(privacy, R.string.guide_screen_listeners, R.string.guide_screen_listeners_desc, R.drawable.ic_p_notifications, "notificationAccess");
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            row(privacy, R.string.guide_screen_connected, R.string.guide_screen_connected_desc, R.drawable.ic_p_link, "connected");
        }

        PreferenceCategory all = section(screen, R.string.guide_settings_everything);
        row(all, R.string.guide_screen_profile, R.string.guide_screen_profile_desc, R.string.guide_screen_profile_desc_short,
                R.drawable.ic_p_work, "workProfile");
        row(all, R.string.guide_screen_home, R.string.guide_screen_home_desc, R.drawable.ic_p_settings, "home");
        note(all, getString(R.string.guide_settings_note));
    }
}
