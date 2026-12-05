package net.typeblog.shelter.ui;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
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
            PREF_OPEN_TAB = "plus_open_tab", PREF_NOTIFICATIONS_ASKED = "plus_notifications_asked";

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
        // However the card is closed, the question about notifications comes next (once)
        PlusDialogs.card(a, R.drawable.ic_p_work, R.color.cat_guide,
                        a.getString(R.string.welcome_title), a.getString(R.string.welcome_text))
                .setPositiveButton(R.string.welcome_choose, (d, w) -> askNotifications(a, () -> chooseGoal(a)))
                .setNegativeButton(R.string.plus_not_now, (d, w) -> askNotifications(a, null))
                .setOnCancelListener(d -> askNotifications(a, null))
                .show();
    }

    // Once, after the welcome card (Android 13 and later): Shelter Plus tells about frozen apps
    // and things that need the user in notifications, which Android shows only once allowed.
    // One plain sentence first, then Android's own question. then (may be null) runs whatever
    // the answer, and right away when there is nothing to ask.
    static void askNotifications(MainActivity a, Runnable then) {
        if (a == null || a.isFinishing() || a.isDestroyed()) return;
        LocalStorageManager storage = LocalStorageManager.getInstance();
        if (Build.VERSION.SDK_INT < 33 || storage.getBoolean(PREF_NOTIFICATIONS_ASKED, false)
                || a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            if (then != null) then.run();
            return;
        }
        storage.setBoolean(PREF_NOTIFICATIONS_ASKED, true);
        Runnable next = () -> {
            if (then != null) then.run();
        };
        PlusDialogs.card(a, R.drawable.ic_p_notifications, R.color.cat_notifications,
                        a.getString(R.string.welcome_notifications_title), a.getString(R.string.welcome_notifications))
                .setPositiveButton(R.string.welcome_notifications_allow, (d, w) -> a.requestNotifications(then))
                .setNegativeButton(R.string.plus_not_now, (d, w) -> next.run())
                .setOnCancelListener(d -> next.run())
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
