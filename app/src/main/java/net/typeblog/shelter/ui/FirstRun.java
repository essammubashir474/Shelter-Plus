package net.typeblog.shelter.ui;

import android.app.Activity;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.LocalStorageManager;

// First run after the set-up wizard (spec 7): a welcome card, then "what is the work profile
// for?" as six tiles. The answer opens the goal's checklist (GuideGoalPage). Only a set-up that
// just succeeded starts it, so people who had Shelter before never see it.
final class FirstRun {
    private FirstRun() {
    }

    static final String PREF_FRESH = "plus_fresh_install", PREF_WELCOME = "plus_welcome_pending",
            PREF_START_HIDDEN = "plus_start_hidden", PREF_NEW_LOOK_SEEN = "plus_new_look_seen",
            PREF_OPEN_TAB = "plus_open_tab";

    private static final String GOAL_PAGE = "net.typeblog.shelter.ui.GuideGoalPage";

    // After the set-up wizard succeeded: simple view for the new user, the welcome on the next
    // main screen, and no "new look" note (there is no old look to explain)
    static void markFreshInstall() {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        storage.setBoolean(PREF_FRESH, true);
        ListStyle.setSimple(true);
        storage.setBoolean(PREF_WELCOME, true);
        storage.setBoolean(PREF_NEW_LOOK_SEEN, true);
    }

    static boolean welcomePending() {
        return LocalStorageManager.getInstance().getBoolean(PREF_WELCOME, false);
    }

    // Shows the welcome once while it is pending. It is cleared before it shows, so it never
    // comes back, not even after a restart of the app. "Not now" leaves the set-up card waiting
    // on the Plus tab.
    static void maybeWelcome(MainActivity a) {
        if (a == null || a.isFinishing() || a.isDestroyed()) return;
        if (!welcomePending()) return;
        LocalStorageManager.getInstance().setBoolean(PREF_WELCOME, false);
        PlusDialogs.card(a, R.drawable.ic_p_work, R.color.cat_guide,
                        a.getString(R.string.welcome_title), a.getString(R.string.welcome_text))
                .setPositiveButton(R.string.welcome_choose, (d, w) -> chooseGoal(a))
                .setNegativeButton(R.string.plus_not_now, null)
                .show();
    }

    // The goal tiles. A choice opens the Plus tab and the goal's checklist, which sets the goal.
    static void chooseGoal(MainActivity a) {
        if (a == null || a.isFinishing() || a.isDestroyed()) return;
        String[] goals = GuideGoalPage.GOALS;
        CharSequence[] labels = new CharSequence[goals.length];
        for (int i = 0; i < goals.length; i++) labels[i] = GuideGoalPage.goalTile(a, goals[i]);
        PlusDialogs.tiles(a, R.drawable.ic_p_sparkle, R.color.cat_guide, a.getString(R.string.guide_goal_lead),
                a.getString(R.string.welcome_goal_text), labels, -1, which -> {
                    if (a.isFinishing() || a.isDestroyed()) return;
                    a.showTab(2);
                    Bundle args = new Bundle();
                    args.putString(GuideGoalPage.ARG_SET_GOAL, goals[which]);
                    a.openPage(GOAL_PAGE, args);
                });
    }

    // From a settings page: go back to the main screen on one of its tabs (0 Personal, 1 Work,
    // 2 Plus). MainActivity switches to it when it comes back.
    static void openTab(Activity from, int tab) {
        LocalStorageManager.getInstance().setInt(PREF_OPEN_TAB, tab);
        from.finish();
    }
}
