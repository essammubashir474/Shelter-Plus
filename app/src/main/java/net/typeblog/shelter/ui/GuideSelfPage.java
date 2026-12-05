package net.typeblog.shelter.ui;

import android.content.Context;
import android.os.Bundle;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatGuide;
import net.typeblog.shelter.plus.Features;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// What Shelter Plus itself does (idea 96): each permission it holds and why, when it goes online,
// how much it sent and received, and (if switched on) a history of that, for both profiles
public class GuideSelfPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.guide_self;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_guide;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_privacy;
    }

    @Override
    protected int[] openSections() {
        return new int[]{R.string.guide_self_online, R.string.guide_self_permissions};
    }

    // Permissions listed before "Show all" (the whole list on its own screen)
    private static final int PERMISSIONS_SHOWN = 5;

    // Permission -> what it is called, why Shelter has it, and its symbol
    private static final Map<String, int[]> WHY = new HashMap<>();

    private static void why(String permission, int title, int reason, int icon) {
        WHY.put(permission, new int[]{title, reason, icon});
    }

    static {
        why("android.permission.INTERNET", R.string.guide_perm_internet, R.string.guide_perm_internet_why, R.drawable.ic_p_network);
        why("android.permission.ACCESS_NETWORK_STATE", R.string.guide_perm_network_state, R.string.guide_perm_network_state_why, R.drawable.ic_p_wifi);
        why("android.permission.REQUEST_INSTALL_PACKAGES", R.string.guide_perm_install, R.string.guide_perm_install_why, R.drawable.ic_p_download);
        why("android.permission.REQUEST_DELETE_PACKAGES", R.string.guide_perm_delete, R.string.guide_perm_delete_why, R.drawable.ic_p_delete);
        why("android.permission.READ_CALENDAR", R.string.guide_perm_calendar, R.string.guide_perm_calendar_why, R.drawable.ic_p_schedule);
        why("android.permission.BLUETOOTH_CONNECT", R.string.guide_perm_bluetooth, R.string.guide_perm_bluetooth_why, R.drawable.ic_p_watch);
        why("android.permission.BLUETOOTH", R.string.guide_perm_bluetooth, R.string.guide_perm_bluetooth_why, R.drawable.ic_p_watch);
        why("android.permission.NFC", R.string.guide_perm_nfc, R.string.guide_perm_nfc_why, R.drawable.ic_p_contactless);
        why("android.permission.FOREGROUND_SERVICE", R.string.guide_perm_foreground, R.string.guide_perm_foreground_why, R.drawable.ic_p_privacy);
        why("android.permission.FOREGROUND_SERVICE_SYSTEM_EXEMPTED", R.string.guide_perm_foreground, R.string.guide_perm_foreground_why, R.drawable.ic_p_privacy);
        why("android.permission.FOREGROUND_SERVICE_SPECIAL_USE", R.string.guide_perm_foreground, R.string.guide_perm_foreground_why, R.drawable.ic_p_privacy);
        why("com.android.launcher.permission.INSTALL_SHORTCUT", R.string.guide_perm_shortcut, R.string.guide_perm_shortcut_why, R.drawable.ic_p_home);
        why("android.permission.MANAGE_EXTERNAL_STORAGE", R.string.guide_perm_all_files, R.string.guide_perm_all_files_why, R.drawable.ic_p_files);
        why("android.permission.READ_EXTERNAL_STORAGE", R.string.guide_perm_storage, R.string.guide_perm_storage_why, R.drawable.ic_p_files);
        why("android.permission.WRITE_EXTERNAL_STORAGE", R.string.guide_perm_storage, R.string.guide_perm_storage_why, R.drawable.ic_p_files);
        why("android.permission.READ_MEDIA_IMAGES", R.string.guide_perm_media, R.string.guide_perm_media_why, R.drawable.ic_p_files);
        why("android.permission.READ_MEDIA_VIDEO", R.string.guide_perm_media, R.string.guide_perm_media_why, R.drawable.ic_p_files);
        why("android.permission.SYSTEM_ALERT_WINDOW", R.string.guide_perm_overlay, R.string.guide_perm_overlay_why, R.drawable.ic_p_privacy);
        why("android.permission.PACKAGE_USAGE_STATS", R.string.guide_perm_usage, R.string.guide_perm_usage_why, R.drawable.ic_p_stats);
        why("android.permission.POST_NOTIFICATIONS", R.string.guide_perm_notifications, R.string.guide_perm_notifications_why, R.drawable.ic_p_notifications);
        why("android.permission.RECEIVE_BOOT_COMPLETED", R.string.guide_perm_boot, R.string.guide_perm_boot_why, R.drawable.ic_p_update);
        why("android.permission.USE_BIOMETRIC", R.string.guide_perm_biometric, R.string.guide_perm_biometric_why, R.drawable.ic_p_fingerprint);
        why("android.permission.USE_EXACT_ALARM", R.string.guide_perm_alarm, R.string.guide_perm_alarm_why, R.drawable.ic_p_timer);
        why("com.android.permission.GET_INSTALLED_APPS", R.string.guide_perm_apps, R.string.guide_perm_apps_why, R.drawable.ic_p_apps);
        why("moe.shizuku.manager.permission.API_V23", R.string.guide_perm_shizuku, R.string.guide_perm_shizuku_why, R.drawable.ic_p_android);
    }

    // "Data Shelter used" folded: both profiles in one line (worked out by build())
    private CharSequence mTrafficStatus = null;

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.guide_self_traffic) return mTrafficStatus;
        return null;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        Context context = requireContext();
        HeroPreference hero = hero(screen, R.string.guide_self_lead, R.string.guide_self_intro);
        Bundle mine = Features.handleMain(context, FeatGuide.MAIN_SELF, new Bundle());
        Bundle work = workQuiet(FeatGuide.SELF, null);
        boolean haveWork = work != null && work.getBoolean("ok");
        // When Shelter goes online, in a few words
        boolean filterOn = haveWork && work.getBoolean("filterOn");
        boolean daily = mine != null && mine.getBoolean("autoUpdate");
        hero.status(getString(filterOn ? (daily ? R.string.guide_self_status_filter : R.string.guide_self_status_filter_only)
                : daily ? R.string.guide_self_status_daily : R.string.guide_self_status_ask), HeroPreference.TONE_NORMAL);

        // ---- going online: each row's state on its first line (the rest may be cut) ----
        PreferenceCategory online = section(screen, R.string.guide_self_online);
        if (mine != null) {
            long last = mine.getLong("lastUpdateCheck");
            item(online, getString(R.string.guide_self_update),
                    getString(R.string.guide_self_last_check, last == 0 ? getString(R.string.guide_never) : GuideUi.time(context, last))
                            + "\n" + getString(daily ? R.string.guide_self_update_how_auto : R.string.guide_self_update_how_manual),
                    R.drawable.ic_p_update, () -> ((SettingsActivity) requireActivity()).openPage(new UpdatesPage()));
        }
        if (haveWork) {
            androidx.preference.Preference filter = item(online, getString(R.string.guide_self_filter), work.getBoolean("filterOn")
                            ? getString(R.string.guide_self_filter_counts, work.getLong("filterForwarded"), work.getLong("filterBlocked"))
                            + "\n" + getString(R.string.guide_self_filter_how)
                            : getString(R.string.guide_self_filter_off), R.drawable.ic_p_dns,
                    () -> ((SettingsActivity) requireActivity()).openPage(new WorkSettingsFragments.NetworkFragment()));
            retitle(filter, R.string.guide_self_filter_short);
            // Shown whole: cut after three lines it ended in the middle of a sentence ("It us…")
            filter.getExtras().putBoolean(EXTRA_KEEP, true);
        }
        item(online, R.string.guide_self_nothing_else, R.string.guide_self_nothing_else_desc,
                R.string.guide_self_nothing_else_desc_short, R.drawable.ic_p_privacy, null);

        // ---- traffic since the phone started ----
        PreferenceCategory traffic = section(screen, R.string.guide_self_traffic);
        mTrafficStatus = null;
        if (mine != null && haveWork) {
            mTrafficStatus = getString(R.string.guide_self_traffic_status,
                    GuideUi.size(context, mine.getLong("sent") + mine.getLong("received")),
                    GuideUi.size(context, work.getLong("sent") + work.getLong("received")));
        }
        if (mine != null) {
            item(traffic, getString(R.string.guide_self_personal), getString(R.string.guide_self_bytes,
                    GuideUi.size(context, mine.getLong("sent")), GuideUi.size(context, mine.getLong("received"))),
                    R.drawable.ic_p_home, null);
        }
        if (haveWork) {
            item(traffic, getString(R.string.guide_self_work), getString(R.string.guide_self_bytes,
                    GuideUi.size(context, work.getLong("sent")), GuideUi.size(context, work.getLong("received"))),
                    R.drawable.ic_p_work, null);
        }
        if (mine != null) text(traffic, getString(R.string.guide_self_traffic_since, GuideUi.time(context, mine.getLong("since"))));

        // ---- the history ----
        PreferenceCategory history = section(screen, R.string.guide_self_history);
        boolean on = mine != null && mine.getBoolean("historyOn");
        toggle(history, R.string.guide_self_history_on, R.string.guide_self_history_on_desc,
                R.string.guide_self_history_on_desc_short, R.drawable.ic_p_history, on, value -> {
            Features.handleMain(context, FeatGuide.MAIN_HISTORY, args("on", value));
            work(FeatGuide.HISTORY, args("on", value));
            getListView().post(this::refresh);
            return true;
        });
        if (on) {
            List<Object[]> rows = new ArrayList<>();
            addRows(rows, mine, false);
            if (haveWork) addRows(rows, work, true);
            rows.sort((a, b) -> Long.compare((Long) b[1], (Long) a[1]));
            if (rows.isEmpty()) text(history, getString(R.string.guide_self_history_empty));
            for (int i = 0; i < rows.size() && i < 40; i++) {
                Object[] r = rows.get(i);
                List<String> reasons = new ArrayList<>();
                for (String w : ((String) r[4]).split(",")) {
                    if ("update".equals(w)) reasons.add(getString(R.string.guide_self_why_update));
                    if ("filter".equals(w)) reasons.add(getString(R.string.guide_self_why_filter));
                }
                String reason = reasons.isEmpty() ? getString(R.string.guide_self_why_unknown)
                        : getString(R.string.guide_self_why, ShortText.join(requireContext(), reasons));
                item(history, getString((Boolean) r[5] ? R.string.guide_self_row_work : R.string.guide_self_row_personal,
                                GuideUi.time(context, (Long) r[0]), GuideUi.clock(context, (Long) r[1])),
                        getString(R.string.guide_self_bytes, GuideUi.size(context, (Long) r[2]), GuideUi.size(context, (Long) r[3]))
                                + "\n" + reason, 0, null);
            }
        }

        // ---- permissions ----
        PreferenceCategory perms = section(screen, R.string.guide_self_permissions);
        item(perms, R.string.guide_self_owner, R.string.guide_self_owner_desc, R.string.guide_self_owner_desc_short,
                R.drawable.ic_p_work, null);
        if (mine != null) {
            ArrayList<String> list = mine.getStringArrayList("permissions");
            boolean[] granted = mine.getBooleanArray("granted");
            ArrayList<String> workList = haveWork ? work.getStringArrayList("permissions") : null;
            boolean[] workGranted = haveWork ? work.getBooleanArray("granted") : null;
            // On the page itself the first few, then "Show all", which opens the whole list
            boolean whole = mOnly == R.string.guide_self_permissions;
            int listed = 0, total = 0;
            for (int i = 0; list != null && i < list.size(); i++) {
                if (!list.get(i).endsWith(".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")) total++;
            }
            for (int i = 0; list != null && i < list.size(); i++) {
                String p = list.get(i);
                // androidx's own permission for its receivers is not one Shelter asks for
                if (p.endsWith(".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")) continue;
                if (!whole && listed >= PERMISSIONS_SHOWN) {
                    item(perms, getResources().getQuantityString(R.plurals.plus_show_all_n, total, total), null,
                            R.drawable.ic_p_list, () -> openSection(R.string.guide_self_permissions));
                    break;
                }
                listed++;
                int[] w = WHY.get(p);
                String title = w != null ? getString(w[0]) : p.substring(p.lastIndexOf('.') + 1);
                String reason = w != null ? getString(w[1]) : getString(R.string.guide_perm_other_why, p);
                boolean here = granted != null && i < granted.length && granted[i];
                int wi = workList == null ? -1 : workList.indexOf(p);
                String state = wi < 0 || workGranted == null || wi >= workGranted.length
                        ? getString(here ? R.string.guide_perm_state_personal_on : R.string.guide_perm_state_personal_off)
                        : getString(R.string.guide_perm_state_both,
                        getString(here ? R.string.guide_perm_on : R.string.guide_perm_off),
                        getString(workGranted[wi] ? R.string.guide_perm_on : R.string.guide_perm_off));
                // The state first: it is what a cut summary must keep
                item(perms, title, state + "\n" + reason, w != null ? w[2] : R.drawable.ic_p_privacy, null);
            }
        }
        note(perms, getString(R.string.guide_self_source));
    }

    // {from, to, sent, received, why, work}
    private static void addRows(List<Object[]> rows, Bundle b, boolean work) {
        if (b == null) return;
        long[] from = b.getLongArray("historyFrom"), to = b.getLongArray("historyTo");
        long[] sent = b.getLongArray("historySent"), received = b.getLongArray("historyReceived");
        String[] why = b.getStringArray("historyWhy");
        if (from == null || to == null || sent == null || received == null || why == null) return;
        for (int i = 0; i < from.length; i++) {
            rows.add(new Object[]{from[i], to[i], sent[i], received[i], why[i] == null ? "" : why[i], work});
        }
    }
}
