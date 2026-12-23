package net.typeblog.shelter.ui;

import androidx.appcompat.app.AlertDialog;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.Updater;
import net.typeblog.shelter.util.LocalStorageManager;

// What the main screen says about new versions of Shelter when it opens:
// - once, that Shelter now looks for them by itself. It goes online for that, so nothing is
//   looked for before the user has read this; "Leave it off" keeps it as it was.
// - when a new version is known but no notification could say so (they are switched off): the
//   news itself, once for each version. The Plus tab's card says it in any case.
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
        if (r == null || Updater.told(r, Updater.PREF_NOTIFIED) || Updater.told(r, Updater.PREF_OFFERED)
                || Updater.told(r, Updater.PREF_SEEN) || Updater.told(r, Updater.PREF_CARD_HIDDEN)) return false;
        storage.setString(Updater.PREF_OFFERED, r.tag);
        String summary = r.summary();
        card(a, a.getString(R.string.update_available_title, r.tag),
                        summary.isEmpty() ? a.getString(R.string.update_available_desc) : summary)
                .setPositiveButton(ShortText.pick(a, R.string.update_hero_install, R.string.update_install),
                        (d, w) -> a.openPage("net.typeblog.shelter.ui.UpdatesPage", null))
                .setNegativeButton(R.string.plus_not_now, null)
                .show();
        return true;
    }

    // Only an answer counts: a window lost to a turned screen or a closed app comes back
    private static void offer(MainActivity a) {
        card(a, a.getString(R.string.update_offer_title), a.getString(R.string.update_offer_text))
                .setPositiveButton(R.string.hub_got_it, (d, w) -> {
                    LocalStorageManager.getInstance().setBoolean(Updater.PREF_AUTO, true);
                    // The first check (at once, or its alarm) after Android's question about
                    // notifications: the answer is there in a second, and its news must not be
                    // lost to a question still open
                    FirstRun.askNotifications(a, () -> Updater.onOpen(a));
                })
                .setNegativeButton(R.string.update_offer_off,
                        (d, w) -> LocalStorageManager.getInstance().setBoolean(Updater.PREF_AUTO, false))
                .setCancelable(false)
                .show();
    }

    // In a box that scrolls: with large letters, or on a phone held sideways, the end of the text,
    // and what it says about GitHub, would be cut off
    private static AlertDialog.Builder card(MainActivity a, String title, String text) {
        return PlusDialogs.scrollCard(a, R.drawable.ic_p_update, R.color.cat_update, title, text);
    }
}
