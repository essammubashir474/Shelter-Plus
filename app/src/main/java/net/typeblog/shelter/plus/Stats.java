package net.typeblog.shelter.plus;

import android.os.Bundle;

import net.typeblog.shelter.R;

// Counters for the statistics page and the achievements. Each profile keeps its own; the page
// adds the two up. Nothing leaves the phone.
public final class Stats {
    private Stats() {
    }

    public static final String FREEZES = "stat_freezes";
    public static final String UNFREEZES = "stat_unfreezes";
    public static final String FOCUS_MINUTES = "stat_focus_minutes";
    public static final String FOCUS_SESSIONS = "stat_focus_sessions";
    public static final String MODE_SWITCHES = "stat_mode_switches";
    public static final String CLONES = "stat_clones";
    public static final String LIMITS_REACHED = "stat_limits_reached";
    public static final String QUARANTINED = "stat_quarantined";
    public static final String FILES_SENT = "stat_files_sent";
    public static final String BLOCKED_LOOKUPS = "stat_blocked_lookups";
    public static final String SHAKES = "stat_shakes";
    public static final String FIRST_USE = "stat_first_use";

    public static final String[] ALL = {FREEZES, UNFREEZES, FOCUS_MINUTES, FOCUS_SESSIONS, MODE_SWITCHES,
            CLONES, LIMITS_REACHED, QUARANTINED, FILES_SENT, BLOCKED_LOOKUPS, SHAKES};

    public static synchronized void count(String key, long amount) {
        try {
            Plus.store().setLong(key, Plus.store().getLong(key, 0) + amount);
            if (Plus.store().getLong(FIRST_USE, 0) == 0) Plus.store().setLong(FIRST_USE, System.currentTimeMillis());
        } catch (RuntimeException e) {
            // Statistics never get in the way
        }
    }

    // Apps frozen or unfrozen outside Plus.setFrozen: how many really changed state
    public static void frozen(boolean frozen, int apps) {
        if (apps > 0) count(frozen ? FREEZES : UNFREEZES, apps);
    }

    // Freezes or unfreezes one app the classic way (the screen-lock freeze, shortcuts, the widget,
    // "Freeze my list"), and counts it when its state really changed. The look at the old state is
    // for the count alone, so it may fail without stopping the freeze. Returns what Android said.
    public static boolean setHiddenCounted(android.app.admin.DevicePolicyManager dpm,
                                           android.content.ComponentName admin, String pkg, boolean hidden) {
        boolean was = hidden;
        try {
            was = dpm.isApplicationHidden(admin, pkg);
        } catch (RuntimeException e) {
            // Not counted then
        }
        boolean done = dpm.setApplicationHidden(admin, pkg, hidden);
        if (done && was != hidden) frozen(hidden, 1);
        return done;
    }

    public static Bundle all() {
        Bundle bundle = new Bundle();
        for (String key : ALL) bundle.putLong(key, Plus.store().getLong(key, 0));
        bundle.putLong(FIRST_USE, Plus.store().getLong(FIRST_USE, 0));
        return bundle;
    }

    // ---- achievements: a counter reaching a number ----

    public static final class Achievement {
        public final String counter;
        public final long target;
        public final int title, desc;

        Achievement(String counter, long target, int title, int desc) {
            this.counter = counter;
            this.target = target;
            this.title = title;
            this.desc = desc;
        }
    }

    public static final Achievement[] ACHIEVEMENTS = {
            new Achievement(FREEZES, 1, R.string.ach_first_freeze, R.string.ach_first_freeze_desc),
            new Achievement(FREEZES, 100, R.string.ach_freezer, R.string.ach_freezer_desc),
            new Achievement(FREEZES, 1000, R.string.ach_ice_age, R.string.ach_ice_age_desc),
            new Achievement(FOCUS_SESSIONS, 1, R.string.ach_first_focus, R.string.ach_first_focus_desc),
            new Achievement(FOCUS_MINUTES, 600, R.string.ach_deep_work, R.string.ach_deep_work_desc),
            new Achievement(MODE_SWITCHES, 10, R.string.ach_shapeshifter, R.string.ach_shapeshifter_desc),
            new Achievement(CLONES, 5, R.string.ach_collector, R.string.ach_collector_desc),
            new Achievement(QUARANTINED, 1, R.string.ach_quarantine, R.string.ach_quarantine_desc),
            new Achievement(LIMITS_REACHED, 1, R.string.ach_limit, R.string.ach_limit_desc),
            new Achievement(FILES_SENT, 10, R.string.ach_courier, R.string.ach_courier_desc),
            new Achievement(BLOCKED_LOOKUPS, 1000, R.string.ach_wall, R.string.ach_wall_desc),
            new Achievement(SHAKES, 1, R.string.ach_shake, R.string.ach_shake_desc),
    };
}
