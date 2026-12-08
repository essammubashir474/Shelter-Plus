package net.typeblog.shelter.ui;

import android.net.Uri;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.ApkCheck;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.ProfilePolicies;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Quarantine and privacy (features 1-13)
public class QuarantinePage extends PlusPage {
    public static final String PREF_STRIP_LOCATION = "plus_strip_location";

    @Override
    protected int getTitle() {
        return R.string.hub_quarantine;
    }

    // The same name as the Plus tab card, "Untrusted apps"
    @Override
    protected CharSequence titleText() {
        return ShortText.pick(requireContext(), R.string.hub_quarantine_short, R.string.hub_quarantine);
    }

    @Override
    protected int pageColor() {
        return R.color.cat_quarantine;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_quarantine;
    }

    // The apps in quarantine; the walls, switches and the rest are listed under "More on this page"
    @Override
    protected int[] openSections() {
        return new int[]{R.string.quarantine_apps};
    }

    // States worked out by build(), for "More on this page"
    private boolean mStrict = false;
    private int mRefused = 0;
    private int mWalls = 0;

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.quarantine_switches && mStrict) {
            return getResources().getQuantityString(R.plurals.quarantine_switches_status, mRefused, mRefused);
        }
        if (section == R.string.quarantine_walls) {
            return mWalls > 0 ? getResources().getQuantityString(R.plurals.quarantine_walls_status, mWalls, mWalls)
                    : getString(R.string.plus_none_chosen);
        }
        if (section == R.string.quarantine_inspect) return getString(R.string.quarantine_inspect_status);
        return null;
    }

    // Section 4, rule 7: an open section lists at most this many; the rest are on its own screen
    private static final int LIST_MAX = 5;

    private ActivityResultLauncher<String[]> mPickApk;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        mPickApk = registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onApkPicked);
        super.onCreate(savedInstanceState);
    }

    private static Set<String> set(String[] values) {
        return values == null ? new HashSet<>() : new HashSet<>(Arrays.asList(values));
    }

    @Override
    protected void build(PreferenceScreen screen) {
        mStrict = false;
        mRefused = 0;
        mWalls = 0;
        // The page's picture now sits in the card at the top
        HeroPreference hero = hero(screen, R.string.quarantine_lead, R.string.quarantine_intro)
                .art(R.drawable.art_quarantine);
        Bundle q = work(PlusCommands.Q_GET, null);
        if (q == null || !q.getBoolean("ok")) {
            hero.status(getString(R.string.plus_work_unreachable_short), HeroPreference.TONE_ALERT);
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        List<App> apps = workApps();
        Set<String> quarantined = set(q.getStringArray("quarantine"));
        Set<String> fgNet = set(q.getStringArray("fgNet"));
        Set<String> incognito = set(q.getStringArray("incognito"));
        Set<String> denied = set(q.getStringArray("deniedGroups"));
        Bundle disposable = q.getBundle("disposable");

        int n = quarantined.size();
        hero.status(n > 0 ? getResources().getQuantityString(R.plurals.quarantine_status_n, n, n)
                : getString(R.string.quarantine_status_none), HeroPreference.TONE_NORMAL);
        hero.button(getString(R.string.quarantine_hero_add), () -> addApp(apps));

        // Freezing on leaving, the internet rule and incognito need usage access
        if (!q.getBoolean("usageAccess") && (!quarantined.isEmpty() || !fgNet.isEmpty() || !incognito.isEmpty())) {
            // The old, translated row's texts where this language lacks the new ones
            androidx.preference.Preference need = needs(screen, R.string.plus_needs_usage_title,
                    R.string.focus_access_give, R.string.plus_needs_usage_why, R.string.quarantine_access_desc,
                    () -> requestWorkAccess("usage", R.string.access_usage_close, this::refresh));
            details(need, R.string.quarantine_access_desc);
            // The search still finds it by its old title
            need.getExtras().putCharSequence(EXTRA_SEARCH_TITLE, getText(R.string.focus_access_give));
        }

        // ---- the untrusted apps (adding one is the hero's button) ----
        PreferenceCategory qc = quarantined.isEmpty() ? null : section(screen, R.string.quarantine_apps);
        int shown = 0;
        boolean cap = mOnly == 0 && quarantined.size() > LIST_MAX;
        for (String pkg : quarantined) {
            if (cap && shown == LIST_MAX) break;
            shown++;
            // "Walled off" on each app; what that means is its details (long press, the (i))
            androidx.preference.Preference row = item(qc, labelOf(apps, pkg), null, R.drawable.ic_p_quarantine,
                    () -> confirm(labelOf(apps, pkg), getString(R.string.quarantine_release_desc),
                            getString(R.string.quarantine_release), () -> {
                                work(PlusCommands.Q_SET, args("package", pkg, "on", false));
                                refresh();
                            }));
            summary(row, R.string.quarantine_app_desc, R.string.quarantine_app_short);
        }
        if (cap) {
            item(qc, getResources().getQuantityString(R.plurals.plus_show_all_n, n, n), null, R.drawable.ic_p_list,
                    () -> openSection(R.string.quarantine_apps));
        }

        // ---- per-app walls ----
        PreferenceCategory walls = section(screen, R.string.quarantine_walls);
        Set<String> walled = new HashSet<>(fgNet);
        walled.addAll(incognito);
        if (disposable != null) walled.addAll(disposable.keySet());
        mWalls = walled.size();
        retitle(item(walls, getString(R.string.quarantine_fg_net), labels(apps, fgNet, 3), R.drawable.ic_p_network,
                () -> pickWorkApps(getString(R.string.quarantine_fg_net), fgNet, chosen -> updateSet("fgNet", fgNet, chosen))),
                R.string.quarantine_fg_net_short);
        retitle(item(walls, getString(R.string.quarantine_incognito), labels(apps, incognito, 3), R.drawable.ic_p_hidden,
                () -> pickWorkApps(getString(R.string.quarantine_incognito), incognito,
                        chosen -> updateSet("incognito", incognito, chosen))), R.string.quarantine_incognito_short);
        String disposableText = disposable == null || disposable.isEmpty() ? getString(R.string.plus_none_chosen)
                : describeDisposable(apps, disposable);
        item(walls, getString(R.string.quarantine_disposable), disposableText, R.drawable.ic_p_delete, () -> editDisposable(apps, disposable));
        note(walls, getString(R.string.quarantine_walls_note));

        // ---- profile-wide switches ----
        PreferenceCategory sw = section(screen, R.string.quarantine_switches);
        addGroupSwitch(sw, denied, "microphone", R.string.quarantine_mic, R.drawable.ic_p_mic);
        addGroupSwitch(sw, denied, "nearby", R.string.quarantine_nearby, R.drawable.ic_p_wifi);
        addGroupSwitch(sw, denied, "sensors", R.string.quarantine_sensors, R.drawable.ic_p_health);
        addGroupSwitch(sw, denied, "activity", R.string.quarantine_activity, R.drawable.ic_p_focus);
        addGroupSwitch(sw, denied, "contacts", R.string.quarantine_contacts, R.drawable.ic_p_contacts);
        addGroupSwitch(sw, denied, "calendar", R.string.quarantine_calendar, R.drawable.ic_p_schedule);
        addGroupSwitch(sw, denied, "notifications", R.string.quarantine_notifications, R.drawable.ic_p_notifications);
        for (String g : new String[]{"microphone", "nearby", "sensors", "activity", "contacts", "calendar", "notifications"}) {
            if (denied.contains(g)) mRefused++;
        }
        // Camera and location have their own switches: a row that goes there (the old
        // explanation is its details)
        details(link(sw, R.string.quarantine_link_camera, R.string.quarantine_link_camera_desc, R.drawable.ic_p_privacy,
                WorkSettingsFragments.PrivacyFragment.class, R.string.category_work_apps_may),
                R.string.quarantine_switches_note);
        mStrict = q.getBoolean("strict");
        toggle(sw, R.string.quarantine_strict, R.string.quarantine_strict_desc, R.string.quarantine_strict_desc_short,
                R.drawable.ic_p_privacy, mStrict, value -> {
                    Bundle r = work(PlusCommands.SET_BOOL, args("key", "plus_strict_new", "value", value));
                    return r != null && r.getBoolean("ok");
                });

        // ---- phone calls (the note says why SMS and USB are not here) ----
        PreferenceCategory lock = section(screen, R.string.quarantine_lockdown);
        androidx.preference.Preference calls = retitle(addPolicy(lock, ProfilePolicies.BLOCK_OUTGOING_CALLS,
                R.string.policy_block_outgoing_calls, R.string.policy_block_outgoing_calls_desc),
                R.string.policy_block_outgoing_calls_short);
        calls.setIcon(icon(R.drawable.ic_p_call));
        calls.setIconSpaceReserved(true);
        calls.getExtras().putInt(EXTRA_ICON, R.drawable.ic_p_call);
        note(lock, getString(R.string.quarantine_lockdown_note));

        // ---- looking closer ----
        PreferenceCategory look = section(screen, R.string.quarantine_inspect);
        item(look, R.string.quarantine_overview, R.string.quarantine_overview_desc, R.drawable.ic_p_tune,
                () -> ((SettingsActivity) requireActivity()).openPage(new PermissionsPage()));
        item(look, R.string.quarantine_trackers, R.string.quarantine_trackers_desc, R.drawable.ic_p_search,
                () -> ((SettingsActivity) requireActivity()).openPage(new TrackersPage()));
        item(look, R.string.quarantine_online, R.string.quarantine_online_desc, R.drawable.ic_p_network, this::showOnline);
        item(look, R.string.quarantine_check_apk, R.string.quarantine_check_apk_desc, R.drawable.ic_p_android, () -> {
            expectReturn();
            mPickApk.launch(new String[]{"application/vnd.android.package-archive", "application/octet-stream"});
        });

        // ---- sending across ----
        PreferenceCategory send = section(screen, R.string.quarantine_sending);
        toggle(send, R.string.quarantine_strip_location, R.string.quarantine_strip_location_desc,
                R.string.quarantine_strip_location_desc_short, R.drawable.ic_p_privacy,
                LocalStorageManager.getInstance().getBoolean(PREF_STRIP_LOCATION, true), value -> {
                    LocalStorageManager.getInstance().setBoolean(PREF_STRIP_LOCATION, value);
                    // Photos sent from work apps go through the work profile's own copy of Shelter
                    workQuiet(PlusCommands.SET_BOOL, args("key", PREF_STRIP_LOCATION, "value", value));
                    return true;
                });
    }

    // Walls off a work app as untrusted (the hero's button)
    private void addApp(List<App> apps) {
        pickOneWorkApp(getString(R.string.quarantine_add), pkg -> {
            work(PlusCommands.Q_SET, args("package", pkg, "on", true));
            refresh();
            message(labelOf(apps, pkg), getString(R.string.quarantine_added));
        });
    }

    private void addGroupSwitch(PreferenceCategory parent, Set<String> denied, String group, int title, int icon) {
        // Permissions newer than this phone's Android: the switch would do nothing, so it says so
        int needs = "notifications".equals(group) ? 33 : "nearby".equals(group) ? 31 : "activity".equals(group) ? 29 : 0;
        if (android.os.Build.VERSION.SDK_INT < needs && !denied.contains(group)) {
            androidx.preference.Preference row = item(parent, getString(title),
                    getString(R.string.plus_needs_android, needs == 33 ? "13" : needs == 31 ? "12" : "10"), icon, null);
            row.setEnabled(false);
            return;
        }
        toggle(parent, getString(title), null, icon, denied.contains(group), value -> {
            Bundle r = work(PlusCommands.Q_GROUP, args("group", group, "denied", value));
            return r != null && r.getBoolean("ok");
        });
    }

    private void updateSet(String list, Set<String> before, Set<String> after) {
        for (String pkg : after) if (!before.contains(pkg)) work(PlusCommands.Q_SET_IN, args("list", list, "package", pkg, "on", true));
        for (String pkg : before) if (!after.contains(pkg)) work(PlusCommands.Q_SET_IN, args("list", list, "package", pkg, "on", false));
        refresh();
    }

    private String describeDisposable(List<App> apps, Bundle disposable) {
        List<String> parts = new ArrayList<>();
        DateFormat df = DateFormat.getDateInstance(DateFormat.MEDIUM);
        for (String pkg : disposable.keySet()) {
            parts.add(getString(R.string.quarantine_disposable_until, labelOf(apps, pkg), df.format(new Date(disposable.getLong(pkg)))));
        }
        return String.join("\n", parts);
    }

    private void editDisposable(List<App> apps, Bundle disposable) {
        pickOneWorkApp(getString(R.string.quarantine_disposable), pkg -> {
            final int[] days = {1, 3, 7, 14, 30, 0};
            String[] labels = new String[days.length];
            for (int i = 0; i < days.length; i++) {
                // Short labels, so the choices fit as tiles
                labels[i] = days[i] == 0
                        ? ShortText.pick(requireContext(), R.string.quarantine_disposable_keep_tile,
                        R.string.quarantine_disposable_keep).toString()
                        : getResources().getQuantityString(R.plurals.plus_days, days[i], days[i]);
            }
            chooseOne(getString(R.string.quarantine_disposable_when, labelOf(apps, pkg)), labels, -1, which -> {
                long expiry = days[which] == 0 ? 0 : System.currentTimeMillis() + days[which] * 24L * 3600 * 1000;
                work(PlusCommands.Q_DISPOSABLE, args("package", pkg, "expiry", expiry));
                refresh();
            });
        });
    }

    private void showOnline() {
        Bundle result = work(net.typeblog.shelter.services.ServiceCommands.GET_DATA_USAGE, args("days", 1));
        if (result == null || !result.getBoolean("ok")) return;
        ArrayList<String> labels = result.getStringArrayList("labels");
        long[] wifi = result.getLongArray("wifi"), mobile = result.getLongArray("mobile");
        StringBuilder b = new StringBuilder(getString(R.string.quarantine_online_explain)).append("\n\n");
        if (labels == null || labels.isEmpty() || wifi == null || mobile == null) {
            b.append(getString(R.string.quarantine_online_none));
        } else {
            for (int i = 0; i < labels.size(); i++) {
                b.append(labels.get(i)).append(": ")
                        .append(android.text.format.Formatter.formatShortFileSize(requireContext(), wifi[i] + mobile[i]))
                        .append("\n");
            }
        }
        message(getString(R.string.quarantine_online), b.toString());
    }

    private void onApkPicked(Uri uri) {
        if (uri == null) return;
        ApkCheck.Result r = ApkCheck.checkUri(requireContext(), uri);
        message(getString(R.string.quarantine_check_apk), ApkCheck.describe(requireContext(), r));
    }
}
