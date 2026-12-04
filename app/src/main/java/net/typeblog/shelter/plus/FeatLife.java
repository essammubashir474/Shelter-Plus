package net.typeblog.shelter.plus;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

// Feature group: Contacts, files, two numbers, gig work and families (ideas 54-70 of list 3).
// Commands of this group are named "plus.<name>" (work profile) or "main.<name>" (personal side).
// Documented in docs/automation/life.md.
public final class FeatLife extends FeatureGroup {
    // ---- work profile ----
    public static final String CONTACTS_INFO = "plus.contactsInfo";
    public static final String CONTACTS_WRITE = "plus.contactsWrite";     // contacts (JSON), replace
    public static final String CONTACTS_CLEAR = "plus.contactsClear";
    public static final String BUSY_INFO = "plus.busyInfo";
    public static final String BUSY_WRITE = "plus.busyWrite";             // blocks (JSON)
    public static final String BUSY_CLEAR = "plus.busyClear";
    public static final String QUICK_SHARE = "plus.quickShare";           // on (optional)
    public static final String SIM_CHECK = "plus.simCheck";
    public static final String SIM_ALLOW = "plus.simAllowSms";            // package
    public static final String DRIVER_CHECK = "plus.driverCheck";         // package
    public static final String DRIVER_SETUP = "plus.driverSetup";         // package
    public static final String GAMES = "plus.games";
    public static final String OPEN_LIMIT = "plus.openLimit";             // package, opens (0 = none)
    public static final String MORE_TIME = "plus.moreTime";               // package, minutes and/or opens
    public static final String ASSISTED = "plus.assisted";                // (state only)
    public static final String ASSISTED_ON = "plus.assistedOn";
    public static final String ASSISTED_OFF = "plus.assistedOff";
    public static final String KIT_INFO = "plus.kitInfo";
    public static final String KIT_APPLY = "plus.kitApply";               // kit (JSON)
    public static final String KIT_LEAVE = "plus.kitLeave";

    // ---- personal side ----
    public static final String M_CONTACTS_CHOICE = "main.contactsChoice"; // keys, groups (optional)
    public static final String M_CONTACTS_SYNC = "main.contactsSync";
    public static final String M_BUSY_SYNC = "main.busySync";             // days, allDay (optional)
    public static final String M_P_LIMITS = "main.personalLimits";
    public static final String M_P_LIMIT = "main.personalLimit";          // package, minutes
    public static final String M_P_BEDTIME = "main.personalBedtime";      // packages, from, to
    public static final String M_P_MORE = "main.personalMoreTime";        // package, minutes
    public static final String M_P_RELEASE = "main.personalReleaseAll";
    public static final String M_P_CHECK = "main.personalCheck";
    public static final String M_HELPER = "main.helperShortcut";          // name, number

    @Override
    public Bundle handleWork(Context context, String method, Bundle args) {
        switch (method) {
            case CONTACTS_INFO:
                return LifeContacts.info(context);
            case CONTACTS_WRITE: {
                String json = args.getString("contacts");
                if (json == null) return PlusCommands.error("Missing argument: contacts");
                boolean replace = args.getBoolean("replace", true);
                if (args.getBoolean("background", false)) {
                    // Sent by an automation app through the personal side: nobody waits for it
                    Context app = context.getApplicationContext();
                    new Thread(() -> LifeContacts.write(app, json, replace)).start();
                    return PlusCommands.ok();
                }
                return LifeContacts.write(context, json, replace);
            }
            case CONTACTS_CLEAR:
                return LifeContacts.clear(context);
            case BUSY_INFO:
                return LifeBusy.info(context);
            case BUSY_WRITE: {
                String json = args.getString("blocks");
                if (json == null) return PlusCommands.error("Missing argument: blocks");
                if (args.getBoolean("background", false)) {
                    Context app = context.getApplicationContext();
                    new Thread(() -> LifeBusy.write(app, json)).start();
                    return PlusCommands.ok();
                }
                return LifeBusy.write(context, json);
            }
            case BUSY_CLEAR:
                return LifeBusy.clear(context);
            case QUICK_SHARE:
                return LifeChecks.quickShare(context, args);
            case SIM_CHECK:
                return LifeChecks.simCheck(context);
            case SIM_ALLOW:
                return LifeChecks.simAllow(context, args.getString("package"));
            case DRIVER_CHECK:
                return LifeChecks.driverCheck(context, args.getString("package"));
            case DRIVER_SETUP:
                return LifeChecks.driverSetup(context, args.getString("package"));
            case GAMES:
                return LifeChecks.games(context);
            case OPEN_LIMIT:
                if (!args.containsKey("opens")) return PlusCommands.error("Missing argument: opens");
                return Focus.setOpenLimit(context, args.getString("package"), args.getInt("opens"));
            case MORE_TIME:
                return Focus.grantMore(context, args.getString("package"), args.getInt("minutes", 0),
                        args.getInt("opens", 0));
            case ASSISTED: {
                Bundle r = PlusCommands.ok();
                r.putBoolean("on", LifeChecks.assistedOn());
                return r;
            }
            case ASSISTED_ON:
                return LifeChecks.assisted(context, true);
            case ASSISTED_OFF:
                return LifeChecks.assisted(context, false);
            case KIT_INFO:
                return LifeKit.info(context);
            case KIT_APPLY:
                return LifeKit.apply(context, args.getString("kit"));
            case KIT_LEAVE:
                return LifeKit.leave(context);
            default:
                return null;
        }
    }

    @Override
    public Bundle handleMain(Context context, String method, Bundle args) {
        switch (method) {
            case M_CONTACTS_CHOICE: {
                // Read, or (with "keys" and/or "groups") replace, the chosen people and labels
                if (args.containsKey("keys")) Plus.putSet(LifeContacts.PREF_KEYS, Plus.setOf(strings(args, "keys")));
                if (args.containsKey("groups")) Plus.putSet(LifeContacts.PREF_GROUPS, Plus.setOf(strings(args, "groups")));
                Bundle r = PlusCommands.ok();
                r.putStringArray("keys", Plus.toArray(Plus.getSet(LifeContacts.PREF_KEYS)));
                r.putStringArray("groups", Plus.toArray(Plus.getSet(LifeContacts.PREF_GROUPS)));
                r.putLong("last", Plus.store().getLong(LifeContacts.PREF_LAST, 0));
                r.putBoolean("canRead", LifeContacts.canRead(context));
                return r;
            }
            case M_CONTACTS_SYNC: {
                if (!LifeContacts.canRead(context)) return PlusCommands.error(context.getString(R.string.life_contacts_read_first));
                try {
                    JSONArray contacts = LifeContacts.readChosen(context);
                    Bundle a = new Bundle();
                    a.putString("contacts", contacts.toString());
                    a.putBoolean("replace", true);
                    a.putBoolean("background", true);
                    if (!sendToWork(context, CONTACTS_WRITE, a)) {
                        return PlusCommands.error(context.getString(R.string.work_profile_unreachable));
                    }
                    Plus.store().setLong(LifeContacts.PREF_LAST, System.currentTimeMillis());
                    Bundle r = PlusCommands.ok();
                    r.putInt("count", contacts.length());
                    return r;
                } catch (JSONException | RuntimeException e) {
                    return PlusCommands.error(e.toString());
                }
            }
            case M_BUSY_SYNC: {
                if (!LifeBusy.canRead(context)) return PlusCommands.error(context.getString(R.string.life_busy_read_first));
                try {
                    int days = args.getInt("days", Plus.store().getInt(LifeBusy.PREF_DAYS, 14));
                    boolean allDay = args.getBoolean("allDay", Plus.store().getBoolean(LifeBusy.PREF_ALL_DAY, false));
                    JSONArray blocks = LifeBusy.readBlocks(context, days, allDay);
                    Bundle a = new Bundle();
                    a.putString("blocks", blocks.toString());
                    a.putBoolean("background", true);
                    if (!sendToWork(context, BUSY_WRITE, a)) {
                        return PlusCommands.error(context.getString(R.string.work_profile_unreachable));
                    }
                    Plus.store().setLong(LifeBusy.PREF_LAST, System.currentTimeMillis());
                    Bundle r = PlusCommands.ok();
                    r.putInt("count", blocks.length());
                    return r;
                } catch (JSONException | RuntimeException e) {
                    return PlusCommands.error(e.toString());
                }
            }
            case M_P_LIMITS:
                return LifePersonal.get(context);
            case M_P_LIMIT:
                if (!args.containsKey("minutes")) return PlusCommands.error("Missing argument: minutes");
                return LifePersonal.setLimit(context, args.getString("package"), args.getInt("minutes"));
            case M_P_BEDTIME:
                if (!args.containsKey("from")) return PlusCommands.error("Missing argument: from");
                return LifePersonal.setBedtime(context, args.getStringArray("packages"), args.getInt("from", -1),
                        args.getInt("to", -1));
            case M_P_MORE:
                return LifePersonal.grantMore(context, args.getString("package"), args.getInt("minutes", 0));
            case M_P_RELEASE:
                return LifePersonal.releaseAll(context);
            case M_P_CHECK:
                LifePersonal.check(context);
                return LifePersonal.get(context);
            case M_HELPER: {
                // A number may arrive as a number when an automation app sent it as text
                Object number = args.get("number");
                return LifeHelper.pinCallShortcut(context, args.getString("name"),
                        number == null ? null : String.valueOf(number));
            }
            default:
                return null;
        }
    }

    // A list argument: a JSON array (in "args"), or one text with commas
    private static String[] strings(Bundle args, String key) {
        Object v = args.get(key);
        if (v instanceof String[]) return (String[]) v;
        if (v == null) return new String[0];
        String text = String.valueOf(v).trim();
        if (text.isEmpty()) return new String[0];
        return text.split("\\s*,\\s*");
    }

    // Personal side, for automation apps (the context is then an activity): run a command of this
    // group in the work profile without waiting for the answer
    static boolean sendToWork(Context context, String method, Bundle args) {
        try {
            Intent intent = new Intent(net.typeblog.shelter.ui.DummyActivity.RUN_COMMAND);
            Utility.transferIntentToProfile(context, intent);
            intent.putExtra("method", method);
            intent.putExtra("args", args);
            intent.putExtra("quiet", true);
            Utility.attachLink(context, intent);
            if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Life: could not reach the work profile for " + method, e);
            return false;
        }
    }

    @Override
    public Set<String> dangerousCommands() {
        // Removing the copies, granting SMS permissions, weakening the assisted space, removing
        // the team kit's apps and their data
        return new HashSet<>(Arrays.asList(CONTACTS_CLEAR, BUSY_CLEAR, SIM_ALLOW, ASSISTED_OFF, KIT_LEAVE));
    }

    @Override
    public Set<String> wakingCommands() {
        // Unfreeze or unpause apps
        return new HashSet<>(Arrays.asList(DRIVER_SETUP, MORE_TIME, M_P_MORE, M_P_RELEASE));
    }

    // ---- work profile watcher: opens per day ----

    @Override
    public boolean wantsWatcher() {
        return !Focus.openLimits().isEmpty();
    }

    @Override
    public void onScreenChanged(Context context, Set<String> onScreen) {
        Focus.onScreenChanged(context, onScreen);
    }

    @Override
    public void onAppLeft(Context context, String pkg) {
        Focus.onAppLeft(pkg);
    }

    // ---- alarms ----

    @Override
    public void onReschedule(Context context) {
        if (!Utility.isProfileOwner(context)) LifePersonal.reschedule(context);
    }

    @Override
    public boolean onAlarm(Context context, String action, Intent intent) {
        if (!action.startsWith("net.typeblog.shelter.plus.LIFE.")) return false;
        if (Utility.isProfileOwner(context)) {
            if (LifeKit.ACTION_REMOVED.equals(action)) LifeKit.onRemoved(context, intent);
            return true;
        }
        return LifePersonal.onAlarm(context, action);
    }
}
