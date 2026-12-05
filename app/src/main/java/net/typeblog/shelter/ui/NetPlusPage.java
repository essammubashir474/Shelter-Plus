package net.typeblog.shelter.ui;

import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.text.BidiFormatter;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatNet;
import net.typeblog.shelter.plus.NetLists;
import net.typeblog.shelter.plus.Plus;
import net.typeblog.shelter.plus.PlusCommands;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;

// More network controls for work apps (ideas 38-44 of list 3): Wi-Fi-only apps, filter lists,
// encrypted DNS, SafeSearch, exceptions to the VPN's kill switch, Android's own network log, and
// what work apps can see of the network. Every action here is a command of FeatNet, so
// automation apps can do the same (docs/automation/net.md).
public class NetPlusPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.netx_title;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_network;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_dns;
    }

    // The everyday sections; the others are listed under "More on this page"
    @Override
    protected int[] openSections() {
        return new int[]{R.string.netx_lists, R.string.netx_wifi};
    }

    // The states of the folded sections, worked out by build()
    private CharSequence mDnsStatus = null, mExcStatus = null, mActivityStatus = null;
    // Whether the ad filter was on when the page was built (it is switched on elsewhere too)
    private boolean mFilterOn = false;

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.netx_dns) return mDnsStatus;
        if (section == R.string.netx_exc) return mExcStatus;
        if (section == R.string.netx_activity) return mActivityStatus;
        return null;
    }

    private interface Done {
        void done(Bundle result);
    }

    // A slow command (network, many binder calls) off the main thread; the answer on it
    private void background(Callable<Bundle> job, Done done) {
        new Thread(() -> {
            Bundle r;
            try {
                r = job.call();
            } catch (Exception e) {
                r = PlusCommands.error(e.toString());
            }
            final Bundle result = r;
            android.app.Activity activity = getActivity();
            if (activity == null) return;
            activity.runOnUiThread(() -> {
                if (isAdded()) done.done(result);
            });
        }, "NetPlusPage").start();
    }

    private static boolean ok(Bundle r) {
        return r != null && r.getBoolean("ok");
    }

    private static Set<String> set(Bundle b, String key) {
        return Plus.setOf(b == null ? null : b.getStringArray(key));
    }

    // A change that may weaken a child protection (SafeSearch, an adult list, a family DNS).
    // While a kids mode is on, the work side refuses it (kidsLocked); then the owner unlocks, as
    // for leaving the kids mode, and it is sent again on the owner's behalf (PlusPage.asOwner).
    // done is not called if the lock is not passed: nothing changed then.
    private void mayLower(String method, Bundle a, Answer done) {
        asOwner(method, a, done);
    }

    @Override
    protected void build(PreferenceScreen screen) {
        mLogSwitch = null;
        mLogRow = null;
        mDnsStatus = mExcStatus = mActivityStatus = null;
        HeroPreference hero = hero(screen, R.string.netx_lead, R.string.netx_intro);
        Bundle lists = work(FeatNet.LISTS, null);
        if (!ok(lists)) {
            hero.status(getString(R.string.plus_work_unreachable_short), HeroPreference.TONE_ALERT);
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        List<App> apps = workApps();
        boolean filterOn = lists.getBoolean("filterOn");
        mFilterOn = filterOn;
        hero.status(getString(filterOn ? R.string.net_status_filter_on : R.string.net_status_filter_off),
                filterOn ? HeroPreference.TONE_NORMAL : HeroPreference.TONE_WARN);
        // Filter lists, encrypted DNS and SafeSearch work through the ad filter: a row under the
        // hero until it is on, which opens the switch on the Internet and ads page
        if (!filterOn) {
            details(needs(screen, R.string.plus_needs_filter_title, R.string.plus_needs_filter_why, () -> {
                if (getActivity() instanceof SettingsActivity) {
                    openSection((SettingsActivity) getActivity(), WorkSettingsFragments.NetworkFragment.class,
                            R.string.netplus_category);
                }
            }), R.string.netx_needs_filter);
        }

        buildWifi(screen, apps);
        buildLists(screen, lists, filterOn);
        buildDns(screen, filterOn);
        buildSafeSearch(screen, lists, filterOn);
        buildExceptions(screen, apps);
        buildActivity(screen);
        buildSee(screen);
    }

    // ---- 39: Wi-Fi only ----

    private void buildWifi(PreferenceScreen screen, List<App> apps) {
        PreferenceCategory cat = section(screen, R.string.netx_wifi);
        Bundle w = workQuiet(FeatNet.WIFI_ONLY, null);
        if (w == null || !w.getBoolean("supported", false)) {
            text(cat, getString(R.string.netx_needs_android, 9));
            return;
        }
        Set<String> chosen = set(w, "packages");
        item(cat, getString(R.string.netx_wifi_apps),
                chosen.isEmpty() ? getString(R.string.netx_wifi_apps_desc) : labels(apps, chosen, 4),
                R.drawable.ic_p_wifi, () -> pickWorkApps(getString(R.string.netx_wifi_apps), chosen, sel -> {
                    Bundle r = work(FeatNet.WIFI_ONLY, args("packages", Plus.toArray(sel)));
                    if (ok(r) && r.getStringArray("failed") != null && r.getStringArray("failed").length > 0) {
                        message(getString(R.string.netx_wifi_apps),
                                getString(R.string.netx_wifi_failed, labels(apps, set(r, "failed"), 5)));
                    }
                    refresh();
                }));
        note(cat, getString(R.string.netx_wifi_note));
    }

    // ---- 42: filter lists ----

    private void buildLists(PreferenceScreen screen, Bundle lists, boolean filterOn) {
        PreferenceCategory cat = section(screen, R.string.netx_lists);
        if (!filterOn) {
            item(cat, R.string.netx_filter_off, R.string.netx_filter_off_desc, R.string.netx_filter_off_desc_short,
                    R.drawable.ic_p_dns, this::switchFilterOn);
        }
        String[] ids = lists.getStringArray("ids"), names = lists.getStringArray("names");
        boolean[] chosen = lists.getBooleanArray("chosen"), there = lists.getBooleanArray("downloaded");
        if (ids == null || names == null || chosen == null || there == null) return;
        List<String> on = new ArrayList<>();
        boolean anyDownloadable = false, missing = false;
        for (int i = 0; i < ids.length; i++) {
            if (!chosen[i]) continue;
            on.add(NetLists.name(requireContext(), ids[i], names[i])
                    + (there[i] ? "" : " " + getString(R.string.netx_lists_not_yet)));
            if (!NetLists.BUILTIN.equals(ids[i])) anyDownloadable = true;
            if (!there[i]) missing = true;
        }
        // The count with this language's digit grouping ("80,000"); the plural form follows the count
        int domains = lists.getInt("domains");
        String summary = on.isEmpty() ? getString(R.string.netx_lists_none)
                : getResources().getQuantityString(R.plurals.netx_lists_summary_n, domains,
                        ShortText.join(requireContext(), on), java.text.NumberFormat.getIntegerInstance(
                                getResources().getConfiguration().getLocales().get(0)).format(domains));
        item(cat, getString(R.string.netx_lists_choose), summary, R.drawable.ic_p_list, () -> chooseLists(lists));

        if (anyDownloadable) {
            String status;
            if (lists.getBoolean("updating")) {
                status = getString(R.string.netx_lists_updating);
            } else if (missing) {
                status = getString(R.string.netx_lists_missing);
            } else if (lists.getLong("lastRun") > 0) {
                status = getString(R.string.netx_lists_last, clockFormat(requireContext(), "yMMMd", false)
                        .format(new Date(lists.getLong("lastRun"))));
            } else {
                status = getString(R.string.netx_lists_update_desc);
            }
            String error = lists.getString("lastError", "");
            if (!error.isEmpty()) status += "\n" + getString(R.string.netx_lists_error, error);
            final boolean onlyMissing = missing;
            item(cat, getString(R.string.netx_lists_update), status, R.drawable.ic_p_download,
                    () -> confirmDownload(lists, onlyMissing));
            toggle(cat, R.string.netx_lists_auto, R.string.netx_lists_auto_desc, R.string.netx_lists_auto_desc_short,
                    R.drawable.ic_p_update, lists.getBoolean("auto"), v -> ok(work(FeatNet.LISTS, args("auto", v))));
        }
    }

    private void chooseLists(Bundle lists) {
        String[] ids = lists.getStringArray("ids"), names = lists.getStringArray("names");
        boolean[] chosen = lists.getBooleanArray("chosen");
        int[] approx = lists.getIntArray("approx");
        if (ids == null || names == null || chosen == null || approx == null) return;
        CharSequence[] rows = new CharSequence[ids.length];
        for (int i = 0; i < ids.length; i++) {
            NetLists.Source s = NetLists.find(ids[i]);
            String about = s == null ? "" : getString(s.about);
            if (approx[i] > 0) {
                about += " " + getResources().getQuantityString(R.plurals.netx_lists_about_count_n, approx[i], approx[i]);
            }
            rows[i] = (s == null ? names[i] : getString(s.name)) + "\n" + about;
        }
        boolean[] checked = chosen.clone();
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.netx_lists_choose)
                .setMultiChoiceItems(rows, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    ArrayList<String> sel = new ArrayList<>();
                    for (int i = 0; i < ids.length; i++) if (checked[i]) sel.add(ids[i]);
                    // Taking away the adult list needs the owner while a kids mode is on
                    mayLower(FeatNet.LISTS, args("lists", sel.toArray(new String[0])), r -> {
                        if (!ok(r)) {
                            refresh();
                            return;
                        }
                        // Newly chosen lists that are not on the phone yet: offer to fetch them now
                        boolean[] there = r.getBooleanArray("downloaded"), on = r.getBooleanArray("chosen");
                        boolean missing = false;
                        if (there != null && on != null) for (int i = 0; i < there.length; i++) missing |= on[i] && !there[i];
                        if (missing) confirmDownload(r, true);
                        else refresh();
                    });
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // Downloading needs the internet: say from where, then go
    private void confirmDownload(Bundle lists, boolean onlyMissing) {
        String[] ids = lists.getStringArray("ids");
        boolean[] chosen = lists.getBooleanArray("chosen"), there = lists.getBooleanArray("downloaded");
        int[] approx = lists.getIntArray("approx");
        if (ids == null || chosen == null || there == null || approx == null) return;
        Set<String> hosts = new HashSet<>();
        int count = 0, domains = 0;
        for (int i = 0; i < ids.length; i++) {
            NetLists.Source s = NetLists.find(ids[i]);
            if (!chosen[i] || s == null || s.builtIn() || (onlyMissing && there[i])) continue;
            hosts.add(s.host);
            count++;
            domains += approx[i];
        }
        if (count == 0) {
            refresh();
            return;
        }
        String text = getResources().getQuantityString(R.plurals.netx_lists_download_confirm, count, count,
                ShortText.join(requireContext(), hosts))
                + (domains > 0 ? " " + getResources().getQuantityString(R.plurals.netx_lists_download_size_n, domains, domains) : "");
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.netx_lists_update)
                .setMessage(text)
                .setPositiveButton(R.string.netx_lists_download, (d, w) -> {
                    Bundle r = work(FeatNet.LISTS_UPDATE, args("missing", onlyMissing));
                    if (ok(r)) {
                        Toast.makeText(requireContext(), r.getBoolean("started") ? R.string.netx_lists_started
                                : R.string.netx_lists_running, Toast.LENGTH_LONG).show();
                    }
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, (d, w) -> refresh())
                .show();
    }

    // The filter is the base of lists, encrypted DNS and SafeSearch
    private void switchFilterOn() {
        confirm(getString(R.string.netplus_filter), getString(R.string.netplus_filter_confirm) + "\n\n"
                        + getString(R.string.netplus_filter_cutoff), getString(R.string.netplus_filter_on), () -> {
                    work(PlusCommands.NET_DNS, args("on", true));
                    refresh();
                });
    }

    // ---- 41: encrypted DNS ----

    private void buildDns(PreferenceScreen screen, boolean filterOn) {
        PreferenceCategory cat = section(screen, R.string.netx_dns);
        Bundle d = workQuiet(FeatNet.DNS, null);
        if (!ok(d)) return;
        String provider = d.getString("provider", "");
        // Quad9 is asked over TLS, the others over HTTPS
        boolean tls = d.getString("url", "").startsWith(net.typeblog.shelter.plus.DnsFilter.TLS_PREFIX);
        String summary = provider.isEmpty() ? getString(R.string.netx_dns_off)
                : getString(tls ? R.string.netx_dns_using_tls : R.string.netx_dns_using, d.getString("name", ""));
        mDnsStatus = provider.isEmpty() ? getString(R.string.plus_off) : d.getString("name", "");
        item(cat, getString(R.string.netx_dns_server), summary, R.drawable.ic_p_lock, () -> chooseDns(filterOn));
        if (!provider.isEmpty()) {
            retitle(toggle(cat, R.string.netx_dns_strict, R.string.netx_dns_strict_desc, R.string.netx_dns_strict_desc_short,
                    0, d.getBoolean("strict"), v -> {
                if (v) return ok(work(FeatNet.DNS, args("strict", true)));
                // Falling back to the network's DNS goes around a family DNS
                mayLower(FeatNet.DNS, args("strict", false), r -> refresh());
                return false;
            }), R.string.netx_dns_strict_short);
            long answered = d.getLong("answered");
            String stats = getResources().getQuantityString(R.plurals.netx_dns_stats_n,
                    (int) Math.min(answered, Integer.MAX_VALUE), answered, d.getLong("failed"));
            String error = d.getString("lastError", "");
            if (!error.isEmpty() && d.getLong("failed") > 0) stats += "\n" + getString(R.string.netx_dns_last_error, error);
            // How it went: a state, so it stays on the page
            text(cat, stats).getExtras().putBoolean(EXTRA_KEEP, true);
        }
        // Without the ad filter: the row under the hero says so (netx_needs_filter is its details)
    }

    private void chooseDns(boolean filterOn) {
        int n = FeatNet.PROVIDERS.length;
        String[] rows = new String[n + 3];
        rows[0] = getString(R.string.netx_dns_choice_off);
        for (int i = 0; i < n; i++) {
            FeatNet.Provider p = FeatNet.PROVIDERS[i];
            rows[i + 1] = p.name + " - " + getString(p.about);
        }
        rows[n + 1] = getString(R.string.netx_dns_choice_nextdns);
        rows[n + 2] = getString(R.string.netx_dns_choice_custom);
        // Leaving a family DNS needs the owner while a kids mode is on
        chooseOne(getString(R.string.netx_dns_server), rows, -1, which -> {
            if (which == 0) {
                mayLower(FeatNet.DNS, args("provider", "off"), r -> refresh());
            } else if (which <= n) {
                mayLower(FeatNet.DNS, args("provider", FeatNet.PROVIDERS[which - 1].id), r -> {
                    if (ok(r) && !filterOn) switchFilterOn();
                    else refresh();
                });
            } else if (which == n + 1) {
                input(getString(R.string.netx_dns_choice_nextdns), getString(R.string.netx_dns_nextdns_hint), null, false, id -> {
                    if (!id.matches("[A-Za-z0-9]{1,32}")) {
                        message(getString(R.string.netx_dns_choice_nextdns), getString(R.string.netx_dns_nextdns_bad));
                        return;
                    }
                    setCustomDns("https://dns.nextdns.io/" + id, filterOn);
                });
            } else {
                input(getString(R.string.netx_dns_choice_custom), "https://", null, false, url -> {
                    if (!url.startsWith("https://")) {
                        message(getString(R.string.netx_dns_choice_custom), getString(R.string.netx_dns_custom_bad));
                        return;
                    }
                    confirm(getString(R.string.netx_dns_choice_custom), getString(R.string.netx_dns_custom_confirm, url),
                            getString(R.string.netx_dns_use), () -> setCustomDns(url, filterOn));
                });
            }
        });
    }

    private void setCustomDns(String url, boolean filterOn) {
        mayLower(FeatNet.DNS_CUSTOM, args("url", url), r -> {
            if (ok(r) && !filterOn) switchFilterOn();
            else refresh();
        });
    }

    // ---- 43: SafeSearch ----

    private static final String[] SAFE_MODES = {"off", "always", "kids"};
    private static final String[] YT_LEVELS = {"strict", "moderate", "off"};

    private void buildSafeSearch(PreferenceScreen screen, Bundle lists, boolean filterOn) {
        PreferenceCategory cat = section(screen, R.string.netx_safe);
        Bundle s = workQuiet(FeatNet.SAFE_SEARCH, null);
        if (!ok(s)) return;
        String[] modeLabels = {getString(R.string.netx_safe_off), getString(R.string.netx_safe_always),
                getString(R.string.netx_safe_kids)};
        String[] ytLabels = {getString(R.string.netx_safe_yt_strict), getString(R.string.netx_safe_yt_moderate),
                getString(R.string.netx_safe_yt_off)};
        int mode = Math.max(0, Arrays.asList(SAFE_MODES).indexOf(s.getString("mode", "off")));
        int yt = Math.max(0, Arrays.asList(YT_LEVELS).indexOf(s.getString("youtube", "strict")));
        // In effect, set but paused with the filter (apps cut off), or waiting for a kids mode
        int state = s.getBoolean("active") ? R.string.netx_safe_active
                : s.getBoolean("applies") ? R.string.netx_safe_paused : R.string.netx_safe_inactive;
        String modeSummary = modeLabels[mode] + (mode != 0 && filterOn ? "\n" + getString(state) : "");
        item(cat, getString(R.string.netx_safe_mode), modeSummary, R.drawable.ic_p_kids,
                () -> chooseOne(getString(R.string.netx_safe_mode), modeLabels, mode, which -> {
                    if (which == 0 && mode != 0) {
                        confirm(getString(R.string.netx_safe_mode), getString(R.string.netx_safe_off_confirm),
                                getString(R.string.netx_safe_off_yes), () -> setSafe(args("mode", "off")));
                    } else {
                        setSafe(args("mode", SAFE_MODES[which]));
                        if (which != 0 && !filterOn) switchFilterOn();
                    }
                }));
        if (mode != 0) {
            item(cat, getString(R.string.netx_safe_youtube), ytLabels[yt], R.drawable.ic_p_play,
                    () -> chooseOne(getString(R.string.netx_safe_youtube), ytLabels, yt,
                            which -> setSafe(args("youtube", YT_LEVELS[which]))));
        }
        boolean adult = s.getBoolean("adultList");
        toggle(cat, R.string.netx_safe_adult, R.string.netx_safe_adult_desc, R.string.netx_safe_adult_desc_short,
                R.drawable.ic_p_hidden, adult, v -> {
            if (!v) {
                // Off: every adult list goes, the other chosen lists stay
                ArrayList<String> keep = new ArrayList<>();
                String[] ids = lists.getStringArray("ids");
                boolean[] chosen = lists.getBooleanArray("chosen");
                if (ids == null || chosen == null) return false;
                for (int i = 0; i < ids.length; i++) {
                    if (chosen[i] && !FeatNet.ADULT_LISTS.contains(ids[i])) keep.add(ids[i]);
                }
                mayLower(FeatNet.LISTS, args("lists", keep.toArray(new String[0])), r -> refresh());
                return false;
            }
            Bundle r = work(FeatNet.LISTS, args("list", NetLists.NSFW, "on", true));
            if (ok(r)) confirmDownload(r, true);
            return false;
        });
        note(cat, getString(R.string.netx_safe_note));
        // Without the ad filter: the row under the hero says so (netx_needs_filter is its details)
    }

    // Weakening it while a kids mode is on needs the owner, as leaving the kids mode does
    private void setSafe(Bundle a) {
        mayLower(FeatNet.SAFE_SEARCH, a, r -> refresh());
    }

    // ---- 40: exceptions to the VPN's kill switch ----

    private void buildExceptions(PreferenceScreen screen, List<App> apps) {
        PreferenceCategory cat = section(screen, R.string.netx_exc, R.string.netx_exc_short);
        Bundle v = workQuiet(FeatNet.VPN_EXCEPTIONS, null);
        if (v == null || !v.getBoolean("supported", false)) {
            text(cat, getString(R.string.netx_needs_android, 10));
            mExcStatus = getString(R.string.plus_needs_android, "10");
            return;
        }
        if (!ok(v)) return;
        String vpn = v.getString("vpn", "");
        if (vpn.isEmpty() || v.getBoolean("shelter")) {
            // Why there is nothing to choose, in a few words; the whole explanation behind the (i)
            boolean shelter = v.getBoolean("shelter");
            mExcStatus = getString(shelter ? R.string.netx_exc_status_shelter : R.string.netx_exc_status_no_vpn);
            text(cat, mExcStatus);
            note(cat, getString(shelter ? R.string.netx_exc_shelter_vpn : R.string.netx_exc_no_vpn_desc));
            return;
        }
        boolean lockdown = v.getBoolean("lockdown");
        String label = BidiFormatter.getInstance().unicodeWrap(v.getString("vpnLabel", vpn));
        // The state of the VPN: long, but it must stay on screen (not hidden as an explanation)
        text(cat, getString(lockdown ? R.string.netx_exc_state_lockdown : R.string.netx_exc_state_no_lockdown, label))
                .getExtras().putBoolean(EXTRA_KEEP, true);
        Set<String> now = set(v, "packages");
        mExcStatus = labels(apps, now, 2);
        item(cat, getString(R.string.netx_exc_apps),
                now.isEmpty() ? getString(R.string.netx_exc_apps_desc) : labels(apps, now, 4),
                R.drawable.ic_p_network, () -> pickWorkApps(getString(R.string.netx_exc_apps), now, sel -> {
                    if (sel.isEmpty()) {
                        work(FeatNet.VPN_EXCEPTIONS, args("packages", new String[0]));
                        refresh();
                        return;
                    }
                    String text = getString(R.string.netx_exc_confirm, labels(apps, sel, 6), label)
                            + (lockdown ? "" : "\n\n" + getString(R.string.netx_exc_confirm_lockdown));
                    confirm(getString(R.string.netx_exc_apps), text, getString(R.string.netx_exc_allow), () -> {
                        work(FeatNet.VPN_EXCEPTIONS, args("packages", Plus.toArray(sel), "lockdown", true));
                        refresh();
                    });
                }));
        // Setting the VPN again keeps the exceptions. Android only forgets them when lockdown is
        // switched off, and leaves out apps that were frozen then: offer those again (only the
        // ones that can be allowed now, so the row goes away once they are)
        Set<String> dropped = set(v, "dropped");
        if (!dropped.isEmpty()) {
            Set<String> again = new HashSet<>(now);
            again.addAll(dropped);
            item(cat, getString(R.string.netx_exc_again),
                    getString(R.string.netx_exc_again_desc, labels(apps, dropped, 4)), R.drawable.ic_p_undo,
                    () -> confirm(getString(R.string.netx_exc_again),
                            getString(R.string.netx_exc_confirm, labels(apps, dropped, 6), label)
                                    + (lockdown ? "" : "\n\n" + getString(R.string.netx_exc_confirm_lockdown)),
                            getString(R.string.netx_exc_allow), () -> {
                                work(FeatNet.VPN_EXCEPTIONS, args("packages", Plus.toArray(again), "lockdown", true));
                                refresh();
                            }));
        }
    }

    // ---- 38: Android's network log ----

    private void buildActivity(PreferenceScreen screen) {
        PreferenceCategory cat = section(screen, R.string.netx_activity);
        Bundle a = workQuiet(FeatNet.ACTIVITY, args("fetch", false, "limit", 1));
        if (a == null || !a.getBoolean("supported", false)) {
            text(cat, getString(R.string.netx_needs_android, 12));
            mActivityStatus = getString(R.string.plus_needs_android, "12");
            return;
        }
        boolean on = a.getBoolean("on");
        mLogSwitch = toggle(cat, R.string.netx_activity_on, R.string.netx_activity_on_desc, R.string.netx_activity_on_desc_short,
                R.drawable.ic_p_history, on, v -> {
            if (v) {
                confirm(getString(R.string.netx_activity_on), getString(R.string.netx_activity_confirm),
                        getString(R.string.netx_activity_start), () -> {
                            work(FeatNet.ACTIVITY_ON, args("on", true));
                            refresh();
                        });
                return false;
            }
            boolean off = ok(work(FeatNet.ACTIVITY_ON, args("on", false)));
            if (off) updateLogRow();
            return off;
        });
        retitle(mLogSwitch, R.string.netx_activity_on_short);
        mLogRow = item(cat, getString(R.string.netx_activity_open), null,
                R.drawable.ic_p_list, () -> ((SettingsActivity) requireActivity()).openPage(new NetActivityPage()));
        showLogRow(a);
    }

    // The log page can clear the log or fetch new entries, and recording can be switched off:
    // the row and the switch are read again when this page is shown again
    private androidx.preference.CheckBoxPreference mLogSwitch = null;
    private androidx.preference.Preference mLogRow = null;
    private boolean mShown = false;

    @Override
    public void onResume() {
        super.onResume();
        if (mShown) {
            // Back from the Internet and ads page, where the needs row leads: the filter may be
            // on now, and the page shows it (the row under the hero goes away)
            Bundle lists = workQuiet(FeatNet.LISTS, null);
            if (ok(lists) && lists.getBoolean("filterOn") != mFilterOn) {
                refresh();
            } else {
                updateLogRow();
            }
        }
        mShown = true;
    }

    private void updateLogRow() {
        if (mLogRow == null || !isAdded()) return;
        Bundle a = workQuiet(FeatNet.ACTIVITY, args("fetch", false, "limit", 1));
        if (a == null || !a.getBoolean("ok") || !a.getBoolean("supported", false)) return;
        showLogRow(a);
        // The section's state under "More on this page" follows the switch
        rearrange();
    }

    private void showLogRow(Bundle a) {
        boolean on = a.getBoolean("on");
        int count = a.getInt("count");
        if (mLogSwitch != null) mLogSwitch.setChecked(on);
        mLogRow.setSummary(getResources().getQuantityString(R.plurals.netx_activity_count, count, count));
        mLogRow.setVisible(on || count > 0);
    }

    // ---- 44: what work apps see ----

    private void buildSee(PreferenceScreen screen) {
        PreferenceCategory cat = section(screen, R.string.netx_see);
        item(cat, R.string.netx_see_check, R.string.netx_see_check_desc, R.string.netx_see_check_desc_short,
                R.drawable.ic_p_search, this::seeNow);
        item(cat, R.string.netx_see_ip, R.string.netx_see_ip_desc, R.string.netx_see_ip_desc_short, R.drawable.ic_p_network,
                () -> confirm(getString(R.string.netx_see_ip), getString(R.string.netx_see_ip_confirm),
                        getString(R.string.netx_see_ip_go), this::ipNow));
    }

    private void seeNow() {
        android.content.Context app = requireContext().getApplicationContext();
        background(() -> {
            Bundle both = new Bundle();
            // Shelter's own page also gets the last public address and the Private DNS name
            both.putBundle("work", workQuiet(FeatNet.SEE, args("fromUi", true)));
            both.putBundle("personal", FeatNet.see(app, false));
            return both;
        }, both -> {
            Bundle w = both.getBundle("work"), p = both.getBundle("personal");
            StringBuilder b = new StringBuilder();
            if (ok(w)) b.append(getString(R.string.netx_see_work)).append("\n").append(describe(w, true));
            else b.append(getString(R.string.plus_work_unreachable));
            if (ok(p)) b.append("\n\n").append(getString(R.string.netx_see_personal)).append("\n").append(describe(p, false));
            // Hints for apps that look for VPNs
            if (ok(w)) {
                if ("shelter".equals(w.getString("vpnBy"))) b.append("\n\n").append(getString(R.string.netx_see_hint_shelter));
                String[] ifaces = w.getStringArray("vpnInterfaces");
                if (ifaces != null && ifaces.length > 0 && !w.getBoolean("vpn")) {
                    b.append("\n\n").append(getString(R.string.netx_see_hint_interfaces, ShortText.join(requireContext(), ifaces)));
                }
            }
            message(getString(R.string.netx_see_check), b.toString());
        });
    }

    private String describe(Bundle s, boolean work) {
        StringBuilder b = new StringBuilder();
        String transport = s.getString("transport", "none");
        int t = "wifi".equals(transport) ? R.string.netx_see_wifi : "mobile".equals(transport) ? R.string.netx_see_mobile
                : "ethernet".equals(transport) ? R.string.netx_see_ethernet : "none".equals(transport)
                ? R.string.netx_see_offline : R.string.netx_see_other;
        List<String> network = new ArrayList<>();
        network.add(getString(R.string.netx_see_network, getString(t)));
        if (s.getBoolean("metered")) network.add(getString(R.string.netx_see_metered));
        if (s.getBoolean("roaming")) network.add(getString(R.string.netx_see_roaming));
        b.append("• ").append(ShortText.join(requireContext(), network));
        b.append("\n• ");
        String by = s.getString("vpnBy", "");
        if (!s.getBoolean("vpn")) b.append(getString(R.string.netx_see_vpn_no));
        else if ("shelter".equals(by)) b.append(getString(R.string.netx_see_vpn_shelter));
        else if (work && !s.getString("alwaysOnLabel", "").isEmpty()) {
            b.append(getString(R.string.netx_see_vpn_app, s.getString("alwaysOnLabel")));
        } else b.append(getString(R.string.netx_see_vpn_yes));
        if (work && !s.getString("alwaysOn", "").isEmpty() && !"shelter".equals(by)) {
            b.append(s.getBoolean("lockdown") ? " " + getString(R.string.netx_see_lockdown) : "");
        }
        String[] dns = s.getStringArray("dns");
        b.append("\n• ").append(getString(R.string.netx_see_dns, dns == null || dns.length == 0
                ? getString(R.string.netx_see_unknown) : ShortText.join(requireContext(), dns)));
        if (work && s.getBoolean("filterRunning")) {
            String up = s.getString("upstream", "");
            b.append(" ").append(up.isEmpty() ? getString(R.string.netx_see_dns_filter_network)
                    : getString(R.string.netx_see_dns_filter_doh, up));
        }
        if (s.getBoolean("privateDns")) {
            String host = s.getString("privateDnsServer", "");
            b.append("\n• ").append(host.isEmpty() ? getString(R.string.netx_see_private_dns_auto)
                    : getString(R.string.netx_see_private_dns, host));
        }
        if (!s.getString("proxy", "").isEmpty()) {
            b.append("\n• ").append(getString(R.string.netx_see_proxy, s.getString("proxy")));
        }
        String[] ifaces = s.getStringArray("vpnInterfaces");
        b.append("\n• ").append(getString(R.string.netx_see_interfaces, ifaces == null || ifaces.length == 0
                ? getString(R.string.netx_see_none) : ShortText.join(requireContext(), ifaces)));
        if (work && !"off".equals(s.getString("safeSearch", "off"))) {
            b.append("\n• ").append(getString(s.getBoolean("safeSearchActive") ? R.string.netx_see_safe_on
                    : R.string.netx_see_safe_off));
        }
        if (!s.getString("lastIp", "").isEmpty()) {
            b.append("\n• ").append(getString(R.string.netx_see_last_ip, place(s.getString("lastIp"),
                    s.getString("lastCountry"), s.getString("lastCity"), s.getString("lastOrg")),
                    clockFormat(requireContext(), "yMd", false).format(new Date(s.getLong("lastIpTime")))));
        }
        return b.toString();
    }

    // "203.0.113.7 (Berlin, Germany), Example Net"
    private String place(String ip, String country, String city, String org) {
        StringBuilder b = new StringBuilder(ip == null ? "" : ip);
        List<String> parts = new ArrayList<>();
        if (city != null && !city.isEmpty()) parts.add(city);
        if (country != null && !country.isEmpty()) parts.add(country);
        if (!parts.isEmpty()) b.append(" (").append(ShortText.join(requireContext(), parts)).append(")");
        if (org == null || org.isEmpty()) return b.toString();
        return ShortText.join(requireContext(), java.util.Arrays.asList(b.toString(), org));
    }

    private void ipNow() {
        android.content.Context app = requireContext().getApplicationContext();
        Toast.makeText(requireContext(), R.string.netx_see_ip_asking, Toast.LENGTH_SHORT).show();
        background(() -> {
            Bundle both = new Bundle();
            both.putBundle("work", workQuiet(FeatNet.PUBLIC_IP, null));
            both.putBundle("personal", FeatNet.publicIp(app, false));
            return both;
        }, both -> {
            Bundle w = both.getBundle("work"), p = both.getBundle("personal");
            StringBuilder b = new StringBuilder();
            b.append(getString(R.string.netx_see_work)).append("\n").append(ipLine(w)).append("\n\n")
                    .append(getString(R.string.netx_see_personal)).append("\n").append(ipLine(p));
            if (ok(w) && ok(p)) {
                boolean same = w.getString("ip", "").equals(p.getString("ip", ""));
                b.append("\n\n").append(getString(same ? R.string.netx_see_ip_same : R.string.netx_see_ip_different));
            }
            String server = ok(w) ? w.getString("server", "") : ok(p) ? p.getString("server", "") : "";
            if (!server.isEmpty()) b.append("\n\n").append(getString(R.string.netx_see_ip_server, server));
            message(getString(R.string.netx_see_ip), b.toString());
        });
    }

    private String ipLine(Bundle r) {
        if (r == null) return getString(R.string.plus_work_unreachable);
        if (!r.getBoolean("ok")) return r.getString("error", "");
        return place(r.getString("ip"), r.getString("country"), r.getString("city"), r.getString("org"));
    }
}
