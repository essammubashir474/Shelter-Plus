package net.typeblog.shelter.ui;

import android.app.NotificationManager;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.Updater;
import net.typeblog.shelter.util.LocalStorageManager;

// What the main screen says about new versions of Shelter when it opens:
// - once, that Shelter now looks for them by itself. It goes online for that, so nothing is
//   looked for before the user has read this; "Leave it off" keeps it as it was.
// - when a new version is known but Shelter may not show notifications: the news itself, once
//   for each version. (With notifications the notification says it, and the Plus tab's card.)
final class UpdateNews {
    private UpdateNews() {
    }

    // Shows one of the two if it is time for it; false: nothing shown
    static boolean maybeShow(MainActivity a) {
        // Another window is open already, or a page was opened over the main screen: next time
        if (a.isFinishing() || a.isDestroyed() || !a.hasWindowFocus()) return false;
        LocalStorageManager storage = LocalStorageManager.getInstance();
        if (!storage.contains(Updater.PREF_AUTO)) {
            offer(a);
            return true;
        }
        Updater.Release r = Updater.auto() ? Updater.known(a) : null;
        if (r == null || notificationsAllowed(a) || r.tag.equals(storage.getString(Updater.PREF_OFFERED, ""))
                || r.tag.equals(storage.getString(Updater.PREF_SEEN, ""))) return false;
        storage.setString(Updater.PREF_OFFERED, r.tag);
        String summary = r.summary();
        PlusDialogs.card(a, R.drawable.ic_p_update, R.color.cat_update,
                        a.getString(R.string.update_available_title, r.tag),
                        summary.isEmpty() ? a.getString(R.string.update_available_desc) : summary)
                .setPositiveButton(ShortText.pick(a, R.string.update_hero_install, R.string.update_install),
                        (d, w) -> a.openPage("net.typeblog.shelter.ui.UpdatesPage", null))
                .setNegativeButton(R.string.plus_not_now, null)
                .show();
        return true;
    }

    // Only an answer counts: a window lost to a turned screen or a closed app comes back
    private static void offer(MainActivity a) {
        PlusDialogs.card(a, R.drawable.ic_p_update, R.color.cat_update,
                        a.getString(R.string.update_offer_title), a.getString(R.string.update_offer_text))
                .setPositiveButton(R.string.hub_got_it, (d, w) -> {
                    LocalStorageManager.getInstance().setBoolean(Updater.PREF_AUTO, true);
                    Updater.schedule(a);
                    Updater.onOpen(a);
                    FirstRun.askNotifications(a, null);
                })
                .setNegativeButton(R.string.update_offer_off,
                        (d, w) -> LocalStorageManager.getInstance().setBoolean(Updater.PREF_AUTO, false))
                .setCancelable(false)
                .show();
    }

    private static boolean notificationsAllowed(MainActivity a) {
        NotificationManager nm = a.getSystemService(NotificationManager.class);
        return nm == null || nm.areNotificationsEnabled();
    }
}
