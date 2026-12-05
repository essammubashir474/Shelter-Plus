package net.typeblog.shelter.ui;

import android.app.Activity;

import net.typeblog.shelter.util.LocalStorageManager;

// First run after the set-up wizard: a welcome, then "what is the work profile for?" (spec 7).
// STUB with the final signatures, so the Plus tab and the pages can call it; the first-run
// work (agent C) fills in the bodies.
final class FirstRun {
    private FirstRun() {
    }

    static final String PREF_FRESH = "plus_fresh_install", PREF_WELCOME = "plus_welcome_pending",
            PREF_START_HIDDEN = "plus_start_hidden", PREF_NEW_LOOK_SEEN = "plus_new_look_seen",
            PREF_OPEN_TAB = "plus_open_tab";

    // After the set-up wizard succeeded (stub: does nothing yet)
    static void markFreshInstall() {
    }

    // Shows the welcome once while it is pending (stub: does nothing yet)
    static void maybeWelcome(MainActivity a) {
    }

    // The goal tiles. Stub: opens the goal page of the set-up guide, where a goal can be chosen.
    static void chooseGoal(MainActivity a) {
        if (a == null || a.isFinishing()) return;
        a.showTab(2);
        a.openPage("net.typeblog.shelter.ui.GuideGoalPage", null);
    }

    // From a settings page: go back to the main screen on one of its tabs (0 Personal, 1 Work,
    // 2 Plus). MainActivity switches to it when it comes back.
    static void openTab(Activity from, int tab) {
        LocalStorageManager.getInstance().setInt(PREF_OPEN_TAB, tab);
        from.finish();
    }
}
