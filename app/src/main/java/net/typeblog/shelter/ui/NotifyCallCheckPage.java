package net.typeblog.shelter.ui;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;

import androidx.core.text.BidiFormatter;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatNotify;
import net.typeblog.shelter.util.ShizukuHelper;
import net.typeblog.shelter.util.Utility;

// Incoming call check (idea 32 of list 3): why a messenger in the work profile rings without a
// call screen, or not at all, and the fix for each cause. The checks run in the work profile
// (FeatNotify.CALL_CHECK); this page only shows them.
public class NotifyCallCheckPage extends PlusPage {
    private static final String ARG_PACKAGE = "package";

    public static NotifyCallCheckPage forApp(String pkg) {
        NotifyCallCheckPage page = new NotifyCallCheckPage();
        Bundle b = new Bundle();
        b.putString(ARG_PACKAGE, pkg);
        page.setArguments(b);
        return page;
    }

    @Override
    protected int getTitle() {
        return R.string.fn_call_title;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_notifications;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_health;
    }

    // What needs a fix is open; what is fine is listed under "More on this page"
    @Override
    protected int[] openSections() {
        return new int[]{R.string.fn_call_bad, R.string.fn_call_warn};
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.fn_call_ok && mPassed > 0) {
            return getResources().getQuantityString(R.plurals.fn_call_status_ok_n, mPassed, mPassed);
        }
        // A count, not the first row's text (which makes no sense on its own)
        if (section == R.string.fn_call_info && mInfo > 0) {
            return getResources().getQuantityString(R.plurals.fn_call_info_n, mInfo, mInfo);
        }
        return null;
    }

    private Bundle mResult;
    private boolean mChecking = false, mRecheck = false;
    // Checks that found nothing wrong, and things worth knowing
    private int mPassed = 0, mInfo = 0;

    private String pkg() {
        return getArguments() == null ? "" : getArguments().getString(ARG_PACKAGE, "");
    }

    @Override
    public void onResume() {
        super.onResume();
        // Back from a settings screen this page opened: look again
        if (mRecheck) {
            mRecheck = false;
            recheck();
        }
    }

    private void recheck() {
        mResult = null;
        refresh();
    }

    @Override
    protected void build(PreferenceScreen screen) {
        HeroPreference hero = hero(screen, getText(R.string.fn_call_lead), null);
        mPassed = 0;
        mInfo = 0;
        if (mResult == null) {
            hero.status(getString(R.string.fn_call_checking), HeroPreference.TONE_NORMAL);
            if (mChecking) return;
            mChecking = true;
            String pkg = pkg();
            // A dozen questions to the work profile: not on the main thread
            new Thread(() -> {
                Bundle r = workQuiet(FeatNotify.CALL_CHECK, args("package", pkg));
                android.app.Activity a = getActivity();
                if (a == null) return;
                a.runOnUiThread(() -> {
                    mChecking = false;
                    if (!isAdded()) return;
                    mResult = r != null ? r : net.typeblog.shelter.plus.PlusCommands.error(getString(R.string.plus_work_unreachable));
                    refresh();
                });
            }).start();
            return;
        }
        hero.button(getString(R.string.fn_call_hero_again), this::recheck);
        if (!mResult.getBoolean("ok")) {
            hero.status(getString(R.string.fn_call_status_failed), HeroPreference.TONE_ALERT);
            text(screen, mResult.getString("error", getString(R.string.plus_work_unreachable)));
            item(screen, R.string.fn_call_again, 0, R.drawable.ic_p_update, this::recheck);
            return;
        }
        String label = BidiFormatter.getInstance().unicodeWrap(mResult.getString("label", pkg()));
        int problems = mResult.getInt("problems");
        // The verdict in a few words; the whole sentence is behind Learn more
        hero.status(problems == 0 ? getString(R.string.fn_call_status_fine, label)
                        : getResources().getQuantityString(R.plurals.fn_call_status_problems, problems, label, problems),
                problems == 0 ? HeroPreference.TONE_GOOD : HeroPreference.TONE_ALERT);
        hero.learnMore(problems == 0 ? getString(R.string.fn_call_intro_fine, label)
                : getResources().getQuantityString(R.plurals.fn_call_intro_problems, problems, label, problems));

        String[] ids = arr("checks"), states = arr("states"), fixes = arr("fixes"), details = arr("details");
        // The sections in a fixed order, what needs a fix first; only those with a check in them.
        // "Check again" is the card's button.
        int n = Math.min(ids.length, states.length);
        java.util.Set<String> kinds = new java.util.HashSet<>();
        for (int i = 0; i < n; i++) kinds.add(kind(states[i]));
        PreferenceCategory bad = kinds.contains("bad") ? iconSection(screen, R.string.fn_call_bad, R.drawable.ic_p_warning) : null;
        PreferenceCategory warn = kinds.contains("warn") ? iconSection(screen, R.string.fn_call_warn, R.drawable.ic_p_warning) : null;
        PreferenceCategory info = kinds.contains("info") ? iconSection(screen, R.string.fn_call_info, R.drawable.ic_p_about) : null;
        PreferenceCategory ok = kinds.contains("ok") ? iconSection(screen, R.string.fn_call_ok, R.drawable.ic_p_check) : null;
        for (int i = 0; i < n; i++) {
            String state = states[i];
            PreferenceCategory into;
            switch (kind(state)) {
                case "bad":
                    into = bad;
                    break;
                case "warn":
                    into = warn;
                    break;
                case "ok":
                    into = ok;
                    mPassed++;
                    break;
                default:
                    into = info;
                    mInfo++;
                    break;
            }
            String fix = i < fixes.length ? fixes[i] : "";
            String detail = i < details.length ? details[i] : "";
            String[] text = describe(ids[i], state, detail, label);
            item(into, text[0], text[1], icon(ids[i]), fix.isEmpty() ? null : () -> fix(fix));
        }
    }

    // Which section a check's state goes to: bad, warn, ok, or info for anything else
    private static String kind(String state) {
        return "bad".equals(state) || "warn".equals(state) || "ok".equals(state) ? state : "info";
    }

    // A section with its own symbol under "More on this page"
    private PreferenceCategory iconSection(PreferenceScreen screen, int title, int icon) {
        PreferenceCategory c = section(screen, title);
        c.getExtras().putInt(EXTRA_ICON, icon);
        return c;
    }

    private String[] arr(String key) {
        String[] a = mResult.getStringArray(key);
        return a == null ? new String[0] : a;
    }

    private static int icon(String id) {
        switch (id) {
            case "frozen":
                return R.drawable.ic_p_freeze;
            case "paused":
                return R.drawable.ic_p_pause;
            case "muted":
            case "notifications":
                return R.drawable.ic_p_notifications;
            case "digest":
                return R.drawable.ic_p_schedule;
            case "full_screen":
                return R.drawable.ic_p_lock;
            case "background":
            case "battery":
                return R.drawable.ic_p_battery;
            case "overlay":
                return R.drawable.ic_p_apps;
            case "dnd":
                return R.drawable.ic_p_bedtime;
            case "call_channel":
            case "ringer":
                return R.drawable.ic_p_notifications;
            default:
                return R.drawable.ic_p_help;
        }
    }

    // Title and summary of one check
    private String[] describe(String id, String state, String detail, String label) {
        boolean good = "ok".equals(state);
        switch (id) {
            case "frozen":
                return good ? two(R.string.fn_chk_frozen_ok, 0) : two(R.string.fn_chk_frozen_bad, R.string.fn_chk_frozen_bad_desc);
            case "paused":
                return good ? two(R.string.fn_chk_paused_ok, 0) : two(R.string.fn_chk_paused_bad, R.string.fn_chk_paused_bad_desc);
            case "muted":
                return good ? two(R.string.fn_chk_muted_ok, 0) : two(R.string.fn_chk_muted_bad, R.string.fn_chk_muted_bad_desc);
            case "digest":
                return two(R.string.fn_chk_digest, R.string.fn_chk_digest_desc);
            case "notifications":
                return good ? two(R.string.fn_chk_notif_ok, 0) : two(R.string.fn_chk_notif_bad, R.string.fn_chk_notif_bad_desc);
            case "full_screen":
                if ("not_asked".equals(detail)) return two(R.string.fn_chk_fsi_none, R.string.fn_chk_fsi_none_desc);
                return good ? two(R.string.fn_chk_fsi_ok, R.string.fn_chk_fsi_ok_desc) : two(R.string.fn_chk_fsi_bad, R.string.fn_chk_fsi_bad_desc);
            case "call_channel": {
                if ("never".equals(detail)) return two(R.string.fn_chk_channel_never, R.string.fn_chk_channel_never_desc);
                String[] parts = detail.split("\\|");
                if (parts.length == 2) {
                    return new String[]{getString(R.string.fn_chk_channel_seen), getString(R.string.fn_chk_channel_seen_desc, ago(parts[1]))};
                }
                String channel = parts.length > 0 ? parts[0] : "";
                String when = parts.length > 2 ? ago(parts[2]) : "";
                if (good) return new String[]{getString(R.string.fn_chk_channel_ok), getString(R.string.fn_chk_channel_ok_desc, channel, when)};
                if ("bad".equals(state)) return new String[]{getString(R.string.fn_chk_channel_off), getString(R.string.fn_chk_channel_off_desc, channel)};
                return new String[]{getString(R.string.fn_chk_channel_low), getString(R.string.fn_chk_channel_low_desc, channel)};
            }
            case "background":
                return two(R.string.fn_chk_background_bad, R.string.fn_chk_background_bad_desc);
            case "battery":
                return good ? two(R.string.fn_chk_battery_ok, 0) : two(R.string.fn_chk_battery_warn, R.string.fn_chk_battery_warn_desc);
            case "overlay":
                return good ? two(R.string.fn_chk_overlay_ok, 0) : two(R.string.fn_chk_overlay_warn, R.string.fn_chk_overlay_warn_desc);
            case "ringer":
                if (good) return two(R.string.fn_chk_ringer_ok, 0);
                if ("vibrate".equals(detail)) return two(R.string.fn_chk_ringer_vibrate, R.string.fn_chk_ringer_desc);
                return two(R.string.fn_chk_ringer_silent, R.string.fn_chk_ringer_desc);
            case "dnd":
                return good ? two(R.string.fn_chk_dnd_ok, 0) : two(R.string.fn_chk_dnd_on, R.string.fn_chk_dnd_on_desc);
            case "maker":
                return new String[]{getString(R.string.fn_chk_maker, detail.isEmpty() ? Build.MANUFACTURER : detail),
                        getString(R.string.fn_chk_maker_desc)};
            default:
                return new String[]{id, state};
        }
    }

    private String[] two(int title, int summary) {
        return new String[]{getString(title), summary == 0 ? null : getString(summary)};
    }

    private String ago(String millis) {
        try {
            return ago(Long.parseLong(millis));
        } catch (NumberFormatException e) {
            return "";
        }
    }

    private void fix(String fix) {
        String pkg = pkg();
        switch (fix) {
            case "unfreeze":
            case "unpause":
            case "unmute":
            case "notifications": {
                Bundle r = work(FeatNotify.CALL_FIX, args("package", pkg, "fix", fix));
                if (succeeded(r)) recheck();
                break;
            }
            case "background":
            case "overlay":
            case "full_screen":
                fixWithShizuku(pkg, fix);
                break;
            case "open_notifications":
                openWork("notifications", pkg);
                break;
            case "open_battery":
                openWork("battery", null);
                break;
            case "open_sound":
                openPersonal(new Intent(Settings.ACTION_SOUND_SETTINGS));
                break;
            case "open_dnd":
                // Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS; a sound settings screen if missing
                openPersonal(new Intent("android.settings.ZEN_MODE_PRIORITY_SETTINGS"));
                break;
            case "guide":
                ((SettingsActivity) requireActivity()).openPage(new BatteryGuidePage());
                break;
            default:
                break;
        }
    }

    private void openWork(String target, String pkg) {
        mRecheck = true;
        expectReturn();
        Utility.openWorkProfileSettings(requireContext(), target, pkg);
    }

    private void openPersonal(Intent intent) {
        mRecheck = true;
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(Settings.ACTION_SOUND_SETTINGS));
            } catch (RuntimeException e2) {
                toast(getString(R.string.settings_screen_unavailable));
            }
        }
    }

    // Background, overlay and full-screen notifications are app ops: only the shell can set them
    // for another app. Without Shizuku the user switches them on in the work profile: the app's
    // own full-screen switch, or the app's page for the other two.
    private void fixWithShizuku(String pkg, String fix) {
        boolean fullScreen = "full_screen".equals(fix);
        String manual = fullScreen ? "full_screen" : "app_details";
        boolean shizuku = net.typeblog.shelter.util.SettingsManager.getInstance().getShizukuCloneEnabled()
                && ShizukuHelper.isAvailable();
        if (!shizuku) {
            // The full-screen switch speaks for itself; the app's page needs a word on where to look
            if (!fullScreen) message(getString(R.string.fn_call_manual_title), getString(R.string.fn_call_manual_desc));
            openWork(manual, pkg);
            return;
        }
        ShizukuHelper.requestPermission(allowed -> {
            if (!isAdded()) return;
            if (!allowed) {
                openWork(manual, pkg);
                return;
            }
            int user = FeatNotify.workUserId(requireContext());
            String op = FeatNotify.callFixOp(fix);
            if (user < 0 || op == null) {
                openWork(manual, pkg);
                return;
            }
            ShizukuHelper.runInShell("call check " + fix, shell -> shell.setAppOp(pkg, user, op, "allow"), (success, output) -> {
                if (!isAdded()) return;
                if (success) {
                    toast(getString(R.string.fn_call_fixed));
                    recheck();
                } else {
                    openWork(manual, pkg);
                }
            });
        });
    }
}
