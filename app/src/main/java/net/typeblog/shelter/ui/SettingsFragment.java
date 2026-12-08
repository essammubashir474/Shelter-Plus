package net.typeblog.shelter.ui;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.RemoteException;
import android.provider.Settings;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.CheckBoxPreference;
import androidx.preference.DropDownPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.ScreenshotSinkService;
import net.typeblog.shelter.services.ScreenshotSyncService;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.ShizukuHelper;
import net.typeblog.shelter.util.Utility;

import java.util.Arrays;

public class SettingsFragment extends PreferenceFragmentCompat implements Preference.OnPreferenceChangeListener {
    private static final String SETTINGS_VERSION = "settings_version";
    private static final String SETTINGS_SOURCE_CODE = "settings_source_code";
    private static final String SETTINGS_FORK = "settings_fork";
    private static final String SETTINGS_TRANSLATE = "settings_translate";
    private static final String SETTINGS_BUG_REPORT = "settings_bug_report";
    private static final String SETTINGS_PATREON = "settings_patreon";
    private static final String SETTINGS_DONATE = "settings_donate";
    private static final String SETTINGS_CROSS_PROFILE_FILE_CHOOSER = "settings_cross_profile_file_chooser";
    private static final String SETTINGS_BLOCK_CONTACTS_SEARCHING = "settings_block_contacts_searching";
    private static final String SETTINGS_AUTO_FREEZE_SERVICE = "settings_auto_freeze_service";
    private static final String SETTINGS_AUTO_FREEZE_DELAY = "settings_auto_freeze_delay";
    private static final String SETTINGS_SKIP_FOREGROUND = "settings_dont_freeze_foreground";
    private static final String SETTINGS_PAYMENT_STUB = "settings_payment_stub";
    private static final String SETTINGS_SHIZUKU_CLONE = "settings_shizuku_clone";
    private static final String SETTINGS_SCREENSHOT_SYNC = "settings_screenshot_sync";

    private static final int[] AUTO_FREEZE_DELAY_SECONDS = new int[]{0, 60, 2 * 60, 5 * 60};

    private SettingsManager mManager = SettingsManager.getInstance();
    private IShelterService mServiceWork = null;

    private CheckBoxPreference mPrefCrossProfileFileChooser = null;
    private CheckBoxPreference mPrefBlockContactsSearching = null;
    private CheckBoxPreference mPrefAutoFreezeService = null;
    private CheckBoxPreference mPrefSkipForeground = null;
    private CheckBoxPreference mPrefPaymentStub = null;
    private CheckBoxPreference mPrefShizukuClone = null;
    private CheckBoxPreference mPrefScreenshotSync = null;

    private DropDownPreference mPrefAutoFreezeDelay = null;

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ViewCompat.setOnApplyWindowInsetsListener(view.findViewById(androidx.preference.R.id.recycler_view), (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPaddingRelative(0, 0, 0, insets.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        // Shelter Plus: cards, switches, readable descriptions
        SettingsStyle.apply(this);
        // Opened from the settings search: point at the row
        SearchPage.highlight(this);
    }

    // The page's name: "All settings", as on its row on the Plus tab (where this language has
    // that text; else the old "Settings")
    static CharSequence title(Context context) {
        return ShortText.pick(context, R.string.hub_settings, R.string.settings);
    }

    // Shelter Plus: coloured icon tiles for every row of this page, and the full explanation of
    // the rows that show a short description (read on a long press)
    private void decorate() {
        Object[][] rows = {
                {"settings_search", R.drawable.ic_p_search, R.color.cat_help, 0},
                {"settings_page_sharing", R.drawable.ic_p_sharing, R.color.cat_work, 0},
                {"settings_page_privacy", R.drawable.ic_p_privacy, R.color.cat_quarantine, 0},
                {"settings_page_security", R.drawable.ic_p_lock, R.color.cat_update, 0},
                {"settings_page_network", R.drawable.ic_p_network, R.color.cat_network, 0},
                {"settings_page_automation", R.drawable.ic_p_automation, R.color.cat_automation, R.string.settings_page_automation_desc},
                {SETTINGS_AUTO_FREEZE_SERVICE, R.drawable.ic_p_freeze, R.color.cat_files, R.string.settings_auto_freeze_service_desc},
                {SETTINGS_AUTO_FREEZE_DELAY, R.drawable.ic_p_timer, R.color.cat_files, 0},
                {SETTINGS_SKIP_FOREGROUND, R.drawable.ic_p_visibility, R.color.cat_files, R.string.settings_dont_freeze_foreground_desc},
                {SETTINGS_SCREENSHOT_SYNC, R.drawable.ic_p_screenshot, R.color.cat_dual, R.string.settings_screenshot_sync_desc},
                {SETTINGS_CROSS_PROFILE_FILE_CHOOSER, R.drawable.ic_p_folder_shared, R.color.cat_dual, R.string.settings_cross_profile_file_chooser_desc},
                {SETTINGS_BLOCK_CONTACTS_SEARCHING, R.drawable.ic_p_person_off, R.color.cat_dual, R.string.settings_block_contacts_searching_desc},
                {SETTINGS_SHIZUKU_CLONE, R.drawable.ic_p_copy, R.color.cat_dual, R.string.settings_shizuku_clone_desc},
                {SETTINGS_PAYMENT_STUB, R.drawable.ic_p_contactless, R.color.cat_dual, R.string.settings_payment_stub_desc},
                {"settings_page_look", R.drawable.ic_p_palette, R.color.cat_look, 0},
                {"settings_page_tools", R.drawable.ic_p_backup, R.color.cat_help, R.string.settings_page_tools_desc},
                {SETTINGS_VERSION, R.drawable.ic_p_about, R.color.cat_help, 0},
                {SETTINGS_FORK, R.drawable.ic_p_sparkle, R.color.cat_stats, 0},
                {SETTINGS_DONATE, R.drawable.ic_p_support, R.color.cat_support, 0},
                {SETTINGS_SOURCE_CODE, R.drawable.ic_p_code, R.color.cat_help, 0},
                {SETTINGS_TRANSLATE, R.drawable.ic_p_translate, R.color.cat_help, 0},
                {SETTINGS_BUG_REPORT, R.drawable.ic_p_bug, R.color.cat_quarantine, 0},
                {SETTINGS_PATREON, R.drawable.ic_p_link, R.color.cat_support, 0},
        };
        for (Object[] row : rows) {
            androidx.preference.Preference p = findPreference((String) row[0]);
            if (p == null) continue;
            p.setIcon(SettingsStyle.tile(requireContext(), (Integer) row[1], (Integer) row[2]));
            if ((Integer) row[3] != 0) p.getExtras().putCharSequence(SettingsStyle.EXTRA_DETAILS, getText((Integer) row[3]));
        }
        // The same name as the page the row opens and as its card on the Plus tab ("Auto Freeze
        // and rules"); the search still finds it by the old one
        androidx.preference.Preference automation = findPreference("settings_page_automation");
        if (automation != null && ShortText.pickRes(requireContext(), R.string.hub_automation_short,
                R.string.settings_page_automation) == R.string.hub_automation_short) {
            automation.getExtras().putCharSequence(WorkSettingsFragments.Base.EXTRA_SEARCH_TITLE,
                    getText(R.string.settings_page_automation));
            automation.setTitle(R.string.hub_automation_short);
        }
        // Section titles start at the edge of the cards, as on every other page (they started
        // above the rows' text, further in)
        androidx.preference.PreferenceScreen screen = getPreferenceScreen();
        for (int i = 0; screen != null && i < screen.getPreferenceCount(); i++) {
            if (screen.getPreference(i) instanceof androidx.preference.PreferenceCategory) {
                screen.getPreference(i).setIconSpaceReserved(false);
            }
        }
        androidx.preference.Preference search = findPreference("settings_search");
        if (search != null) {
            search.setOnPreferenceClickListener(p -> {
                ((SettingsActivity) requireActivity()).openPage(new SearchPage());
                return true;
            });
        }
    }

    @Override
    public void onCreatePreferences(Bundle bundle, String s) {
        addPreferencesFromResource(R.xml.preferences_settings);
        decorate();
        mServiceWork = ((SettingsActivity) requireActivity()).getWorkService();

        // Set the displayed version
        try {
            findPreference(SETTINGS_VERSION).setSummary(
                    getContext().getPackageManager().getPackageInfo(
                            getContext().getPackageName(), 0).versionName);
        } catch (PackageManager.NameNotFoundException e) {
            // WTF?
        }

        // The rows of About open their web page
        findPreference(SETTINGS_FORK)
                .setOnPreferenceClickListener(this::openUrl);
        findPreference(SETTINGS_SOURCE_CODE)
                .setOnPreferenceClickListener(this::openUrl);
        findPreference(SETTINGS_BUG_REPORT)
                .setOnPreferenceClickListener(this::openUrl);
        findPreference(SETTINGS_PATREON)
                .setOnPreferenceClickListener(this::openUrl);
        findPreference(SETTINGS_DONATE).setOnPreferenceClickListener(pref -> {
            showDonate();
            return true;
        });
        findPreference(SETTINGS_TRANSLATE)
                .setOnPreferenceClickListener(this::openUrl);

        // === Interactions ===
        mPrefCrossProfileFileChooser = (CheckBoxPreference) findPreference(SETTINGS_CROSS_PROFILE_FILE_CHOOSER);
        mPrefCrossProfileFileChooser.setChecked(mManager.getCrossProfileFileChooserEnabled());
        mPrefCrossProfileFileChooser.setOnPreferenceChangeListener(this);
        mPrefBlockContactsSearching = (CheckBoxPreference) findPreference(SETTINGS_BLOCK_CONTACTS_SEARCHING);
        mPrefBlockContactsSearching.setChecked(mManager.getBlockContactsSearchingEnabled());
        mPrefBlockContactsSearching.setOnPreferenceChangeListener(this);
        mPrefPaymentStub = (CheckBoxPreference) findPreference(SETTINGS_PAYMENT_STUB);
        mPrefPaymentStub.setChecked(mManager.getPaymentStubEnabled());
        mPrefPaymentStub.setOnPreferenceChangeListener(this);
        mPrefShizukuClone = (CheckBoxPreference) findPreference(SETTINGS_SHIZUKU_CLONE);
        mPrefShizukuClone.setChecked(mManager.getShizukuCloneEnabled());
        mPrefShizukuClone.setOnPreferenceChangeListener(this);
        mPrefScreenshotSync = (CheckBoxPreference) findPreference(SETTINGS_SCREENSHOT_SYNC);
        mPrefScreenshotSync.setChecked(mManager.getScreenshotSyncEnabled());
        mPrefScreenshotSync.setOnPreferenceChangeListener(this);
        mPrefScreenshotSync.setEnabled(ScreenshotSyncService.isSupported());
        if (!ScreenshotSyncService.isSupported()) {
            // Greyed out: say why
            mPrefScreenshotSync.setSummary(getString(R.string.plus_needs_android, "10"));
        }

        // === Services ===
        mPrefAutoFreezeService = (CheckBoxPreference) findPreference(SETTINGS_AUTO_FREEZE_SERVICE);
        mPrefAutoFreezeService.setChecked(mManager.getAutoFreezeServiceEnabled());
        mPrefAutoFreezeService.setOnPreferenceChangeListener(this);
        mPrefAutoFreezeDelay = findPreference(SETTINGS_AUTO_FREEZE_DELAY);
        mPrefAutoFreezeDelay.setOnPreferenceChangeListener(this);
        mPrefAutoFreezeDelay.setEntries(Arrays.stream(AUTO_FREEZE_DELAY_SECONDS).mapToObj(this::delayText).toArray(String[]::new));
        mPrefAutoFreezeDelay.setEntryValues(Arrays.stream(AUTO_FREEZE_DELAY_SECONDS).mapToObj(String::valueOf).toArray(String[]::new));
        mPrefSkipForeground = (CheckBoxPreference) findPreference(SETTINGS_SKIP_FOREGROUND);
        mPrefSkipForeground.setChecked(mManager.getSkipForegroundEnabled());
        mPrefSkipForeground.setOnPreferenceChangeListener(this);
        updateAutoFreezeDelay();

        // Disable FileSuttle on Q for now
        // Supported on R and beyond
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
            mPrefCrossProfileFileChooser.setEnabled(false);
        }

        // Disable FileShuttle for Android Go
        // as it requires SYSTEM_ALERT_WINDOW which
        // is not allowed on Go devices
        ActivityManager am = (ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
        if (am.isLowRamDevice()) {
            mPrefCrossProfileFileChooser.setEnabled(false);
        }
        fadeIcons();
    }

    // A row that is switched off shows its icon faded, as its text: the tile alone would still
    // look tappable
    private void fadeIcons() {
        fadeIcons(mPrefAutoFreezeService.isChecked());
    }

    // autoFreeze: whether Auto Freeze is on (or about to be), for the rows that depend on it
    private void fadeIcons(boolean autoFreeze) {
        androidx.preference.PreferenceScreen screen = getPreferenceScreen();
        if (screen == null) return;
        fadeIcons(screen, autoFreeze);
    }

    private void fadeIcons(androidx.preference.PreferenceGroup group, boolean autoFreeze) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference p = group.getPreference(i);
            if (p instanceof androidx.preference.PreferenceGroup) {
                fadeIcons((androidx.preference.PreferenceGroup) p, autoFreeze);
                continue;
            }
            if (p.getIcon() == null) continue;
            boolean on = SETTINGS_AUTO_FREEZE_SERVICE.equals(p.getDependency()) ? autoFreeze : p.isEnabled();
            p.getIcon().mutate().setAlpha(on ? 255 : 90);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        // Also when the settings search opened this page on top of itself
        requireActivity().setTitle(title(requireContext()));

        // Update all preferences that may change when returning
        // i.e. preferences that open another dialog for picking
        updateAutoFreezeDelay();

        // Back from a settings screen the File Shuttle setup sent the user to
        if (mShuttleSetupWaiting) {
            mShuttleSetupWaiting = false;
            MainActivity.endOperation();
            continueShuttleSetup();
        }
    }

    private boolean mSyncTriedShizuku = false;

    // ---- File Shuttle setup ----
    private boolean mShuttleSetupWaiting = false;
    private boolean mShuttleTriedShizuku = false;

    // {text of the step, access name, in the work profile?}
    private java.util.List<Object[]> missingShuttleSteps() {
        java.util.List<Object[]> steps = new java.util.ArrayList<>();
        boolean workFiles = false, workOverlay = false;
        try {
            workFiles = mServiceWork.hasAllFileAccessPermission();
            workOverlay = mServiceWork.hasSystemAlertPermission();
        } catch (RemoteException | RuntimeException e) {
            DebugLog.e("File Shuttle setup: the work profile did not answer", e);
        }
        if (!Utility.checkAllFileAccessPermission())
            steps.add(new Object[]{R.string.shuttle_step_files_personal, "all_files", false});
        if (!workFiles)
            steps.add(new Object[]{R.string.shuttle_step_files_work, "all_files", true});
        if (!Utility.checkSystemAlertPermission(getContext()))
            steps.add(new Object[]{R.string.shuttle_step_overlay_personal, "overlay", false});
        if (!workOverlay)
            steps.add(new Object[]{R.string.shuttle_step_overlay_work, "overlay", true});
        return steps;
    }

    private void continueShuttleSetup() {
        if (!isAdded()) return;
        final java.util.List<Object[]> steps = missingShuttleSteps();
        if (steps.isEmpty()) {
            if (!mManager.getCrossProfileFileChooserEnabled()) {
                mManager.setCrossProfileFileChooserEnabled(true);
                mPrefCrossProfileFileChooser.setChecked(true);
                new AlertDialog.Builder(getContext())
                        .setTitle(R.string.shuttle_setup_title)
                        .setMessage(R.string.shuttle_setup_done)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            }
            return;
        }

        // With Shizuku nothing has to be switched on by hand
        if (!mShuttleTriedShizuku && mManager.getShizukuCloneEnabled() && ShizukuHelper.isAvailable()) {
            mShuttleTriedShizuku = true;
            ShizukuHelper.requestPermission((granted) -> {
                if (!isAdded()) return;
                if (!granted) {
                    continueShuttleSetup();
                    return;
                }
                android.widget.Toast.makeText(getContext(), R.string.shuttle_setup_shizuku,
                        android.widget.Toast.LENGTH_SHORT).show();
                grantShuttleSteps(steps);
            });
            return;
        }

        final Object[] step = steps.get(0);
        // Four steps in total; the ones already done count as done
        int number = 4 - steps.size() + 1;
        new AlertDialog.Builder(getContext())
                .setTitle(getString(R.string.shuttle_setup_title) + ": " + getString(R.string.shuttle_step, number, 4))
                .setMessage((int) step[0])
                .setPositiveButton(R.string.access_open_settings, (dialog, which) -> {
                    mShuttleSetupWaiting = true;
                    // Not the user leaving Shelter: keep the connection to the work profile
                    MainActivity.beginOperation();
                    openAccessSettings((String) step[1], (boolean) step[2]);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // Everything that is missing in one go: binding the Shizuku service again right after it
    // has been released fails, so all of it is asked for through a single connection
    private void grantShuttleSteps(final java.util.List<Object[]> steps) {
        if (!isAdded()) return;
        final java.util.List<String> accesses = new java.util.ArrayList<>();
        final java.util.List<Integer> users = new java.util.ArrayList<>();
        try {
            for (Object[] step : steps) {
                if ((boolean) step[2]) {
                    mServiceWork.setShellAccessAllowed(true);
                    users.add(mServiceWork.getUserId());
                } else {
                    users.add(android.os.Process.myUid() / 100000);
                }
                accesses.add((String) step[1]);
            }
        } catch (RemoteException | RuntimeException e) {
            continueShuttleSetup();
            return;
        }
        ShizukuHelper.runInShell("grant what File Shuttle needs", (shell) -> {
            String last = "0" + '\n';
            for (int i = 0; i < accesses.size(); i++) {
                last = shell.grantOwnAccess(accesses.get(i), users.get(i));
                if (!last.startsWith("0")) return last;
            }
            return last;
        }, (success, output) -> continueShuttleSetup());
    }

    // The screen where one access is switched on, for Shelter in this or in the work profile
    private void openAccessSettings(String access, boolean inWorkProfile) {
        if (inWorkProfile) {
            Utility.openWorkProfileSettings(getContext(), access, null);
            return;
        }
        Uri self = Uri.parse("package:" + getContext().getPackageName());
        Intent specific = "overlay".equals(access)
                ? new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, self)
                : new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, self);
        try {
            startActivity(specific);
        } catch (RuntimeException e) {
            // The phone only has the list of all apps
            try {
                startActivity(new Intent("overlay".equals(access) ? Settings.ACTION_MANAGE_OVERLAY_PERMISSION
                        : Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (RuntimeException e2) {
                android.widget.Toast.makeText(getContext(), R.string.settings_screen_unavailable,
                        android.widget.Toast.LENGTH_LONG).show();
            }
        }
    }

    private void updateAutoFreezeDelay() {
        updateAutoFreezeDelay(mPrefAutoFreezeService.isChecked());
    }

    // autoFreeze: whether Auto Freeze is on (or about to be). While it is off, the rows that
    // depend on it say so.
    private void updateAutoFreezeDelay(boolean autoFreeze) {
        mPrefAutoFreezeDelay.setSummary(autoFreeze ? delayText(mManager.getAutoFreezeDelay())
                : getString(R.string.settings_needs_auto_freeze));
        if (mPrefSkipForeground != null) {
            mPrefSkipForeground.setSummary(autoFreeze ? R.string.settings_dont_freeze_foreground_short
                    : R.string.settings_needs_auto_freeze);
        }
    }

    // "Right away", "1 minute", "5 minutes"
    private String delayText(int seconds) {
        int minutes = seconds / 60;
        return minutes == 0 ? getString(R.string.auto_freeze_delay_none)
                : getResources().getQuantityString(R.plurals.auto_freeze_delay_minutes, minutes, minutes);
    }

    // Where people can support Shelter Plus. The names are brands, so they are not translated;
    // the line under each says what kind of gift it is. (GitHub Sponsors is left out until it
    // is approved.)
    private void showDonate() {
        String[] names = {"Ko-fi", "Liberapay"};
        int[] lines = {R.string.settings_donate_kofi_desc, R.string.settings_donate_liberapay_desc};
        int[] urls = {R.string.settings_donate_kofi_url, R.string.settings_donate_liberapay_url};
        CharSequence[] labels = new CharSequence[names.length];
        int[] icons = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            android.text.SpannableStringBuilder label = new android.text.SpannableStringBuilder(names[i]).append('\n');
            int start = label.length();
            label.append(getText(lines[i]));
            label.setSpan(new android.text.style.RelativeSizeSpan(0.875f), start, label.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            label.setSpan(new android.text.style.ForegroundColorSpan(
                            androidx.core.content.ContextCompat.getColor(requireContext(), R.color.colorTextSecondary)),
                    start, label.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            labels[i] = label;
            icons[i] = R.drawable.ic_p_favorite;
        }
        PlusDialogs.actions(requireContext(), R.drawable.ic_p_support, R.color.cat_support,
                getString(R.string.settings_donate), labels, icons, -1, which -> openUrl(getString(urls[which])));
    }

    // The web page of a row of About
    private String urlOf(Preference pref) {
        switch (pref.getKey()) {
            case SETTINGS_FORK:
                return getString(R.string.settings_fork_url);
            case SETTINGS_SOURCE_CODE:
                return getString(R.string.settings_source_code_url);
            case SETTINGS_BUG_REPORT:
                return getString(R.string.settings_bug_report_url);
            case SETTINGS_PATREON:
                return getString(R.string.settings_patreon_url);
            case SETTINGS_TRANSLATE:
                return GuidePage.TRANSLATE_URL;
            default:
                return null;
        }
    }

    private boolean openUrl(Preference pref) {
        String url = urlOf(pref);
        if (url != null) openUrl(url);
        return true;
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (android.content.ActivityNotFoundException e) {
            // No browser: show the address, so it can be copied
            PlusDialogs.card(requireContext(), R.drawable.ic_p_link, R.color.cat_help,
                            getString(R.string.guide_no_browser), url)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newState) {
        if (preference == mPrefCrossProfileFileChooser) {
            boolean enabled = (boolean) newState;
            if (!enabled) {
                mManager.setCrossProfileFileChooserEnabled(false);
                return true;
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // File Shuttle needs access to all files and "display over other apps" (it has
                // to start something in the other profile while Shelter is not on screen), in
                // both profiles. The setup walks through whatever is missing, one step at a
                // time, and switches File Shuttle on at the end.
                // NOTE: The overlay permission may mask bugs with background activities.
                // Always test with it disabled.
                mShuttleTriedShizuku = false;
                continueShuttleSetup();
                return mManager.getCrossProfileFileChooserEnabled();
            }

            mManager.setCrossProfileFileChooserEnabled(true);
            return true;
        } else if (preference == mPrefBlockContactsSearching) {
            mManager.setBlockContactsSearchingEnabled((boolean) newState);
            return true;
        } else if (preference == mPrefAutoFreezeService) {
            mManager.setAutoFreezeServiceEnabled((boolean) newState);
            updateAutoFreezeDelay((boolean) newState);
            fadeIcons((boolean) newState);
            return true;
        } else if (preference == mPrefAutoFreezeDelay) {
            mManager.setAutoFreezeDelay(Integer.parseInt((String) newState));
            updateAutoFreezeDelay();
            return true;
        } else if (preference == mPrefSkipForeground) {
            boolean enabled = (boolean) newState;
            if (!enabled) {
                mManager.setSkipForegroundEnabled(false);
                return true;
            }

            boolean hasPermission = ensureSpecialAccessPermission(() -> {
                try {
                    return mServiceWork.hasUsageStatsPermission() && Utility.checkUsageStatsPermission(getContext());
                } catch (RemoteException e) {
                    return false;
                }
            }, R.string.request_usage_stats, Settings.ACTION_USAGE_ACCESS_SETTINGS);

            if (!hasPermission)
                return false;

            mManager.setSkipForegroundEnabled(true);
            return true;
        } else if (preference == mPrefPaymentStub) {
            mManager.setPaymentStubEnabled((boolean) newState);
            return true;
        } else if (preference == mPrefScreenshotSync) {
            boolean enabled = (boolean) newState;
            try {
                if (enabled && !mServiceWork.hasSystemAlertPermission()) {
                    // The Shelter inside the work profile has to start something in the main
                    // profile while the user is in another app. Android only lets apps with this
                    // permission do that. With Shizuku Shelter takes it itself; otherwise take
                    // the user straight to it.
                    if (!mSyncTriedShizuku && mManager.getShizukuCloneEnabled() && ShizukuHelper.isAvailable()) {
                        mSyncTriedShizuku = true;
                        mServiceWork.setShellAccessAllowed(true);
                        final int userId = mServiceWork.getUserId();
                        ShizukuHelper.requestPermission((granted) -> {
                            if (!isAdded()) return;
                            if (!granted) {
                                onPreferenceChange(mPrefScreenshotSync, true);
                                return;
                            }
                            ShizukuHelper.runInShell("grant overlay access to user " + userId,
                                    (shell) -> shell.grantOwnAccess("overlay", userId), (success, output) -> {
                                        if (!isAdded()) return;
                                        // Second pass: goes through now, or explains what is missing
                                        if (onPreferenceChange(mPrefScreenshotSync, true)) {
                                            mPrefScreenshotSync.setChecked(true);
                                        }
                                    });
                        });
                        return false;
                    }
                    mSyncTriedShizuku = false;
                    new AlertDialog.Builder(getContext())
                            .setMessage(R.string.screenshot_sync_needs_overlay)
                            .setPositiveButton(android.R.string.ok,
                                    (dialog, which) -> openWorkProfileOverlaySettings())
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                    return false;
                }
                mServiceWork.setScreenshotSyncEnabled(enabled);
                mManager.setScreenshotSyncEnabled(enabled);
                if (enabled) {
                    // The direct line for the pictures, and the service that keeps our end of it
                    mServiceWork.setScreenshotSink(ScreenshotSinkService.getSink(getContext()));
                    ScreenshotSinkService.startIfEnabled(getContext());
                } else {
                    mServiceWork.setScreenshotSink(null);
                    ScreenshotSinkService.stop(getContext());
                }
            } catch (RemoteException | RuntimeException e) {
                DebugLog.e("Could not change the screenshot sync", e);
                return false;
            }
            return true;
        } else if (preference == mPrefShizukuClone) {
            boolean enabled = (boolean) newState;
            try {
                // Lifts (or restores) the restriction that keeps the shell out of the work profile
                mServiceWork.setShellAccessAllowed(enabled);
            } catch (RemoteException | RuntimeException e) {
                DebugLog.e("Could not change shell access to the work profile", e);
                return false;
            }
            mManager.setShizukuCloneEnabled(enabled);

            if (enabled) {
                if (!ShizukuHelper.isAvailable()) {
                    new AlertDialog.Builder(getContext())
                            .setMessage(R.string.shizuku_not_running)
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                } else {
                    // Ask for the permission right away instead of in the middle of the first clone
                    ShizukuHelper.requestPermission((granted) -> { });
                }
            }
            return true;
        } else {
            return false;
        }
    }

    // Open "display over other apps" from inside the work profile, so that the list the user
    // sees is the one that contains the work profile's Shelter
    private void openWorkProfileOverlaySettings() {
        try {
            Intent intent = new Intent(DummyActivity.OPEN_OVERLAY_SETTINGS);
            Utility.transferIntentToProfile(getContext(), intent);
            startActivity(intent);
        } catch (RuntimeException e) {
            DebugLog.e("Could not open the overlay settings inside the work profile", e);
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
        }
    }

    private interface CheckPermissionCallback {
        boolean check();
    }

    private boolean ensureSpecialAccessPermission(CheckPermissionCallback checkPermission, int alertRes, String settingsAction) {
        if (!checkPermission.check()) {
            new AlertDialog.Builder(getContext())
                    .setMessage(alertRes)
                    .setPositiveButton(android.R.string.ok,
                            (dialog, which) -> startActivity(new Intent(settingsAction)))
                    .setNegativeButton(android.R.string.cancel,
                            (dialog, which) -> dialog.dismiss())
                    .show();
            return false;
        } else {
            return true;
        }
    }
}
