package net.typeblog.shelter.plus;

import android.content.Context;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Modes: named sets of work apps that switch together (Work, Weekend, Kids...). Switching to a
// mode unfreezes its apps and freezes the apps of the other modes. Apps that belong to no mode
// are never touched. Stored and applied inside the work profile; the personal apps of a mode are
// applied by the main profile through Shizuku.
public final class Modes {
    private Modes() {
    }

    static final String PREF_MODES = "plus_modes";
    static final String PREF_CURRENT = "plus_mode_current";
    static final String ACTION_SCHEDULE = "net.typeblog.shelter.plus.MODE_SCHEDULE";

    public static final class Mode {
        public String id, name;
        public int color;
        public Set<String> apps = new HashSet<>(), personal = new HashSet<>();
        public boolean kids;
        // Schedule: minute of day (-1 = none) and days (bit 0 = Monday ... bit 6 = Sunday)
        public int minute = -1, days = 0x7f;
        // What the mode also changes on the phone (personal side: ringer, Do Not Disturb,
        // brightness, media volume), as JSON; see AutoPhone. "" = nothing.
        public String phone = "";
        // App settings the mode changes while it is on ("mode filters"): JSON object of
        // package -> settings; see AutoConfigs. "" = none.
        public String filters = "";

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("name", name);
            o.put("color", color);
            o.put("apps", new JSONArray(apps));
            o.put("personal", new JSONArray(personal));
            o.put("kids", kids);
            o.put("minute", minute);
            o.put("days", days);
            if (!phone.isEmpty()) o.put("phone", phone);
            if (!filters.isEmpty()) o.put("filters", filters);
            return o;
        }

        static Mode fromJson(JSONObject o) throws JSONException {
            Mode m = new Mode();
            m.id = o.getString("id");
            m.name = o.optString("name", "?");
            m.color = o.optInt("color", 0);
            JSONArray apps = o.optJSONArray("apps");
            if (apps != null) for (int i = 0; i < apps.length(); i++) m.apps.add(apps.getString(i));
            JSONArray personal = o.optJSONArray("personal");
            if (personal != null) for (int i = 0; i < personal.length(); i++) m.personal.add(personal.getString(i));
            m.kids = o.optBoolean("kids", false);
            m.minute = o.optInt("minute", -1);
            m.days = o.optInt("days", 0x7f);
            m.phone = o.optString("phone", "");
            m.filters = o.optString("filters", "");
            return m;
        }

        // For plus.modes and Shelter's pages. The app settings a mode changes can hold private
        // things (accounts, server addresses), so only the apps they are for are listed here;
        // the settings themselves need plus.appConfigGet (behind "delete or expose data").
        Bundle toBundle() {
            Bundle b = new Bundle();
            b.putString("id", id);
            b.putString("name", name);
            b.putInt("color", color);
            b.putStringArray("apps", Plus.toArray(apps));
            b.putStringArray("personal", Plus.toArray(personal));
            b.putBoolean("kids", kids);
            b.putInt("minute", minute);
            b.putInt("days", days);
            b.putString("phone", phone);
            b.putStringArray("filterPackages", filterPackages());
            return b;
        }

        String[] filterPackages() {
            List<String> out = new ArrayList<>();
            if (filters.isEmpty()) return new String[0];
            try {
                JSONObject o = new JSONObject(filters);
                java.util.Iterator<String> keys = o.keys();
                while (keys.hasNext()) out.add(keys.next());
            } catch (JSONException e) {
                // Broken: none
            }
            return out.toArray(new String[0]);
        }

        static Mode fromBundle(Bundle b) {
            Mode m = new Mode();
            m.id = b.getString("id");
            m.name = b.getString("name", "?");
            m.color = b.getInt("color");
            m.apps = Plus.setOf(b.getStringArray("apps"));
            m.personal = Plus.setOf(b.getStringArray("personal"));
            m.kids = b.getBoolean("kids");
            m.minute = b.getInt("minute", -1);
            m.days = b.getInt("days", 0x7f);
            m.phone = b.getString("phone", "");
            m.filters = b.getString("filters", "");
            return m;
        }
    }

    public static List<Mode> all() {
        List<Mode> modes = new ArrayList<>();
        JSONArray array = Plus.getArray(PREF_MODES);
        for (int i = 0; i < array.length(); i++) {
            try {
                modes.add(Mode.fromJson(array.getJSONObject(i)));
            } catch (JSONException e) {
                DebugLog.e("Broken mode", e);
            }
        }
        return modes;
    }

    static void save(List<Mode> modes) {
        JSONArray array = new JSONArray();
        for (Mode m : modes) {
            try {
                array.put(m.toJson());
            } catch (JSONException e) {
                DebugLog.e("Could not save a mode", e);
            }
        }
        Plus.putArray(PREF_MODES, array);
    }

    public static Mode find(String id) {
        if (id == null) return null;
        for (Mode m : all()) if (m.id.equals(id)) return m;
        return null;
    }

    public static String current() {
        return Plus.store().getString(PREF_CURRENT, "");
    }

    // Is the mode that is on now a kids mode? Work profile only.
    public static boolean kidsOn() {
        Mode m = find(current());
        return m != null && m.kids;
    }

    // While a kids mode is on, Shelter's ad and tracker filter keeps running even when apps are
    // cut off from the internet (BlockVpnService). When a kids mode starts or ends, build
    // Shelter's VPN again so that this takes effect.
    private static void kidsChanged(Context context, boolean wasKids) {
        if (kidsOn() == wasKids) return;
        if (!Plus.store().getBoolean(DnsFilter.PREF_ON, false)) return;
        String err = net.typeblog.shelter.services.BlockVpnService.apply(context);
        if (err != null) DebugLog.d("Modes: could not update the filter for the kids mode: " + err);
    }

    // ---- commands ----

    static Bundle list() {
        Bundle result = PlusCommands.ok();
        ArrayList<Bundle> modes = new ArrayList<>();
        for (Mode m : all()) modes.add(m.toBundle());
        result.putParcelableArrayList("modes", modes);
        result.putString("current", current());
        return result;
    }

    // plus.modePut, from Shelter's pages and from automation apps. It never changes the app
    // settings a mode sets ("filters"): those can switch protections off or point an app at
    // another server, so they are only changed with plus.modeFilter, which needs "delete or
    // expose data".
    static Bundle put(Context context, Bundle args) {
        return put(context, args, false);
    }

    // withFilters: take the mode's "filters" from the arguments (mode filters, imports)
    static Bundle put(Context context, Bundle args, boolean withFilters) {
        Bundle in = args.getBundle("mode");
        if (in == null) return PlusCommands.error("Missing argument: mode (a JSON object in args)");
        boolean wasKids = kidsOn();
        Mode mode = Mode.fromBundle(in);
        if (!withFilters) mode.filters = "";
        if (mode.id == null || mode.id.isEmpty()) mode.id = Long.toString(System.currentTimeMillis(), 36);
        List<Mode> modes = all();
        boolean replaced = false;
        String oldFilters = "";
        for (int i = 0; i < modes.size(); i++) {
            if (modes.get(i).id.equals(mode.id)) {
                oldFilters = modes.get(i).filters;
                // A mode sent without its phone settings or app settings keeps the ones it had
                if (in == null || !in.containsKey("phone")) mode.phone = modes.get(i).phone;
                if (!withFilters || in == null || !in.containsKey("filters")) mode.filters = oldFilters;
                modes.set(i, mode);
                replaced = true;
            }
        }
        if (!replaced) modes.add(mode);
        save(modes);
        // The mode that is on now: its changed app settings take effect right away
        if (mode.id.equals(current()) && !mode.filters.equals(oldFilters)) {
            AutoConfigs.applyModeFilters(context, mode);
        }
        schedule(context);
        kidsChanged(context, wasKids);
        Bundle result = PlusCommands.ok();
        result.putString("id", mode.id);
        return result;
    }

    static Bundle delete(Context context, String id) {
        boolean wasKids = kidsOn();
        List<Mode> modes = all();
        List<Mode> kept = new ArrayList<>();
        for (Mode m : modes) if (!m.id.equals(id)) kept.add(m);
        save(kept);
        if (id.equals(current())) Plus.store().setString(PREF_CURRENT, "");
        // "During meetings" had this mode: off, as its page showed it anyway
        if (id.equals(Plus.store().getString(Focus.PREF_CAL_MODE, ""))) Focus.setCalendarMode(context, "");
        // App settings the deleted mode changed go back to what they were
        AutoConfigs.applyModeFilters(context, find(current()));
        schedule(context);
        kidsChanged(context, wasKids);
        return PlusCommands.ok();
    }

    // No mode any more, without what apply("") does (unfreeze every app of every mode): only the
    // apps given are frozen and unfrozen. The calendar uses this to put back what a work event
    // changed when no mode was on before it.
    static void leave(Context context, Set<String> freeze, Set<String> unfreeze) {
        boolean wasKids = kidsOn();
        List<String> frozen = Plus.setFrozen(context, freeze, true);
        List<String> unfrozen = Plus.setFrozen(context, unfreeze, false);
        // The app settings the mode changed go back to what they were
        AutoConfigs.applyModeFilters(context, null);
        Undo.offer(context, frozen, unfrozen);
        Plus.store().setString(PREF_CURRENT, "");
        Stats.count(Stats.MODE_SWITCHES, 1);
        DebugLog.d("Modes: switched to none (" + unfrozen.size() + " unfrozen, " + frozen.size() + " frozen)");
        PlusConditions.changed(context);
        kidsChanged(context, wasKids);
    }

    // Switch to a mode ("" = no mode: unfreeze every app of every mode).
    // Returns the personal apps the main profile should freeze and unfreeze.
    static Bundle apply(Context context, String id, boolean byAutomation) {
        return apply(context, id, byAutomation, true);
    }

    // tellMain: also switch the mode's personal apps, through the main profile (Shelter's own
    // Modes page does that itself, with a chance to ask for Shizuku)
    static Bundle apply(Context context, String id, boolean byAutomation, boolean tellMain) {
        List<Mode> modes = all();
        Mode target = null;
        for (Mode m : modes) if (m.id.equals(id)) target = m;
        if (!id.isEmpty() && target == null) return PlusCommands.error("Unknown mode");
        boolean wasKids = kidsOn();

        Set<String> managed = new HashSet<>(), managedPersonal = new HashSet<>();
        for (Mode m : modes) {
            managed.addAll(m.apps);
            managedPersonal.addAll(m.personal);
        }
        Set<String> wanted = target == null ? managed : target.apps;
        Set<String> toFreeze = new HashSet<>(managed);
        toFreeze.removeAll(wanted);
        List<String> unfrozen = Plus.setFrozen(context, wanted, false);
        List<String> frozen = Plus.setFrozen(context, toFreeze, true);
        // Mode filters: the app settings of the new mode, and the old ones back for the rest
        AutoConfigs.applyModeFilters(context, target);
        if (byAutomation) Undo.offer(context, frozen, unfrozen);
        Plus.store().setString(PREF_CURRENT, id);
        Stats.count(Stats.MODE_SWITCHES, 1);
        DebugLog.d("Modes: switched to " + (target == null ? "none" : target.name)
                + " (" + unfrozen.size() + " unfrozen, " + frozen.size() + " frozen)");

        Bundle result = PlusCommands.ok();
        Set<String> personalOn = target == null ? managedPersonal : target.personal;
        Set<String> personalOff = new HashSet<>(managedPersonal);
        personalOff.removeAll(personalOn);
        result.putStringArray("personalOn", Plus.toArray(personalOn));
        result.putStringArray("personalOff", Plus.toArray(personalOff));
        result.putBoolean("kids", target != null && target.kids);
        result.putString("name", target == null ? "" : target.name);
        String phone = target == null ? "" : target.phone;
        result.putString("phone", phone);
        PlusConditions.changed(context);
        kidsChanged(context, wasKids);
        if (tellMain && (!personalOn.isEmpty() || !personalOff.isEmpty())) {
            Bundle personal = new Bundle();
            personal.putStringArray("on", Plus.toArray(personalOn));
            personal.putStringArray("off", Plus.toArray(personalOff));
            if (!Link.send("personal_apps", personal)) {
                DebugLog.d("Modes: personal apps not switched (no link to the main profile)");
            }
        }
        // The phone settings of the mode are changed by the personal side (see FeatAuto.onLinkEvent)
        if (tellMain && !phone.isEmpty()) {
            Bundle b = new Bundle();
            b.putString("phone", phone);
            b.putString("name", target.name);
            Link.send(FeatAuto.LINK_PHONE, b);
        }
        return result;
    }

    // ---- schedules ----

    static void schedule(Context context) {
        for (Mode m : all()) {
            android.app.PendingIntent pi = Plus.alarmIntent(context, ACTION_SCHEDULE, m.id, 0);
            Plus.cancelAlarm(context, pi);
            if (m.minute < 0 || m.days == 0) continue;
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(Plus.nextTimeOfDay(m.minute));
            // Move forward to the next chosen weekday, a calendar day at a time: a day is not
            // always 24 hours long (summer time), and the time of day must stay put
            for (int i = 0; i < 7 && !dayChosen(m.days, cal.getTimeInMillis()); i++) {
                cal.add(Calendar.DAY_OF_YEAR, 1);
                Plus.setTimeOfDay(cal, m.minute);
            }
            Plus.setAlarm(context, cal.getTimeInMillis(), pi);
        }
    }

    static boolean dayChosen(int days, long time) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(time);
        // Calendar: SUNDAY=1 ... SATURDAY=7; our bits: Monday=0 ... Sunday=6
        int bit = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        return (days & (1 << bit)) != 0;
    }

    static void onAlarm(Context context, String id) {
        Mode mode = find(id);
        if (mode != null && dayChosen(mode.days, System.currentTimeMillis())) {
            apply(context, id, true);
        }
        schedule(context);
    }
}
