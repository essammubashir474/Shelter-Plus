package net.typeblog.shelter.ui;

import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatNotify;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.Utility;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

// Work notifications (features 34-39 of list 1; ideas 31-37 of list 3: replies from the watch,
// who may break through, the digest, the after-hours answer, the call check, a work sound and
// work media controls). Everything a row does is a command of FeatNotify, so automation apps
// can do the same.
public class NotificationsPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_notifications;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_notifications;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_notifications;
    }

    // The everyday sections; the others are listed under "More on this page"
    @Override
    protected int[] openSections() {
        return new int[]{R.string.notif_watch, R.string.notif_mute};
    }

    // The search in the history; kept in the arguments of the history's own screen
    private static final String ARG_SEARCH = "notif_search";
    // How many history entries the page itself shows; the history's own screen shows them all
    // (the work profile keeps the last 200: WorkNotificationService.HISTORY_MAX)
    private static final int HISTORY_ON_PAGE = 5, HISTORY_MAX = 200;

    private String mSearch = null;

    // The states of the folded sections, worked out by build()
    private boolean mHistoryOn = false;
    private int mHistorySaved = 0, mBreakCount = 0, mMutedCount = 0;
    private CharSequence mDigestStatus = null, mAwayStatus = null;

    // The hero's state: whether work notifications reach the watch, and how many apps are muted
    private void showState(boolean relay) {
        if (mHero == null) return;
        String watchState = getString(relay ? R.string.notif_status_watch_on : R.string.notif_status_watch_off);
        mHero.status(mMutedCount == 0 ? watchState : watchState + " · "
                        + getResources().getQuantityString(R.plurals.notif_status_muted, mMutedCount, mMutedCount),
                HeroPreference.TONE_NORMAL);
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.notif_history) {
            return mHistoryOn ? getResources().getQuantityString(R.plurals.notif_history_status_n, mHistorySaved, mHistorySaved)
                    : getString(R.string.plus_off);
        }
        if (section == R.string.fn_break) {
            return mBreakCount == 0 ? getString(R.string.fn_break_status_none)
                    : getResources().getQuantityString(R.plurals.fn_break_status_n, mBreakCount, mBreakCount);
        }
        if (section == R.string.fn_digest) return mDigestStatus;
        if (section == R.string.fn_away) return mAwayStatus;
        return null;
    }

    // A summary made from a format string: the shorter one where this language has it, the
    // long one then kept as the row's details
    private Preference formatSummary(Preference p, int shortRes, int longRes, Object... formatArgs) {
        int shown = ShortText.pickRes(requireContext(), shortRes, longRes);
        p.setSummary(getString(shown, formatArgs));
        if (shown != longRes) details(p, getString(longRes, formatArgs));
        return p;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        if (mSearch == null) mSearch = getArguments() == null ? "" : getArguments().getString(ARG_SEARCH, "");
        HeroPreference hero = hero(screen, R.string.notif_lead, R.string.notif_intro);
        Bundle n = work(PlusCommands.N_GET, null);
        if (n == null || !n.getBoolean("ok")) {
            hero.status(getString(R.string.plus_work_unreachable_short), HeroPreference.TONE_ALERT);
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        // The newer features; missing when the work profile still runs an older Shelter
        Bundle s = workQuiet(FeatNotify.STATUS, null);
        if (s != null && !s.getBoolean("ok")) s = null;
        List<App> apps = workApps();
        Set<String> muted = set(n.getStringArray("muted"));
        mMutedCount = muted.size();
        showState(n.getBoolean("relay"));

        // Notification access for the work profile's Shelter: a row under the hero until given
        if (!n.getBoolean("access")) {
            // The old, translated row's texts where this language lacks the new ones
            Preference need = needs(screen, R.string.plus_needs_notif_title, R.string.notif_access_give,
                    R.string.plus_needs_notif_why, R.string.notif_access_desc,
                    () -> requestWorkAccess("notification_listener", R.string.notif_access_explain, this::refresh));
            details(need, getString(R.string.notif_access_desc) + "\n\n" + getString(R.string.fn_access_needed_by));
            // The search still finds it by its old title
            need.getExtras().putCharSequence(EXTRA_SEARCH_TITLE, getText(R.string.notif_access_give));
        }

        // ---- watch ----
        PreferenceCategory watch = section(screen, R.string.notif_watch);
        CheckBoxPreference relayPref = toggle(watch, R.string.notif_relay, R.string.notif_relay_desc,
                R.string.notif_relay_desc_short, R.drawable.ic_p_watch, n.getBoolean("relay"), value -> {
            Bundle r = work(PlusCommands.N_SET, args("key", "relay", "value", value));
            if (value) ensureNotifications(null);
            if (value && !SettingsManager.getInstance().getScreenshotSyncEnabled()) {
                message(getString(R.string.notif_relay), getString(R.string.notif_relay_needs_sync));
            }
            boolean done = r != null && r.getBoolean("ok");
            if (done) showState(value);
            return done;
        });
        retitle(relayPref, R.string.notif_relay_short);
        if (n.getBoolean("relay") && !n.getBoolean("link")) text(watch, getString(R.string.notif_relay_no_link));
        if (s != null) {
            boolean relay = n.getBoolean("relay");
            toggle(watch, R.string.fn_replies, R.string.fn_replies_desc, R.string.fn_replies_desc_short,
                    R.drawable.ic_p_sms, s.getBoolean("watchReplies"), value -> {
                Bundle r = work(FeatNotify.WATCH_REPLIES, args("on", value));
                if (value && !relay) message(getString(R.string.fn_replies), getString(R.string.fn_replies_needs_relay));
                return succeeded(r);
            });
            item(watch, R.string.fn_car, R.string.fn_car_desc, R.drawable.ic_p_help,
                    () -> message(getString(R.string.fn_car), getString(R.string.fn_car_explain)));
        }

        // ---- muted ----
        PreferenceCategory mute = section(screen, R.string.notif_mute);
        item(mute, getString(R.string.notif_mute_apps), labels(apps, muted, 4), R.drawable.ic_p_notifications, () ->
                pickWorkApps(getString(R.string.notif_mute_apps), muted, chosen -> {
                    for (String p : chosen) if (!muted.contains(p)) work(PlusCommands.N_MUTE, args("package", p, "on", true));
                    for (String p : muted) if (!chosen.contains(p)) work(PlusCommands.N_MUTE, args("package", p, "on", false));
                    refresh();
                }));
        note(mute, getString(R.string.notif_mute_desc));

        if (s != null) {
            buildBreakThrough(screen, s);
            buildDigest(screen, s, apps);
            buildAway(screen, s, apps);
            buildCallCheck(screen);
            buildSound(screen);
            buildMedia(screen, s, n.getBoolean("link"));
        }

        // ---- history ----
        // Folded on the page: its own screen (this page showing only this section) is the
        // history page, with the whole list
        PreferenceCategory hist = section(screen, R.string.notif_history);
        mHistoryOn = n.getBoolean("history");
        toggle(hist, R.string.notif_history_keep, R.string.notif_history_keep_desc, R.drawable.ic_p_history,
                n.getBoolean("history"), value -> {
                    Bundle r = work(PlusCommands.N_SET, args("key", "history", "value", value));
                    boolean done = r != null && r.getBoolean("ok");
                    if (done) {
                        mHistoryOn = value;
                        rearrange();
                    }
                    return done;
                });
        item(hist, getString(R.string.notif_search), mSearch.isEmpty() ? getString(R.string.notif_search_desc)
                : getString(R.string.notif_search_for, mSearch), R.drawable.ic_p_search, () ->
                input(getString(R.string.notif_search), getString(R.string.notif_search_hint), mSearch, false, t -> {
                    mSearch = t;
                    refresh();
                }));
        int limit = mOnly == R.string.notif_history ? HISTORY_MAX : HISTORY_ON_PAGE;
        int shown = 0, found = 0;
        mHistorySaved = 0;
        try {
            JSONArray items = new JSONArray(n.getString("items", "[]"));
            mHistorySaved = items.length();
            DateFormat df = clockFormat(requireContext(), "yMd", false);
            // Every match is counted (for "Show all (N)"); rows stop at the limit
            for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.getJSONObject(i);
                String title = o.optString("t"), body = o.optString("b"), label = o.optString("l");
                if (!mSearch.isEmpty()) {
                    String all = (label + " " + title + " " + body).toLowerCase();
                    if (!all.contains(mSearch.toLowerCase())) continue;
                }
                found++;
                if (shown >= limit) continue;
                item(hist, label + ": " + title, body + "\n" + df.format(new Date(o.optLong("w"))), 0, null);
                shown++;
            }
        } catch (Exception e) {
            // Broken history shows as empty
        }
        if (shown == 0) {
            text(hist, getString(n.getBoolean("access") ? R.string.notif_history_empty : R.string.notif_history_no_access));
        } else {
            if (found > shown) {
                item(hist, getResources().getQuantityString(R.plurals.plus_show_all_n, found, found), null,
                        R.drawable.ic_p_list, this::openHistory);
            }
            item(hist, R.string.notif_history_clear, 0, R.drawable.ic_p_delete, () ->
                    confirmDanger(getString(R.string.notif_history_clear), getString(R.string.fn_history_clear_confirm),
                            getString(R.string.notif_history_clear), () -> {
                                work(PlusCommands.N_CLEAR, null);
                                refresh();
                            }));
        }

        // ---- help ----
        PreferenceCategory help = section(screen, R.string.notif_help);
        item(help, R.string.notif_battery, R.string.notif_battery_desc, R.drawable.ic_p_battery,
                () -> ((SettingsActivity) requireActivity()).openPage(new BatteryGuidePage()));
        item(help, R.string.notif_settings, R.string.notif_settings_desc, R.drawable.ic_p_settings, () -> {
            expectReturn();
            String self = requireContext().getPackageName();
            try {
                startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, self)
                        // Android 7 knows this screen only by these older names
                        .putExtra("app_package", self)
                        .putExtra("app_uid", requireContext().getApplicationInfo().uid));
            } catch (RuntimeException e) {
                // No such screen on this phone: the app's own page has the notification switches
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:" + self)));
                } catch (RuntimeException e2) {
                    // Nothing to open
                }
            }
        });
    }

    private static Set<String> set(String[] values) {
        return new HashSet<>(Arrays.asList(values == null ? new String[0] : values));
    }

    // The history on its own screen, with the whole list and the same search. Coming back
    // rebuilds this page, so a history cleared there is gone here too.
    private void openHistory() {
        if (!(getActivity() instanceof SettingsActivity)) return;
        NotificationsPage page = new NotificationsPage();
        Bundle args = new Bundle();
        args.putString(ARG_SEARCH, mSearch == null ? "" : mSearch);
        page.setArguments(args);
        openSection(page, R.string.notif_history);
    }

    // Ask the work profile something slow off the main thread, then continue on it
    private void inBackground(Callable<Bundle> task, Consumer<Bundle> then) {
        new Thread(() -> {
            Bundle r;
            try {
                r = task.call();
            } catch (Exception e) {
                r = null;
            }
            final Bundle result = r;
            android.app.Activity a = getActivity();
            if (a != null) a.runOnUiThread(() -> {
                if (isAdded()) then.accept(result);
            });
        }).start();
    }

    // All work apps, or the ones picked
    private void chooseApps(CharSequence title, boolean all, Set<String> chosen, String command) {
        String[] options = {getString(R.string.fn_apps_all), getString(R.string.fn_apps_some)};
        chooseOne(title, options, all ? 0 : 1, which -> {
            if (which == 0) {
                work(command, args("all", true));
                refresh();
                return;
            }
            pickWorkApps(title, chosen, picked -> {
                work(command, args("all", false, "packages", picked.toArray(new String[0])));
                refresh();
            });
        });
    }

    private String appsSummary(List<App> apps, boolean all, Set<String> chosen) {
        return all ? getString(R.string.fn_apps_all) : labels(apps, chosen, 4);
    }

    // ---- 34: who may break through ----

    private void buildBreakThrough(PreferenceScreen screen, Bundle s) {
        PreferenceCategory cat = section(screen, R.string.fn_break);
        // The names are private, so the status only counts them; this screen reads them itself
        Bundle list = s.getInt("wordCount") > 0 ? workQuiet(FeatNotify.BREAK_THROUGH_LIST, null) : null;
        String[] words = list != null && list.getBoolean("ok") ? list.getStringArray("words") : null;
        String joined = words == null ? "" : ShortText.join(requireContext(), words);
        mBreakCount = words != null ? words.length : s.getInt("wordCount");
        item(cat, getString(R.string.fn_break_list), joined.isEmpty() ? getString(R.string.fn_break_none) : joined,
                R.drawable.ic_p_contacts, () -> input(getString(R.string.fn_break_list), getString(R.string.fn_break_hint),
                        joined, false, t -> {
                            work(FeatNotify.BREAK_THROUGH, args("words", t));
                            refresh();
                        }));
        note(cat, getString(R.string.fn_break_desc));
    }

    // ---- 35: notification digest ----

    private void buildDigest(PreferenceScreen screen, Bundle s, List<App> apps) {
        PreferenceCategory cat = section(screen, R.string.fn_digest);
        if (!s.getBoolean("digestSupported")) {
            text(cat, getString(R.string.fn_digest_needs_oreo));
            mDigestStatus = getString(R.string.plus_needs_android, "8");
            return;
        }
        int[] minutes = s.getIntArray("digestMinutes");
        List<String> shown = new ArrayList<>();
        if (minutes != null) for (int m : minutes) shown.add(timeOfDay(m));
        String timesText = shown.isEmpty() ? getString(R.string.plus_none_chosen) : ShortText.join(requireContext(), shown);
        mDigestStatus = s.getBoolean("digestOn") ? timesText : getString(R.string.plus_off);
        boolean all = s.getBoolean("digestAll");
        Set<String> chosen = set(s.getStringArray("digestApps"));
        CheckBoxPreference digestOn = toggle(cat, getString(R.string.fn_digest_on), null,
                R.drawable.ic_p_schedule, s.getBoolean("digestOn"), value -> {
                    if (value && !all && chosen.isEmpty()) {
                        message(getString(R.string.fn_digest), getString(R.string.fn_digest_pick_first));
                        return false;
                    }
                    // The summary is a notification of the work profile's Shelter, which holds that
                    // permission as the profile owner already
                    return succeeded(work(FeatNotify.DIGEST, args("on", value)));
                });
        formatSummary(digestOn, R.string.fn_digest_on_desc_short, R.string.fn_digest_on_desc, timesText);
        retitle(digestOn, R.string.fn_digest_on_short);
        item(cat, getString(R.string.fn_digest_apps), appsSummary(apps, all, chosen), R.drawable.ic_p_apps,
                () -> chooseApps(getString(R.string.fn_digest_apps), all, chosen, FeatNotify.DIGEST));
        // Shelter can only put a notification away after Android has sounded and shown it: the
        // app's own notification settings can make it silent from the start
        item(cat, R.string.fn_digest_silent, R.string.fn_digest_silent_desc, R.string.fn_digest_silent_desc_short,
                R.drawable.ic_p_notifications, () -> {
            if (all || chosen.isEmpty()) {
                pickOneWorkApp(getString(R.string.fn_digest_silent), this::openWorkAppNotifications);
                return;
            }
            List<String> pkgs = new ArrayList<>(chosen);
            String[] names = new String[pkgs.size()];
            for (int i = 0; i < names.length; i++) names[i] = labelOf(apps, pkgs.get(i));
            chooseOne(getString(R.string.fn_digest_silent), names, -1, which -> openWorkAppNotifications(pkgs.get(which)));
        });
        item(cat, getString(R.string.fn_digest_times), timesText, R.drawable.ic_p_schedule,
                () -> editDigestTimes(minutes == null ? new int[0] : minutes));
        int held = s.getInt("digestHeld");
        if (held > 0) {
            long next = s.getLong("digestNext");
            Bundle byApp = s.getBundle("digestHeldApps");
            List<String> parts = new ArrayList<>();
            if (byApp != null) for (String k : byApp.keySet()) parts.add(getString(R.string.fn_digest_line, k, byApp.getInt(k)));
            // What waits right now: a state, so it stays on the page however long the list
            Preference waiting = text(cat, getResources().getQuantityString(next <= 0 || android.text.format.DateUtils.isToday(next)
                            ? R.plurals.fn_digest_waiting : R.plurals.fn_digest_waiting_tomorrow, held, held,
                    android.text.format.DateFormat.getTimeFormat(requireContext()).format(new Date(next)))
                    + (parts.isEmpty() ? "" : "\n" + String.join("\n", parts)));
            waiting.getExtras().putBoolean(EXTRA_KEEP, true);
        }
        note(cat, getString(R.string.fn_digest_desc));
    }

    // The work app's notification settings, inside the work profile
    private void openWorkAppNotifications(String pkg) {
        expectReturn();
        Utility.openWorkProfileSettings(requireContext(), "notifications", pkg);
    }

    private void editDigestTimes(int[] minutes) {
        List<Integer> list = new ArrayList<>();
        for (int m : minutes) list.add(m);
        String[] labels = new String[list.size() + 1];
        for (int i = 0; i < list.size(); i++) labels[i] = timeOfDay(list.get(i));
        labels[list.size()] = getString(R.string.fn_digest_time_add);
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.fn_digest_times)
                .setItems(labels, (d, which) -> {
                    if (which == list.size()) {
                        if (list.size() >= 6) {
                            message(getString(R.string.fn_digest_times), getString(R.string.fn_digest_times_max));
                            return;
                        }
                        pickTime(getString(R.string.fn_digest_time_add), 18 * 60, m -> {
                            list.add(m);
                            saveDigestTimes(list);
                        });
                        return;
                    }
                    String[] options = {getString(R.string.fn_digest_time_change), getString(R.string.fn_digest_time_remove)};
                    chooseOne(labels[which], options, -1, what -> {
                        if (what == 0) {
                            pickTime(labels[which], list.get(which), m -> {
                                list.set(which, m);
                                saveDigestTimes(list);
                            });
                        } else if (list.size() <= 1) {
                            message(getString(R.string.fn_digest_times), getString(R.string.fn_digest_times_min));
                        } else {
                            list.remove(which);
                            saveDigestTimes(list);
                        }
                    });
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void saveDigestTimes(List<Integer> list) {
        List<String> parts = new ArrayList<>();
        for (int m : list) parts.add(FeatNotify.hhmm(m));
        work(FeatNotify.DIGEST, args("times", String.join(",", parts)));
        refresh();
    }

    // ---- 36: after-hours auto-reply ----

    private String days(int mask) {
        if (mask == 0x7f) return getString(R.string.modes_every_day);
        if (mask == 0x1f) return getString(R.string.modes_weekdays);
        if (mask == 0x60) return getString(R.string.modes_weekends);
        String[] names = getResources().getStringArray(R.array.weekdays_short);
        List<String> chosen = new ArrayList<>();
        for (int i = 0; i < 7; i++) if ((mask & (1 << i)) != 0) chosen.add(names[i]);
        return chosen.isEmpty() ? getString(R.string.plus_none_chosen) : ShortText.join(requireContext(), chosen);
    }

    // "HH:mm" from the work side, shown as the phone's 12/24-hour setting says
    private String shownTime(String hhmm) {
        int minute = FeatNotify.minuteOf(hhmm);
        return minute < 0 ? hhmm : timeOfDay(minute);
    }

    private void buildAway(PreferenceScreen screen, Bundle s, List<App> apps) {
        PreferenceCategory cat = section(screen, R.string.fn_away);
        boolean always = "always".equals(s.getString("awayWhen"));
        String hours = getString(R.string.fn_away_hours_value, days(s.getInt("workDays")),
                shownTime(s.getString("workFrom", "")), shownTime(s.getString("workTo", "")));
        boolean all = s.getBoolean("awayAll");
        Set<String> chosen = set(s.getStringArray("awayApps"));
        // No answer of the user's own yet: the built-in one in this screen's language (the work
        // copy, which sent "awayText", does not always speak it)
        boolean ownText = s.getBoolean("awayTextOwn", true);
        String text = ownText ? s.getString("awayText", "") : getString(R.string.fn_away_default);
        mAwayStatus = getString(s.getBoolean("awayOn") ? R.string.plus_on : R.string.plus_off);
        // The groups toggle below saves without rebuilding the page, so the confirmation reads
        // its current state rather than the status loaded with the page
        CheckBoxPreference[] groupsPref = new CheckBoxPreference[1];
        // The hours are on the "Work hours" row below: the switch says it short, where this
        // language has the short text (the long one, with the hours, stays as its details)
        boolean shortHours = !always && ShortText.pickRes(requireContext(), R.string.fn_away_on_hours_short,
                R.string.fn_away_on_hours) == R.string.fn_away_on_hours_short;
        CheckBoxPreference awayOn = toggle(cat, getString(R.string.fn_away_on), always ? getString(R.string.fn_away_on_always)
                : shortHours ? getString(R.string.fn_away_on_hours_short) : getString(R.string.fn_away_on_hours, hours),
                R.drawable.ic_p_sms, s.getBoolean("awayOn"), value -> {
            if (!value) return succeeded(work(FeatNotify.AWAY, args("on", false)));
            if (!all && chosen.isEmpty()) {
                message(getString(R.string.fn_away), getString(R.string.fn_away_pick_first));
                return false;
            }
            // Messages going out in the user's name: say so plainly first
            boolean groupsOn = groupsPref[0] != null ? groupsPref[0].isChecked() : s.getBoolean("awayGroups");
            String groups = getString(groupsOn ? R.string.fn_away_confirm_groups : R.string.fn_away_confirm_no_groups);
            confirm(getString(R.string.fn_away), getString(R.string.fn_away_confirm, text, appsSummary(apps, all, chosen), groups),
                    getString(R.string.fn_away_confirm_yes), () -> {
                        // What goes out is the text that was just confirmed: the built-in
                        // answer is saved as shown here
                        work(FeatNotify.AWAY, ownText ? args("on", true) : args("on", true, "text", text));
                        refresh();
                    });
            return false;
        });
        if (shortHours) details(awayOn, getString(R.string.fn_away_on_hours, hours));
        item(cat, getString(R.string.fn_away_text), text, R.drawable.ic_p_sms,
                () -> input(getString(R.string.fn_away_text), getString(R.string.fn_away_text_hint), text, false, t -> {
                    if (t.isEmpty()) return;
                    work(FeatNotify.AWAY, args("text", t));
                    refresh();
                }));
        item(cat, getString(R.string.fn_away_when), getString(always ? R.string.fn_away_when_always : R.string.fn_away_when_hours),
                R.drawable.ic_p_schedule, () -> chooseOne(getString(R.string.fn_away_when),
                        new String[]{getString(R.string.fn_away_when_hours), getString(R.string.fn_away_when_always)},
                        always ? 1 : 0, which -> {
                            work(FeatNotify.AWAY, args("when", which == 1 ? "always" : "hours"));
                            refresh();
                        }));
        item(cat, getString(R.string.fn_away_hours), hours, R.drawable.ic_p_work, () -> editWorkHours(s));
        item(cat, getString(R.string.fn_away_apps), appsSummary(apps, all, chosen), R.drawable.ic_p_apps,
                () -> chooseApps(getString(R.string.fn_away_apps), all, chosen, FeatNotify.AWAY));
        groupsPref[0] = toggle(cat, R.string.fn_away_groups, R.string.fn_away_groups_desc, R.string.fn_away_groups_desc_short,
                R.drawable.ic_p_contacts, s.getBoolean("awayGroups"), value -> succeeded(work(FeatNotify.AWAY, args("groups", value))));
        int today = s.getInt("awayToday");
        item(cat, getString(R.string.fn_away_log), today == 0 ? getString(R.string.fn_away_log_none_today)
                        : getResources().getQuantityString(R.plurals.fn_away_log_today, today, today),
                R.drawable.ic_p_history, this::showAwayLog);
        note(cat, getString(R.string.fn_away_desc));
    }

    private void editWorkHours(Bundle s) {
        int from = FeatNotify.minuteOf(s.getString("workFrom", "09:00"));
        int to = FeatNotify.minuteOf(s.getString("workTo", "17:00"));
        pickTime(getString(R.string.fn_away_hours_from), from, newFrom -> pickTime(getString(R.string.fn_away_hours_to), to, newTo -> {
            String[] dayNames = getResources().getStringArray(R.array.weekdays);
            boolean[] checked = new boolean[7];
            int mask = s.getInt("workDays", 0x1f);
            for (int i = 0; i < 7; i++) checked[i] = (mask & (1 << i)) != 0;
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.fn_away_hours_days)
                    .setMultiChoiceItems(dayNames, checked, (d, i, c) -> checked[i] = c)
                    .setPositiveButton(android.R.string.ok, (d, w) -> {
                        int days = 0;
                        for (int i = 0; i < 7; i++) if (checked[i]) days |= 1 << i;
                        work(FeatNotify.WORK_HOURS, args("days", days, "from", FeatNotify.hhmm(newFrom), "to", FeatNotify.hhmm(newTo)));
                        refresh();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }));
    }

    private void showAwayLog() {
        Bundle r = work(FeatNotify.AWAY_LOG, null);
        if (!succeeded(r)) return;
        StringBuilder b = new StringBuilder();
        try {
            JSONArray items = new JSONArray(r.getString("items", "[]"));
            DateFormat df = clockFormat(requireContext(), "yMd", false);
            for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.getJSONObject(i);
                if (b.length() > 0) b.append("\n\n");
                b.append(getString(R.string.fn_away_log_line, o.optString("c"), o.optString("l"), df.format(new Date(o.optLong("w")))));
            }
        } catch (Exception e) {
            // Shown as empty
        }
        message(getString(R.string.fn_away_log), b.length() == 0 ? getString(R.string.fn_away_log_empty) : b.toString());
    }

    // ---- 32: incoming call check ----

    private void buildCallCheck(PreferenceScreen screen) {
        PreferenceCategory cat = section(screen, R.string.fn_call);
        item(cat, R.string.fn_call_check, R.string.fn_call_check_desc, R.drawable.ic_p_health,
                () -> pickOneWorkApp(getString(R.string.fn_call_check), pkg ->
                        ((SettingsActivity) requireActivity()).openPage(NotifyCallCheckPage.forApp(pkg))));
    }

    // ---- 33: a work sound ----

    private Bundle mSound;

    private void buildSound(PreferenceScreen screen) {
        PreferenceCategory cat = section(screen, R.string.fn_sound);
        Preference notification = item(cat, getString(R.string.fn_sound_notification), getString(R.string.fn_sound_loading),
                R.drawable.ic_p_notifications, () -> chooseSound("notification"));
        Preference ringtone = item(cat, getString(R.string.fn_sound_ringtone), getString(R.string.fn_sound_loading),
                R.drawable.ic_p_tune, () -> chooseSound("ringtone"));
        item(cat, R.string.fn_sound_system, R.string.fn_sound_system_desc, R.drawable.ic_p_settings, () -> {
            try {
                startActivity(new Intent(Settings.ACTION_SOUND_SETTINGS));
            } catch (RuntimeException e) {
                toast(getString(R.string.settings_screen_unavailable));
            }
        });
        note(cat, getString(R.string.fn_sound_desc));
        // Looking up the sounds' names reads the media store: not on the main thread
        inBackground(() -> workQuiet(FeatNotify.SOUND, null), r -> {
            mSound = r != null && r.getBoolean("ok") ? r : null;
            if (mSound == null) {
                notification.setSummary(getString(R.string.plus_work_unreachable_short));
                ringtone.setSummary(getString(R.string.plus_work_unreachable_short));
                rearrange();
                return;
            }
            // Following the personal profile's sounds: "Same as the personal profile (Pixie Dust)"
            boolean follows = mSound.containsKey("followsPersonal") && mSound.getBoolean("followsPersonal");
            notification.setSummary(shownSound(mSound.getString("notificationTitle", ""), follows));
            ringtone.setSummary(shownSound(mSound.getString("ringtoneTitle", ""), follows));
            // The section's state under "More on this page" is the sound's name
            rearrange();
        });
    }

    private String soundName(String title) {
        return title == null || title.isEmpty() ? getString(R.string.fn_sound_silent) : title;
    }

    private String shownSound(String title, boolean followsPersonal) {
        String name = soundName(title);
        return followsPersonal ? getString(R.string.fn_sound_personal, name) : name;
    }

    // Set while the user may be switching on "Modify system settings": look again on return
    private boolean mSoundRecheck = false;

    @Override
    public void onResume() {
        super.onResume();
        if (!mSoundRecheck) return;
        mSoundRecheck = false;
        inBackground(() -> workQuiet(FeatNotify.SOUND, null), r -> {
            if (r == null || !r.getBoolean("ok")) return;
            // Never back to "not allowed" when Shizuku has just allowed it meanwhile
            if (mSound != null && mSound.getBoolean("canWrite") && !r.getBoolean("canWrite")) return;
            mSound = r;
        });
    }

    private void chooseSound(String type) {
        if (mSound == null) return;
        if (!mSound.getBoolean("canWrite")) {
            // Android only lets an app change sounds with "Modify system settings" for the
            // work profile's Shelter: Shelter takes it itself through Shizuku, or explains and
            // opens that switch
            mSoundRecheck = true;
            requestWorkAccess("write_settings", R.string.fn_sound_permission, () -> {
                mSoundRecheck = false;
                if (mSound != null) mSound.putBoolean("canWrite", true);
                chooseSound(type);
            });
            return;
        }
        String current = mSound.getString(type, "");
        android.content.Context app = requireContext().getApplicationContext();
        inBackground(() -> {
            Bundle list = workQuiet(FeatNotify.SOUND_LIST, args("type", type));
            if (list == null) return null;
            // The personal profile's sound, by name: its address means nothing in the work profile
            // (another file there, or none), so it is offered as the work sound of the same name
            try {
                Uri personal = RingtoneManager.getActualDefaultRingtoneUri(app, "ringtone".equals(type)
                        ? RingtoneManager.TYPE_RINGTONE : RingtoneManager.TYPE_NOTIFICATION);
                android.media.Ringtone r = personal == null ? null : RingtoneManager.getRingtone(app, personal);
                if (r != null) {
                    list.putString("personalUri", personal.toString());
                    list.putString("personalTitle", r.getTitle(app));
                }
            } catch (RuntimeException e) {
                // Unreadable: not offered
            }
            return list;
        }, list -> {
            String[] titles = list == null ? null : list.getStringArray("titles");
            String[] uris = list == null ? null : list.getStringArray("uris");
            if (titles == null || uris == null) {
                toast(getString(R.string.plus_work_unreachable));
                return;
            }
            // First "silent", then the personal profile's sound, then the phone's sounds
            List<String> labels = new ArrayList<>(), values = new ArrayList<>();
            labels.add(getString(R.string.fn_sound_silent));
            values.add("");
            String same = sameSound(titles, uris, list.getString("personalTitle"), list.getString("personalUri"));
            if (same != null) {
                labels.add(getString(R.string.fn_sound_personal, list.getString("personalTitle")));
                values.add(same);
            }
            int checked = -1;
            for (int i = 0; i < titles.length && i < uris.length; i++) {
                labels.add(titles[i]);
                values.add(uris[i]);
                if (uris[i].equals(current)) checked = labels.size() - 1;
            }
            chooseOne(getString("ringtone".equals(type) ? R.string.fn_sound_ringtone : R.string.fn_sound_notification),
                    labels.toArray(new String[0]), checked, which -> setSound(type, values.get(which)));
        });
    }

    // The work profile's own sound with the personal sound's name (the same address preferred),
    // or null when the work profile has no such sound (a file added in the personal profile)
    private static String sameSound(String[] titles, String[] uris, String title, String uri) {
        if (title == null || title.isEmpty()) return null;
        String found = null;
        for (int i = 0; i < titles.length && i < uris.length; i++) {
            if (!title.equals(titles[i])) continue;
            if (uris[i].equals(uri)) return uris[i];
            if (found == null) found = uris[i];
        }
        return found;
    }

    // Setting a sound copies the file into the system's sound cache (up to three times): not
    // on the main thread
    private void setSound(String type, String uri) {
        inBackground(() -> {
            Bundle r = workQuiet(FeatNotify.SOUND_SET, args("type", type, "uri", uri));
            if (r != null && r.getBoolean("ok") && !uri.isEmpty()) workQuiet(FeatNotify.SOUND_PLAY, args("uri", uri));
            return r;
        }, r -> {
            if (r == null) {
                toast(getString(R.string.plus_work_unreachable));
                return;
            }
            if (!r.getBoolean("ok")) {
                message(getString(R.string.fn_sound), r.getString("error", ""));
                return;
            }
            String[] notKept = r.getStringArray("notKept");
            if (notKept != null && notKept.length > 0) {
                message(getString(R.string.fn_sound), getString(R.string.fn_sound_not_kept, soundNames(notKept)));
            }
            refresh();
        });
    }

    private String soundNames(String[] types) {
        List<String> names = new ArrayList<>();
        for (String t : types) {
            names.add(getString("ringtone".equals(t) ? R.string.fn_sound_name_ringtone
                    : "alarm".equals(t) ? R.string.fn_sound_name_alarm : R.string.fn_sound_name_notification));
        }
        return ShortText.join(requireContext(), names);
    }

    // ---- 37: work media controls ----

    private void buildMedia(PreferenceScreen screen, Bundle s, boolean link) {
        PreferenceCategory cat = section(screen, R.string.fn_media);
        CheckBoxPreference media = toggle(cat, R.string.fn_media_on, R.string.fn_media_on_desc, R.string.fn_media_on_desc_short,
                R.drawable.ic_p_play, s.getBoolean("media"), value -> {
            Bundle r = work(FeatNotify.MEDIA, args("on", value));
            // The player is a notification of the personal profile's Shelter
            if (value) ensureNotifications(null);
            if (value && !SettingsManager.getInstance().getScreenshotSyncEnabled()) {
                message(getString(R.string.fn_media), getString(R.string.notif_relay_needs_sync));
            }
            return succeeded(r);
        });
        retitle(media, R.string.fn_media_on_short);
        if (s.getBoolean("media") && !link) text(cat, getString(R.string.notif_relay_no_link));
    }
}
