package net.typeblog.shelter.receivers;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import net.typeblog.shelter.util.ShortcutKeeper;

// Android sends this when the home screen app has really added a shortcut Shelter asked for
// (ShortcutKeeper.whenPinned). Not when the user cancelled: such a shortcut was never on the
// home screen, so it must not be remembered and later shown as "missing".
public class ShortcutPinnedReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        ShortcutKeeper.onPinned(intent);
    }
}
