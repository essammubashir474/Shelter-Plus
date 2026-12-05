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
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatLock;
import net.typeblog.shelter.plus.Features;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.ShizukuHelper;

// Locking and unlocking the profile (FeatLock). Every change goes through the group's commands,
// the same ones automation apps use (docs/automation/lock.md).
public class LockPlusPage extends PlusPage {
    private static final int[] IDLE_CHOICES = {0, 1, 2, 5, 10, 15, 30, 60};
    private static final int[] LEAVE_CHOICES = {-1, 0, 1, 5, 15};
    private static final int[] PIN_HOURS = {0, 1, 4, 12, 24, 48};
    private static final String[] COMPLEXITY = {"none", "low", "medium", "high"};

    @Override
    protected int getTitle() {
        return R.string.hub_lockplus;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_quarantine;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        Bundle s = work(FeatLock.STATUS, null);
        if (s == null || !s.getBoolean("ok")) {
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        // Needed to pause the work profile, and to resume it while it is off
        FeatLock.rememberWorkUser(s.getInt("userId", -1));
        FeatLock.clearPausedNotice(requireContext());
        text(screen, getString(R.string.lockplus_intro));
        boolean ready = s.getBoolean("ready");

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

    // ---- the work lock itself ----

    private void buildLock(PreferenceScreen screen, Bundle s, boolean ready) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_lock);
        int title, summary;
        if (ready) {
            title = R.string.lockplus_state_own;
            summary = R.string.lockplus_state_own_desc;
        } else if (!s.getBoolean("separateKnown")) {
            title = R.string.lockplus_state_unknown;
            summary = R.string.lockplus_state_unknown_desc;
        } else if (s.getBoolean("separate")) {
            title = R.string.lockplus_state_none;
            summary = R.string.lockplus_state_none_desc;
        } else {
            title = R.string.lockplus_state_shared;
            summary = R.string.lockplus_state_shared_desc;
        }
        item(c, title, summary, R.drawable.ic_p_lock, () -> openWorkSettings("lock"));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            toggle(c, R.string.lockplus_keep_separate, R.string.lockplus_keep_separate_desc, R.drawable.ic_p_privacy,
                    s.getBoolean("keepSeparate"), value -> {
                        Bundle r = work(FeatLock.STRONG, args("separate", value));
                        return ok(r);
                    });
        }
        item(c, R.string.lockplus_lock_now, R.string.lockplus_lock_now_desc, R.drawable.ic_p_lock, () -> ifReady(s, () -> {
            if (ok(work(FeatLock.LOCK_NOW, null))) toast(getString(R.string.lockplus_locked));
        }));
    }

    // Most of this page needs the work profile to have a lock of its own
    private void ifReady(Bundle s, Runnable then) {
        if (s.getBoolean("ready")) {
            then.run();
            return;
        }
        if (!s.getBoolean("separateKnown")) {
            message(getString(R.string.lockplus_need_own_title), getString(R.string.lockplus_need_android9));
            return;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.lockplus_need_own_title)
                .setMessage(R.string.lockplus_need_own_text)
                .setPositiveButton(R.string.lockplus_need_own_yes, (d, w) -> openWorkSettings("lock"))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- auto-lock ----

    private void buildAuto(PreferenceScreen screen, Bundle s, boolean ready) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_auto);
        int idle = s.getInt("idleMinutes");
        item(c, getString(R.string.lockplus_idle),
                idle > 0 ? getString(R.string.lockplus_idle_on, minutes(idle)) : getString(R.string.lockplus_idle_off),
                R.drawable.ic_p_schedule, () -> ifReady(s, () -> chooseIdle(idle)));
        int leave = s.getInt("leaveMinutes");
        item(c, getString(R.string.lockplus_leave), leaveSummary(leave), R.drawable.ic_p_watch,
                () -> ifReady(s, () -> chooseLeave(s)));
        if (leave >= 0 && !s.getBoolean("usageAccess")) {
            item(c, R.string.lockplus_leave_access, R.string.lockplus_leave_access_desc, R.drawable.ic_p_privacy,
                    () -> requestWorkAccess("usage", R.string.access_usage_close, this::refresh));
        }
        text(c, getString(R.string.lockplus_auto_desc));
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
        chooseOne(getString(R.string.lockplus_idle), labels, checked, which -> {
            if (ok(work(FeatLock.STRONG, args("idleMinutes", IDLE_CHOICES[which])))) refresh();
        });
    }

    private void chooseLeave(Bundle s) {
        int current = s.getInt("leaveMinutes");
        String[] labels = new String[LEAVE_CHOICES.length];
        int checked = -1;
        for (int i = 0; i < LEAVE_CHOICES.length; i++) {
            labels[i] = LEAVE_CHOICES[i] < 0 ? getString(R.string.lockplus_choice_off) : leaveSummary(LEAVE_CHOICES[i]);
            if (LEAVE_CHOICES[i] == current) checked = i;
        }
        chooseOne(getString(R.string.lockplus_leave), labels, checked, which -> {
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

    // ---- cold lock ----

    private void buildCold(PreferenceScreen screen, Bundle s, boolean ready) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_cold);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            text(c, getString(R.string.lockplus_err_android, "8"));
            return;
        }
        item(c, R.string.lockplus_cold_now, R.string.lockplus_cold_now_desc, R.drawable.ic_p_hidden,
                () -> ifReady(s, this::coldNow));
        toggle(c, R.string.lockplus_cold_leave, R.string.lockplus_cold_leave_desc, R.drawable.ic_p_hidden,
                s.getBoolean("leaveCold"), value -> {
                    int leave = s.getInt("leaveMinutes");
                    if (value && leave < 0) {
                        message(getString(R.string.lockplus_cold_leave), getString(R.string.lockplus_cold_leave_first));
                        return false;
                    }
                    return ok(work(FeatLock.STRONG, args("leaveCold", value)));
                });
        text(c, getString(R.string.lockplus_cold_desc));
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

    // After the work side went away (cold lock, pause), Shelter has nobody to talk to
    private void closeShelter(int message) {
        Context context = getContext();
        if (context != null) Toast.makeText(context.getApplicationContext(), message, Toast.LENGTH_LONG).show();
        Activity activity = getActivity();
        if (activity != null) activity.finishAffinity();
    }

    // ---- stronger work lock ----

    private void buildStrong(PreferenceScreen screen, Bundle s, boolean ready) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_strong);
        toggle(c, R.string.lockplus_no_bio, R.string.lockplus_no_bio_desc, R.drawable.ic_p_privacy,
                !s.getBoolean("biometrics"), value -> {
                    if (value && !ready) {
                        ifReady(s, null);
                        return false;
                    }
                    return ok(work(FeatLock.STRONG, args("biometrics", !value)));
                });
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            String cx = s.getString("complexity", "none");
            String summary = complexityLabel(cx);
            if (!"none".equals(cx) && s.getBoolean("passwordSufficientKnown") && !s.getBoolean("passwordSufficient")) {
                // The warning first: rows show only the first lines of a summary
                summary = getString(R.string.lockplus_strength_too_weak) + "\n" + summary;
            }
            item(c, getString(R.string.lockplus_strength), summary, R.drawable.ic_p_tune,
                    () -> ifReady(s, () -> chooseComplexity(cx)));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            int hours = s.getInt("pinHours");
            item(c, getString(R.string.lockplus_pin_hours), hoursLabel(hours), R.drawable.ic_p_schedule,
                    () -> ifReady(s, () -> choosePinHours(hours)));
        }
    }

    private String complexityLabel(String cx) {
        switch (cx) {
            case "low":
                return getString(R.string.lockplus_strength_low);
            case "medium":
                return getString(R.string.lockplus_strength_medium);
            case "high":
                return getString(R.string.lockplus_strength_high);
            default:
                return getString(R.string.lockplus_strength_none);
        }
    }

    private String hoursLabel(int hours) {
        return hours <= 0 ? getString(R.string.lockplus_pin_hours_default)
                : getResources().getQuantityString(R.plurals.lockplus_pin_hours_every, hours, hours);
    }

    private void chooseComplexity(String current) {
        String[] labels = new String[COMPLEXITY.length];
        int checked = -1;
        for (int i = 0; i < COMPLEXITY.length; i++) {
            labels[i] = complexityLabel(COMPLEXITY[i]);
            if (COMPLEXITY[i].equals(current)) checked = i;
        }
        chooseOne(getString(R.string.lockplus_strength), labels, checked, which -> {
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
            labels[i] = hoursLabel(PIN_HOURS[i]);
            if (PIN_HOURS[i] == current) checked = i;
        }
        chooseOne(getString(R.string.lockplus_pin_hours), labels, checked, which -> {
            if (ok(work(FeatLock.STRONG, args("pinHours", PIN_HOURS[which])))) refresh();
        });
    }

    // ---- pause the whole profile (Shizuku) ----

    private void buildPause(PreferenceScreen screen) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_pause);
        Bundle p = Features.handleMain(requireActivity(), FeatLock.M_PAUSE_STATUS, null);
        if (p == null) return;
        if (!p.getBoolean("shizuku")) {
            item(c, R.string.lockplus_shizuku_off, R.string.lockplus_shizuku_off_desc, R.drawable.ic_p_help, null);
        } else if (!p.getBoolean("shizukuAllowed")) {
            item(c, R.string.lockplus_shizuku_allow, R.string.lockplus_shizuku_allow_desc, R.drawable.ic_p_privacy,
                    () -> ShizukuHelper.requestPermission(granted -> refresh()));
        }
        item(c, R.string.lockplus_pause_now, R.string.lockplus_pause_now_desc, R.drawable.ic_p_pause, this::pauseNow);
        int pauseAt = p.getInt("pauseAt", -1), resumeAt = p.getInt("resumeAt", -1);
        item(c, getString(R.string.lockplus_pause_at),
                pauseAt < 0 ? getString(R.string.lockplus_choice_off) : getString(R.string.lockplus_daily_at, timeOfDay(pauseAt)),
                R.drawable.ic_p_bedtime, () -> editSchedule(true, pauseAt, p));
        item(c, getString(R.string.lockplus_resume_at),
                resumeAt < 0 ? getString(R.string.lockplus_choice_off) : getString(R.string.lockplus_daily_at, timeOfDay(resumeAt)),
                R.drawable.ic_p_play, () -> editSchedule(false, resumeAt, p));
        text(c, getString(R.string.lockplus_pause_desc));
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
        chooseOne(title, labels, -1, which -> {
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
            item(c, R.string.lockplus_rec_setup, R.string.lockplus_rec_setup_desc, R.drawable.ic_p_help,
                    () -> ifReady(s, this::setupRecovery));
        } else {
            boolean active = s.getBoolean("recoveryActive");
            item(c, active ? R.string.lockplus_rec_on : R.string.lockplus_rec_waiting,
                    active ? R.string.lockplus_rec_on_desc : R.string.lockplus_rec_waiting_desc, R.drawable.ic_p_lock,
                    active ? null : () -> openTool("confirm"));
            item(c, R.string.lockplus_rec_shortcut, R.string.lockplus_rec_shortcut_desc, R.drawable.ic_p_home,
                    this::pinShortcut);
            item(c, R.string.lockplus_rec_check, R.string.lockplus_rec_check_desc, R.drawable.ic_p_search,
                    this::checkCode);
            item(c, R.string.lockplus_rec_open, R.string.lockplus_rec_open_desc, R.drawable.ic_p_help,
                    () -> openTool("recover"));
            item(c, R.string.lockplus_rec_new, R.string.lockplus_rec_new_desc, R.drawable.ic_p_undo,
                    () -> ifReady(s, this::setupRecovery));
            item(c, R.string.lockplus_rec_remove, R.string.lockplus_rec_remove_desc, R.drawable.ic_p_delete, () ->
                    confirm(getString(R.string.lockplus_rec_remove), getString(R.string.lockplus_rec_remove_confirm),
                            getString(R.string.lockplus_rec_remove_yes), () -> {
                                if (ok(work(FeatLock.REC_REMOVE, null))) refresh();
                            }));
        }
        text(c, getString(R.string.lockplus_rec_limits));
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
                long wait = r.getLong("waitSeconds");
                message(getString(R.string.lockplus_rec_check), wait > 0
                        ? getString(R.string.lockplus_rec_err_wait, wait) : getString(R.string.lockplus_rec_invalid));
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
        item(c, R.string.lockplus_bio_check, R.string.lockplus_bio_check_desc, R.drawable.ic_p_search, this::checkBiometrics);
    }

    private void checkBiometrics() {
        Bundle r = work(FeatLock.BIO_CHECK, null);
        if (!ok(r)) return;
        String action = r.getString("action");
        AlertDialog.Builder b = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.lockplus_bio_check)
                .setMessage(r.getString("text"));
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

    // ---- "blocked by your admin" ----

    private void buildAdmin(PreferenceScreen screen, Bundle s) {
        PreferenceCategory c = section(screen, R.string.lockplus_section_admin);
        toggle(c, getString(R.string.lockplus_support), getString(R.string.lockplus_support_desc, s.getString("supportText", "")),
                R.drawable.ic_p_support, s.getBoolean("support"), value -> ok(work(FeatLock.SUPPORT, args("on", value))));
        item(c, R.string.lockplus_support_edit, R.string.lockplus_support_edit_desc, R.drawable.ic_p_tune, () ->
                input(getString(R.string.lockplus_support_edit), getString(R.string.lockplus_support_edit_hint),
                        s.getBoolean("supportCustom") ? s.getString("supportText") : "", false, text -> {
                            if (ok(work(FeatLock.SUPPORT_TEXT, args("on", true, "text", text)))) refresh();
                        }));
    }
}
