package net.typeblog.shelter.ui;

import android.os.Bundle;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatLife;
import net.typeblog.shelter.plus.Features;
import net.typeblog.shelter.plus.LifePersonal;
import net.typeblog.shelter.plus.Plus;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.AppLock;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.ShizukuHelper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Focus and screen time (features 26-33)
public class FocusPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_focus;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_focus;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        Bundle f = work(PlusCommands.F_GET, null);
        if (f == null || !f.getBoolean("ok")) {
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        List<App> apps = workApps();
        text(screen, getString(R.string.focus_intro));

        if (!f.getBoolean("usageAccess")) {
            PreferenceCategory access = section(screen, R.string.focus_access);
            item(access, R.string.focus_access_give, R.string.focus_access_desc, R.drawable.ic_p_privacy,
                    () -> requestWorkAccess("usage", R.string.access_usage_close, this::refresh));
        }

        // ---- focus session ----
        PreferenceCategory session = section(screen, R.string.focus_session);
        long until = f.getLong("focusUntil");
        if (until > 0) {
            item(session, getString(R.string.focus_session_running,
                            android.text.format.DateFormat.getTimeFormat(requireContext()).format(new java.util.Date(until))),
                    getString(R.string.focus_session_stop_desc), R.drawable.ic_p_pause, () -> {
                        work(PlusCommands.F_END, null);
                        refresh();
                    });
        } else {
            item(session, R.string.focus_session_start, R.string.focus_session_start_desc, R.drawable.ic_p_play,
                    () -> QuickActions.focus(this));
        }

        // ---- limits ----
        PreferenceCategory limits = section(screen, R.string.focus_limits);
        Bundle l = f.getBundle("limits");
        Bundle usage = f.getBundle("usageToday");
        Set<String> limitedToday = new HashSet<>(Arrays.asList(f.getStringArray("limitedToday") == null
                ? new String[0] : f.getStringArray("limitedToday")));
        Bundle bonus = f.getBundle("bonusMinutes");
        if (l != null) {
            for (String pkg : l.keySet()) {
                long used = usage == null ? 0 : usage.getLong(pkg) / 60_000L;
                int extra = bonus == null ? 0 : bonus.getInt(pkg);
                String summary = getString(R.string.focus_limit_summary, minutes(l.getInt(pkg)), minutes((int) used))
                        + (extra > 0 ? "\n" + getString(R.string.life_more_extra_today, minutes(extra)) : "")
                        + (limitedToday.contains(pkg) ? "\n" + getString(R.string.focus_limit_reached_today)
                        + " " + getString(R.string.life_more_tap_page) : "");
                item(limits, labelOf(apps, pkg), summary, R.drawable.ic_p_focus, () -> {
                    if (limitedToday.contains(pkg)) limitReachedActions(apps, pkg, l.getInt(pkg));
                    else editLimit(apps, pkg, l.getInt(pkg));
                });
            }
        }
        item(limits, R.string.focus_limit_add, R.string.focus_limit_add_desc, R.drawable.ic_p_sparkle,
                () -> pickOneWorkApp(getString(R.string.focus_limit_add), pkg -> editLimit(apps, pkg, 0)));
        text(limits, getString(R.string.life_more_desc));

        // ---- opens per day (FeatLife) ----
        PreferenceCategory opens = section(screen, R.string.life_opens);
        Bundle ol = f.getBundle("openLimits");
        Bundle opened = f.getBundle("opensToday");
        Bundle openBonus = f.getBundle("bonusOpens");
        if (ol != null) {
            for (String pkg : ol.keySet()) {
                int max = ol.getInt(pkg) + (openBonus == null ? 0 : openBonus.getInt(pkg));
                int count = Math.min(opened == null ? 0 : opened.getInt(pkg), max);
                boolean none = limitedToday.contains(pkg);
                String summary = getResources().getQuantityString(R.plurals.life_opens_a_day, ol.getInt(pkg), ol.getInt(pkg))
                        + " · " + getString(R.string.life_opens_today, count, max)
                        + (none ? "\n" + getString(R.string.life_opens_none_left) + " " + getString(R.string.life_more_tap_page) : "");
                item(opens, labelOf(apps, pkg), summary, R.drawable.ic_p_focus, () -> editOpens(apps, pkg, none));
            }
        }
        item(opens, R.string.life_opens_add, R.string.life_opens_add_desc, R.drawable.ic_p_sparkle,
                () -> pickOneWorkApp(getString(R.string.life_opens_add), pkg -> editOpens(apps, pkg, false)));
        text(opens, getString(R.string.life_opens_desc));

        // ---- friction ----
        PreferenceCategory friction = section(screen, R.string.focus_friction);
        Set<String> fr = new HashSet<>(Arrays.asList(f.getStringArray("friction") == null ? new String[0] : f.getStringArray("friction")));
        item(friction, getString(R.string.focus_friction_apps), labels(apps, fr, 4), R.drawable.ic_p_hidden, () ->
                pickWorkApps(getString(R.string.focus_friction_apps), fr, chosen -> {
                    for (String p : chosen) if (!fr.contains(p)) work(PlusCommands.Q_SET_IN, args("list", "friction", "package", p, "on", true));
                    for (String p : fr) if (!chosen.contains(p)) work(PlusCommands.Q_SET_IN, args("list", "friction", "package", p, "on", false));
                    refresh();
                }));
        text(friction, getString(R.string.focus_friction_desc));

        // ---- bedtime ----
        PreferenceCategory bed = section(screen, R.string.focus_bedtime);
        Bundle auto = workQuiet(ServiceCommands.GET_AUTOMATION, null);
        int freezeAt = auto == null ? -1 : auto.getInt(FreezeAutomation.PREF_SCHEDULE_FREEZE, -1);
        int unfreezeAt = auto == null ? -1 : auto.getInt(FreezeAutomation.PREF_SCHEDULE_UNFREEZE, -1);
        String bedSummary = freezeAt < 0 ? getString(R.string.focus_bedtime_off)
                : getString(R.string.focus_bedtime_on, timeOfDay(freezeAt), unfreezeAt < 0 ? "-" : timeOfDay(unfreezeAt));
        item(bed, getString(R.string.focus_bedtime_times), bedSummary, R.drawable.ic_p_bedtime, () -> editBedtime(freezeAt, unfreezeAt));
        if (freezeAt >= 0) {
            toggle(bed, R.string.focus_bedtime_skip, R.string.focus_bedtime_skip_desc, R.drawable.ic_p_undo,
                    f.getBoolean("bedtimeSkipped"), value -> {
                        Bundle r = work(PlusCommands.F_BEDTIME_SKIP, args("skip", value));
                        return r != null && r.getBoolean("ok");
                    });
        }

        // ---- calendar ----
        PreferenceCategory cal = section(screen, R.string.focus_calendar);
        Bundle modes = workQuiet(PlusCommands.MODES_LIST, null);
        ArrayList<Bundle> modeList = modes == null || modes.getParcelableArrayList("modes") == null
                ? new ArrayList<>() : modes.getParcelableArrayList("modes");
        String calMode = f.getString("calendarMode", "");
        String calName = getString(R.string.focus_calendar_off);
        for (Bundle m : modeList) if (m.getString("id").equals(calMode)) calName = m.getString("name");
        item(cal, getString(R.string.focus_calendar_mode), calName, R.drawable.ic_p_schedule, () -> {
            if (modeList.isEmpty()) {
                message(getString(R.string.focus_calendar), getString(R.string.modes_none_yet));
                return;
            }
            String[] labels = new String[modeList.size() + 1];
            labels[0] = getString(R.string.focus_calendar_off);
            for (int i = 0; i < modeList.size(); i++) labels[i + 1] = modeList.get(i).getString("name");
            chooseOne(getString(R.string.focus_calendar_mode), labels, -1, which -> {
                // While a kids mode is on, only the owner may change it (asOwner asks)
                asOwner(PlusCommands.F_CALENDAR, args("mode", which == 0 ? "" : modeList.get(which - 1).getString("id")),
                        result -> refresh());
            });
        });
        text(cal, getString(R.string.focus_calendar_desc));

        // ---- personal apps, through Shizuku (FeatLife) ----
        buildPersonal(section(screen, R.string.life_p));

        // ---- looking back ----
        PreferenceCategory back = section(screen, R.string.focus_looking_back);
        toggle(back, R.string.focus_weekly, R.string.focus_weekly_desc, R.drawable.ic_p_stats, f.getBoolean("weekly"), value -> {
            Bundle r = work(PlusCommands.SET_BOOL, args("key", "plus_weekly_report", "value", value));
            return r != null && r.getBoolean("ok");
        });
        item(back, R.string.focus_today, R.string.focus_today_desc, R.drawable.ic_p_history, () -> showUsage(1));
        item(back, R.string.focus_week, R.string.focus_week_desc, R.drawable.ic_p_history, () -> showUsage(7));
        item(back, R.string.focus_cleanup, R.string.focus_cleanup_desc, R.drawable.ic_p_delete, this::cleanup);
    }

    private void editLimit(List<App> apps, String pkg, int current) {
        final int[] values = {10, 15, 30, 45, 60, 90, 120, 180, 240};
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) labels[i] = minutes(values[i]);
        PlusDialogs.tiles(requireContext(), R.drawable.ic_p_timer, getString(R.string.focus_limit_for, labelOf(apps, pkg)),
                getString(R.string.focus_limit_add_desc), labels, which -> {
                    work(PlusCommands.F_LIMIT, args("package", pkg, "minutes", values[which]));
                    refresh();
                }, current > 0 ? getString(R.string.focus_limit_remove) : null,
                // Lifting a limit gives a paused app back: the same check as giving more time
                () -> withLock(getString(R.string.focus_limit_remove), () -> {
                    work(PlusCommands.F_LIMIT, args("package", pkg, "minutes", 0));
                    refresh();
                }));
    }

    // ---- more time for today ("Ask for more time") ----

    private static final int[] MORE_MINUTES = {15, 30, 60};

    private void limitReachedActions(List<App> apps, String pkg, int current) {
        String label = labelOf(apps, pkg);
        String[] options = new String[MORE_MINUTES.length + 1];
        for (int i = 0; i < MORE_MINUTES.length; i++) options[i] = getString(R.string.life_more_minutes, MORE_MINUTES[i]);
        options[MORE_MINUTES.length] = getString(R.string.life_more_change_limit);
        chooseOne(getString(R.string.life_more_title, label), options, -1, which -> {
            if (which == MORE_MINUTES.length) editLimit(apps, pkg, current);
            else giveMore(pkg, label, MORE_MINUTES[which], 0, options[which]);
        });
    }

    // The owner approves with the phone's lock, like a parent on the child's request
    private void withLock(String title, Runnable action) {
        if (AppLock.isAvailable(requireContext())) {
            AppLock.authenticate(requireActivity(), title, action, () -> { });
        } else {
            action.run();
        }
    }

    private void giveMore(String pkg, String label, int minutes, int opens, String what) {
        withLock(getString(R.string.life_more_parent, what, label), () -> {
            Bundle r = work(FeatLife.MORE_TIME, args("package", pkg, "minutes", minutes, "opens", opens));
            if (r != null && r.getBoolean("ok")) toast(getString(R.string.life_more_granted, what, label));
            refresh();
        });
    }

    // ---- opens per day ----

    private void editOpens(List<App> apps, String pkg, boolean noneLeft) {
        String label = labelOf(apps, pkg);
        final int[] values = {1, 2, 3, 5, 8, 10, 15, 0};
        final int[] more = noneLeft ? new int[]{1, 3} : new int[0];
        String[] labels = new String[more.length + values.length];
        for (int i = 0; i < more.length; i++) {
            labels[i] = getResources().getQuantityString(R.plurals.life_more_opens, more[i], more[i]);
        }
        for (int i = 0; i < values.length; i++) {
            labels[more.length + i] = values[i] == 0 ? getString(R.string.life_opens_remove)
                    : getResources().getQuantityString(R.plurals.life_opens_a_day, values[i], values[i]);
        }
        chooseOne(getString(R.string.life_opens_for, label), labels, -1, which -> {
            if (which < more.length) {
                giveMore(pkg, label, 0, more[which], labels[which]);
                return;
            }
            int opens = values[which - more.length];
            if (opens == 0) {
                // Lifting the limit gives a paused app back: the same check as giving more opens
                withLock(labels[which], () -> {
                    work(FeatLife.OPEN_LIMIT_REMOVE, args("package", pkg));
                    refresh();
                });
                return;
            }
            work(FeatLife.OPEN_LIMIT, args("package", pkg, "opens", opens));
            refresh();
        });
    }

    // ---- personal apps (Shizuku) ----

    private Bundle main(String method, Bundle args) {
        Bundle r = Features.handleMain(requireContext(), method, args == null ? new Bundle() : args);
        if (r != null && !r.getBoolean("ok")) toast(getString(R.string.command_failed, r.getString("error")));
        return r;
    }

    private void buildPersonal(PreferenceCategory personal) {
        text(personal, getString(R.string.life_p_desc));
        Bundle p = Features.handleMain(requireContext(), FeatLife.M_P_LIMITS, new Bundle());
        if (p == null) return;
        if (!p.getBoolean("shizuku")) {
            item(personal, R.string.life_p_shizuku_missing, R.string.life_p_shizuku_missing_desc, R.drawable.ic_p_help,
                    () -> message(getString(R.string.life_p_shizuku_missing), getString(R.string.life_p_shizuku_text)));
            return;
        }
        if (!p.getBoolean("shizukuAllowed")) {
            item(personal, R.string.life_p_shizuku_allow, R.string.life_p_shizuku_allow_desc, R.drawable.ic_p_privacy,
                    () -> ShizukuHelper.requestPermission(granted -> refresh()));
            return;
        }
        if (!p.getBoolean("usageAccess")) {
            item(personal, R.string.life_p_usage, R.string.life_p_usage_desc, R.drawable.ic_p_privacy, this::grantPersonalUsage);
        }
        Bundle limits = p.getBundle("limits");
        Bundle usage = p.getBundle("usageToday");
        Set<String> limited = new HashSet<>(Arrays.asList(p.getStringArray("limitedToday") == null
                ? new String[0] : p.getStringArray("limitedToday")));
        if (limits != null) {
            for (String pkg : limits.keySet()) {
                String label = Plus.label(requireContext(), pkg);
                long used = usage == null ? 0 : usage.getLong(pkg) / 60_000L;
                String summary = getString(R.string.focus_limit_summary, minutes(limits.getInt(pkg)), minutes((int) used))
                        + (limited.contains(pkg) ? "\n" + getString(R.string.focus_limit_reached_today)
                        + " " + getString(R.string.life_more_tap_page) : "");
                item(personal, label, summary, R.drawable.ic_p_focus,
                        () -> editPersonalLimit(pkg, label, limited.contains(pkg)));
            }
        }
        item(personal, R.string.life_p_add, R.string.life_p_add_desc, R.drawable.ic_p_sparkle, () ->
                pickPersonalApp(getString(R.string.life_p_add), pkg ->
                        editPersonalLimit(pkg, Plus.label(requireContext(), pkg), false)));

        int from = p.getInt("bedtimeFrom", -1), to = p.getInt("bedtimeTo", -1);
        String[] bedApps = p.getStringArray("bedtimeApps") == null ? new String[0] : p.getStringArray("bedtimeApps");
        String bedSummary = from < 0 || bedApps.length == 0 ? getString(R.string.life_p_bed_off)
                : getResources().getQuantityString(R.plurals.life_p_bed_on, bedApps.length, timeOfDay(from),
                timeOfDay(to), bedApps.length);
        boolean holding = p.getBoolean("bedtimeNow");
        item(personal, getString(R.string.life_p_bed), bedSummary, R.drawable.ic_p_bedtime,
                () -> editPersonalBedtime(from, to, new HashSet<>(Arrays.asList(bedApps)), holding));
        String[] givingBack = p.getStringArray("givingBack");
        if (!limited.isEmpty() || holding || (givingBack != null && givingBack.length > 0)) {
            item(personal, R.string.life_p_release, R.string.life_p_release_desc, R.drawable.ic_p_unfreeze, () ->
                    withLock(getString(R.string.life_p_release), () -> {
                        main(FeatLife.M_P_RELEASE, null);
                        refresh();
                    }));
        }
    }

    private void grantPersonalUsage() {
        final int user = android.os.Process.myUid() / 100000;
        ShizukuHelper.runInShell("grant usage access (personal)", shell -> shell.grantOwnAccess("usage", user),
                (ok, output) -> {
                    if (!isAdded()) return;
                    if (ok) {
                        refresh();
                        return;
                    }
                    try {
                        expectReturn();
                        startActivity(new android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS));
                    } catch (RuntimeException e) {
                        message(getString(R.string.life_p_usage), getString(R.string.life_p_usage_desc));
                    }
                });
    }

    private void editPersonalLimit(String pkg, String label, boolean limitedNow) {
        final int[] values = {15, 30, 45, 60, 90, 120, 180, 0};
        final int[] more = limitedNow ? MORE_MINUTES : new int[0];
        String[] labels = new String[more.length + values.length];
        for (int i = 0; i < more.length; i++) labels[i] = getString(R.string.life_more_minutes, more[i]);
        for (int i = 0; i < values.length; i++) {
            labels[more.length + i] = values[i] == 0 ? getString(R.string.focus_limit_remove) : minutes(values[i]);
        }
        chooseOne(getString(R.string.focus_limit_for, label), labels, -1, which -> {
            if (which < more.length) {
                withLock(getString(R.string.life_more_parent, labels[which], label), () -> {
                    main(FeatLife.M_P_MORE, args("package", pkg, "minutes", more[which]));
                    refresh();
                });
                return;
            }
            int minutes = values[which - more.length];
            if (minutes == 0) {
                // Lifting the limit gives a paused app back: the same check as giving more time
                withLock(labels[which], () -> {
                    main(FeatLife.M_P_LIMIT_REMOVE, args("package", pkg));
                    refresh();
                });
                return;
            }
            ensureNotifications(null);
            main(FeatLife.M_P_LIMIT, args("package", pkg, "minutes", minutes));
            refresh();
        });
    }

    // holding: bedtime has apps paused right now, and any change may give some of them back
    private void editPersonalBedtime(int from, int to, Set<String> current, boolean holding) {
        String[] options = {getString(R.string.life_p_bed_set), getString(R.string.life_p_bed_clear)};
        chooseOne(getString(R.string.life_p_bed), options, -1, which -> {
            if (which == 1) {
                withLock(options[1], () -> {
                    main(FeatLife.M_P_BEDTIME, args("from", -1, "to", -1));
                    refresh();
                });
                return;
            }
            pickPersonalApps(getString(R.string.life_p_bed_apps), current, chosen -> {
                if (chosen.isEmpty()) return;
                pickTime(getString(R.string.life_p_bed_from), from < 0 ? 22 * 60 : from, f ->
                        pickTime(getString(R.string.life_p_bed_to), to < 0 ? 7 * 60 : to, t -> {
                            Runnable set = () -> {
                                main(FeatLife.M_P_BEDTIME, args("packages", chosen.toArray(new String[0]), "from", f, "to", t));
                                refresh();
                            };
                            if (holding) withLock(getString(R.string.life_p_bed), set);
                            else set.run();
                        }));
            });
        });
    }

    // Personal apps that have an icon on the home screen, without the ones that must never be paused
    private List<String[]> personalApps() {
        android.content.pm.PackageManager pm = requireContext().getPackageManager();
        Set<String> skip = LifePersonal.protectedApps(requireContext());
        Set<String> seen = new HashSet<>();
        List<String[]> out = new ArrayList<>();
        android.content.Intent launcher = new android.content.Intent(android.content.Intent.ACTION_MAIN)
                .addCategory(android.content.Intent.CATEGORY_LAUNCHER);
        for (android.content.pm.ResolveInfo r : pm.queryIntentActivities(launcher, 0)) {
            String pkg = r.activityInfo.packageName;
            if (skip.contains(pkg) || !seen.add(pkg)) continue;
            out.add(new String[]{pkg, r.loadLabel(pm).toString()});
        }
        out.sort((a, b) -> a[1].compareToIgnoreCase(b[1]));
        return out;
    }

    private void pickPersonalApp(String title, StringAction done) {
        List<String[]> apps = personalApps();
        String[] names = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) names[i] = apps.get(i)[1];
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setItems(names, (d, which) -> done.done(apps.get(which)[0]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void pickPersonalApps(String title, Set<String> preselected, SetAction done) {
        List<String[]> apps = personalApps();
        String[] names = new String[apps.size()];
        boolean[] checked = new boolean[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            names[i] = apps.get(i)[1];
            checked[i] = preselected.contains(apps.get(i)[0]);
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    Set<String> chosen = new HashSet<>();
                    for (int i = 0; i < apps.size(); i++) if (checked[i]) chosen.add(apps.get(i)[0]);
                    done.done(chosen);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void editBedtime(int freezeAt, int unfreezeAt) {
        String[] options = {getString(R.string.focus_bedtime_set), getString(R.string.focus_bedtime_clear)};
        chooseOne(getString(R.string.focus_bedtime_times), options, -1, which -> {
            if (which == 1) {
                Bundle a = new Bundle();
                a.putInt(FreezeAutomation.PREF_SCHEDULE_FREEZE, -1);
                a.putInt(FreezeAutomation.PREF_SCHEDULE_UNFREEZE, -1);
                work(ServiceCommands.SET_AUTOMATION, a);
                refresh();
                return;
            }
            pickTime(getString(R.string.focus_bedtime_freeze_at), freezeAt < 0 ? 23 * 60 : freezeAt, f ->
                    pickTime(getString(R.string.focus_bedtime_unfreeze_at), unfreezeAt < 0 ? 7 * 60 : unfreezeAt, u -> {
                        Bundle a = new Bundle();
                        a.putInt(FreezeAutomation.PREF_SCHEDULE_FREEZE, f);
                        a.putInt(FreezeAutomation.PREF_SCHEDULE_UNFREEZE, u);
                        work(ServiceCommands.SET_AUTOMATION, a);
                        refresh();
                    }));
        });
    }

    private void showUsage(int days) {
        Bundle r = work(PlusCommands.F_USAGE, args("days", days));
        if (r == null) return;
        if (r.getBoolean("noAccess")) {
            message(getString(R.string.focus_access), getString(R.string.focus_access_desc));
            return;
        }
        ArrayList<String> labels = r.getStringArrayList("labels");
        long[] ms = r.getLongArray("millis");
        StringBuilder b = new StringBuilder();
        long total = 0;
        if (labels != null && ms != null) {
            for (long m : ms) total += m;
            for (int i = 0; i < labels.size(); i++) {
                b.append(labels.get(i)).append(": ").append(minutes((int) (ms[i] / 60_000L))).append("\n");
            }
        }
        if (b.length() == 0) b.append(getString(R.string.focus_usage_none));
        else b.insert(0, getString(R.string.focus_usage_total, minutes((int) (total / 60_000L))) + "\n\n");
        message(getString(days == 1 ? R.string.focus_today : R.string.focus_week), b.toString());
    }

    private void cleanup() {
        Bundle r = work(PlusCommands.F_UNUSED, args("days", 30));
        if (r == null) return;
        if (r.getBoolean("noAccess")) {
            message(getString(R.string.focus_access), getString(R.string.focus_access_desc));
            return;
        }
        ArrayList<String> pkgs = r.getStringArrayList("packages");
        ArrayList<String> labels = r.getStringArrayList("labels");
        if (pkgs == null || pkgs.isEmpty()) {
            message(getString(R.string.focus_cleanup), getString(R.string.focus_cleanup_none));
            return;
        }
        boolean[] checked = new boolean[pkgs.size()];
        Arrays.fill(checked, true);
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.focus_cleanup_found)
                .setMultiChoiceItems(labels.toArray(new String[0]), checked, (d, i, c) -> checked[i] = c)
                .setPositiveButton(R.string.focus_cleanup_freeze, (d, w) -> {
                    List<String> chosen = new ArrayList<>();
                    for (int i = 0; i < pkgs.size(); i++) if (checked[i]) chosen.add(pkgs.get(i));
                    Bundle a = new Bundle();
                    a.putStringArray("packages", chosen.toArray(new String[0]));
                    a.putBoolean("frozen", true);
                    work(ServiceCommands.SET_FROZEN, a);
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
