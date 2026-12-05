package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.provider.Telephony;
import android.telecom.TelecomManager;
import android.text.TextUtils;
import android.text.format.DateUtils;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatExposure;
import net.typeblog.shelter.plus.Features;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.ProfilePolicies;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Who can see into the profile (FeatExposure). Everything here goes through the group's commands,
// the same ones automation apps use: "plus.*" in the work profile, "main.*" on this side.
public class ExposurePage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_exposure;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_exposure;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_visibility;
    }

    // The check and the alert are what people come for; the rest is listed under "More on this
    // page". The sub-pages override this: they have their own sections.
    @Override
    protected int[] openSections() {
        return new int[]{R.string.exposure_check, R.string.exposure_alert};
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.exposure_yourself) return getString(R.string.exposure_yourself_status);
        return null;
    }

    // ---- shared by the sub-pages ----

    // Apps outside the system on the personal side that can look into work apps
    static int seeIn(Bundle personal) {
        int count = 0;
        for (String key : new String[]{"accessibility", "listeners", "admins", "remote", "stalkerware"}) {
            count += userOnes(personal, key).size();
        }
        return count;
    }

    // The hero's state: how many apps can see in
    void seeInStatus(HeroPreference hero, int count) {
        if (count > 0) {
            hero.status(getResources().getQuantityString(R.plurals.exposure_status_n, count, count),
                    HeroPreference.TONE_ALERT);
        } else {
            hero.status(getString(R.string.exposure_status_none), HeroPreference.TONE_GOOD);
        }
    }

    // The work profile could not be reached: the hero says so, the row says what to do
    void unreachable(PreferenceScreen screen, HeroPreference hero) {
        hero.status(getString(R.string.plus_work_unreachable_short), HeroPreference.TONE_WARN);
        text(screen, getString(R.string.plus_work_unreachable));
    }

    // A shorter title for a row whose title was made in code from the id title (retitle() then
    // chooses as ShortText.pick() does)
    Preference retitle(Preference p, int title, int shortTitle) {
        p.getExtras().putInt(EXTRA_TITLE_RES, title);
        return retitle(p, shortTitle);
    }

    // The shorter summary where this language has it; the long one becomes the row's details
    Preference shorter(Preference p, int shortRes, int longRes, Object... formatArgs) {
        int shown = ShortText.pickRes(requireContext(), shortRes, longRes);
        p.setSummary(getString(shown, formatArgs));
        if (shown != longRes) details(p, getString(longRes, formatArgs));
        return p;
    }

    // A personal-side command of the group, answered right here
    static Bundle mainCommand(Context context, String method, Bundle args) {
        Bundle r = Features.handleMain(context, method, args == null ? new Bundle() : args);
        return r != null ? r : PlusCommands.error("Unknown command " + method);
    }

    Bundle main(String method, Bundle args) {
        return mainCommand(requireContext(), method, args);
    }

    static boolean ok(Bundle r) {
        return r != null && r.getBoolean("ok", false);
    }

    static ArrayList<Bundle> list(Bundle r, String key) {
        ArrayList<Bundle> l = r == null ? null : r.getParcelableArrayList(key);
        return l == null ? new ArrayList<>() : l;
    }

    static Set<String> set(String[] values) {
        return values == null ? new HashSet<>() : new HashSet<>(Arrays.asList(values));
    }

    // Apps outside the system in one of the personal report's lists
    static List<Bundle> userOnes(Bundle personal, String key) {
        List<Bundle> out = new ArrayList<>();
        for (Bundle b : list(personal, key)) if (!b.getBoolean("system")) out.add(b);
        return out;
    }

    static String names(Context c, List<Bundle> doors) {
        List<String> n = new ArrayList<>();
        for (Bundle b : doors) n.add(b.getString("label", b.getString("package", "")));
        return ShortText.join(c, n);
    }

    // Open a screen of the system settings on this (personal) side
    void openSettings(Intent intent) {
        try {
            expectReturn();
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            toast(getString(R.string.exposure_no_settings));
        }
    }

    void open(androidx.fragment.app.Fragment page) {
        ((SettingsActivity) requireActivity()).openPage(page);
    }

    // Run a slow command off the main thread, then hand the answer back if the page is still there
    interface Answer {
        void got(Bundle result);
    }

    void background(java.util.concurrent.Callable<Bundle> job, Answer answer) {
        new Thread(() -> {
            Bundle r;
            try {
                r = job.call();
            } catch (Exception e) {
                r = PlusCommands.error(e.toString());
            }
            final Bundle result = r;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (!isAdded()) return;
                answer.got(result);
                // The states under "More on this page" follow what the answer changed
                rearrange();
            });
        }).start();
    }

    boolean setPolicy(String key, boolean value) {
        return succeeded(work(ServiceCommands.SET_POLICY, args("key", key, "value", value)));
    }

    // The caller-ID switch: Shelter's core rewrites the caller-ID value as a whole, so the apps
    // that may still show work names (Android 14+) are put back right after
    boolean setCallerIdBlocked(boolean blocked) {
        if (!setPolicy(ProfilePolicies.BLOCK_CALLER_ID, blocked)) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) workQuiet(FeatExposure.CONTACTS_APPS, null);
        return true;
    }

    // The personal side's own report, in full (Shelter's pages may see the stalkerware finds)
    Bundle personalReport() {
        return main(FeatExposure.M_EXPOSURE, args("fromUi", true));
    }

    String when(long time) {
        return DateUtils.formatDateTime(requireContext(), time, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME);
    }

    // A row that cannot be used on this Android version
    void unavailable(PreferenceGroup group, int title, int android) {
        unavailable(group, title, 0, android);
    }

    // The same, titled with the shorter shortTitle where this language has it
    void unavailable(PreferenceGroup group, int title, int shortTitle, int android) {
        Preference p = item(group, getString(title), getString(R.string.exposure_needs_android, String.valueOf(android)),
                R.drawable.ic_p_android, null);
        p.setEnabled(false);
        retitle(p, title, shortTitle);
    }

    // ------------------------------------------------------------------------------------------

    @Override
    protected void build(PreferenceScreen screen) {
        HeroPreference hero = hero(screen, R.string.exposure_lead, R.string.exposure_intro);
        Bundle w = work(FeatExposure.EXPOSURE, null);
        if (!ok(w)) {
            unreachable(screen, hero);
            return;
        }
        Bundle m = personalReport();
        List<App> apps = workApps();
        int count = seeIn(m);
        seeInStatus(hero, count);
        if (count > 0) hero.button(getString(R.string.exposure_hero_see), () -> open(new CheckPage()));

        buildScam(screen, w, m, apps);
        buildCheck(screen, m);
        buildAlert(screen, m);
        buildKeyboard(screen, w);
        buildAi(screen, w, m);
        buildDisguise(screen, w, apps);
        buildYourself(screen);
        buildPasswords(screen, w);
        buildLocalNetwork(screen, w);
        buildContacts(screen, w);
    }

    // ---- scam shield ----

    private void buildScam(PreferenceScreen screen, Bundle w, Bundle m, List<App> apps) {
        PreferenceCategory scam = section(screen, R.string.exposure_scam);
        toggle(scam, R.string.exposure_scam_switch, R.string.exposure_scam_switch_desc,
                R.string.exposure_scam_switch_desc_short, R.drawable.ic_p_privacy, w.getBoolean("scamShield"), value -> {
                    if (value) scamOn(m);
                    else confirm(getString(R.string.exposure_scam_off_title), getString(R.string.exposure_scam_off_desc),
                            getString(R.string.exposure_switch_off), () -> {
                                if (ok(work(FeatExposure.SCAM_SHIELD, args("on", false)))) {
                                    // The alarm too, but only if the shield switched it on
                                    main(FeatExposure.M_WATCH, args("on", false, "shield", true));
                                }
                                refresh();
                            });
                    return false;
                });
        Set<String> banking = set(w.getStringArray("bankingApps"));
        item(scam, getString(R.string.exposure_banking), banking.isEmpty() ? getString(R.string.exposure_banking_desc)
                : labels(apps, banking, 4), R.drawable.ic_p_apps, () ->
                pickWorkApps(getString(R.string.exposure_banking), banking, chosen -> {
                    work(FeatExposure.BANKING_APPS, args("packages", chosen.toArray(new String[0])));
                    refresh();
                }));
        if (!banking.isEmpty()) {
            item(scam, R.string.exposure_banking_freeze, R.string.exposure_banking_freeze_desc,
                    R.string.exposure_banking_freeze_desc_short, R.drawable.ic_p_freeze, () -> {
                        Bundle r = work(FeatExposure.FREEZE_BANKING, null);
                        if (ok(r)) toast(getString(R.string.exposure_banking_frozen, r.getInt("count")));
                    });
        }
        note(scam, getString(R.string.exposure_scam_note));
    }

    private void scamOn(Bundle m) {
        boolean cp = Build.VERSION.SDK_INT >= 35;
        String[] options = cp
                ? new String[]{getString(R.string.exposure_scam_opt_unknown), getString(R.string.exposure_scam_opt_alarm),
                getString(R.string.exposure_scam_opt_a11y), getString(R.string.exposure_scam_opt_protection)}
                : new String[]{getString(R.string.exposure_scam_opt_unknown), getString(R.string.exposure_scam_opt_alarm),
                getString(R.string.exposure_scam_opt_a11y)};
        boolean[] checked = cp ? new boolean[]{true, true, false, true} : new boolean[]{true, true, false};
        new AlertDialog.Builder(requireContext())
                .setCustomTitle(dialogTitle(getString(R.string.exposure_scam_on_title)))
                .setMultiChoiceItems(options, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(R.string.exposure_switch_on, (d, which) -> {
                    List<String> keep = new ArrayList<>();
                    for (Bundle b : list(m, "accessibility")) keep.add(b.getString("package"));
                    Bundle r = work(FeatExposure.SCAM_SHIELD, args("on", true, "unknownSources", checked[0],
                            "accessibility", checked[2], "contentProtection", cp && checked[3],
                            "keep", keep.toArray(new String[0])));
                    if (!ok(r)) return;
                    String[] problems = r.getStringArray("problems");
                    Runnable done = () -> {
                        refresh();
                        if (problems != null && problems.length > 0) {
                            message(getString(R.string.exposure_scam), getString(R.string.exposure_scam_partly,
                                    String.join("\n", problems)));
                        }
                    };
                    if (checked[1]) {
                        ensureNotifications(() -> {
                            main(FeatExposure.M_WATCH, args("on", true, "shield", true));
                            done.run();
                        });
                    } else {
                        done.run();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- exposure check ----

    private void buildCheck(PreferenceScreen screen, Bundle m) {
        PreferenceCategory check = section(screen, R.string.exposure_check);
        int count = seeIn(m);
        String summary = count == 0 ? getString(R.string.exposure_check_none)
                : getResources().getQuantityString(R.plurals.exposure_check_some_short, count, count);
        item(check, getString(R.string.exposure_check_open), summary, R.drawable.ic_p_search, () -> open(new CheckPage()));
    }

    // ---- spyware and remote-access alert ----

    private void buildAlert(PreferenceScreen screen, Bundle m) {
        PreferenceCategory alert = section(screen, R.string.exposure_alert);
        toggle(alert, R.string.exposure_alert_switch, R.string.exposure_alert_switch_desc,
                R.string.exposure_alert_switch_desc_short, R.drawable.ic_p_notifications, m.getBoolean("watch"), value -> {
                    if (value) {
                        ensureNotifications(() -> main(FeatExposure.M_WATCH, args("on", true)));
                    } else {
                        main(FeatExposure.M_WATCH, args("on", false));
                    }
                    return true;
                });
        long last = m.getLong("lastCheck");
        item(alert, getString(R.string.exposure_check_now), last > 0 ? getString(R.string.exposure_last_check, when(last))
                : getString(R.string.exposure_never_checked), R.drawable.ic_p_search, () -> {
            final Context app = requireContext().getApplicationContext();
            toast(getString(R.string.exposure_checking));
            // fromUi: the finds are shown here, so they count as known (other apps cannot say this)
            background(() -> mainCommand(app, FeatExposure.M_CHECK, args("alert", false, "fromUi", true)), r -> {
                if (!ok(r)) return;
                List<Bundle> fresh = list(r, "new");
                message(getString(R.string.exposure_check_now), fresh.isEmpty() ? getString(R.string.exposure_nothing_new)
                        : getString(R.string.exposure_new_found, names(requireContext(), fresh)));
                refresh();
            });
        });
        long updated = m.getLong("listUpdated");
        Preference stalker = item(alert, getString(R.string.exposure_stalker), null, R.drawable.ic_p_download,
                () -> confirm(getString(R.string.exposure_stalker), getString(R.string.exposure_stalker_confirm),
                        getString(R.string.exposure_stalker_go), this::stalkerwareCheck));
        if (updated > 0) {
            // The count needs plural forms. The short text where this language has this row's
            // short texts; the long one stays as the details.
            int size = m.getInt("listSize");
            String full = getString(R.string.exposure_stalker_updated, size, when(updated));
            if (ShortText.pickRes(requireContext(), R.string.exposure_stalker_desc_short, R.string.exposure_stalker_desc)
                    == R.string.exposure_stalker_desc_short) {
                stalker.setSummary(getResources().getQuantityString(R.plurals.exposure_stalker_updated_short,
                        size, size, when(updated)));
                details(stalker, full);
            } else {
                stalker.setSummary(full);
            }
        } else {
            shorter(stalker, R.string.exposure_stalker_desc_short, R.string.exposure_stalker_desc);
        }
        retitle(stalker, R.string.exposure_stalker, R.string.exposure_stalker_short);
        // Only of use to people with automation apps: shown while other apps may control Shelter
        if (net.typeblog.shelter.plus.Api.allowed() || m.getBoolean("events")) {
            CheckBoxPreference events = toggle(alert, R.string.exposure_events, R.string.exposure_events_desc,
                    R.string.exposure_events_desc_short, R.drawable.ic_p_link, m.getBoolean("events"), value -> {
                        if (!value) return ok(main(FeatExposure.M_EVENTS, args("on", false)));
                        confirm(getString(R.string.exposure_events), getString(R.string.exposure_events_confirm),
                                getString(R.string.exposure_switch_on), () -> {
                                    main(FeatExposure.M_EVENTS, args("on", true));
                                    refresh();
                                });
                        return false;
                    });
            retitle(events, R.string.exposure_events_short);
        }
        // To read before switching the alert on: whoever holds the phone sees the alerts too
        warning(alert, getString(R.string.exposure_alert_note));
    }

    private void stalkerwareCheck() {
        final Context app = requireContext().getApplicationContext();
        toast(getString(R.string.exposure_stalker_running));
        background(() -> mainCommand(app, FeatExposure.M_STALKERWARE, null), r -> {
            if (!ok(r)) {
                message(getString(R.string.exposure_stalker), r == null ? "" : r.getString("error", ""));
                return;
            }
            int count = r.getInt("count");
            // The names as a list in this language ("labels" is the answer's plain-comma form)
            ArrayList<Bundle> matches = r.getParcelableArrayList("matches");
            String found = r.getString("labels", "");
            if (matches != null && !matches.isEmpty()) {
                List<String> names = new ArrayList<>();
                for (Bundle b : matches) names.add(b.getString("label", b.getString("package", "")));
                found = ShortText.join(requireContext(), names);
            }
            message(getString(R.string.exposure_stalker), count == 0
                    ? getString(R.string.exposure_stalker_clean, r.getInt("listSize"))
                    : getString(R.string.exposure_stalker_found, found));
            refresh();
        });
    }

    // ---- keyboard guard ----

    private void buildKeyboard(PreferenceScreen screen, Bundle w) {
        PreferenceCategory kb = section(screen, R.string.exposure_kb);
        String pkg = w.getString("keyboard", "");
        String summary;
        if (pkg.isEmpty()) {
            summary = getString(R.string.exposure_kb_none);
        } else if (w.getBoolean("keyboardInternet")) {
            summary = getString(R.string.exposure_kb_online, w.getString("keyboardLabel", pkg));
        } else {
            summary = getString(R.string.exposure_kb_offline, w.getString("keyboardLabel", pkg));
        }
        item(kb, getString(R.string.exposure_kb_current), summary, R.drawable.ic_p_keyboard,
                () -> openWorkSettings("keyboard"));
        boolean guard = w.getBoolean("keyboardGuard");
        toggle(kb, R.string.exposure_kb_guard, R.string.exposure_kb_guard_desc, R.string.exposure_kb_guard_desc_short,
                R.drawable.ic_p_lock, guard, value -> {
            if (value) pickKeyboards();
            else {
                work(FeatExposure.KEYBOARD_GUARD, args("on", false));
                refresh();
            }
            return false;
        });
        if (guard) {
            item(kb, R.string.exposure_kb_allowed, R.string.exposure_kb_allowed_desc, R.drawable.ic_p_tune, this::pickKeyboards);
        }
        note(kb, getString(R.string.exposure_kb_note));
    }

    private void pickKeyboards() {
        Bundle k = work(FeatExposure.KEYBOARDS, null);
        if (!ok(k)) return;
        String[] pkgs = k.getStringArray("packages"), labels = k.getStringArray("labels");
        boolean[] system = k.getBooleanArray("system"), enabled = k.getBooleanArray("enabled"), net = k.getBooleanArray("internet");
        if (pkgs == null || labels == null || system == null || enabled == null || net == null) return;
        Set<String> allowed = set(k.getStringArray("allowed"));
        boolean guard = k.getBoolean("guard");
        // Only keyboards outside the system can be refused
        List<String> choice = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<String> always = new ArrayList<>();
        for (int i = 0; i < pkgs.length; i++) {
            if (system[i]) {
                always.add(labels[i]);
                continue;
            }
            choice.add(pkgs[i]);
            names.add(labels[i] + (net[i] ? " · " + getString(R.string.exposure_kb_has_internet) : ""));
        }
        boolean[] checked = new boolean[choice.size()];
        for (int i = 0; i < choice.size(); i++) {
            int at = Arrays.asList(pkgs).indexOf(choice.get(i));
            checked[i] = guard ? allowed.contains(choice.get(i)) : enabled[at];
        }
        String builtIn = always.isEmpty() ? getString(R.string.exposure_none_word) : ShortText.join(requireContext(), always);
        AlertDialog.Builder b = new AlertDialog.Builder(requireContext());
        if (choice.isEmpty()) {
            // Nothing to choose: the guard keeps future keyboards out
            b.setTitle(R.string.exposure_kb_guard).setMessage(getString(R.string.exposure_kb_no_others, builtIn));
        } else {
            b.setTitle(getString(R.string.exposure_kb_pick_title, builtIn));
            b.setMultiChoiceItems(names.toArray(new String[0]), checked, (d, which, isChecked) -> checked[which] = isChecked);
        }
        b.setPositiveButton(R.string.exposure_kb_guard_apply, (d, which) -> {
            List<String> chosen = new ArrayList<>();
            for (int i = 0; i < choice.size(); i++) if (checked[i]) chosen.add(choice.get(i));
            Bundle r = workQuiet(FeatExposure.KEYBOARD_GUARD, args("on", true, "packages", chosen.toArray(new String[0])));
            if (r == null) {
                toast(getString(R.string.work_profile_unreachable));
            } else if (!ok(r)) {
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.exposure_kb_guard)
                        .setMessage(r.getString("error", ""))
                        .setPositiveButton(R.string.exposure_kb_open_settings, (dd, ww) -> openWorkSettings("keyboard"))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            }
            refresh();
        });
        b.setNegativeButton(android.R.string.cancel, null).show();
    }

    // ---- AI and screen streaming ----

    private void aiToggle(PreferenceGroup group, Bundle w, String key, int title, int shortTitle, int summary,
                          int summaryShort, int android) {
        if (!w.getBoolean(key + "Available")) {
            unavailable(group, title, shortTitle, android);
            return;
        }
        CheckBoxPreference p = toggle(group, title, summary, summaryShort, R.drawable.ic_p_hidden,
                w.getBoolean(key + "Blocked"), value -> ok(work(FeatExposure.AI_SHIELD, args(key, value))));
        retitle(p, shortTitle);
    }

    private void buildAi(PreferenceScreen screen, Bundle w, Bundle m) {
        PreferenceCategory ai = section(screen, R.string.exposure_ai);
        aiToggle(ai, w, "assistContent", R.string.exposure_ai_assist, 0, R.string.exposure_ai_assist_desc,
                R.string.exposure_ai_assist_desc_short, 15);
        aiToggle(ai, w, "contentCapture", R.string.exposure_ai_capture, R.string.exposure_ai_capture_short,
                R.string.exposure_ai_capture_desc, R.string.exposure_ai_capture_desc_short, 10);
        aiToggle(ai, w, "contentSuggestions", R.string.exposure_ai_suggestions, 0, R.string.exposure_ai_suggestions_desc,
                R.string.exposure_ai_suggestions_desc_short, 10);
        aiToggle(ai, w, "notificationStreaming", R.string.exposure_ai_notif_stream, 0, R.string.exposure_ai_notif_stream_desc,
                R.string.exposure_ai_notif_stream_desc_short, 12);
        aiToggle(ai, w, "appStreaming", R.string.exposure_ai_app_stream, 0, R.string.exposure_ai_app_stream_desc,
                R.string.exposure_ai_app_stream_desc_short, 12);
        aiToggle(ai, w, "appFunctions", R.string.exposure_ai_functions, R.string.exposure_ai_functions_short,
                R.string.exposure_ai_functions_desc, R.string.exposure_ai_functions_desc_short, 16);
        toggle(ai, R.string.exposure_a11y_lock, R.string.exposure_a11y_lock_desc, R.string.exposure_a11y_lock_desc_short,
                R.drawable.ic_p_lock, w.getBoolean("accessibilityLock"), value -> {
                    if (!value) return ok(work(FeatExposure.A11Y_LOCK, args("on", false)));
                    List<Bundle> on = userOnes(m, "accessibility");
                    String now = on.isEmpty() ? getString(R.string.exposure_a11y_lock_none_on)
                            : getString(R.string.exposure_a11y_lock_some_on, names(requireContext(), on));
                    confirm(getString(R.string.exposure_a11y_lock), getString(R.string.exposure_a11y_lock_confirm, now),
                            getString(R.string.exposure_switch_on), () -> {
                                List<String> keep = new ArrayList<>();
                                for (Bundle b : list(m, "accessibility")) keep.add(b.getString("package"));
                                work(FeatExposure.A11Y_LOCK, args("on", true, "packages", keep.toArray(new String[0])));
                                refresh();
                            });
                    return false;
                });
        note(ai, getString(R.string.exposure_ai_note));
    }

    // ---- disguised notifications ----

    private void buildDisguise(PreferenceScreen screen, Bundle w, List<App> apps) {
        PreferenceCategory d = section(screen, R.string.exposure_disguise);
        Set<String> chosen = set(w.getStringArray("disguiseApps"));
        item(d, getString(R.string.exposure_disguise_apps), chosen.isEmpty() ? getString(R.string.exposure_disguise_apps_desc)
                : labels(apps, chosen, 4), R.drawable.ic_p_notifications, () ->
                pickWorkApps(getString(R.string.exposure_disguise_apps), chosen, picked -> {
                    work(FeatExposure.DISGUISE, args("packages", picked.toArray(new String[0])));
                    refresh();
                }));
        if (!chosen.isEmpty()) {
            if (!w.getBoolean("notificationAccess")) {
                item(d, R.string.exposure_disguise_access, R.string.exposure_disguise_access_desc,
                        R.string.exposure_disguise_access_desc_short, R.drawable.ic_p_lock,
                        () -> requestWorkAccess("notification_listener", R.string.notif_access_explain, this::refresh));
            } else if (!w.getBoolean("disguiseCanPost")) {
                Preference post = item(d, R.string.exposure_disguise_post, R.string.exposure_disguise_post_desc,
                        R.string.exposure_disguise_post_desc_short, R.drawable.ic_p_notifications,
                        () -> openWorkSettings("notifications"));
                retitle(post, R.string.exposure_disguise_post_short);
            }
        }
        note(d, getString(R.string.exposure_disguise_note));
    }

    // ---- leak check and safety plan ----

    private void buildYourself(PreferenceScreen screen) {
        PreferenceCategory you = section(screen, R.string.exposure_yourself);
        // Its own symbol under "More on this page" (the AI section has the crossed-out eye)
        you.getExtras().putInt(EXTRA_ICON, R.drawable.ic_p_check);
        item(you, R.string.exposure_leaks, R.string.exposure_leaks_desc, R.string.exposure_leaks_desc_short,
                R.drawable.ic_p_search, () -> open(new LeakPage()));
        item(you, R.string.exposure_plan, R.string.exposure_plan_desc, R.string.exposure_plan_desc_short,
                R.drawable.ic_p_support, () -> open(new PlanPage()));
    }

    // ---- passwords and passkeys ----

    private void buildPasswords(PreferenceScreen screen, Bundle w) {
        PreferenceCategory pw = section(screen, R.string.exposure_pw);
        if (w.getBoolean("autofillAvailable")) {
            CheckBoxPreference autofill = toggle(pw, R.string.exposure_pw_autofill, R.string.exposure_pw_autofill_desc,
                    R.drawable.ic_p_lock, !w.getBoolean("autofillBlocked"),
                    value -> ok(work(FeatExposure.PASSWORD_POLICY, args("autofill", value))));
            retitle(autofill, R.string.exposure_pw_autofill_short);
        } else {
            unavailable(pw, R.string.exposure_pw_autofill, R.string.exposure_pw_autofill_short, 8);
        }
        if (w.getBoolean("passkeysAvailable")) {
            String mode = w.getString("passkeyMode", "any");
            Set<String> listed = set(w.getStringArray("passkeyPackages"));
            String summary;
            if ("only".equals(mode)) {
                summary = listed.isEmpty() ? getString(R.string.exposure_pw_only_system)
                        : getString(R.string.exposure_pw_only, packageLabels(listed));
            } else if ("block".equals(mode)) {
                summary = getString(R.string.exposure_pw_blocked, packageLabels(listed));
            } else {
                summary = getString(R.string.exposure_pw_any);
            }
            item(pw, getString(R.string.exposure_pw_passkeys), summary, R.drawable.ic_p_privacy, this::choosePasskeys);
        } else {
            unavailable(pw, R.string.exposure_pw_passkeys, 14);
        }
        Preference settings = item(pw, R.string.exposure_pw_settings, R.string.exposure_pw_settings_desc,
                R.drawable.ic_p_settings, () -> openWorkSettings("autofill"));
        retitle(settings, R.string.exposure_pw_settings_short);
    }

    String packageLabels(Set<String> packages) {
        List<String> out = new ArrayList<>();
        for (String p : packages) out.add(net.typeblog.shelter.plus.Plus.label(requireContext(), p));
        return ShortText.join(requireContext(), out);
    }

    private void choosePasskeys() {
        Bundle p = work(FeatExposure.PASSWORDS, null);
        if (!ok(p)) return;
        String[] modes = {"any", "only", "block"};
        String[] labels = {getString(R.string.exposure_pw_mode_any), getString(R.string.exposure_pw_mode_only),
                getString(R.string.exposure_pw_mode_block)};
        int current = Arrays.asList(modes).indexOf(p.getString("passkeyMode", "any"));
        chooseOne(getString(R.string.exposure_pw_passkeys), labels, current, which -> {
            if (which == 0) {
                work(FeatExposure.PASSWORD_POLICY, args("mode", "any"));
                refresh();
                return;
            }
            String[] pkgs = p.getStringArray("providerPackages"), names = p.getStringArray("providerLabels");
            boolean[] system = p.getBooleanArray("providerSystem");
            if (pkgs == null || names == null || system == null || pkgs.length == 0) {
                if (which == 1) {
                    confirm(getString(R.string.exposure_pw_passkeys), getString(R.string.exposure_pw_none_installed),
                            getString(R.string.exposure_switch_on), () -> {
                                work(FeatExposure.PASSWORD_POLICY, args("mode", "only"));
                                refresh();
                            });
                } else {
                    message(getString(R.string.exposure_pw_passkeys), getString(R.string.exposure_pw_none_to_block));
                }
                return;
            }
            Set<String> listed = set(p.getStringArray("passkeyPackages"));
            boolean[] checked = new boolean[pkgs.length];
            for (int i = 0; i < pkgs.length; i++) checked[i] = listed.contains(pkgs[i]);
            new AlertDialog.Builder(requireContext())
                    .setTitle(which == 1 ? R.string.exposure_pw_pick_only : R.string.exposure_pw_pick_block)
                    .setMultiChoiceItems(names, checked, (d, i, isChecked) -> checked[i] = isChecked)
                    .setPositiveButton(android.R.string.ok, (d, i) -> {
                        List<String> chosen = new ArrayList<>();
                        for (int j = 0; j < pkgs.length; j++) if (checked[j]) chosen.add(pkgs[j]);
                        work(FeatExposure.PASSWORD_POLICY, args("mode", modes[which], "packages", chosen.toArray(new String[0])));
                        refresh();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
    }

    // ---- local network ----

    private void buildLocalNetwork(PreferenceScreen screen, Bundle w) {
        PreferenceCategory net = section(screen, R.string.exposure_ln);
        if (!w.getBoolean("localNetworkAvailable")) {
            unavailable(net, R.string.exposure_ln_switch, R.string.exposure_ln_switch_short, 17);
            return;
        }
        CheckBoxPreference p = toggle(net, R.string.exposure_ln_switch, R.string.exposure_ln_switch_desc,
                R.string.exposure_ln_switch_desc_short, R.drawable.ic_p_wifi, w.getBoolean("localNetwork"),
                value -> ok(work(FeatExposure.LOCAL_NETWORK, args("on", value))));
        retitle(p, R.string.exposure_ln_switch_short);
        if (w.getBoolean("localNetwork")) {
            // The state first, then what the switch does
            p.setSummary(TextUtils.concat(getString(R.string.exposure_ln_count, w.getInt("localNetworkDenied")),
                    " · ", p.getSummary()));
        }
    }

    // ---- work contacts ----

    private void buildContacts(PreferenceScreen screen, Bundle w) {
        PreferenceCategory c = section(screen, R.string.exposure_contacts);
        boolean perApp = w.getBoolean("contactsAppsAvailable");
        CheckBoxPreference search = toggle(c, R.string.exposure_contacts_search, R.string.exposure_contacts_search_desc,
                R.string.exposure_contacts_search_desc_short, R.drawable.ic_p_contacts,
                !w.getBoolean("contactsSearchBlocked"),
                value -> ok(main(FeatExposure.M_CONTACTS_SEARCH, args("on", value))));
        retitle(search, R.string.exposure_contacts_search_short);
        if (perApp) {
            contactsApps(c, set(w.getStringArray("contactsSearchApps")), "searchPackages",
                    R.string.exposure_contacts_search_apps, R.string.exposure_contacts_search_apps_desc,
                    R.string.exposure_contacts_search_apps_desc_short);
        }
        CheckBoxPreference callerId = toggle(c, R.string.exposure_contacts_callerid, R.string.exposure_contacts_callerid_desc,
                R.drawable.ic_p_contacts, !w.getBoolean("callerIdBlocked"), value -> setCallerIdBlocked(!value));
        retitle(callerId, R.string.exposure_contacts_callerid_short);
        if (perApp) {
            contactsApps(c, set(w.getStringArray("callerIdApps")), "callerIdPackages",
                    R.string.exposure_contacts_callerid_apps, R.string.exposure_contacts_callerid_apps_desc,
                    R.string.exposure_contacts_callerid_apps_desc_short);
        } else {
            unavailable(c, R.string.exposure_contacts_apps, 14);
        }
        toggle(c, R.string.exposure_contacts_car, R.string.exposure_contacts_car_desc, R.drawable.ic_p_contacts,
                !w.getBoolean("bluetoothContactsBlocked"), value -> ok(work(FeatExposure.BT_CONTACTS, args("on", value))));
        String cal = w.getString("calendar", "none");
        item(c, getString(R.string.exposure_calendar), getString("none".equals(cal) ? R.string.exposure_calendar_none
                : R.string.exposure_calendar_shared), R.drawable.ic_p_schedule, "none".equals(cal) ? null : this::hideCalendar);
        if (perApp) note(c, getString(R.string.exposure_contacts_apps_note));
    }

    // Keep work events out of personal calendar apps (here and on the full list)
    void hideCalendar() {
        confirm(getString(R.string.exposure_calendar), getString(R.string.exposure_calendar_hide_desc),
                getString(R.string.exposure_calendar_hide), () -> {
                    work(FeatExposure.CALENDAR_HIDE, null);
                    refresh();
                });
    }

    // One of the two lists of personal apps that may still see work contacts (Android 14+)
    private void contactsApps(PreferenceGroup group, Set<String> chosen, String key, int title, int desc, int descShort) {
        Preference p = item(group, getString(title), chosen.isEmpty() ? null
                        : getString(R.string.exposure_contacts_apps_some, packageLabels(chosen)), R.drawable.ic_p_apps,
                () -> pickPersonalApps(getString(title), chosen, picked -> {
                    work(FeatExposure.CONTACTS_APPS, args(key, picked.toArray(new String[0])));
                    refresh();
                }));
        if (chosen.isEmpty()) shorter(p, descShort, desc);
        else details(p, desc);
    }

    // Apps of this (personal) side that have an icon, the phone and messages apps first: they are
    // the ones that look up who is calling or writing
    private void pickPersonalApps(CharSequence title, Set<String> preselected, SetAction done) {
        Context context = requireContext();
        PackageManager pm = context.getPackageManager();
        Map<String, String> names = new HashMap<>();
        try {
            for (ResolveInfo ri : pm.queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                String p = ri.activityInfo.packageName;
                if (!p.equals(context.getPackageName()) && !names.containsKey(p)) {
                    names.put(p, net.typeblog.shelter.plus.Plus.label(context, p));
                }
            }
        } catch (RuntimeException e) {
            // Only the ones chosen before
        }
        for (String p : preselected) if (!names.containsKey(p)) names.put(p, net.typeblog.shelter.plus.Plus.label(context, p));
        String dialer = null, sms = null;
        try {
            dialer = context.getSystemService(TelecomManager.class).getDefaultDialerPackage();
        } catch (RuntimeException e) {
            // None known
        }
        try {
            sms = Telephony.Sms.getDefaultSmsPackage(context);
        } catch (RuntimeException e) {
            // None known
        }
        final String phoneApp = dialer, smsApp = sms;
        List<String> pkgs = new ArrayList<>(names.keySet());
        pkgs.sort((a, b) -> {
            int ra = a.equals(phoneApp) ? 0 : a.equals(smsApp) ? 1 : 2;
            int rb = b.equals(phoneApp) ? 0 : b.equals(smsApp) ? 1 : 2;
            return ra != rb ? ra - rb : names.get(a).compareToIgnoreCase(names.get(b));
        });
        if (pkgs.isEmpty()) {
            message(title, getString(R.string.exposure_no_personal_apps));
            return;
        }
        String[] labels = new String[pkgs.size()];
        boolean[] checked = new boolean[pkgs.size()];
        for (int i = 0; i < pkgs.size(); i++) {
            String p = pkgs.get(i);
            labels[i] = names.get(p) + (p.equals(phoneApp) ? " · " + getString(R.string.exposure_phone_app)
                    : p.equals(smsApp) ? " · " + getString(R.string.exposure_sms_app) : "");
            checked[i] = preselected.contains(p);
        }
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    Set<String> chosen = new HashSet<>();
                    for (int i = 0; i < pkgs.size(); i++) if (checked[i]) chosen.add(pkgs.get(i));
                    done.done(chosen);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ==========================================================================================
    // Who can see in: the full list, with a way out for each
    // ==========================================================================================
    public static class CheckPage extends ExposurePage {
        @Override
        protected int getTitle() {
            return R.string.exposure_check_open;
        }

        @Override
        protected int pageIcon() {
            return R.drawable.ic_p_search;
        }

        // Two short sections, both on screen: nothing folds
        @Override
        protected int[] openSections() {
            return null;
        }

        // The names of the apps behind a door. online: the package of the keyboard in use when it
        // can reach the internet (said after its name), or null
        private String doorNames(List<Bundle> doors, String online) {
            List<String> n = new ArrayList<>();
            for (Bundle b : doors) {
                String label = b.getString("label", b.getString("package", ""));
                if (online != null && online.equals(b.getString("package"))) {
                    label = getString(R.string.exposure_kb_online, label);
                }
                n.add(label);
            }
            return ShortText.join(requireContext(), n);
        }

        private void doors(PreferenceGroup group, Bundle m, String key, int title, int what, int icon, Intent settings) {
            List<Bundle> all = list(m, key);
            List<Bundle> users = userOnes(m, key);
            List<String> lines = new ArrayList<>();
            for (Bundle b : all) {
                String line = b.getString("label", b.getString("package"));
                if (b.getBoolean("system")) line += " · " + getString(R.string.exposure_door_system);
                if (!b.getBoolean("visible")) line += " · " + getString(R.string.exposure_door_invisible);
                else if (b.getBoolean("suspicious")) line += " · " + getString(R.string.exposure_door_no_icon);
                if (b.getString("note") != null) line += " · " + b.getString("note");
                lines.add(line);
            }
            // The keyboards: the one in use says whether it can reach the internet
            String online = "keyboards".equals(key) && m.getBoolean("keyboardInternet")
                    && !m.getString("keyboard", "").isEmpty() ? m.getString("keyboard") : null;
            String summary = all.isEmpty() ? getString(R.string.exposure_door_none)
                    : users.isEmpty() ? getString(R.string.exposure_door_only_system, doorNames(all, online))
                    : doorNames(users, online);
            // What this door lets through: on a long press and behind the section's (i) too
            Preference door = item(group, getString(title), summary, icon, () -> {
                AlertDialog.Builder b = new AlertDialog.Builder(requireContext())
                        .setTitle(title)
                        .setMessage(getString(what) + "\n\n" + (lines.isEmpty() ? getString(R.string.exposure_door_none)
                                : "• " + String.join("\n• ", lines)))
                        .setNegativeButton(R.string.exposure_close, null);
                if (settings != null) b.setPositiveButton(R.string.exposure_open_settings, (d, w) -> openSettings(settings));
                b.show();
            });
            details(door, what);
        }

        @Override
        protected void build(PreferenceScreen screen) {
            HeroPreference hero = hero(screen, R.string.exposure_check_lead, R.string.exposure_check_intro);
            Bundle w = work(FeatExposure.EXPOSURE, null);
            if (!ok(w)) {
                unreachable(screen, hero);
                return;
            }
            Bundle m = personalReport();
            seeInStatus(hero, seeIn(m));

            PreferenceCategory here = section(screen, R.string.exposure_check_personal);
            doors(here, m, "accessibility", R.string.exposure_door_a11y, R.string.exposure_door_a11y_what,
                    R.drawable.ic_p_hidden, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            doors(here, m, "listeners", R.string.exposure_door_listeners, w.getBoolean("listenersAll")
                            ? R.string.exposure_door_listeners_what_open : R.string.exposure_door_listeners_what_closed,
                    R.drawable.ic_p_notifications, new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            if (w.getBoolean("listenersAll") && !userOnes(m, "listeners").isEmpty()) {
                Preference fix = item(here, R.string.exposure_fix_listeners, R.string.exposure_fix_listeners_desc,
                        R.string.exposure_fix_listeners_desc_short, R.drawable.ic_p_lock, () -> {
                            if (setPolicy(ProfilePolicies.BLOCK_NOTIFICATION_LISTENERS, true)) refresh();
                        });
                retitle(fix, R.string.exposure_fix_listeners_short);
            }
            doors(here, m, "admins", R.string.exposure_door_admins, R.string.exposure_door_admins_what,
                    R.drawable.ic_p_work, new Intent(Settings.ACTION_SECURITY_SETTINGS));
            doors(here, m, "keyboards", R.string.exposure_door_keyboards, R.string.exposure_door_keyboards_what,
                    R.drawable.ic_p_keyboard, new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
            for (Bundle b : list(m, "remote")) {
                String pkg = b.getString("package");
                Preference remote = item(here, getString(R.string.exposure_door_remote_app, b.getString("label", pkg)),
                        null, R.drawable.ic_p_android,
                        () -> openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg))));
                shorter(remote, R.string.exposure_door_remote_desc_short, R.string.exposure_door_remote_desc);
            }
            for (Bundle b : list(m, "stalkerware")) {
                String pkg = b.getString("package");
                item(here, getString(R.string.exposure_door_stalker_app, b.getString("label", pkg)),
                        b.getString("note", ""), R.drawable.ic_p_android,
                        () -> new AlertDialog.Builder(requireContext())
                                .setTitle(getString(R.string.exposure_door_stalker_app, b.getString("label", pkg)))
                                .setMessage(R.string.exposure_stalker_advice)
                                .setPositiveButton(R.string.exposure_open_app_info, (d, ww) -> openSettings(
                                        new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg))))
                                .setNegativeButton(R.string.exposure_close, null)
                                .show());
            }
            // The personal keyboard in use is named under "Personal keyboards" (doors())

            // What the work profile lets through: each row goes where it is changed, as on the
            // main page (widgets and connected apps are set per app, so they only say how it is)
            PreferenceCategory work = section(screen, R.string.exposure_check_work);
            CheckBoxPreference block = toggle(work, R.string.exposure_screen_block, R.string.exposure_screen_block_desc,
                    R.drawable.ic_p_hidden, w.getBoolean("screenCaptureBlocked"),
                    value -> setPolicy(ProfilePolicies.BLOCK_SCREENSHOTS, value));
            retitle(block, R.string.exposure_screen_block_short);
            String wkb = w.getString("keyboard", "");
            item(work, getString(R.string.exposure_kb_current), wkb.isEmpty() ? getString(R.string.exposure_kb_none)
                    : getString(w.getBoolean("keyboardInternet") ? R.string.exposure_kb_online : R.string.exposure_kb_offline,
                    w.getString("keyboardLabel", wkb)), R.drawable.ic_p_keyboard, () -> openWorkSettings("keyboard"));
            String[] widgets = w.getStringArray("widgets");
            Preference widgetRow = item(work, getString(R.string.exposure_widgets), widgets == null || widgets.length == 0
                    ? getString(R.string.exposure_door_none) : getString(R.string.exposure_widgets_some,
                    packageLabelsOf(widgets)), R.drawable.ic_p_widgets, null);
            retitle(widgetRow, R.string.exposure_widgets, R.string.exposure_widgets_short);
            String cal = w.getString("calendar", "none");
            item(work, getString(R.string.exposure_calendar), getString("none".equals(cal) ? R.string.exposure_calendar_none
                    : R.string.exposure_calendar_shared), R.drawable.ic_p_schedule, "none".equals(cal) ? null : this::hideCalendar);
            String search = w.getString("contactsSearch", "all");
            String callerId = w.getString("callerId", w.getBoolean("callerIdBlocked") ? "none" : "all");
            Preference contacts = item(work, getString(R.string.exposure_contacts), null, R.drawable.ic_p_contacts,
                    () -> openSection(new ExposurePage(), R.string.exposure_contacts));
            shorter(contacts, R.string.exposure_contacts_state_short, R.string.exposure_contacts_state,
                    getString("none".equals(search) ? R.string.exposure_no : "some".equals(search)
                            ? R.string.exposure_some : R.string.exposure_yes),
                    getString("none".equals(callerId) ? R.string.exposure_no : "some".equals(callerId)
                            ? R.string.exposure_some : R.string.exposure_yes),
                    getString(w.getBoolean("bluetoothContactsBlocked") ? R.string.exposure_no : R.string.exposure_yes));
            if (w.containsKey("connectedApps")) {
                String[] connected = w.getStringArray("connectedApps");
                item(work, getString(R.string.exposure_connected), connected == null || connected.length == 0
                        ? getString(R.string.exposure_connected_none) : packageLabelsOf(connected),
                        R.drawable.ic_p_link, null);
            }
            item(work, getString(R.string.exposure_a11y_lock), getString(w.getBoolean("accessibilityLock")
                    ? R.string.exposure_on : R.string.exposure_off), R.drawable.ic_p_lock,
                    () -> openSection(new ExposurePage(), R.string.exposure_ai));
            note(work, getString(R.string.exposure_check_note));
        }

        private String packageLabelsOf(String[] packages) {
            return packageLabels(new HashSet<>(Arrays.asList(packages)));
        }
    }

    // ==========================================================================================
    // Leak check: where Shelter or the profile gives itself away
    // ==========================================================================================
    public static class LeakPage extends ExposurePage {
        // Places that give it away, counted while the rows are built (for the hero)
        private int mLeaks = 0;

        @Override
        protected int getTitle() {
            return R.string.exposure_leaks;
        }

        @Override
        protected int pageIcon() {
            return R.drawable.ic_p_hidden;
        }

        // The three checks on screen; what Android always shows is listed under "More on this page"
        @Override
        protected int[] openSections() {
            return new int[]{R.string.exposure_leaks_screen, R.string.exposure_leaks_notifications,
                    R.string.exposure_leaks_shared};
        }

        // The longer text of a place that gives it away, where this language has a shorter one
        private String longer(int shortRes, int longRes) {
            return ShortText.pickRes(requireContext(), shortRes, longRes) == longRes ? null : getString(longRes);
        }

        private String shortOr(int shortRes, int longRes) {
            return ShortText.pick(requireContext(), shortRes, longRes).toString();
        }

        // A row that says whether this place is fine (in words and with a mark), and fixes it when
        // tapped. leakDetails: the full text of a place that gives it away (null: none).
        private Preference row(PreferenceGroup group, int title, boolean fine, String fineText, String leakText,
                               String leakDetails, int icon, Runnable fix) {
            String status = getString(fine ? R.string.exposure_fine : R.string.exposure_gives_away);
            Preference p = item(group, getString(title), status + " · " + (fine ? fineText : leakText), icon,
                    fine ? null : fix);
            p.getExtras().putInt(EXTRA_TITLE_RES, title);
            mark(p, fine ? MARK_OK : MARK_WARN);
            if (!fine) {
                mLeaks++;
                if (leakDetails != null) details(p, leakDetails);
            }
            return p;
        }

        @Override
        protected void build(PreferenceScreen screen) {
            mLeaks = 0;
            HeroPreference hero = hero(screen, R.string.exposure_leaks_lead, R.string.exposure_leaks_intro);
            Bundle w = work(FeatExposure.EXPOSURE, null);
            if (!ok(w)) {
                unreachable(screen, hero);
                return;
            }
            Bundle m = main(FeatExposure.M_LEAKS, null);

            PreferenceCategory phone = section(screen, R.string.exposure_leaks_screen);
            row(phone, R.string.exposure_leak_icon, m.getBoolean("disguised"), getString(R.string.exposure_leak_icon_ok),
                    shortOr(R.string.exposure_leak_icon_bad_short, R.string.exposure_leak_icon_bad),
                    longer(R.string.exposure_leak_icon_bad_short, R.string.exposure_leak_icon_bad),
                    R.drawable.ic_p_calculator, () -> open(new LookPage()));
            row(phone, R.string.exposure_leak_lock, m.getBoolean("shelterLocked"), getString(R.string.exposure_leak_lock_ok),
                    shortOr(R.string.exposure_leak_lock_bad_short, R.string.exposure_leak_lock_bad),
                    longer(R.string.exposure_leak_lock_bad_short, R.string.exposure_leak_lock_bad), R.drawable.ic_p_lock,
                    () -> open(new WorkSettingsFragments.SecurityFragment()));
            int widgets = m.getInt("widgets");
            row(phone, R.string.exposure_leak_widgets, widgets == 0, getString(R.string.exposure_leak_widgets_ok),
                    getResources().getQuantityString(R.plurals.exposure_leak_widgets_bad, Math.max(widgets, 1), widgets),
                    getString(R.string.exposure_leak_widgets_fix), R.drawable.ic_p_widgets,
                    () -> message(getString(R.string.exposure_leak_widgets), getString(R.string.exposure_leak_widgets_fix)));
            int shortcuts = m.getInt("shortcuts");
            row(phone, R.string.exposure_leak_shortcuts, shortcuts == 0, getString(R.string.exposure_leak_shortcuts_ok),
                    getResources().getQuantityString(R.plurals.exposure_leak_shortcuts_bad, Math.max(shortcuts, 1), shortcuts),
                    getString(R.string.exposure_leak_shortcuts_fix), R.drawable.ic_p_home,
                    () -> message(getString(R.string.exposure_leak_shortcuts), getString(R.string.exposure_leak_shortcuts_fix)));
            int visible = w.getInt("visibleApps");
            // The apps this row counts: "Freeze all" freezes exactly these, so the row clears
            final String[] visiblePackages = w.getStringArray("visiblePackages");
            int shownApps = Math.max(visible, 1);
            row(phone, R.string.exposure_leak_apps, visible == 0,
                    shortOr(R.string.exposure_leak_apps_ok_short, R.string.exposure_leak_apps_ok),
                    getResources().getQuantityString(R.plurals.exposure_leak_apps_bad_short, shownApps, visible),
                    getResources().getQuantityString(R.plurals.exposure_leak_apps_bad, shownApps, visible),
                    R.drawable.ic_p_freeze, () -> confirm(getString(R.string.exposure_leak_apps),
                            getString(R.string.exposure_leak_apps_fix), getString(R.string.exposure_freeze_all), () -> {
                                if (visiblePackages != null) {
                                    work(ServiceCommands.SET_FROZEN, args("packages", visiblePackages, "frozen", true));
                                } else {
                                    work(ServiceCommands.FREEZE_SCOPE, args("all", true, "frozen", true));
                                }
                                refresh();
                            }));

            PreferenceCategory notes = section(screen, R.string.exposure_leaks_notifications);
            Preference lockscreen = row(notes, R.string.exposure_leak_lockscreen, w.getBoolean("lockscreenHidden"),
                    getString(R.string.exposure_leak_lockscreen_ok),
                    shortOr(R.string.exposure_leak_lockscreen_bad_short, R.string.exposure_leak_lockscreen_bad),
                    longer(R.string.exposure_leak_lockscreen_bad_short, R.string.exposure_leak_lockscreen_bad),
                    R.drawable.ic_p_notifications, () -> {
                        if (setPolicy(ProfilePolicies.HIDE_LOCKSCREEN_NOTIFICATIONS, true)) refresh();
                    });
            retitle(lockscreen, R.string.exposure_leak_lockscreen_short);
            row(notes, R.string.exposure_leak_relay, !w.getBoolean("relay"), getString(R.string.exposure_leak_relay_ok),
                    shortOr(R.string.exposure_leak_relay_bad_short, R.string.exposure_leak_relay_bad),
                    longer(R.string.exposure_leak_relay_bad_short, R.string.exposure_leak_relay_bad), R.drawable.ic_p_watch, () -> {
                        if (succeeded(work(PlusCommands.N_SET, args("key", "relay", "value", false)))) refresh();
                    });
            row(notes, R.string.exposure_leak_own, !m.getBoolean("notifications"), getString(R.string.exposure_leak_own_off),
                    shortOr(R.string.exposure_leak_own_on_short, R.string.exposure_leak_own_on),
                    longer(R.string.exposure_leak_own_on_short, R.string.exposure_leak_own_on), R.drawable.ic_p_notifications, () -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().getPackageName()));
                        } else {
                            openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:" + requireContext().getPackageName())));
                        }
                    });

            PreferenceCategory shared = section(screen, R.string.exposure_leaks_shared);
            row(shared, R.string.exposure_leak_screenshots, !m.getBoolean("screenshotSync"),
                    getString(R.string.exposure_leak_screenshots_ok),
                    shortOr(R.string.exposure_leak_screenshots_bad_short, R.string.exposure_leak_screenshots_bad),
                    longer(R.string.exposure_leak_screenshots_bad_short, R.string.exposure_leak_screenshots_bad),
                    R.drawable.ic_p_files, () -> {
                        toast(getString(R.string.exposure_leak_screenshots_fix, getString(R.string.settings_screenshot_sync)));
                        open(new SettingsFragment());
                    });
            row(shared, R.string.exposure_calendar, "none".equals(w.getString("calendar", "none")),
                    getString(R.string.exposure_calendar_none), getString(R.string.exposure_calendar_shared), null,
                    R.drawable.ic_p_schedule, () -> {
                        if (ok(work(FeatExposure.CALENDAR_HIDE, null))) refresh();
                    });
            // Blocked, except for the personal apps picked on the main page (Android 14+)
            Set<String> callerIdApps = set(w.getStringArray("callerIdApps"));
            row(shared, R.string.exposure_leak_callerid, w.getBoolean("callerIdBlocked"),
                    callerIdApps.isEmpty() ? getString(R.string.exposure_leak_callerid_ok)
                            : getString(R.string.exposure_leak_callerid_some, packageLabels(callerIdApps)),
                    shortOr(R.string.exposure_leak_callerid_bad_short, R.string.exposure_leak_callerid_bad),
                    longer(R.string.exposure_leak_callerid_bad_short, R.string.exposure_leak_callerid_bad),
                    R.drawable.ic_p_contacts, () -> {
                        if (setCallerIdBlocked(true)) refresh();
                    });
            Set<String> searchApps = set(w.getStringArray("contactsSearchApps"));
            row(shared, R.string.exposure_leak_search, w.getBoolean("contactsSearchBlocked"),
                    searchApps.isEmpty() ? getString(R.string.exposure_leak_search_ok)
                            : getString(R.string.exposure_leak_search_some, packageLabels(searchApps)),
                    shortOr(R.string.exposure_leak_search_bad_short, R.string.exposure_leak_search_bad),
                    longer(R.string.exposure_leak_search_bad_short, R.string.exposure_leak_search_bad),
                    R.drawable.ic_p_contacts, () -> {
                        if (ok(main(FeatExposure.M_CONTACTS_SEARCH, args("on", false)))) {
                            toast(getString(R.string.exposure_leak_search_done));
                        }
                    });

            // A row, not only an explanation behind the (i): a section with nothing but a note
            // would be empty, and folded pages leave empty sections out
            PreferenceCategory cannot = section(screen, R.string.exposure_leaks_cannot);
            Preference cannotRow = item(cannot, R.string.exposure_leaks_cannot_row, R.string.exposure_leaks_cannot_row_desc,
                    R.drawable.ic_p_work, () -> longMessage(getString(R.string.exposure_leaks_cannot),
                            getString(R.string.exposure_leaks_cannot_desc)));
            details(cannotRow, R.string.exposure_leaks_cannot_desc);

            hero.status(mLeaks > 0 ? getResources().getQuantityString(R.plurals.exposure_leaks_status_n, mLeaks, mLeaks)
                    : getString(R.string.exposure_leaks_status_none), mLeaks > 0 ? HeroPreference.TONE_WARN
                    : HeroPreference.TONE_GOOD);
        }
    }

    // ==========================================================================================
    // Safety plan for survivors: a guided checklist
    // ==========================================================================================
    public static class PlanPage extends ExposurePage {
        static final String SUPPORT_URL = "https://techsafety.org/resources-survivors/technology-safety-plan";

        // Steps done and all steps, counted while the rows are built (for the hero)
        private int mDone = 0, mSteps = 0;

        @Override
        protected int getTitle() {
            return R.string.exposure_plan;
        }

        @Override
        protected int pageIcon() {
            return R.drawable.ic_p_support;
        }

        // A checklist: every step stays on screen
        @Override
        protected int[] openSections() {
            return null;
        }

        // A step's row: its state in words and with a mark, then why it matters
        private Preference row(PreferenceGroup group, int title, boolean done, CharSequence why, int icon, Runnable action) {
            mSteps++;
            if (done) mDone++;
            Preference p = item(group, getString(title), TextUtils.concat(getString(done
                    ? R.string.exposure_plan_done : R.string.exposure_plan_todo), " · ", why), icon, action);
            p.getExtras().putInt(EXTRA_TITLE_RES, title);
            return mark(p, done ? MARK_OK : MARK_OFF);
        }

        // A step Shelter can check by itself
        private void auto(PreferenceGroup group, int title, int why, boolean done, Runnable fix) {
            row(group, title, done, getString(why), done ? R.drawable.ic_p_trophy : R.drawable.ic_p_lock, done ? null : fix);
        }

        // A step only the user can tick off
        private void manual(PreferenceGroup group, Set<String> done, String step, int title, int why, int how,
                            int extraButton, Runnable extra) {
            boolean isDone = done.contains(step);
            row(group, title, isDone, getString(why), isDone ? R.drawable.ic_p_trophy : R.drawable.ic_p_list, () -> {
                AlertDialog.Builder b = new AlertDialog.Builder(requireContext())
                        .setTitle(title)
                        .setMessage(how)
                        .setPositiveButton(isDone ? R.string.exposure_plan_mark_todo : R.string.exposure_plan_mark_done,
                                (d, w) -> {
                                    main(FeatExposure.M_PLAN_STEP, args("step", step, "done", !isDone));
                                    refresh();
                                })
                        .setNegativeButton(R.string.exposure_close, null);
                if (extra != null) b.setNeutralButton(extraButton, (d, w) -> extra.run());
                b.show();
            });
        }

        @Override
        protected void build(PreferenceScreen screen) {
            mDone = 0;
            mSteps = 0;
            HeroPreference hero = hero(screen, R.string.exposure_plan_lead, R.string.exposure_plan_intro);
            // To read before changing anything: right under the hero
            warning(screen, getString(R.string.exposure_plan_caution));
            Bundle w = work(FeatExposure.EXPOSURE, null);
            if (!ok(w)) {
                unreachable(screen, hero);
                return;
            }
            Bundle m = main(FeatExposure.M_PLAN, null);
            Set<String> done = set(m.getStringArray("done"));

            PreferenceCategory lock = section(screen, R.string.exposure_plan_lock);
            auto(lock, R.string.exposure_plan_own_lock, R.string.exposure_plan_own_lock_why,
                    w.containsKey("unifiedLock") && !w.getBoolean("unifiedLock"), () -> openWorkSettings("lock"));
            auto(lock, R.string.exposure_plan_lockscreen, R.string.exposure_plan_lockscreen_why, w.getBoolean("lockscreenHidden"),
                    () -> {
                        if (setPolicy(ProfilePolicies.HIDE_LOCKSCREEN_NOTIFICATIONS, true)) refresh();
                    });
            auto(lock, R.string.exposure_plan_listeners, R.string.exposure_plan_listeners_why, w.getBoolean("listenersBlocked"),
                    () -> {
                        if (setPolicy(ProfilePolicies.BLOCK_NOTIFICATION_LISTENERS, true)) refresh();
                    });
            manual(lock, done, "hide", R.string.exposure_plan_hide, R.string.exposure_plan_hide_why,
                    R.string.exposure_plan_hide_how, R.string.exposure_plan_hide_open, () -> open(new LookPage()));

            PreferenceCategory watch = section(screen, R.string.exposure_plan_watch);
            int watching = m.getInt("watching");
            row(watch, R.string.exposure_plan_spyware, watching == 0, watching == 0 ? getString(R.string.exposure_plan_spyware_ok)
                            : getResources().getQuantityString(R.plurals.exposure_plan_spyware_some, watching, watching),
                    watching == 0 ? R.drawable.ic_p_trophy : R.drawable.ic_p_search, () -> open(new CheckPage()));
            manual(watch, done, "location", R.string.exposure_plan_location, R.string.exposure_plan_location_why,
                    R.string.exposure_plan_location_how, R.string.exposure_open_settings,
                    () -> openSettings(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)));

            PreferenceCategory accounts = section(screen, R.string.exposure_plan_accounts_title);
            manual(accounts, done, "accounts", R.string.exposure_plan_accounts, R.string.exposure_plan_accounts_why,
                    R.string.exposure_plan_accounts_how, 0, null);
            manual(accounts, done, "cloud", R.string.exposure_plan_cloud, R.string.exposure_plan_cloud_why,
                    R.string.exposure_plan_cloud_how, 0, null);

            PreferenceCategory help = section(screen, R.string.exposure_plan_help);
            manual(help, done, "support", R.string.exposure_plan_support, R.string.exposure_plan_support_why,
                    R.string.exposure_plan_support_how, R.string.exposure_plan_support_open, () -> {
                        try {
                            expectReturn();
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(SUPPORT_URL)));
                        } catch (RuntimeException e) {
                            message(getString(R.string.exposure_plan_support), SUPPORT_URL);
                        }
                    });
            note(help, getString(R.string.exposure_plan_support_note, SUPPORT_URL));

            hero.status(getString(R.string.plus_step_left, mDone, mSteps),
                    mDone == mSteps ? HeroPreference.TONE_GOOD : HeroPreference.TONE_NORMAL).progress(mDone, mSteps);
        }
    }
}
