package net.typeblog.shelter.ui;

import android.app.KeyguardManager;
import android.os.Build;
import android.os.SystemClock;
import android.widget.Toast;

import androidx.preference.Preference;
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

    private Preference row(PreferenceCategory cat, int title, int desc, int icon, String screen) {
        return row(cat, title, desc, 0, icon, screen);
    }

    private Preference row(PreferenceCategory cat, int title, int desc, int descShort, int icon, String screen) {
        return item(cat, title, desc, descShort, icon, () -> GuideUi.openWorkScreen(this, screen, null));
    }

    // "Notification access": on stock Android the work profile's copy of that screen opens and
    // closes at once. Back here that soon: it did not stay, so offer the other way.
    private static final long CLOSED_AT_ONCE_MS = 2500;
    private long mListenersOpenedAt = 0;

    @Override
    public void onResume() {
        super.onResume();
        long opened = mListenersOpenedAt;
        mListenersOpenedAt = 0;
        if (opened > 0 && SystemClock.elapsedRealtime() - opened < CLOSED_AT_ONCE_MS) {
            // Shelter's Notifications page asks for the access through the screen for one app
            requestWorkAccess("notification_listener", R.string.guide_listeners_missing, null);
        }
    }

    // Every row is one tap: nothing folds (openSections() stays null)
    @Override
    protected void build(PreferenceScreen screen) {
        hero(screen, R.string.guide_settings_lead, R.string.guide_settings_intro);

        PreferenceCategory you = section(screen, R.string.guide_settings_you);
        row(you, R.string.guide_screen_accounts, R.string.guide_screen_accounts_desc, R.drawable.ic_p_contacts, "accounts");
        row(you, R.string.guide_screen_google, R.string.guide_screen_google_desc, R.drawable.ic_p_contacts, "google");
        row(you, R.string.guide_screen_passwords, R.string.guide_screen_passwords_desc, R.drawable.ic_p_key, "passwords");
        item(you, R.string.guide_screen_lock, R.string.guide_screen_lock_desc, R.drawable.ic_p_lock, this::openWorkLock);

        PreferenceCategory apps = section(screen, R.string.guide_settings_apps);
        // Android 14 and later open the list on its Personal tab: say where the work apps are
        boolean tabs = Build.VERSION.SDK_INT >= 34;
        Preference all = item(apps, R.string.guide_screen_apps, R.string.guide_screen_apps_desc, R.drawable.ic_p_apps, () -> {
            if (tabs) Toast.makeText(requireContext(), R.string.guide_screen_apps_work_tab, Toast.LENGTH_LONG).show();
            GuideUi.openWorkScreen(this, "apps", null);
        });
        // The description is not a sentence (no full stop of its own, in any language): the hint
        // goes on a line of its own, and the row is shown whole so the hint is not cut off
        if (tabs) {
            all.setSummary(getString(R.string.guide_screen_apps_desc) + "\n" + getString(R.string.guide_screen_apps_work_tab));
            all.getExtras().putBoolean(EXTRA_KEEP, true);
        }
        row(apps, R.string.guide_screen_defaults, R.string.guide_screen_defaults_desc, R.drawable.ic_p_home, "defaults");
        row(apps, R.string.guide_screen_keyboard, R.string.guide_screen_keyboard_desc, R.drawable.ic_p_keyboard, "keyboard");
        row(apps, R.string.guide_screen_notifications, R.string.guide_screen_notifications_desc, R.drawable.ic_p_notifications, "notifications");
        row(apps, R.string.guide_screen_storage, R.string.guide_screen_storage_desc, R.drawable.ic_p_files, "storage");
        row(apps, R.string.guide_screen_battery, R.string.guide_screen_battery_desc, R.drawable.ic_p_battery, "battery");

        PreferenceCategory privacy = section(screen, R.string.guide_settings_privacy);
        row(privacy, R.string.guide_screen_location, R.string.guide_screen_location_desc, R.drawable.ic_p_location, "location");
        row(privacy, R.string.guide_screen_privacy, R.string.guide_screen_privacy_desc, R.drawable.ic_p_privacy, "privacy");
        row(privacy, R.string.guide_screen_usage, R.string.guide_screen_usage_desc, R.drawable.ic_p_stats, "usage");
        item(privacy, R.string.guide_screen_listeners, R.string.guide_screen_listeners_desc, R.drawable.ic_p_watch, () -> {
            mListenersOpenedAt = SystemClock.elapsedRealtime();
            GuideUi.openWorkScreen(this, "notificationAccess", null);
        });
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            row(privacy, R.string.guide_screen_connected, R.string.guide_screen_connected_desc, R.drawable.ic_p_link, "connected");
        }

        PreferenceCategory everything = section(screen, R.string.guide_settings_everything);
        row(everything, R.string.guide_screen_profile, R.string.guide_screen_profile_desc, R.string.guide_screen_profile_desc_short,
                R.drawable.ic_p_work, "workProfile");
        row(everything, R.string.guide_screen_home, R.string.guide_screen_home_desc, R.drawable.ic_p_settings, "home");
        note(everything, getString(R.string.guide_settings_note));
    }

    // A work lock of its own: Android first asks for a screen lock of the phone if it has none,
    // on a screen that does not say why. Shelter says so first.
    private void openWorkLock() {
        KeyguardManager km = requireContext().getSystemService(KeyguardManager.class);
        if (km == null || km.isDeviceSecure()) {
            GuideUi.openWorkScreen(this, "lock", null);
            return;
        }
        PlusDialogs.card(requireContext(), R.drawable.ic_p_lock, pageColor(), getString(R.string.guide_screen_lock),
                        getString(R.string.guide_lock_phone_first))
                .setPositiveButton(R.string.guide_hero_continue, (d, w) -> GuideUi.openWorkScreen(this, "lock", null))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
