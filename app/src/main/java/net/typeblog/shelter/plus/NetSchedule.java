package net.typeblog.shelter.plus;

import android.content.Context;
import android.os.Bundle;

import net.typeblog.shelter.services.BlockVpnService;

import java.util.Calendar;
import java.util.Set;

// Internet only at certain hours for chosen work apps (replaces "mobile data per app", which
// Android does not let an app control): outside the hours their connection is cut through
// Shelter's VPN slot.
public final class NetSchedule {
    private NetSchedule() {
    }

    static final String PREF_APPS = "plus_net_sched_apps";
    static final String PREF_FROM = "plus_net_sched_from";   // minute of day the block starts
    static final String PREF_TO = "plus_net_sched_to";       // minute of day it ends
    static final String ACTION = "net.typeblog.shelter.plus.NET_SCHEDULE";

    static boolean inWindow() {
        int from = Plus.store().getInt(PREF_FROM, -1), to = Plus.store().getInt(PREF_TO, -1);
        if (from < 0 || to < 0 || from == to) return false;
        Calendar c = Calendar.getInstance();
        int now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        return from < to ? (now >= from && now < to) : (now >= from || now < to);
    }

    // Apps cut off right now by the schedule
    public static Set<String> blockedNow() {
        return inWindow() ? Plus.getSet(PREF_APPS) : new java.util.HashSet<>();
    }

    static void schedule(Context context) {
        android.app.PendingIntent a = Plus.alarmIntent(context, ACTION, "from", 0);
        android.app.PendingIntent b = Plus.alarmIntent(context, ACTION, "to", 0);
        Plus.cancelAlarm(context, a);
        Plus.cancelAlarm(context, b);
        int from = Plus.store().getInt(PREF_FROM, -1), to = Plus.store().getInt(PREF_TO, -1);
        if (from < 0 || to < 0 || Plus.getSet(PREF_APPS).isEmpty()) return;
        Plus.setAlarm(context, Plus.nextTimeOfDay(from), a);
        Plus.setAlarm(context, Plus.nextTimeOfDay(to), b);
    }

    static void onAlarm(Context context) {
        BlockVpnService.apply(context);
        schedule(context);
    }

    static Bundle handle(Context context, Bundle args) {
        if (args.containsKey("packages")) {
            Plus.putSet(PREF_APPS, Plus.setOf(args.getStringArray("packages")));
            Plus.store().setInt(PREF_FROM, args.getInt("from", -1));
            Plus.store().setInt(PREF_TO, args.getInt("to", -1));
            schedule(context);
            String err = BlockVpnService.apply(context);
            if (err != null) return PlusCommands.error(err);
        }
        Bundle r = PlusCommands.ok();
        r.putStringArray("packages", Plus.toArray(Plus.getSet(PREF_APPS)));
        r.putInt("from", Plus.store().getInt(PREF_FROM, -1));
        r.putInt("to", Plus.store().getInt(PREF_TO, -1));
        r.putBoolean("now", inWindow());
        return r;
    }
}
