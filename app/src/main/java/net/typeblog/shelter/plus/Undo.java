package net.typeblog.shelter.plus;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import net.typeblog.shelter.R;

import java.util.Collection;

// After automation froze or unfroze apps, a notification offers to undo it for a minute
public final class Undo {
    private Undo() {
    }

    static final String PREF_ENABLED = "plus_undo";

    public static boolean enabled() {
        return Plus.store().getBoolean(PREF_ENABLED, true);
    }

    public static void offer(Context context, Collection<String> frozen, Collection<String> unfrozen) {
        if (!enabled() || (frozen.isEmpty() && unfrozen.isEmpty())) return;
        Intent intent = new Intent(context, PlusReceiver.class).setAction(PlusReceiver.ACTION_UNDO);
        intent.putExtra("frozen", Plus.toArray(frozen));
        intent.putExtra("unfrozen", Plus.toArray(unfrozen));
        PendingIntent pi = PendingIntent.getBroadcast(context, 0x5e17, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text;
        if (!frozen.isEmpty() && !unfrozen.isEmpty()) {
            text = context.getString(R.string.undo_both, frozen.size(), unfrozen.size());
        } else if (!frozen.isEmpty()) {
            text = context.getString(R.string.undo_frozen, frozen.size());
        } else {
            text = context.getString(R.string.undo_unfrozen, unfrozen.size());
        }
        PlusNotify.postWithAction(context, PlusNotify.ID_UNDO, context.getString(R.string.undo_title), text,
                context.getString(R.string.undo_action), pi, 60_000L);
    }

    static void undo(Context context, Intent intent) {
        String[] frozen = intent.getStringArrayExtra("frozen");
        String[] unfrozen = intent.getStringArrayExtra("unfrozen");
        if (frozen != null) Plus.setFrozen(context, Plus.setOf(frozen), false);
        if (unfrozen != null) Plus.setFrozen(context, Plus.setOf(unfrozen), true);
        PlusNotify.cancel(context, PlusNotify.ID_UNDO);
    }
}
