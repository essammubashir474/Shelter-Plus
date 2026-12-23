package net.typeblog.shelter.ui;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.AppCareAdvice;
import net.typeblog.shelter.plus.AppCareShell;
import net.typeblog.shelter.plus.FeatAppCare;
import net.typeblog.shelter.plus.Features;
import net.typeblog.shelter.util.AppGroups;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.ShellDoor;
import net.typeblog.shelter.util.ShizukuHelper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// App care: updates for frozen apps, a tidy profile, battery, a template for new apps and
// fix-ups (ideas 45-53 of list 3). Everything here is also a command (plus/FeatAppCare.java).
public class AppCarePage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.appcare_title;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_apps;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_tune;
    }

    // The everyday sections; the others are listed under "More on this page"
    @Override
    protected int[] openSections() {
        return new int[]{R.string.appcare_updates, R.string.appcare_keep};
    }

    // Whether the template for new apps is on (the state of its section)
    private boolean mTemplateOn = false;

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        // Sections without a state of their own say what they are for
        if (section == R.string.appcare_clean) return getString(R.string.appcare_clean_hide);
        if (section == R.string.appcare_fix) return getString(R.string.appcare_fix_status);
        if (section == R.string.appcare_template) return getString(mTemplateOn ? R.string.plus_on : R.string.plus_off);
        return null;
    }

    // A summary made in code: the shorter one where this language has it, the long one then kept
    // as the row's details
    private Preference shortSummary(Preference p, int shortRes, int longRes) {
        int shown = ShortText.pickRes(requireContext(), shortRes, longRes);
        p.setSummary(shown);
        if (shown != longRes) details(p, longRes);
        return p;
    }

    // Permission groups the template can refuse, as Quarantine names them
    private static final String[] GROUP_KEYS = {"camera", "microphone", "location", "contacts", "phone", "sms",
            "nearby", "sensors", "activity", "calendar", "media", "notifications"};
    private static final int[] GROUP_LABELS = {R.string.group_camera, R.string.group_microphone,
            R.string.group_location, R.string.group_contacts, R.string.group_phone, R.string.group_sms,
            R.string.group_nearby, R.string.group_sensors, R.string.group_activity, R.string.group_calendar,
            R.string.group_media, R.string.group_notifications};

    private static final int[] WINDOW_LENGTHS = {30, 60, 120, 180, 240, 360};
    private static final int[] FREEZE_CHOICES = {-1, -2, 0, 5, 15, 60};

    @Override
    protected void build(PreferenceScreen screen) {
        HeroPreference hero = hero(screen, R.string.appcare_lead, R.string.appcare_intro);
        Bundle uw = workQuiet(FeatAppCare.UW_GET, null);
        if (uw == null || !uw.getBoolean("ok")) {
            hero.status(getString(R.string.plus_work_unreachable_short), HeroPreference.TONE_ALERT);
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        List<App> apps = workApps();
        mApps = apps;
        if (uw.getBoolean("open")) {
            hero.status(getString(R.string.appcare_status_open, android.text.format.DateFormat.getTimeFormat(requireContext())
                    .format(new java.util.Date(uw.getLong("until")))), HeroPreference.TONE_NORMAL);
        } else if (uw.getBoolean("on")) {
            hero.status(getString(R.string.appcare_status_window, timeOfDay(uw.getInt("start"))), HeroPreference.TONE_NORMAL);
        } else {
            hero.status(getString(R.string.appcare_status_off), HeroPreference.TONE_NORMAL);
        }
        buildUpdates(screen, uw, apps);
        buildCleanUp(screen);
        buildPersonal(screen);
        buildKeepAlive(screen, apps);
        buildBattery(screen, apps);
        buildTemplate(screen);
        buildFixups(screen);
        buildCloneAdvice(screen);
    }

    // ---- updates for frozen apps ----

    private void buildUpdates(PreferenceScreen screen, Bundle uw, List<App> apps) {
        PreferenceCategory s = section(screen, R.string.appcare_updates);
        int start = uw.getInt("start"), length = uw.getInt("minutes");
        boolean wifi = uw.getBoolean("wifi"), charging = uw.getBoolean("charging");
        String when = getString(R.string.appcare_uw_when, timeOfDay(start), duration(length));
        String conditions = wifi && charging ? getString(R.string.appcare_uw_cond_both)
                : wifi ? getString(R.string.appcare_uw_cond_wifi)
                : charging ? getString(R.string.appcare_uw_cond_charging) : getString(R.string.appcare_uw_cond_none);
        CheckBoxPreference window = toggle(s, getString(R.string.appcare_uw_toggle),
                uw.getBoolean("on") ? when + " · " + conditions : null,
                R.drawable.ic_p_update, uw.getBoolean("on"), value -> {
                    Bundle r = work(FeatAppCare.UW_SET, args("on", value));
                    refreshLater();
                    return r != null && r.getBoolean("ok");
                });
        if (!uw.getBoolean("on")) shortSummary(window, R.string.appcare_uw_off_short, R.string.appcare_uw_off);
        item(s, getString(R.string.appcare_uw_time), when, R.drawable.ic_p_schedule, () ->
                pickTime(getString(R.string.appcare_uw_time), start, minute -> {
                    String[] labels = new String[WINDOW_LENGTHS.length];
                    int checked = -1;
                    for (int i = 0; i < WINDOW_LENGTHS.length; i++) {
                        labels[i] = duration(WINDOW_LENGTHS[i]);
                        if (WINDOW_LENGTHS[i] == length) checked = i;
                    }
                    chooseOne(getString(R.string.appcare_uw_length), labels, checked, which -> {
                        work(FeatAppCare.UW_SET, args("start", minute, "minutes", WINDOW_LENGTHS[which]));
                        refresh();
                    });
                }));
        toggle(s, R.string.appcare_uw_wifi, R.string.appcare_uw_wifi_desc, R.string.appcare_uw_wifi_desc_short,
                R.drawable.ic_p_wifi, wifi, value -> {
            Bundle r = work(FeatAppCare.UW_SET, args("wifi", value));
            refreshLater();
            return r != null && r.getBoolean("ok");
        });
        toggle(s, R.string.appcare_uw_charging, 0, R.drawable.ic_p_battery, charging, value -> {
            Bundle r = work(FeatAppCare.UW_SET, args("charging", value));
            refreshLater();
            return r != null && r.getBoolean("ok");
        });
        toggle(s, R.string.appcare_uw_quiet, R.string.appcare_uw_quiet_desc, R.string.appcare_uw_quiet_desc_short,
                R.drawable.ic_p_pause, uw.getBoolean("quiet"), value -> {
                    Bundle r = work(FeatAppCare.UW_SET, args("quiet", value));
                    return r != null && r.getBoolean("ok");
                });
        Set<String> skip = setOf(uw.getStringArray("skipPackages"));
        item(s, getString(R.string.appcare_uw_skip), skip.isEmpty() ? getString(R.string.appcare_none)
                : labels(apps, skip, 4), R.drawable.ic_p_freeze, () ->
                pickWorkApps(getString(R.string.appcare_uw_skip), skip, chosen -> {
                    work(FeatAppCare.UW_SET, args("skipPackages", chosen.toArray(new String[0])));
                    refresh();
                }));
        if (uw.getBoolean("open")) {
            String until = android.text.format.DateFormat.getTimeFormat(requireContext())
                    .format(new java.util.Date(uw.getLong("until")));
            int awake = uw.getInt("awake");
            item(s, awake == 0 ? getString(R.string.appcare_uw_is_open_none, until)
                            : getResources().getQuantityString(R.plurals.appcare_uw_is_open, awake, until, awake),
                    getString(R.string.appcare_uw_close_now_desc), R.drawable.ic_p_freeze, () -> {
                        Bundle r = work(FeatAppCare.UW_CLOSE, null);
                        int busy = r == null ? 0 : r.getInt("stillAwake");
                        if (busy > 0) {
                            message(getString(R.string.appcare_updates),
                                    getResources().getQuantityString(R.plurals.appcare_uw_still_awake, busy, busy));
                        }
                        refresh();
                    });
        } else {
            int frozen = uw.getInt("frozenNow");
            item(s, getString(R.string.appcare_uw_open_now), frozen == 0 ? getString(R.string.appcare_uw_nothing)
                            : getResources().getQuantityString(R.plurals.appcare_uw_open_now_desc, frozen, frozen),
                    R.drawable.ic_p_unfreeze, () -> {
                        if (frozen == 0) {
                            message(getString(R.string.appcare_uw_open_now), getString(R.string.appcare_uw_nothing));
                            return;
                        }
                        Bundle r = work(FeatAppCare.UW_OPEN, args("minutes", length));
                        if (r != null && r.getBoolean("ok")) {
                            int count = r.getInt("count");
                            String time = android.text.format.DateFormat.getTimeFormat(requireContext())
                                    .format(new java.util.Date(r.getLong("until")));
                            message(getString(R.string.appcare_uw_open_now),
                                    getResources().getQuantityString(R.plurals.appcare_uw_opened, count, count, time));
                        }
                        refresh();
                    });
        }
        String last = lastWindow(uw.getString("last", ""), uw.getLong("lastAt"));
        if (last != null) text(s, last);
        note(s, getString(R.string.appcare_uw_note));
    }

    // How long the apps stay awake for updates, in whole words of this language ("2 hours",
    // "1 hour, 30 minutes"), not the short "2 h" of the other pages
    private String duration(int minutes) {
        int h = minutes / 60, m = minutes % 60;
        android.icu.text.MeasureFormat format = android.icu.text.MeasureFormat.getInstance(
                java.util.Locale.getDefault(), android.icu.text.MeasureFormat.FormatWidth.WIDE);
        List<android.icu.util.Measure> parts = new ArrayList<>();
        if (h > 0) parts.add(new android.icu.util.Measure(h, android.icu.util.MeasureUnit.HOUR));
        if (m > 0 || h == 0) parts.add(new android.icu.util.Measure(m, android.icu.util.MeasureUnit.MINUTE));
        return format.formatMeasures(parts.toArray(new android.icu.util.Measure[0]));
    }

    private String lastWindow(String last, long at) {
        if (last.isEmpty() || at <= 0) return null;
        String when = ago(at);
        int res;
        switch (last) {
            case "opened":
                res = R.string.appcare_uw_last_opened;
                break;
            case "closed":
                res = R.string.appcare_uw_last_closed;
                break;
            case "skipped_wifi":
                res = R.string.appcare_uw_last_wifi;
                break;
            case "skipped_charging":
                res = R.string.appcare_uw_last_charging;
                break;
            case "nothing_frozen":
                res = R.string.appcare_uw_last_nothing;
                break;
            case "skipped_restart":
                res = R.string.appcare_uw_last_restart;
                break;
            default:
                return null;
        }
        return getString(res, when);
    }

    // ---- clean up the profile ----

    private void buildCleanUp(PreferenceScreen screen) {
        PreferenceCategory s = section(screen, R.string.appcare_clean);
        String maker = android.os.Build.MANUFACTURER == null ? "" : android.os.Build.MANUFACTURER.trim();
        // On a phone made by Google, "Google's and Google's" would read oddly
        String hideDesc = maker.isEmpty() || maker.equalsIgnoreCase("google")
                ? getString(R.string.appcare_clean_hide_desc_google)
                : getString(R.string.appcare_clean_hide_desc, capital(maker));
        // The short text where this language has it (it keeps "Nothing is deleted"), the long one
        // then as the row's details
        boolean hideShort = ShortText.translated(requireContext(), R.string.appcare_clean_hide_desc_short)
                || !ShortText.translated(requireContext(), R.string.appcare_clean_hide_desc);
        Preference hide = item(s, getString(R.string.appcare_clean_hide),
                hideShort ? getString(R.string.appcare_clean_hide_desc_short) : hideDesc,
                R.drawable.ic_p_hidden, () -> loadPreinstalled(false));
        if (hideShort) details(hide, hideDesc);
        item(s, R.string.appcare_clean_show, R.string.appcare_clean_show_desc, R.drawable.ic_p_undo,
                () -> loadPreinstalled(true));
    }

    // The list takes a moment (every preinstalled app of the profile): not on the main thread
    private void loadPreinstalled(boolean hiddenOnes) {
        android.app.Activity activity = getActivity();
        if (activity == null) return;
        toast(getString(R.string.appcare_loading));
        new Thread(() -> {
            Bundle r = workQuiet(FeatAppCare.CLEAN_LIST, null);
            activity.runOnUiThread(() -> {
                if (!isAdded()) return;
                if (r == null || !r.getBoolean("ok")) {
                    message(getString(R.string.appcare_clean), getString(R.string.plus_work_unreachable));
                    return;
                }
                if (hiddenOnes) chooseToShow(r);
                else chooseToHide(r);
            });
        }).start();
    }

    private void chooseToHide(Bundle r) {
        String[] pkgs = r.getStringArray("packages"), labels = r.getStringArray("labels");
        boolean[] rec = r.getBooleanArray("recommended"), hidden = r.getBooleanArray("hidden");
        if (pkgs == null || labels == null || rec == null || hidden == null) return;
        List<String> p = new ArrayList<>(), l = new ArrayList<>();
        List<Boolean> c = new ArrayList<>();
        for (int i = 0; i < pkgs.length; i++) {
            if (hidden[i]) continue;
            p.add(pkgs[i]);
            l.add(rec[i] ? getString(R.string.appcare_clean_suggested, labels[i]) : labels[i]);
            c.add(rec[i]);
        }
        if (p.isEmpty()) {
            message(getString(R.string.appcare_clean_hide), getString(R.string.appcare_clean_nothing));
            return;
        }
        boolean[] checked = new boolean[p.size()];
        for (int i = 0; i < checked.length; i++) checked[i] = c.get(i);
        new AlertDialog.Builder(requireContext())
                .setTitle(getString(R.string.appcare_clean_choose, r.getString("brand", "")))
                .setMultiChoiceItems(l.toArray(new String[0]), checked, (d, i, on) -> checked[i] = on)
                .setPositiveButton(R.string.appcare_clean_hide_button, (d, w) -> {
                    List<String> chosen = new ArrayList<>();
                    for (int i = 0; i < checked.length; i++) if (checked[i]) chosen.add(p.get(i));
                    if (chosen.isEmpty()) return;
                    Bundle res = work(FeatAppCare.CLEAN_HIDE, args("packages", chosen.toArray(new String[0])));
                    if (res != null && res.getBoolean("ok")) {
                        String[] done = res.getStringArray("hidden");
                        int n = done == null ? 0 : done.length;
                        toast(n == 0 ? getString(R.string.appcare_clean_hidden_none)
                                : getResources().getQuantityString(R.plurals.appcare_clean_hidden, n, n));
                    }
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseToShow(Bundle r) {
        String[] pkgs = r.getStringArray("packages"), labels = r.getStringArray("labels");
        boolean[] hidden = r.getBooleanArray("hidden"), ours = r.getBooleanArray("hiddenByShelter");
        if (pkgs == null || labels == null || hidden == null || ours == null) return;
        List<String> p = new ArrayList<>(), l = new ArrayList<>();
        for (int i = 0; i < pkgs.length; i++) {
            if (!hidden[i] || !ours[i]) continue;
            p.add(pkgs[i]);
            l.add(labels[i]);
        }
        if (p.isEmpty()) {
            message(getString(R.string.appcare_clean_show), getString(R.string.appcare_clean_none_hidden));
            return;
        }
        boolean[] checked = new boolean[p.size()];
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.appcare_clean_show)
                .setMultiChoiceItems(l.toArray(new String[0]), checked, (d, i, on) -> checked[i] = on)
                .setPositiveButton(R.string.appcare_clean_show_button, (d, w) -> {
                    List<String> chosen = new ArrayList<>();
                    for (int i = 0; i < checked.length; i++) if (checked[i]) chosen.add(p.get(i));
                    if (chosen.isEmpty()) return;
                    work(FeatAppCare.CLEAN_SHOW, args("packages", chosen.toArray(new String[0])));
                    refresh();
                })
                .setNeutralButton(R.string.appcare_clean_show_all, (d, w) -> {
                    work(FeatAppCare.CLEAN_SHOW, args("all", true));
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- preinstalled apps on the personal side ----

    private void buildPersonal(PreferenceScreen screen) {
        PreferenceCategory s = section(screen, R.string.appcare_personal);
        // Everything here runs through Shizuku
        tag(s, R.string.plus_needs_shizuku);
        note(s, getString(R.string.appcare_personal_intro));
        retitle(item(s, R.string.appcare_move, R.string.appcare_move_desc, R.string.appcare_move_desc_short,
                R.drawable.ic_p_work, this::chooseMove), R.string.appcare_move_short);
        for (String pkg : AppCareShell.movedApps()) {
            String label = net.typeblog.shelter.plus.Plus.label(requireContext(), pkg);
            item(s, label, getString(R.string.appcare_moved_desc), R.drawable.ic_p_undo, () ->
                    confirm(label, getString(R.string.appcare_move_back_confirm, label),
                            getString(R.string.appcare_move_back), () -> withShizuku(false, () ->
                                    AppCareShell.moveBack(requireContext(), pkg, result(getString(R.string.appcare_done))))));
        }
        boolean googleOff = AppCareShell.googleOff();
        Preference google = item(s, getString(R.string.appcare_google), getString(googleOff ? R.string.appcare_google_on
                : R.string.appcare_google_desc), R.drawable.ic_p_android, () -> {
            if (googleOff) {
                confirm(getString(R.string.appcare_google), getString(R.string.appcare_google_back_confirm),
                        getString(R.string.appcare_google_back), () -> withShizuku(false, () ->
                                AppCareShell.googleBack(requireContext(), result(getString(R.string.appcare_done)))));
            } else {
                confirm(getString(R.string.appcare_google), getString(R.string.appcare_google_warning),
                        getString(R.string.appcare_google_go), () -> withShizuku(true, () -> {
                            // Google must work in the profile first: turn the three on there, and
                            // unfreeze them if they were frozen. Shelter checks again before
                            // anything goes off on the personal side.
                            work(FeatAppCare.FIX_SYSTEM, args("kind", "play"));
                            AppCareShell.googleOnlyInProfile(requireContext(), result(getString(R.string.appcare_done)));
                        }));
            }
        });
        if (!googleOff) shortSummary(google, R.string.appcare_google_desc_short, R.string.appcare_google_desc);
    }

    private void chooseMove() {
        android.app.Activity activity = getActivity();
        if (activity == null) return;
        android.content.Context app = activity.getApplicationContext();
        new Thread(() -> {
            Bundle list = AppCareShell.personalList(app);
            activity.runOnUiThread(() -> {
                if (!isAdded()) return;
                String[] pkgs = list.getStringArray("packages"), labels = list.getStringArray("labels");
                boolean[] moved = list.getBooleanArray("moved"), suggested = list.getBooleanArray("suggested");
                boolean[] enabled = list.getBooleanArray("enabled");
                if (pkgs == null || labels == null || moved == null || suggested == null || enabled == null) return;
                List<String> p = new ArrayList<>(), l = new ArrayList<>();
                for (int i = 0; i < pkgs.length; i++) {
                    if (moved[i] || !enabled[i]) continue;
                    p.add(pkgs[i]);
                    l.add(suggested[i] ? getString(R.string.appcare_clean_suggested, labels[i]) : labels[i]);
                }
                if (p.isEmpty()) {
                    message(getString(R.string.appcare_move), getString(R.string.appcare_move_nothing));
                    return;
                }
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.appcare_move)
                        .setItems(l.toArray(new String[0]), (d, which) -> {
                            String pkg = p.get(which);
                            String label = CloneHelper.label(requireContext(), pkg);
                            confirm(label, getString(R.string.appcare_move_confirm, label), getString(R.string.appcare_move_go),
                                    () -> withShizuku(true, () -> AppCareShell.moveIntoProfile(requireContext(), pkg,
                                            result(getString(R.string.appcare_moved, label)))));
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
        }).start();
    }

    // ---- keep alive ----

    // The keep-alive list as the work profile has it now ("stop all" leaves these apps alone),
    // and the work apps, as the page was last built
    private Set<String> mKeep = new HashSet<>();
    private List<App> mApps = new ArrayList<>();

    private void buildKeepAlive(PreferenceScreen screen, List<App> apps) {
        PreferenceCategory s = section(screen, R.string.appcare_keep);
        Bundle k = workQuiet(FeatAppCare.KEEP_GET, null);
        Set<String> keep = setOf(k == null ? null : k.getStringArray("packages"));
        mKeep = keep;
        // This side keeps a copy, for "stop all work apps" sent by automation apps
        if (k != null && k.getBoolean("ok")) AppCareShell.rememberKeepAlive(k.getStringArray("packages"));
        item(s, getString(R.string.appcare_keep_apps), keep.isEmpty() ? getString(R.string.appcare_none)
                : labels(apps, keep, 4), R.drawable.ic_p_lock, () ->
                pickWorkApps(getString(R.string.appcare_keep_apps), keep, chosen -> {
                    Bundle r = work(FeatAppCare.KEEP_SET, args("packages", chosen.toArray(new String[0])));
                    if (r != null && !r.getString("problem", "").isEmpty()) {
                        message(getString(R.string.appcare_keep), r.getString("problem"));
                    }
                    refresh();
                }));
        note(s, getString(R.string.appcare_keep_desc));
        if (!keep.isEmpty() && k != null && !k.getBoolean("systemProtection")) {
            // What Android could not do for them: a state, so it stays on the page
            text(s, getString(k.getBoolean("supported") ? R.string.appcare_keep_refused : R.string.appcare_keep_needs_11))
                    .getExtras().putBoolean(EXTRA_KEEP, true);
        }
        if (!keep.isEmpty()) {
            // Android's "Unrestricted": no battery optimization for them at all
            boolean allFree = modeSet("unrestricted").containsAll(keep);
            Preference free = item(s, getString(R.string.appcare_keep_background), getString(allFree
                            ? R.string.appcare_keep_background_on : R.string.appcare_keep_background_desc),
                    R.drawable.ic_p_battery, () -> withShizuku(true, () -> AppCareShell.setBackground(requireContext(),
                            new ArrayList<>(keep), "unrestricted", result(getString(R.string.appcare_done)))));
            if (!allFree) shortSummary(free, R.string.appcare_keep_background_desc_short, R.string.appcare_keep_background_desc);
        }
    }

    // The work apps Shelter set to one battery setting (main.background)
    private static Set<String> modeSet(String mode) {
        Set<String> set = new HashSet<>();
        Bundle modes = AppCareShell.backgroundList().getBundle("modes");
        if (modes != null) {
            for (String p : modes.keySet()) if (mode.equals(modes.getString(p))) set.add(p);
        }
        return set;
    }

    // ---- battery and background ----

    private void buildBattery(PreferenceScreen screen, List<App> apps) {
        PreferenceCategory s = section(screen, R.string.appcare_battery);
        // Everything here runs through Shizuku (the battery page of Android aside)
        tag(s, R.string.plus_needs_shizuku);
        note(s, getString(R.string.appcare_battery_intro));
        Bundle list = AppCareShell.backgroundList();
        Set<String> restricted = modeSet("restricted"), unrestricted = modeSet("unrestricted");
        item(s, R.string.appcare_bg_one, R.string.appcare_bg_one_desc, R.drawable.ic_p_battery, () ->
                pickOneWorkApp(getString(R.string.appcare_bg_one), pkg -> {
                    // In the order of AppCareShell.MODES
                    String[] labels = {getString(R.string.appcare_bg_default), getString(R.string.appcare_bg_restricted),
                            getString(R.string.appcare_bg_unrestricted)};
                    int current = restricted.contains(pkg) ? 1 : unrestricted.contains(pkg) ? 2 : 0;
                    chooseOne(labelOf(apps, pkg), labels, current, which -> withShizuku(true, () ->
                            AppCareShell.setBackground(requireContext(), java.util.Collections.singletonList(pkg),
                                    AppCareShell.MODES[which], result(getString(R.string.appcare_done)))));
                }));
        if (!unrestricted.isEmpty()) {
            text(s, getString(R.string.appcare_bg_unrestricted_list, labels(apps, unrestricted, 4)));
        }
        item(s, getString(R.string.appcare_bg_restrict_many), restricted.isEmpty()
                        ? getString(R.string.appcare_bg_restrict_many_desc) : labels(apps, restricted, 4),
                R.drawable.ic_p_pause, () -> pickWorkApps(getString(R.string.appcare_bg_restrict_many), restricted, chosen -> {
                    List<String> add = new ArrayList<>(), remove = new ArrayList<>();
                    for (String p : chosen) if (!restricted.contains(p)) add.add(p);
                    for (String p : restricted) if (!chosen.contains(p)) remove.add(p);
                    if (add.isEmpty() && remove.isEmpty()) return;
                    withShizuku(true, () -> {
                        Runnable back = () -> {
                            if (remove.isEmpty()) {
                                refresh();
                                return;
                            }
                            AppCareShell.setBackground(requireContext(), remove, "default", result(getString(R.string.appcare_done)));
                        };
                        if (add.isEmpty()) back.run();
                        else AppCareShell.setBackground(requireContext(), add, "restricted", (ok, msg) -> {
                            // (Otherwise it ends with the second half, in result())
                            if (!isAdded() || !ok || remove.isEmpty()) ShellDoor.end(mWork);
                            if (!isAdded()) return;
                            if (!ok) {
                                message(getString(R.string.appcare_failed), msg);
                                refresh();
                                return;
                            }
                            back.run();
                            if (remove.isEmpty()) toast(getString(R.string.appcare_done));
                        });
                    });
                }));
        Set<String> wakeOff = setOf(list.getStringArray("wakeLocksOff"));
        Preference wakeLocks = item(s, getString(R.string.appcare_wakelocks), wakeOff.isEmpty() ? getString(R.string.appcare_wakelocks_desc)
                : labels(apps, wakeOff, 4), R.drawable.ic_p_bedtime, () ->
                pickOneWorkApp(getString(R.string.appcare_wakelocks), pkg -> {
                    String[] labels = {getString(R.string.appcare_wakelocks_allow), getString(R.string.appcare_wakelocks_block)};
                    chooseOne(labelOf(apps, pkg), labels, wakeOff.contains(pkg) ? 1 : 0, which -> withShizuku(true, () ->
                            AppCareShell.setWakeLocks(requireContext(), pkg, which == 0, result(getString(R.string.appcare_done)))));
                }));
        retitle(wakeLocks, R.string.appcare_wakelocks_short);
        Bundle buckets = list.getBundle("buckets");
        item(s, R.string.appcare_bucket, R.string.appcare_bucket_desc, R.string.appcare_bucket_desc_short, R.drawable.ic_p_timer, () ->
                pickOneWorkApp(getString(R.string.appcare_bucket), pkg -> {
                    // Android keeps an app on the keep-alive list exempt: say so instead of a
                    // group that would not hold
                    if (!AppCareShell.keptAlive(java.util.Collections.singletonList(pkg)).isEmpty()) {
                        message(labelOf(apps, pkg), getString(R.string.appcare_bucket_kept_alive, labelOf(apps, pkg)));
                        return;
                    }
                    // In the order of AppCareShell.BUCKETS
                    String[] labels = {getString(R.string.appcare_bucket_active), getString(R.string.appcare_bucket_working_set),
                            getString(R.string.appcare_bucket_frequent), getString(R.string.appcare_bucket_rare),
                            getString(R.string.appcare_bucket_restricted)};
                    int current = Arrays.asList(AppCareShell.BUCKETS).indexOf(buckets == null ? "" : buckets.getString(pkg, ""));
                    chooseOne(labelOf(apps, pkg), labels, current, which -> withShizuku(true, () ->
                            AppCareShell.setStandbyBucket(requireContext(), java.util.Collections.singletonList(pkg),
                                    AppCareShell.BUCKETS[which], result(getString(R.string.appcare_done)))));
                }));
        item(s, R.string.appcare_stop_all, R.string.appcare_stop_all_desc, R.string.appcare_stop_all_desc_short,
                R.drawable.ic_p_pause, this::stopAll);
        item(s, R.string.appcare_battery_use, R.string.appcare_battery_use_desc, R.drawable.ic_p_stats, () -> {
            try {
                startActivity(new Intent(Intent.ACTION_POWER_USAGE_SUMMARY));
            } catch (RuntimeException e) {
                message(getString(R.string.appcare_battery_use), getString(R.string.appcare_no_settings_page));
            }
        });
    }

    // Force-stop every work app the user put into the profile, except the keep-alive list
    private void stopAll() {
        List<String> stop = AppCareShell.stoppableWorkApps(requireContext(), mKeep);
        if (stop.isEmpty()) {
            message(getString(R.string.appcare_stop_all), getString(R.string.appcare_stop_none));
            return;
        }
        int n = stop.size();
        confirm(getString(R.string.appcare_stop_all),
                getResources().getQuantityString(R.plurals.appcare_stop_confirm, n, n, labels(mApps, new HashSet<>(stop), 6)),
                getString(R.string.appcare_stop_go), () -> withShizuku(true, () ->
                        AppCareShell.stopWorkApps(requireContext(), stop,
                                result(getResources().getQuantityString(R.plurals.appcare_stopped, n, n)))));
    }

    // ---- template for new apps ----

    private void buildTemplate(PreferenceScreen screen) {
        PreferenceCategory s = section(screen, R.string.appcare_template);
        Bundle t = workQuiet(FeatAppCare.TPL_GET, null);
        if (t == null || !t.getBoolean("ok")) return;
        mTemplateOn = t.getBoolean("on");
        toggle(s, R.string.appcare_tpl_toggle, R.string.appcare_tpl_toggle_desc, R.string.appcare_tpl_toggle_desc_short,
                R.drawable.ic_p_sparkle, t.getBoolean("on"), value -> {
                    Bundle r = work(FeatAppCare.TPL_SET, args("on", value));
                    return r != null && r.getBoolean("ok");
                });
        Set<String> groups = setOf(t.getStringArray("groups"));
        item(s, getString(R.string.appcare_tpl_perms), groups.isEmpty() ? getString(R.string.appcare_none)
                : groupNames(groups), R.drawable.ic_p_privacy, () -> {
            String[] labels = new String[GROUP_KEYS.length];
            boolean[] checked = new boolean[GROUP_KEYS.length];
            for (int i = 0; i < GROUP_KEYS.length; i++) {
                labels[i] = capital(getString(GROUP_LABELS[i]));
                checked[i] = groups.contains(GROUP_KEYS[i]);
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.appcare_tpl_perms)
                    .setMultiChoiceItems(labels, checked, (d, i, on) -> checked[i] = on)
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        List<String> chosen = new ArrayList<>();
                        for (int i = 0; i < GROUP_KEYS.length; i++) if (checked[i]) chosen.add(GROUP_KEYS[i]);
                        work(FeatAppCare.TPL_SET, args("groups", chosen.toArray(new String[0])));
                        refresh();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        toggle(s, R.string.appcare_tpl_fgnet, R.string.appcare_tpl_fgnet_desc, R.drawable.ic_p_network,
                t.getBoolean("fgNet"), value -> {
                    Bundle r = work(FeatAppCare.TPL_SET, args("fgNet", value));
                    return r != null && r.getBoolean("ok");
                });
        toggle(s, R.string.appcare_tpl_quarantine, R.string.appcare_tpl_quarantine_desc,
                R.string.appcare_tpl_quarantine_desc_short, R.drawable.ic_p_quarantine, t.getBoolean("quarantine"), value -> {
                    Bundle r = work(FeatAppCare.TPL_SET, args("quarantine", value));
                    return r != null && r.getBoolean("ok");
                });
        int freeze = t.getInt("freezeAfter", -1);
        item(s, getString(R.string.appcare_tpl_freeze), freezeLabel(freeze), R.drawable.ic_p_freeze, () -> {
            String[] labels = new String[FREEZE_CHOICES.length];
            int checked = -1;
            for (int i = 0; i < FREEZE_CHOICES.length; i++) {
                labels[i] = freezeLabel(FREEZE_CHOICES[i]);
                if (FREEZE_CHOICES[i] == freeze) checked = i;
            }
            chooseOne(getString(R.string.appcare_tpl_freeze), labels, checked, which -> {
                work(FeatAppCare.TPL_SET, args("freezeAfter", FREEZE_CHOICES[which]));
                refresh();
            });
        });
        toggle(s, R.string.appcare_tpl_mute, R.string.appcare_tpl_mute_desc, R.string.appcare_tpl_mute_desc_short,
                R.drawable.ic_p_notifications, t.getBoolean("mute"), value -> {
                    Bundle r = work(FeatAppCare.TPL_SET, args("mute", value));
                    return r != null && r.getBoolean("ok");
                });
        String group = t.getString("appGroup", "");
        int waiting = t.getInt("appGroupWaiting", 0);
        String groupSummary = group.isEmpty() ? getString(R.string.appcare_tpl_group_none) : group;
        if (!group.isEmpty() && waiting > 0) {
            groupSummary += " · " + getResources().getQuantityString(R.plurals.appcare_tpl_group_waiting, waiting, waiting);
        }
        item(s, getString(R.string.appcare_tpl_group), groupSummary, R.drawable.ic_p_grid, () -> chooseGroup(group));
        // Why apps wait for their group (the row says how many): behind the section's (i)
        if (!group.isEmpty() && !net.typeblog.shelter.util.SettingsManager.getInstance().getScreenshotSyncEnabled()) {
            note(s, getString(R.string.appcare_tpl_group_needs_link));
        }
        item(s, R.string.appcare_tpl_apply, R.string.appcare_tpl_apply_desc, R.drawable.ic_p_tune, () ->
                pickOneWorkApp(getString(R.string.appcare_tpl_apply), pkg -> {
                    Bundle r = work(FeatAppCare.TPL_APPLY, args("package", pkg));
                    if (r != null && r.getBoolean("ok")) {
                        String[] applied = r.getStringArray("applied");
                        toast(applied == null || applied.length == 0 ? getString(R.string.appcare_tpl_empty)
                                : getString(R.string.appcare_done));
                    }
                }));
        if (t.getBoolean("strictStart")) text(s, getString(R.string.appcare_tpl_strict_note));
    }

    // The app group of the main list new apps join: none, one of the groups, or a new one
    private void chooseGroup(String current) {
        String[] existing = AppGroups.names();
        String[] labels = new String[existing.length + 2];
        labels[0] = getString(R.string.appcare_tpl_group_none);
        System.arraycopy(existing, 0, labels, 1, existing.length);
        labels[labels.length - 1] = getString(R.string.group_new);
        int found = Arrays.asList(existing).indexOf(current);
        int checked = current.isEmpty() ? 0 : found >= 0 ? found + 1 : -1;
        chooseOne(getString(R.string.appcare_tpl_group), labels, checked, which -> {
            if (which == 0) {
                setGroup("");
            } else if (which <= existing.length) {
                setGroup(existing[which - 1]);
            } else {
                input(getString(R.string.group_new), getString(R.string.group_name_hint), "", false, typed -> {
                    String name = AppGroups.cleanName(typed);
                    if (name.isEmpty()) return;
                    // There at once, so it can be picked elsewhere too
                    AppGroups.add(name, new ArrayList<>());
                    setGroup(name);
                });
            }
        });
    }

    private void setGroup(String name) {
        work(FeatAppCare.TPL_SET, args("appGroup", name));
        refresh();
    }

    private String freezeLabel(int rule) {
        if (rule == -1) return getString(R.string.appcare_tpl_freeze_none);
        if (rule == -2) return getString(R.string.appcare_tpl_freeze_never);
        if (rule == 0) return getString(R.string.appcare_tpl_freeze_now);
        return getString(R.string.appcare_tpl_freeze_after, minutes(rule));
    }

    private String groupNames(Set<String> groups) {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < GROUP_KEYS.length; i++) if (groups.contains(GROUP_KEYS[i])) names.add(getString(GROUP_LABELS[i]));
        return capital(ShortText.join(requireContext(), names));
    }

    // ---- fix-ups ----

    private void buildFixups(PreferenceScreen screen) {
        PreferenceCategory s = section(screen, R.string.appcare_fix);
        note(s, getString(R.string.appcare_fix_intro));
        Bundle f = workQuiet(FeatAppCare.FIX_GET, null);
        if (f != null && f.getBoolean("ok")) {
            addFix(s, f, "camera", R.string.appcare_fix_camera, R.drawable.ic_p_camera);
            addFix(s, f, "gallery", R.string.appcare_fix_gallery, R.drawable.ic_p_files);
            addFix(s, f, "browser", R.string.appcare_fix_browser, R.drawable.ic_p_link);
            addFix(s, f, "dialer", R.string.appcare_fix_dialer, R.drawable.ic_p_contacts);
            if (f.getBoolean("playOnPhone")) {
                boolean in = f.getBoolean("playInside");
                item(s, getString(R.string.appcare_fix_play), getString(in ? R.string.appcare_fix_play_ok
                        : R.string.appcare_fix_play_desc), R.drawable.ic_p_download, in ? null : () -> {
                    Bundle r = work(FeatAppCare.FIX_SYSTEM, args("kind", "play"));
                    if (r != null && r.getBoolean("ok")) {
                        toast(getString(r.getBoolean("fixed") ? R.string.appcare_done : R.string.appcare_fix_not_found));
                    }
                    refresh();
                });
            }
            if (f.getBoolean("textActionPresent")) {
                toggle(s, R.string.appcare_fix_text, R.string.appcare_fix_text_desc, R.string.appcare_fix_text_desc_short,
                        R.drawable.ic_p_hidden, f.getBoolean("textFixOn"), value -> {
                            Bundle r = work(FeatAppCare.FIX_TEXT, args("on", value));
                            return r != null && r.getBoolean("ok");
                        });
            }
        }
        Set<String> copies = AppCareShell.personalCopies(requireContext());
        retitle(item(s, R.string.appcare_fix_bank, R.string.appcare_fix_bank_desc, R.string.appcare_fix_bank_desc_short,
                R.drawable.ic_p_dual, () -> pickOneWorkApp(getString(R.string.appcare_fix_bank), pkg -> {
                    String label = CloneHelper.label(requireContext(), pkg);
                    confirm(getString(R.string.appcare_fix_bank), getString(R.string.appcare_fix_bank_confirm, label),
                            getString(R.string.appcare_fix_bank_go), () -> withShizuku(false, () ->
                                    AppCareShell.personalCopy(requireContext(), pkg, result(getString(R.string.appcare_fix_bank_done)))));
                })), R.string.appcare_fix_bank_short);
        if (!copies.isEmpty()) text(s, getString(R.string.appcare_fix_bank_copies, names(copies)));
        Bundle stub = Features.handleMain(requireContext(), FeatAppCare.M_PAYMENT, new Bundle());
        boolean stubOn = stub != null && stub.getBoolean("on");
        Preference payment = item(s, getString(R.string.appcare_fix_payment), null, R.drawable.ic_p_contactless, () -> {
            if (!stubOn) Features.handleMain(requireContext(), FeatAppCare.M_PAYMENT, args("on", true));
            try {
                startActivity(new Intent(Settings.ACTION_NFC_PAYMENT_SETTINGS));
            } catch (RuntimeException e) {
                message(getString(R.string.appcare_fix_payment), getString(R.string.appcare_no_settings_page));
            }
            refreshLater();
        });
        if (stubOn) payment.setSummary(R.string.appcare_fix_payment_on);
        else shortSummary(payment, R.string.appcare_fix_payment_desc_short, R.string.appcare_fix_payment_desc);
    }

    private void addFix(PreferenceCategory s, Bundle f, String kind, int title, int icon) {
        String state = f.getString(kind, "none");
        Preference row = item(s, getString(title), null, icon, "inside".equals(state) ? null : () -> {
            Bundle r = work(FeatAppCare.FIX_SYSTEM, args("kind", kind));
            if (r != null && r.getBoolean("ok")) {
                toast(getString(r.getBoolean("fixed") ? R.string.appcare_done : R.string.appcare_fix_not_found));
            }
            refresh();
        });
        // Handed to a personal app: the short text on each row, the reason once in the section's (i)
        if ("personal".equals(state)) shortSummary(row, R.string.appcare_fix_personal_short, R.string.appcare_fix_personal);
        else row.setSummary("inside".equals(state) ? R.string.appcare_fix_inside : R.string.appcare_fix_none);
    }

    // ---- before cloning ----

    private void buildCloneAdvice(PreferenceScreen screen) {
        PreferenceCategory s = section(screen, R.string.appcare_clone);
        retitle(toggle(s, R.string.appcare_advice_toggle, R.string.appcare_advice_toggle_desc,
                R.string.appcare_advice_toggle_desc_short, R.drawable.ic_p_dual, AppCareAdvice.enabled(), value -> {
                    Features.handleMain(requireContext(), FeatAppCare.M_ADVICE_SET, args("on", value));
                    return true;
                }), R.string.appcare_advice_toggle_short);
    }

    // ---- helpers ----

    // Shizuku running and allowed; for actions on work apps, the shell may also enter the profile
    private void withShizuku(boolean workProfile, Runnable then) {
        if (!ShizukuHelper.isAvailable()) {
            message(getString(R.string.appcare_shizuku), getString(R.string.appcare_shizuku_not_running));
            return;
        }
        ShizukuHelper.requestPermission(granted -> {
            if (!isAdded()) return;
            if (!granted) {
                message(getString(R.string.appcare_shizuku), getString(R.string.appcare_shizuku_no_permission));
                return;
            }
            try {
                // A work profile locks the shell out until its owner lets it in (closed again in
                // result())
                ShellDoor.begin(mWork, workProfile);
            } catch (Exception e) {
                DebugLog.e("AppCare: could not let the shell into the work profile", e);
            }
            toast(getString(R.string.appcare_working));
            then.run();
        });
    }

    // The end of every action started with withShizuku()
    private AppCareShell.Done result(String doneText) {
        return (ok, msg) -> {
            ShellDoor.end(mWork);
            if (!isAdded()) return;
            if (ok) toast(doneText);
            else message(getString(R.string.appcare_failed), msg == null || msg.isEmpty() ? "?" : msg);
            refresh();
        };
    }

    // A switch already shows its new state; rebuild the summaries once it has settled
    private void refreshLater() {
        if (getView() != null) getView().post(this::refresh);
    }

    private static Set<String> setOf(String[] values) {
        return values == null ? new HashSet<>() : new HashSet<>(Arrays.asList(values));
    }

    private String names(Set<String> pkgs) {
        List<String> n = new ArrayList<>();
        for (String p : pkgs) n.add(CloneHelper.label(requireContext(), p));
        return ShortText.join(requireContext(), n);
    }

    private static String capital(String s) {
        if (s == null || s.isEmpty()) return "";
        return s.substring(0, 1).toUpperCase(java.util.Locale.getDefault()) + s.substring(1);
    }
}
