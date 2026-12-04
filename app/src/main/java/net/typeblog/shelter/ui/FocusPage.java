package net.typeblog.shelter.ui;

import android.os.Bundle;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.FreezeAutomation;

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
        if (l != null) {
            for (String pkg : l.keySet()) {
                long used = usage == null ? 0 : usage.getLong(pkg) / 60_000L;
                String summary = getString(R.string.focus_limit_summary, minutes(l.getInt(pkg)), minutes((int) used))
                        + (limitedToday.contains(pkg) ? "\n" + getString(R.string.focus_limit_reached_today) : "");
                item(limits, labelOf(apps, pkg), summary, R.drawable.ic_p_focus, () -> editLimit(apps, pkg, l.getInt(pkg)));
            }
        }
        item(limits, R.string.focus_limit_add, R.string.focus_limit_add_desc, R.drawable.ic_p_sparkle,
                () -> pickOneWorkApp(getString(R.string.focus_limit_add), pkg -> editLimit(apps, pkg, 0)));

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
                work(PlusCommands.F_CALENDAR, args("mode", which == 0 ? "" : modeList.get(which - 1).getString("id")));
                refresh();
            });
        });
        text(cal, getString(R.string.focus_calendar_desc));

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
                }, current > 0 ? getString(R.string.focus_limit_remove) : null, () -> {
                    work(PlusCommands.F_LIMIT, args("package", pkg, "minutes", 0));
                    refresh();
                });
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
