package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatLock;
import net.typeblog.shelter.plus.Features;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.ShizukuHelper;

import java.util.ArrayList;
import java.util.List;

// "Lock and pause": locking and unlocking the profile (FeatLock). Every change goes through the
// group's commands, the same ones automation apps use (docs/automation/lock.md).
public class LockPlusPage extends PlusPage {
    private static final int[] IDLE_CHOICES = {0, 1, 2, 5, 10, 15, 30, 60};
    private static final int[] LEAVE_CHOICES = {-1, 0, 1, 5, 15};
    private static final int[] PIN_HOURS = {0, 1, 4, 12, 24, 48};
    private static final String[] COMPLEXITY = {"none", "low", "medium", "high"};
    // The full name of each strength, and its tile in the choice
    private static final int[] COMPLEXITY_LONG = {R.string.lockplus_strength_none, R.string.lockplus_strength_low,
            R.string.lockplus_strength_medium, R.string.lockplus_strength_high};
    private static final int[] COMPLEXITY_TILE = {R.string.lockplus_strength_none_tile, R.string.lockplus_strength_low_tile,
            R.string.lockplus_strength_medium_tile, R.string.lockplus_strength_high_tile};

    // What the last build() found: which sections stay open, and the states in "More on this page"
    private Bundle mStatus = null;
    private Bundle mPause = null;

    // Back from Android's own screens (setting a work PIN, the work lock settings): show what
    // changed there. The page said "Same lock as the phone" until it was opened again.
    private boolean mAway = false;

    @Override
    public void onPause() {
        super.onPause();
        mAway = true;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mAway) {
            mAway = false;
            refresh();
        }
    }

    @Override
    protected int getTitle() {
        return R.string.hub_lockplus;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_lock;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_lock;
    }

    // The work lock and auto-lock are what people come for. Also open: the recovery code while
    // there is none (a set-up step), and the risky states while they are on (deep lock on
    // leaving, a daily pause), so they are never folded away.
    @Override
    protected int[] openSections() {
        Bundle s = mStatus, p = mPause;
        List<Integer> open = new ArrayList<>();
        open.add(R.string.lockplus_section_lock);
        open.add(R.string.lockplus_section_auto);
        boolean recovery = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1;
        if (s != null && recovery && !s.getBoolean("recoverySet")) open.add(R.string.lockplus_section_recovery);
        if (s != null && s.getBoolean("leaveCold")) open.add(R.string.lockplus_section_cold);
        if (p != null && p.getInt("pauseAt", -1) >= 0) open.add(R.string.lockplus_section_pause);
        return ids(open);
    }

    private static int[] ids(List<Integer> list) {
        int[] ids = new int[list.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = list.get(i);
        return ids;
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        Bundle s = mStatus;
        if (s == null) return null;
        if (section == R.string.lockplus_section_cold) {
            // Otherwise On or Off, as "Deep lock when I leave" is
            return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ? getString(R.string.plus_needs_android, "8") : null;
        }
        if (section == R.string.lockplus_section_strong) {
            int n = 1, k = s.getBoolean("biometrics") ? 0 : 1;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                n++;
                if (!"none".equals(s.getString("complexity", "none"))) k++;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                n++;
                if (s.getInt("pinHours") > 0) k++;
            }
            return k == 0 ? getString(R.string.plus_off) : getString(R.string.plus_n_of_m_on, k, n);
        }
        if (section == R.string.lockplus_section_pause) {
            Bundle p = mPause;
            if (p == null) return null;
            if (!p.getBoolean("shizuku")) return getString(R.string.lockplus_shizuku_off);
            if (!p.getBoolean("shizukuAllowed")) return getString(R.string.lockplus_shizuku_allow);
            int pauseAt = p.getInt("pauseAt", -1), resumeAt = p.getInt("resumeAt", -1);
            if (pauseAt >= 0) return getString(R.string.lockplus_pause_status_at, timeOfDay(pauseAt));
            if (resumeAt >= 0) return getString(R.string.lockplus_pause_status_resume, timeOfDay(resumeAt));
            return getString(R.string.lockplus_pause_status_none);
        }
        if (section == R.string.lockplus_section_recovery) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return getString(R.string.plus_needs_android, "8.1");
            if (!s.getBoolean("recoverySet")) return getString(R.string.lockplus_rec_status_none);
            return getString(s.getBoolean("recoveryActive") ? R.string.plus_on : R.string.lockplus_rec_status_waiting);
        }
        return null;
    }

    @Override
    protected Cmd[] commands() {
        return new Cmd[]{
                new Cmd(FeatLock.LOCK_NOW, R.string.lockplus_lock_now),
                new Cmd(FeatLock.M_OPEN, R.string.lockplus_rec_open),
                new Cmd(FeatLock.IDLE, R.string.lockplus_idle),
                new Cmd(FeatLock.ON_LEAVE, R.string.lockplus_leave),
                new Cmd(FeatLock.STRONG, R.string.lockplus_cmd_strong)};
    }

    @Override
    protected void build(PreferenceScreen screen) {
        Bundle s = work(FeatLock.STATUS, null);
        if (s == null || !s.getBoolean("ok")) {
            mStatus = null;
            mPause = null;
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        // Needed to pause the work profile, and to resume it while it is off
        FeatLock.rememberWorkUser(s.getInt("userId", -1));
        FeatLock.clearPausedNotice(requireContext());
        mStatus = s;
        boolean ready = s.getBoolean("ready");

        buildHero(screen, s, ready);
        buildNeeds(screen, s, ready);
        buildLock(screen, s, ready);
        buildAuto(screen, s, ready);
        buildCold(screen, s, ready);
        buildStrong(screen, s, ready);
        buildPause(screen);
        buildRecovery(screen, s, ready);
        buildFingerprint(screen);
        buildAdmin(screen, s);
    }

    private static boolean ok(Bundle r) {
        return r != null && r.getBoolean("ok");
    }

    // ---- the top of the page ----

    private void buildHero(PreferenceScreen screen, Bundle s, boolean ready) {
        HeroPreference hero = hero(screen, R.string.lockplus_lead, R.string.lockplus_intro);
        if (ready) {
            int idle = s.getInt("idleMinutes"), leave = s.getInt("leaveMinutes");
            String status = leave >= 0 ? getString(R.string.lockplus_status_own_leave)
                    : idle > 0 ? getString(R.string.lockplus_status_own, minutes(idle))
                    : getString(R.string.lockplus_status_own_only);
            hero.status(status, HeroPreference.TONE_GOOD)
                    .button(getString(R.string.lockplus_hero_lock), () -> ifReady(s, this::lockNow));
            return;
        }
        boolean known = s.getBoolean("separateKnown");
        int status = !known ? R.string.lockplus_status_unknown
                : s.getBoolean("separate") ? R.string.lockplus_status_none : R.string.lockplus_status_shared;
        hero.status(getString(status), known ? HeroPreference.TONE_WARN : HeroPreference.TONE_NORMAL)
                .button(getString(R.string.lockplus_hero_set), () -> openWorkSettings("lock"));
    }

    // What is missing for this page to work: usage access for "when I leave". A missing work
    // lock is said by the card at the top (its button sets one); why it is needed is in its
    // Learn more (as a statement: the dialog's text ends with a question that has no buttons
    // there; a language without the new text still shows the dialog's).
    private void buildNeeds(PreferenceScreen screen, Bundle s, boolean ready) {
        if (!ready && s.getBoolean("separateKnown")) {
            note(screen, ShortText.pick(requireContext(), R.string.lockplus_need_own_why, R.string.lockplus_need_own_text));
        }
        if (s.getInt("leaveMinutes") >= 0 && !s.getBoolean("usageAccess")) {
            Preference need = needs(screen, R.string.plus_needs_usage_title, R.string.plus_needs_usage_why,
                    () -> requestWorkAccess("usage", R.string.access_usage_close, this::refresh));
            details(need, R.string.lockplus_leave_access_desc);
            // The search still finds it by its old title
            need.getExtras().putCharSequence(EXTRA_SEARCH_TITLE, getText(R.string.lockplus_leave_access));
        }
    }

    // ---- the work lock itself ----

    private void buildLock(PreferenceScreen screen, Bundle s, boolean ready) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_lock);
        int title, summary, summaryShort;
        if (ready) {
            title = R.string.lockplus_state_own;
            summary = R.string.lockplus_state_own_desc;
            summaryShort = R.string.lockplus_state_own_desc_short;
        } else if (!s.getBoolean("separateKnown")) {
            title = R.string.lockplus_state_unknown;
            summary = R.string.lockplus_state_unknown_desc;
            summaryShort = R.string.lockplus_state_unknown_desc_short;
        } else if (s.getBoolean("separate")) {
            title = R.string.lockplus_state_none;
            summary = R.string.lockplus_state_none_desc;
            summaryShort = R.string.lockplus_state_none_desc_short;
        } else {
            title = R.string.lockplus_state_shared;
            summary = R.string.lockplus_state_shared_desc;
            summaryShort = R.string.lockplus_state_shared_desc_short;
        }
        item(c, title, summary, summaryShort, R.drawable.ic_p_lock, () -> openWorkSettings("lock"));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            toggle(c, R.string.lockplus_keep_separate, R.string.lockplus_keep_separate_desc,
                    R.string.lockplus_keep_separate_desc_short, R.drawable.ic_p_privacy,
                    s.getBoolean("keepSeparate"), value -> {
                        Bundle r = work(FeatLock.STRONG, args("separate", value));
                        return ok(r);
                    });
        }
        // Without a work lock of its own, tapping only offers to set one: say that instead
        item(c, R.string.lockplus_lock_now, ready ? R.string.lockplus_lock_now_desc : R.string.lockplus_lock_now_needs_pin,
                R.drawable.ic_p_lock, () -> ifReady(s, this::lockNow));
    }

    private void lockNow() {
        if (ok(work(FeatLock.LOCK_NOW, null))) toast(getString(R.string.lockplus_locked));
    }

    // Most of this page needs the work profile to have a lock of its own
    private void ifReady(Bundle s, Runnable then) {
        if (s.getBoolean("ready")) {
            if (then != null) then.run();
            return;
        }
        if (!s.getBoolean("separateKnown")) {
            message(getString(R.string.lockplus_need_own_title), getString(R.string.lockplus_need_android9));
            return;
        }
        confirm(getString(R.string.lockplus_need_own_title), getString(R.string.lockplus_need_own_text),
                getString(R.string.lockplus_need_own_yes), () -> openWorkSettings("lock"));
    }

    // Big tiles with a line of text when every choice is short, the usual list otherwise
    private void chooseTiles(CharSequence title, CharSequence text, String[] labels, int checked, IntAction action) {
        if (!isAdded()) return;
        boolean tiles = true;
        for (String l : labels) tiles &= l != null && l.length() <= 14;
        if (!tiles) {
            chooseOne(title, labels, checked, action);
            return;
        }
        PlusDialogs.tiles(requireContext(), pageIcon(), pageColor(), title, text, labels, checked, action::pick);
    }

    // ---- auto-lock ----

    private void buildAuto(PreferenceScreen screen, Bundle s, boolean ready) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_auto);
        int idle = s.getInt("idleMinutes");
        Preference idleRow = item(c, getString(R.string.lockplus_idle),
                idle > 0 ? getString(R.string.lockplus_idle_on, minutes(idle)) : null,
                R.drawable.ic_p_schedule, () -> ifReady(s, () -> chooseIdle(idle)));
        // Off: "Off", and what that means as the row's details
        if (idle <= 0) summary(idleRow, R.string.lockplus_idle_off, R.string.plus_off);
        int leave = s.getInt("leaveMinutes");
        item(c, getString(R.string.lockplus_leave), leaveSummary(leave), R.drawable.ic_p_timer,
                () -> ifReady(s, () -> chooseLeave(s)));
        // Usage access for "when I leave" is asked for under the hero (buildNeeds)
        note(c, getString(R.string.lockplus_auto_desc));
    }

    private String leaveSummary(int leave) {
        if (leave < 0) return getString(R.string.lockplus_leave_off);
        if (leave == 0) return getString(R.string.lockplus_leave_now);
        return getString(R.string.lockplus_leave_after, minutes(leave));
    }

    private void chooseIdle(int current) {
        String[] labels = new String[IDLE_CHOICES.length];
        int checked = -1;
        for (int i = 0; i < IDLE_CHOICES.length; i++) {
            labels[i] = IDLE_CHOICES[i] == 0 ? getString(R.string.lockplus_choice_off) : minutes(IDLE_CHOICES[i]);
            if (IDLE_CHOICES[i] == current) checked = i;
        }
        // lockStrong, not lockIdle: on this page the user may also switch it off or make it later
        chooseTiles(getString(R.string.lockplus_idle), getString(R.string.lockplus_idle_tiles_text), labels, checked, which -> {
            if (ok(work(FeatLock.STRONG, args("idleMinutes", IDLE_CHOICES[which])))) refresh();
        });
    }

    private void chooseLeave(Bundle s) {
        int current = s.getInt("leaveMinutes");
        String[] labels = new String[LEAVE_CHOICES.length];
        int checked = -1;
        for (int i = 0; i < LEAVE_CHOICES.length; i++) {
            int m = LEAVE_CHOICES[i];
            labels[i] = m < 0 ? getString(R.string.lockplus_choice_off)
                    : m == 0 ? getString(R.string.lockplus_leave_now) : minutes(m);
            if (m == current) checked = i;
        }
        chooseTiles(getString(R.string.lockplus_leave), getString(R.string.lockplus_leave_tiles_text), labels, checked, which -> {
            int minutes = LEAVE_CHOICES[which];
            Bundle r = work(FeatLock.STRONG, args("leaveMinutes", minutes));
            if (!ok(r)) return;
            if (minutes >= 0 && !r.getBoolean("usageAccess")) {
                // The watcher needs to see which app is on screen
                requestWorkAccess("usage", R.string.lockplus_leave_access_why, this::refresh);
            }
            refresh();
        });
    }

    // ---- deep lock ----

    private void buildCold(PreferenceScreen screen, Bundle s, boolean ready) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_cold);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            text(c, getString(R.string.lockplus_err_android, "8"));
            return;
        }
        item(c, R.string.lockplus_cold_now, R.string.lockplus_cold_now_desc, R.string.lockplus_cold_now_desc_short,
                R.drawable.ic_p_hidden, () -> ifReady(s, this::coldNow));
        toggle(c, R.string.lockplus_cold_leave, R.string.lockplus_cold_leave_desc, R.string.lockplus_cold_leave_desc_short,
                R.drawable.ic_p_hidden, s.getBoolean("leaveCold"), value -> {
                    int leave = s.getInt("leaveMinutes");
                    if (value && leave < 0) {
                        message(getString(R.string.lockplus_cold_leave), getString(R.string.lockplus_cold_leave_first));
                        return false;
                    }
                    return ok(work(FeatLock.STRONG, args("leaveCold", value)));
                });
        note(c, getString(R.string.lockplus_cold_desc));
    }

    private void coldNow() {
        confirm(getString(R.string.lockplus_cold_confirm_title), getString(R.string.lockplus_cold_confirm_text),
                getString(R.string.lockplus_cold_confirm_yes), () -> {
                    // The answer may never come: the work profile's apps, Shelter's too, are stopped
                    Bundle r = workQuiet(FeatLock.LOCK_NOW, args("cold", true));
                    if (r != null && !r.getBoolean("ok")) {
                        message(getString(R.string.lockplus_cold_now), r.getString("error"));
                        return;
                    }
                    closeShelter(R.string.lockplus_cold_done);
                });
    }

    // After the work side went away (deep lock, pause), Shelter has nobody to talk to
    private void closeShelter(int message) {
        Context context = getContext();
        if (context != null) Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_LONG).show();
        Activity activity = getActivity();
        if (activity != null) activity.finishAffinity();
    }

    // ---- stronger work lock ----

    private void buildStrong(PreferenceScreen screen, Bundle s, boolean ready) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_strong);
        toggle(c, R.string.lockplus_no_bio, R.string.lockplus_no_bio_desc, R.string.lockplus_no_bio_desc_short,
                R.drawable.ic_p_privacy, !s.getBoolean("biometrics"), value -> {
                    if (value && !ready) {
                        ifReady(s, null);
                        return false;
                    }
                    return ok(work(FeatLock.STRONG, args("biometrics", !value)));
                });
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            String cx = s.getString("complexity", "none");
            int level = complexityIndex(cx);
            boolean weak = !"none".equals(cx) && s.getBoolean("passwordSufficientKnown") && !s.getBoolean("passwordSufficient");
            String name = complexityName(level);
            Preference p = item(c, getString(R.string.lockplus_strength),
                    weak ? getString(R.string.lockplus_strength_state, name) : name, R.drawable.ic_p_tune,
                    () -> ifReady(s, () -> chooseComplexity(cx)));
            details(p, weak ? R.string.lockplus_strength_too_weak : COMPLEXITY_LONG[level]);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            int hours = s.getInt("pinHours");
            item(c, getString(R.string.lockplus_pin_hours), hoursLabel(hours), R.drawable.ic_p_schedule,
                    () -> ifReady(s, () -> choosePinHours(hours)));
        }
    }

    private static int complexityIndex(String cx) {
        for (int i = 0; i < COMPLEXITY.length; i++) if (COMPLEXITY[i].equals(cx)) return i;
        return 0;
    }

    // "Medium" where this language has the short names, else the full "Medium: PIN of 4 or more..."
    private String complexityName(int level) {
        return ShortText.pick(requireContext(), COMPLEXITY_TILE[level], COMPLEXITY_LONG[level]).toString();
    }

    private String hoursLabel(int hours) {
        return hours <= 0 ? getString(R.string.lockplus_pin_hours_default)
                : getResources().getQuantityString(R.plurals.lockplus_pin_hours_every, hours, hours);
    }

    private void chooseComplexity(String current) {
        String[] labels = new String[COMPLEXITY.length];
        for (int i = 0; i < COMPLEXITY.length; i++) labels[i] = complexityName(i);
        int checked = -1;
        for (int i = 0; i < COMPLEXITY.length; i++) if (COMPLEXITY[i].equals(current)) checked = i;
        chooseTiles(getString(R.string.lockplus_strength), getString(R.string.lockplus_strength_explain), labels, checked, which -> {
            Bundle r = work(FeatLock.STRONG, args("complexity", COMPLEXITY[which]));
            if (!ok(r)) return;
            refresh();
            if (r.getBoolean("passwordSufficientKnown") && !r.getBoolean("passwordSufficient")) {
                confirm(getString(R.string.lockplus_strength), getString(R.string.lockplus_strength_change_now),
                        getString(R.string.lockplus_strength_change_yes), () -> openWorkSettings("lock"));
            }
        });
    }

    private void choosePinHours(int current) {
        String[] labels = new String[PIN_HOURS.length];
        int checked = -1;
        for (int i = 0; i < PIN_HOURS.length; i++) {
            labels[i] = PIN_HOURS[i] <= 0
                    ? ShortText.pick(requireContext(), R.string.lockplus_pin_hours_default_tile, R.string.lockplus_pin_hours_default).toString()
                    : getString(R.string.plus_hours_short, PIN_HOURS[i]);
            if (PIN_HOURS[i] == current) checked = i;
        }
        chooseTiles(getString(R.string.lockplus_pin_hours), getString(R.string.lockplus_pin_hours_text), labels, checked, which -> {
            if (ok(work(FeatLock.STRONG, args("pinHours", PIN_HOURS[which])))) refresh();
        });
    }

    // ---- pause all work apps (Shizuku) ----

    private void buildPause(PreferenceScreen screen) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_pause);
        // Its own symbol under "More on this page"
        c.getExtras().putInt(EXTRA_ICON, R.drawable.ic_p_pause);
        Bundle p = Features.handleMain(requireActivity(), FeatLock.M_PAUSE_STATUS, null);
        mPause = p;
        if (p == null) return;
        // While Shizuku is not running, the section's state says so already ("Shizuku is not
        // running"): no "Needs Shizuku" before it
        if (p.getBoolean("shizuku")) tag(c, R.string.plus_needs_shizuku);
        if (!p.getBoolean("shizuku")) {
            item(c, R.string.lockplus_shizuku_off, R.string.lockplus_shizuku_off_desc, R.string.lockplus_shizuku_off_desc_short,
                    R.drawable.ic_p_warning, null);
        } else if (!p.getBoolean("shizukuAllowed")) {
            item(c, R.string.lockplus_shizuku_allow, R.string.lockplus_shizuku_allow_desc, R.drawable.ic_p_privacy,
                    () -> ShizukuHelper.requestPermission(granted -> refresh()));
        }
        item(c, R.string.lockplus_pause_now, R.string.lockplus_pause_now_desc, R.string.lockplus_pause_now_desc_short,
                R.drawable.ic_p_pause, this::pauseNow);
        int pauseAt = p.getInt("pauseAt", -1), resumeAt = p.getInt("resumeAt", -1);
        item(c, getString(R.string.lockplus_pause_at),
                pauseAt < 0 ? getString(R.string.lockplus_choice_off) : getString(R.string.lockplus_daily_at, timeOfDay(pauseAt)),
                R.drawable.ic_p_bedtime, () -> editSchedule(true, pauseAt, p));
        item(c, getString(R.string.lockplus_resume_at),
                resumeAt < 0 ? getString(R.string.lockplus_choice_off) : getString(R.string.lockplus_daily_at, timeOfDay(resumeAt)),
                R.drawable.ic_p_play, () -> editSchedule(false, resumeAt, p));
        note(c, getString(R.string.lockplus_pause_desc));
    }

    private void pauseNow() {
        final Context app = requireContext().getApplicationContext();
        confirm(getString(R.string.lockplus_pause_now), getString(R.string.lockplus_pause_confirm),
                getString(R.string.lockplus_pause_yes), () -> ensureNotifications(() ->
                        FeatLock.setPaused(app, true, (done, message) -> {
                            if (!done) {
                                if (isAdded()) message(getString(R.string.lockplus_pause_now), message);
                                return;
                            }
                            closeShelter(R.string.lockplus_paused_title);
                        })));
    }

    private void editSchedule(boolean pause, int current, Bundle p) {
        String title = getString(pause ? R.string.lockplus_pause_at : R.string.lockplus_resume_at);
        String key = pause ? "pauseAt" : "resumeAt";
        String[] labels = {getString(R.string.lockplus_schedule_set), getString(R.string.lockplus_choice_off)};
        // The current choice marked: a time is set, or it is off
        chooseOne(title, labels, current < 0 ? 1 : 0, which -> {
            if (which == 1) {
                Features.handleMain(requireActivity(), FeatLock.M_PAUSE_SCHEDULE, args(key, -1));
                refresh();
                return;
            }
            pickTime(title, current < 0 ? (pause ? 22 * 60 : 7 * 60) : current, minute -> ensureNotifications(() -> {
                Bundle r = Features.handleMain(requireActivity(), FeatLock.M_PAUSE_SCHEDULE, args(key, minute));
                if (!ok(r)) {
                    toast(r == null ? "" : r.getString("error"));
                    return;
                }
                if (!p.getBoolean("shizukuAllowed")) {
                    message(title, getString(R.string.lockplus_schedule_needs_shizuku));
                } else if (!pause) {
                    message(title, getString(R.string.lockplus_resume_at_note));
                }
                refresh();
            }));
        });
    }

    // ---- recovery code ----

    private void buildRecovery(PreferenceScreen screen, Bundle s, boolean ready) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_recovery);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
            text(c, getString(R.string.lockplus_err_android, "8.1"));
            return;
        }
        if (!s.getBoolean("recoverySet")) {
            item(c, R.string.lockplus_rec_setup, R.string.lockplus_rec_setup_desc, R.string.lockplus_rec_setup_desc_short,
                    R.drawable.ic_p_help, () -> ifReady(s, this::setupRecovery));
        } else {
            if (s.getBoolean("recoveryActive")) {
                item(c, R.string.lockplus_rec_on, R.string.lockplus_rec_on_desc, R.drawable.ic_p_lock, null);
            } else {
                retitle(item(c, R.string.lockplus_rec_waiting, R.string.lockplus_rec_waiting_desc,
                        R.string.lockplus_rec_waiting_desc_short, R.drawable.ic_p_lock, () -> openTool("confirm")),
                        R.string.lockplus_rec_waiting_short);
            }
            retitle(item(c, R.string.lockplus_rec_shortcut, R.string.lockplus_rec_shortcut_desc,
                    R.string.lockplus_rec_shortcut_desc_short, R.drawable.ic_p_home, this::pinShortcut),
                    R.string.lockplus_rec_shortcut_short);
            item(c, R.string.lockplus_rec_check, R.string.lockplus_rec_check_desc, R.drawable.ic_p_search,
                    this::checkCode);
            item(c, R.string.lockplus_rec_open, R.string.lockplus_rec_open_desc, R.string.lockplus_rec_open_desc_short,
                    R.drawable.ic_p_help, () -> openTool("recover"));
            item(c, R.string.lockplus_rec_new, R.string.lockplus_rec_new_desc, R.drawable.ic_p_undo,
                    () -> ifReady(s, this::setupRecovery));
            item(c, R.string.lockplus_rec_remove, R.string.lockplus_rec_remove_desc, R.drawable.ic_p_delete, () ->
                    confirmDanger(getString(R.string.lockplus_rec_remove_title), getString(R.string.lockplus_rec_remove_confirm),
                            getString(R.string.lockplus_rec_remove_yes), () -> {
                                if (ok(work(FeatLock.REC_REMOVE, null))) refresh();
                            }));
        }
        note(c, getString(R.string.lockplus_rec_limits));
    }

    private void setupRecovery() {
        confirm(getString(R.string.lockplus_rec_setup), getString(R.string.lockplus_rec_setup_confirm),
                getString(R.string.lockplus_rec_setup_yes), () -> {
                    Bundle r = work(FeatLock.REC_SETUP, null);
                    if (!ok(r)) return;
                    refresh();
                    showCode(r.getString("code"), r.getBoolean("active"));
                });
    }

    private void showCode(String code, boolean active) {
        Context context = requireContext();
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        TextView view = new TextView(context);
        view.setText(code);
        view.setTextIsSelectable(true);
        view.setTypeface(android.graphics.Typeface.MONOSPACE);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        view.setGravity(Gravity.CENTER);
        view.setPadding(pad, pad, pad, 0);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.lockplus_rec_code_title)
                .setMessage(R.string.lockplus_rec_code_text)
                .setView(view)
                .setCancelable(false)
                .setPositiveButton(active ? R.string.lockplus_rec_written : R.string.lockplus_rec_next, (d, w) -> {
                    if (!active) askActivate();
                })
                .setNeutralButton(R.string.lockplus_rec_copy, null)
                .create();
        // Keep the code out of screenshots and the recents preview
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> copy(code)));
        dialog.show();
    }

    private void askActivate() {
        if (!isAdded()) return;
        confirm(getString(R.string.lockplus_rec_activate_title), getString(R.string.lockplus_rec_activate_text),
                getString(R.string.lockplus_rec_activate_yes), () -> openTool("confirm"));
    }

    private void copy(String code) {
        ClipboardManager cm = requireContext().getSystemService(ClipboardManager.class);
        if (cm == null) return;
        ClipData clip = ClipData.newPlainText(getString(R.string.lockplus_rec_code_title), code);
        // Android 13 and later then hide it in the clipboard preview
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
        cm.setPrimaryClip(clip);
        toast(getString(R.string.lockplus_rec_copied));
    }

    private void checkCode() {
        input(getString(R.string.lockplus_rec_check), getString(R.string.lockplus_rec_code_hint), null, false, text -> {
            Bundle r = work(FeatLock.REC_CHECK, args("code", text));
            if (!ok(r)) return;
            if (r.getBoolean("valid")) {
                message(getString(R.string.lockplus_rec_check), getString(R.string.lockplus_rec_valid));
            } else {
                int wait = (int) Math.min(r.getLong("waitSeconds"), Integer.MAX_VALUE);
                message(getString(R.string.lockplus_rec_check), wait > 0
                        ? getResources().getQuantityString(R.plurals.lockplus_rec_err_wait_n, wait, wait)
                        : getString(R.string.lockplus_rec_invalid));
            }
        });
    }

    private void pinShortcut() {
        Context context = requireContext();
        Intent intent = new Intent(context, LockRecoveryActivity.class)
                .setAction(FeatLock.ACTION_TOOLS)
                .putExtra("mode", "recover");
        boolean asked = false;
        try {
            ShortcutInfoCompat info = new ShortcutInfoCompat.Builder(context, "lock_recovery")
                    .setShortLabel(getString(R.string.lockplus_shortcut_label))
                    .setIcon(IconCompat.createWithResource(context, Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            ? R.mipmap.ic_shortcut_lock : R.mipmap.ic_launcher_egg))
                    .setIntent(intent)
                    .build();
            asked = ShortcutManagerCompat.isRequestPinShortcutSupported(context)
                    && ShortcutManagerCompat.requestPinShortcut(context, info, null);
        } catch (RuntimeException e) {
            DebugLog.e("Lock: could not ask for the recovery shortcut", e);
        }
        if (!asked) message(getString(R.string.lockplus_rec_shortcut), getString(R.string.lockplus_shortcut_unsupported));
    }

    // Opens one of Shelter's lock screens inside the work profile
    private void openTool(String mode) {
        // Make sure the way in from the personal side is there (Shelter puts it back each time
        // it rebuilds its policies; this is a cheap extra check)
        workQuiet(FeatLock.PREPARE, null);
        Bundle r = Features.handleMain(requireActivity(), FeatLock.M_OPEN, args("screen", mode));
        if (ok(r)) {
            expectReturn();
        } else {
            message(getString(R.string.lockplus_section_recovery), r == null ? getString(R.string.lockplus_open_err)
                    : r.getString("error"));
        }
    }

    // ---- fingerprint check ----

    private void buildFingerprint(PreferenceScreen screen) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_fingerprint);
        retitle(item(c, R.string.lockplus_bio_check, R.string.lockplus_bio_check_desc, R.string.lockplus_bio_check_desc_short,
                R.drawable.ic_p_fingerprint, this::checkBiometrics), R.string.lockplus_bio_check_short);
    }

    private void checkBiometrics() {
        Bundle r = work(FeatLock.BIO_CHECK, null);
        if (!ok(r) || !isAdded()) return;
        String action = r.getString("action");
        AlertDialog.Builder b = PlusDialogs.card(requireContext(), R.drawable.ic_p_fingerprint, pageColor(),
                getString(R.string.lockplus_bio_check), r.getString("text"));
        if (action == null) {
            b.setPositiveButton(android.R.string.ok, null);
        } else {
            int label;
            Runnable run;
            switch (action) {
                case "enroll":
                    label = R.string.lockplus_bio_action_enroll;
                    run = () -> openTool("enroll");
                    break;
                case "personal":
                    label = R.string.lockplus_bio_action_personal;
                    run = () -> {
                        if (FeatLock.openPersonalBiometrics(requireActivity())) expectReturn();
                    };
                    break;
                case "shelter":
                    label = R.string.lockplus_bio_action_shelter;
                    run = () -> {
                        if (ok(work(FeatLock.STRONG, args("biometrics", true)))) refresh();
                    };
                    break;
                default:
                    label = R.string.lockplus_bio_action_worklock;
                    run = () -> openWorkSettings("lock");
                    break;
            }
            b.setPositiveButton(label, (d, w) -> run.run());
            b.setNegativeButton(android.R.string.cancel, null);
        }
        b.show();
    }

    // ---- admin block messages ("blocked by your admin") ----

    private void buildAdmin(PreferenceScreen screen, Bundle s) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_admin);
        // The short text where this language has it; the message itself is in the details
        String full = getString(R.string.lockplus_support_desc, s.getString("supportText", ""));
        boolean shorter = ShortText.pickRes(requireContext(), R.string.lockplus_support_desc_short,
                R.string.lockplus_support_desc) == R.string.lockplus_support_desc_short;
        Preference support = toggle(c, getString(R.string.lockplus_support),
                shorter ? getString(R.string.lockplus_support_desc_short) : full,
                R.drawable.ic_p_about, s.getBoolean("support"), value -> ok(work(FeatLock.SUPPORT, args("on", value))));
        support.getExtras().putInt(EXTRA_TITLE_RES, R.string.lockplus_support);
        if (shorter) details(support, full);
        item(c, R.string.lockplus_support_edit, R.string.lockplus_support_edit_desc, R.string.lockplus_support_edit_desc_short,
                R.drawable.ic_p_tune, () ->
                        input(getString(R.string.lockplus_support_edit), getString(R.string.lockplus_support_edit_hint),
                                s.getBoolean("supportCustom") ? s.getString("supportText") : "", false, text -> {
                                    if (ok(work(FeatLock.SUPPORT_TEXT, args("on", true, "text", text)))) refresh();
                                }));
    }
}
