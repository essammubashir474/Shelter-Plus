package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

// Main profile: the last state the work profile reported, for automation apps that wait for a
// Shelter condition ("mode is Work", "a focus session is running")
public final class PlusConditionsMain {
    private PlusConditionsMain() {
    }

    static final String PREF_MODE = "plus_state_mode";
    static final String PREF_FOCUS_UNTIL = "plus_state_focus_until";
    static final String PREF_KIDS = "plus_state_kids";

    static final String PREF_MINUTES = "plus_state_minutes_today";
    static final String PREF_MINUTES_DAY = "plus_state_minutes_day";
    public static final String PREF_COUNTS = "plus_state_counts";

    public static void onState(Context context, Bundle data) {
        // Events for automation apps: what changed since the last report
        String oldMode = mode();
        boolean oldFocus = focusRunning();
        String newMode = data.getString("mode", "");
        boolean newFocus = data.getLong("focusUntil") > System.currentTimeMillis();
        if (!oldMode.equals(newMode)) {
            Bundle ev = new Bundle();
            ev.putString("mode", newMode);
            ev.putString("previous", oldMode);
            ev.putBoolean("kids", data.getBoolean("kids"));
            Api.emit(context, "mode_changed", ev);
        }
        if (oldFocus != newFocus) {
            Bundle ev = new Bundle();
            ev.putLong("until", data.getLong("focusUntil"));
            Api.emit(context, newFocus ? "focus_started" : "focus_ended", ev);
        }
        Plus.store().setString(PREF_MODE, data.getString("mode", ""));
        Plus.store().setLong(PREF_FOCUS_UNTIL, data.getLong("focusUntil"));
        if (data.containsKey("kids")) Plus.store().setBoolean(PREF_KIDS, data.getBoolean("kids"));
        if (data.containsKey("minutesToday")) {
            Plus.store().setLong(PREF_MINUTES, data.getLong("minutesToday"));
            Plus.store().setString(PREF_MINUTES_DAY, Plus.today());
        }
        Bundle counts = data.getBundle("counts");
        if (counts != null) {
            org.json.JSONObject o = new org.json.JSONObject();
            for (String k : counts.keySet()) {
                try {
                    o.put(k, counts.getInt(k));
                } catch (org.json.JSONException e) {
                    // Skip
                }
            }
            String json = o.toString();
            if (!json.equals(Plus.store().getString(PREF_COUNTS, "{}"))) {
                Plus.store().setString(PREF_COUNTS, json);
                net.typeblog.shelter.receivers.WorkAppsWidget.refresh(context);
            }
        }
        net.typeblog.shelter.receivers.PlusWidget.updateAll(context);
        net.typeblog.shelter.services.Tiles.refresh(context);
        // Ask automation apps to check our conditions again
        context.sendBroadcast(new Intent("com.twofortyfouram.locale.intent.action.REQUEST_QUERY")
                .putExtra("com.twofortyfouram.locale.intent.extra.ACTIVITY",
                        "net.typeblog.shelter.ui.PluginConditionActivity"));
    }

    public static String mode() {
        return Plus.store().getString(PREF_MODE, "");
    }

    // Whether the work profile last reported a kids mode
    public static boolean kidsMode() {
        return Plus.store().getBoolean(PREF_KIDS, false);
    }

    public static long focusUntil() {
        return Plus.store().getLong(PREF_FOCUS_UNTIL, 0);
    }

    // Minutes in work apps today, or -1 if unknown
    public static long minutesToday() {
        if (!Plus.today().equals(Plus.store().getString(PREF_MINUTES_DAY, ""))) return -1;
        return Plus.store().getLong(PREF_MINUTES, -1);
    }

    public static boolean focusRunning() {
        return Plus.store().getLong(PREF_FOCUS_UNTIL, 0) > System.currentTimeMillis();
    }
}
