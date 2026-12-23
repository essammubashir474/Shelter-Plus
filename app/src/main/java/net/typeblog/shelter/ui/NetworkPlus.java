package net.typeblog.shelter.ui;

import android.os.Bundle;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.CheckBoxPreference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatNet;
import net.typeblog.shelter.plus.NetLists;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.util.AppLock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

// The Shelter Plus part of the Network page: ad and tracker filter (70), its log (71), an
// internet schedule per app (replacing 72), the VPN check (73), and the way to the controls of
// list 3 (NetPlusPage)
final class NetworkPlus {
    private NetworkPlus() {
    }

    // Builds the "Ads and trackers" section (the first one of the page). Returns whether the
    // filter is on.
    static boolean build(WorkSettingsFragments.NetworkFragment f, PreferenceScreen screen) {
        PreferenceCategory cat = f.addCategory(screen, R.string.netplus_category, R.string.netplus_category_short);
        Bundle log = f.call(PlusCommands.NET_LOG, null, false);
        boolean on = log != null && log.getBoolean("on");

        // How cut-off apps are blocked while the filter is on; shown with the filter
        CheckBoxPreference soft = new CheckBoxPreference(f.requireContext());
        soft.setPersistent(false);
        soft.setTitle(R.string.netplus_soft_cutoff);
        soft.getExtras().putInt(WorkSettingsFragments.Base.EXTRA_TITLE_RES, R.string.netplus_soft_cutoff);
        f.summary(soft, R.string.netplus_soft_cutoff_desc, R.string.netplus_soft_cutoff_desc_short);
        f.retitle(soft, R.string.netplus_soft_cutoff_short);
        WorkSettingsFragments.withIcon(f, soft, R.drawable.ic_p_tune);
        soft.setChecked(log != null && log.getBoolean("soft"));
        soft.setVisible(on);
        soft.setOnPreferenceChangeListener((p, value) -> {
            boolean v = (Boolean) value;
            // Either way it loosens something while the filter is on: owner only in a kids mode
            asOwner(f, PlusCommands.NET_DNS, args("soft", v), r -> {
                if (r != null && r.getBoolean("ok")) soft.setChecked(v);
            });
            return false;
        });

        CheckBoxPreference filter = new CheckBoxPreference(f.requireContext());
        filter.setPersistent(false);
        filter.setTitle(R.string.netplus_filter);
        filter.getExtras().putInt(WorkSettingsFragments.Base.EXTRA_TITLE_RES, R.string.netplus_filter);
        f.summary(filter, R.string.netplus_filter_desc, R.string.netplus_filter_desc_short);
        f.retitle(filter, R.string.netplus_filter_short);
        WorkSettingsFragments.withIcon(f, filter, R.drawable.ic_p_dns);
        filter.setChecked(on);
        // Which lists it uses, once the user chose others than the built-in one
        String chosen = listsSummary(f, f.call(FeatNet.LISTS, null, false));
        if (chosen != null) filter.setSummary(chosen);
        // On, but not running: apps are cut off right now and have the VPN to themselves
        if (on && !log.getBoolean("running")) filter.setSummary(R.string.netplus_filter_paused);
        filter.setOnPreferenceChangeListener((p, value) -> {
            boolean v = (Boolean) value;
            if (v) {
                new AlertDialog.Builder(f.requireContext())
                        .setTitle(R.string.netplus_filter)
                        .setMessage(f.getString(R.string.netplus_filter_confirm) + "\n\n"
                                + f.getString(R.string.netplus_filter_cutoff))
                        .setPositiveButton(R.string.netplus_filter_on, (d, w) -> {
                            Bundle r = f.call(PlusCommands.NET_DNS, args("on", true), true);
                            if (r != null && r.getBoolean("ok")) {
                                filter.setChecked(true);
                                soft.setVisible(true);
                                f.filterChanged(true);
                            }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return false;
            }
            // Off ends SafeSearch and the filter lists too: owner only in a kids mode
            asOwner(f, PlusCommands.NET_DNS, args("on", false), r -> {
                if (r == null || !r.getBoolean("ok")) return;
                filter.setChecked(false);
                soft.setVisible(false);
                if (chosen != null) filter.setSummary(chosen);
                else f.summary(filter, R.string.netplus_filter_desc, R.string.netplus_filter_desc_short);
                f.filterChanged(false);
            });
            return false;
        });
        cat.addPreference(filter);
        cat.addPreference(soft);
        WorkSettingsFragments.withIcon(f, f.addAction(cat, R.string.netlog_title, R.string.netplus_log_desc, () ->
                ((SettingsActivity) f.requireActivity()).openPage(new NetworkLogPage())), R.drawable.ic_p_search);

        WorkSettingsFragments.withIcon(f, f.addAction(cat, R.string.netplus_schedule, R.string.netplus_schedule_desc,
                R.string.netplus_schedule_desc_short, () -> schedule(f)), R.drawable.ic_p_schedule);
        WorkSettingsFragments.withIcon(f, f.addAction(cat, R.string.vpn_check, R.string.vpn_check_desc, () -> vpnCheck(f)),
                R.drawable.ic_p_privacy);
        // List 3: Wi-Fi-only apps, filter lists, encrypted DNS, SafeSearch, VPN exceptions,
        // Android's network log, what work apps see
        WorkSettingsFragments.withIcon(f, f.addAction(cat, R.string.netx_title, R.string.netx_entry_desc,
                R.string.netx_entry_desc_short, () -> ((SettingsActivity) f.requireActivity()).openPage(new NetPlusPage())),
                R.drawable.ic_p_settings);
        return on;
    }

    // What the filter blocks, or null while only the built-in list is chosen (the usual text)
    private static String listsSummary(WorkSettingsFragments.NetworkFragment f, Bundle lists) {
        if (lists == null || !lists.getBoolean("ok")) return null;
        String[] ids = lists.getStringArray("ids"), names = lists.getStringArray("names");
        boolean[] chosen = lists.getBooleanArray("chosen");
        if (ids == null || names == null || chosen == null) return null;
        ArrayList<String> on = new ArrayList<>();
        boolean onlyBuiltIn = true;
        for (int i = 0; i < ids.length; i++) {
            if (!chosen[i]) continue;
            on.add(NetLists.name(f.requireContext(), ids[i], names[i]));
            if (!NetLists.BUILTIN.equals(ids[i])) onlyBuiltIn = false;
        }
        if (onlyBuiltIn && on.size() == 1) return null;
        return on.isEmpty() ? f.getString(R.string.netx_lists_none)
                : f.getString(R.string.netx_filter_lists_summary, ShortText.join(f.requireContext(), on));
    }

    private static Bundle args(String k, boolean v) {
        Bundle b = new Bundle();
        b.putBoolean(k, v);
        return b;
    }

    interface Answer {
        // The work side's answer, or null if it could not be reached
        void done(Bundle result);
    }

    // As PlusPage.asOwner, for the Network page (also its VPN chooser): a change the work side
    // refuses while a kids mode is on (kidsLocked) is sent again on the owner's behalf after the
    // phone's lock. Errors are shown. done is not called if the lock is not passed: nothing
    // changed then.
    static void asOwner(WorkSettingsFragments.NetworkFragment f, String method, Bundle args, Answer done) {
        Bundle a = new Bundle(args);
        Bundle r = f.call(method, a, false);
        if (r != null && r.getBoolean("kidsLocked", false)) {
            Runnable send = () -> {
                if (!f.isAdded()) return;
                a.putBoolean("owner", true);
                done.done(f.call(method, a, true));
            };
            if (f.getActivity() != null && AppLock.isAvailable(f.requireContext())) {
                AppLock.authenticate(f.requireActivity(), f.getString(R.string.modes_kids_owner_title), send, () -> { });
            } else {
                // No screen lock to ask for: as for leaving a kids mode, Shelter's own screens
                // act for the owner
                send.run();
            }
            return;
        }
        if (r == null) f.toast(f.getString(R.string.work_profile_unreachable));
        else if (!r.getBoolean("ok", false)) f.toast(f.getString(R.string.command_failed, r.getString("error")));
        done.done(r);
    }

    private static void schedule(WorkSettingsFragments.NetworkFragment f) {
        Bundle current = f.call(PlusCommands.NET_SCHEDULE, new Bundle(), true);
        if (current == null || !current.getBoolean("ok")) return;
        Bundle list = f.call(PlusCommands.LIST_APPS, null, true);
        if (list == null || list.getStringArray("packages") == null) return;
        String[] pkgs = list.getStringArray("packages"), labels = list.getStringArray("labels");
        Set<String> chosen = new HashSet<>(Arrays.asList(current.getStringArray("packages") == null
                ? new String[0] : current.getStringArray("packages")));
        boolean[] checked = new boolean[pkgs.length];
        for (int i = 0; i < pkgs.length; i++) checked[i] = chosen.contains(pkgs[i]);
        new AlertDialog.Builder(f.requireContext())
                .setTitle(R.string.netplus_schedule_apps)
                .setMultiChoiceItems(labels, checked, (d, i, c) -> checked[i] = c)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    ArrayList<String> sel = new ArrayList<>();
                    for (int i = 0; i < pkgs.length; i++) if (checked[i]) sel.add(pkgs[i]);
                    if (sel.isEmpty()) {
                        Bundle a = new Bundle();
                        a.putStringArray("packages", new String[0]);
                        f.call(PlusCommands.NET_SCHEDULE, a, true);
                        return;
                    }
                    int from = current.getInt("from", 22 * 60), to = current.getInt("to", 7 * 60);
                    boolean clock24 = android.text.format.DateFormat.is24HourFormat(f.requireContext());
                    new android.app.TimePickerDialog(f.requireContext(), (v1, h1, m1) ->
                            new android.app.TimePickerDialog(f.requireContext(), (v2, h2, m2) -> {
                                Bundle a = new Bundle();
                                a.putStringArray("packages", sel.toArray(new String[0]));
                                a.putInt("from", h1 * 60 + m1);
                                a.putInt("to", h2 * 60 + m2);
                                Bundle r = f.call(PlusCommands.NET_SCHEDULE, a, true);
                                if (r != null && r.getBoolean("ok")) f.toast(f.getString(R.string.netplus_schedule_saved));
                            }, Math.max(0, to) / 60, Math.max(0, to) % 60, clock24) {
                                {
                                    PlusPage.sayAbove(this, f.getString(R.string.netplus_schedule_to));
                                }
                            }.show(), Math.max(0, from) / 60, Math.max(0, from) % 60, clock24) {
                        {
                            PlusPage.sayAbove(this, f.getString(R.string.netplus_schedule_from));
                        }
                    }.show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void vpnCheck(WorkSettingsFragments.NetworkFragment f) {
        Bundle r = f.call(PlusCommands.NET_CHECK, null, true);
        if (r == null || !r.getBoolean("ok")) return;
        String always = r.getString("alwaysOn", "");
        boolean lockdown = r.getBoolean("lockdown");
        boolean active = r.getBoolean("vpnActive");
        StringBuilder b = new StringBuilder();
        boolean ours = f.requireContext().getPackageName().equals(always);
        // Shelter's own filter or block counts as active, but it carries no traffic anywhere: the
        // text about Shelter's slot below says what it is
        if (!ours && r.getString("shelterVpn", "").isEmpty()) b.append(f.getString(active ? R.string.vpn_check_active : R.string.vpn_check_inactive)).append("\n\n");
        if (always.isEmpty()) {
            b.append(f.getString(R.string.vpn_check_no_always_on));
        } else if (f.requireContext().getPackageName().equals(always)) {
            b.append(f.getString(R.string.vpn_check_shelter));
        } else if (!lockdown) {
            b.append(f.getString(R.string.vpn_check_no_lockdown, always));
        } else {
            b.append(f.getString(R.string.vpn_check_good, always));
        }
        AlertDialog.Builder d = new AlertDialog.Builder(f.requireContext())
                .setTitle(R.string.vpn_check)
                .setMessage(b.toString())
                .setPositiveButton(android.R.string.ok, null);
        if (!always.isEmpty() && !lockdown && !f.requireContext().getPackageName().equals(always)) {
            d.setNeutralButton(R.string.vpn_check_lockdown, (x, y) -> {
                Bundle res = f.call(PlusCommands.NET_LOCKDOWN, args("on", true), true);
                if (res != null && res.getBoolean("ok")) f.toast(f.getString(R.string.vpn_check_lockdown_done));
            });
        }
        d.show();
    }
}
