package net.typeblog.shelter.plus;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

// Feature group: Regions, set-up and trust (ideas 86-89, 93-100 of list 3).
// Commands of this group are named "plus.<name>" (work profile) or "main.<name>" (personal side).
//
//   country packs ........ GuidePacks     (packs, the inspection tile, trips)
//   overnight test ....... GuideKillTest  (both profiles)
//   sharing keeper ....... GuideKeeper    (work profile)
//   goals, Android 17, settings screens, reports ... GuideChecks (work profile)
//   what Shelter does .... GuideSelf      (both profiles)
public final class FeatGuide extends FeatureGroup {
    // ---- work profile ----
    public static final String PACKS = "plus.guide.packs";
    public static final String PACK = "plus.guide.pack";                    // pack
    public static final String PACK_APPLY = "plus.guide.packApply";         // pack, refuse, freeze, trackers
    public static final String PACK_UNDO = "plus.guide.packUndo";           // pack
    public static final String PACK_ADD = "plus.guide.packAdd";             // pack, package, on
    public static final String INSPECT = "plus.guide.inspect";              // package?, minutes?
    public static final String INSPECT_APP = "plus.guide.inspectApp";       // package ("" clears)
    public static final String TRIP_START = "plus.guide.tripStart";         // pack?
    public static final String TRIP_END = "plus.guide.tripEnd";             // pack?
    public static final String TRIP_AUTO = "plus.guide.tripAuto";           // pack?, on, country?, home?
    public static final String GOAL_SET = "plus.guide.goalSet";             // goal
    public static final String GOAL = "plus.guide.goal";
    public static final String GOAL_STEP = "plus.guide.goalStep";           // step, done?
    public static final String ANDROID_17 = "plus.guide.android17";
    public static final String OPEN_SETTINGS = "plus.guide.openSettings";   // screen, package?
    public static final String OPEN_STORE = "plus.guide.openStore";         // package
    public static final String REPORT_URL = "plus.guide.reportUrl";         // package, result, note?
    public static final String KEEPER = "plus.guide.keeper";                // on?
    public static final String KEEPER_REMEMBER = "plus.guide.keeperRemember";
    public static final String KEEPER_CHECK = "plus.guide.keeperCheck";
    public static final String SELF = "plus.guide.self";
    public static final String HISTORY = "plus.guide.history";              // on
    public static final String KT_START = "plus.guide.killTestStart";       // hours?, interval?
    public static final String KT_STOP = "plus.guide.killTestStop";
    public static final String KT_RESULT = "plus.guide.killTestResult";

    // ---- personal side ----
    public static final String MAIN_SELF = "main.guide.self";
    public static final String MAIN_HISTORY = "main.guide.history";         // on
    public static final String MAIN_KT_START = "main.guide.killTestStart";  // hours?, interval?
    public static final String MAIN_KT_STOP = "main.guide.killTestStop";
    public static final String MAIN_KT_RESULT = "main.guide.killTestResult";

    private static final Set<String> DANGEROUS = new HashSet<>(Arrays.asList(
            // Gives permissions back to the pack's apps and takes them out of quarantine
            PACK_UNDO,
            // Puts back calendar sharing, connected apps and widget providers: more of the work
            // profile becomes visible to personal apps
            KEEPER_CHECK));

    // Always wake apps: the inspection tile's action and starting a trip. tripAuto and packAdd
    // depend on their arguments (see wakesApps).
    private static final Set<String> WAKING = new HashSet<>(Arrays.asList(INSPECT, TRIP_START));

    // Arguments that are names or codes, never numbers or switches (Api.argsFrom). "country",
    // "home", "note" and "package" are text for every command already.
    private static final Set<String> TEXT_ARGS = new HashSet<>(Arrays.asList("pack", "goal", "step", "screen", "result"));

    // Alarms that may take a while: the keeper's check reads and sets sharing, the trip check may
    // look up every app's name and freeze or wake apps. Both send events over the link.
    private static final Set<String> ASYNC_ALARMS = new HashSet<>(Arrays.asList(
            GuideKeeper.ACTION, GuidePacks.ACTION_TRIP));

    // What Shelter's own sharing controls changed (see sharingChangedByUser)
    public static final String SHARING_CALENDAR = "calendar";
    public static final String SHARING_CONNECTED = "connected";
    public static final String SHARING_WIDGETS = "widgets";

    // ---- arguments (automation apps may send text for anything) ----

    static String str(Bundle args, String key) {
        Object v = args.get(key);
        return v == null ? null : String.valueOf(v);
    }

    // true / false / null when missing or not a switch
    static Boolean bool(Bundle args, String key) {
        Object v = args.get(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Integer && ((Integer) v == 0 || (Integer) v == 1)) return (Integer) v == 1;
        if (v instanceof String) {
            String t = ((String) v).trim().toLowerCase(java.util.Locale.ROOT);
            if (t.equals("true") || t.equals("yes") || t.equals("on") || t.equals("1")) return true;
            if (t.equals("false") || t.equals("no") || t.equals("off") || t.equals("0")) return false;
        }
        return null;
    }

    static int integer(Bundle args, String key, int fallback) {
        Object v = args.get(key);
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof Long) return (int) (long) (Long) v;
        if (v instanceof String) {
            try {
                return Integer.parseInt(((String) v).trim());
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
        return fallback;
    }

    private static Bundle missing(String key) {
        return PlusCommands.error("Missing argument: " + key);
    }

    private static Bundle notSwitch(String key) {
        return PlusCommands.error(key + " must be true or false");
    }

    @Override
    public Bundle handleWork(Context context, String method, Bundle args) {
        if (!method.startsWith("plus.guide.")) return null;
        switch (method) {
            case PACKS:
                return GuidePacks.list(context);
            case PACK: {
                String pack = str(args, "pack");
                return pack == null ? missing("pack") : GuidePacks.status(context, pack);
            }
            case PACK_APPLY: {
                String pack = str(args, "pack");
                if (pack == null) return missing("pack");
                Boolean refuse = args.containsKey("refuse") ? bool(args, "refuse") : Boolean.TRUE;
                Boolean freeze = args.containsKey("freeze") ? bool(args, "freeze") : Boolean.TRUE;
                Boolean trackers = args.containsKey("trackers") ? bool(args, "trackers") : Boolean.FALSE;
                if (refuse == null) return notSwitch("refuse");
                if (freeze == null) return notSwitch("freeze");
                if (trackers == null) return notSwitch("trackers");
                return GuidePacks.apply(context, pack, refuse, freeze, trackers);
            }
            case PACK_UNDO: {
                String pack = str(args, "pack");
                return pack == null ? missing("pack") : GuidePacks.undo(context, pack);
            }
            case PACK_ADD: {
                String pack = str(args, "pack"), pkg = str(args, "package");
                Boolean on = bool(args, "on");
                if (pack == null) return missing("pack");
                if (pkg == null) return missing("package");
                if (!args.containsKey("on")) return missing("on");
                if (on == null) return notSwitch("on");
                return GuidePacks.setExtra(context, pack, pkg, on);
            }
            case INSPECT:
                return GuidePacks.inspect(context, str(args, "package"), integer(args, "minutes", 10));
            case INSPECT_APP: {
                if (!args.containsKey("package")) return missing("package");
                return GuidePacks.setInspectApp(context, str(args, "package"));
            }
            case TRIP_START:
            case TRIP_END: {
                String pack = str(args, "pack");
                return GuidePacks.tripByUser(context, pack == null ? "trip_cn" : pack, TRIP_START.equals(method));
            }
            case TRIP_AUTO: {
                String pack = str(args, "pack");
                if (!args.containsKey("on")) return missing("on");
                Boolean on = bool(args, "on");
                if (on == null) return notSwitch("on");
                return GuidePacks.tripAuto(context, pack == null ? "trip_cn" : pack, on, str(args, "country"), str(args, "home"));
            }
            case GOAL_SET: {
                String goal = str(args, "goal");
                return goal == null ? missing("goal") : GuideChecks.setGoal(context, goal);
            }
            case GOAL:
                return GuideChecks.goalStatus(context);
            case GOAL_STEP: {
                String step = str(args, "step");
                if (step == null) return missing("step");
                Boolean done = args.containsKey("done") ? bool(args, "done") : Boolean.TRUE;
                return done == null ? notSwitch("done") : GuideChecks.setStep(context, step, done);
            }
            case ANDROID_17:
                return GuideChecks.android17(context);
            case OPEN_SETTINGS: {
                String screen = str(args, "screen");
                return screen == null ? missing("screen") : GuideChecks.openSettings(context, screen, str(args, "package"));
            }
            case OPEN_STORE:
                return GuideChecks.openStore(context, str(args, "package"));
            case REPORT_URL:
                return GuideChecks.reportUrl(context, str(args, "package"), str(args, "result"), str(args, "note"));
            case KEEPER: {
                if (!args.containsKey("on")) return GuideKeeper.status(context);
                Boolean on = bool(args, "on");
                if (on == null) return notSwitch("on");
                return GuideKeeper.set(context, on);
            }
            case KEEPER_REMEMBER:
                return GuideKeeper.remember(context);
            case KEEPER_CHECK:
                return GuideKeeper.check(context);
            case SELF:
                return GuideSelf.info(context);
            case HISTORY:
                return history(context, args);
            case KT_START:
                return GuideKillTest.start(context, integer(args, "hours", 8), integer(args, "interval", 30));
            case KT_STOP:
                return GuideKillTest.stop(context);
            case KT_RESULT:
                return GuideKillTest.result(context);
            default:
                return PlusCommands.error("Unknown command " + method);
        }
    }

    @Override
    public Bundle handleMain(Context context, String method, Bundle args) {
        if (!method.startsWith("main.guide.")) return null;
        switch (method) {
            case MAIN_SELF:
                return GuideSelf.info(context);
            case MAIN_HISTORY:
                return history(context, args);
            case MAIN_KT_START:
                return GuideKillTest.start(context, integer(args, "hours", 8), integer(args, "interval", 30));
            case MAIN_KT_STOP:
                return GuideKillTest.stop(context);
            case MAIN_KT_RESULT:
                return GuideKillTest.result(context);
            default:
                return PlusCommands.error("Unknown command " + method);
        }
    }

    private static Bundle history(Context context, Bundle args) {
        if (!args.containsKey("on")) return missing("on");
        Boolean on = bool(args, "on");
        if (on == null) return notSwitch("on");
        return GuideSelf.setHistory(context, on);
    }

    @Override
    public Set<String> dangerousCommands() {
        return DANGEROUS;
    }

    // From the command and its arguments only: both profiles must come to the same answer
    @Override
    public boolean isDangerous(String method, Bundle args) {
        if (DANGEROUS.contains(method)) return true;
        if (KEEPER.equals(method)) {
            // A read, or a clear on or off, is normal: switching on keeps only what is shared at
            // that moment, and off stops putting anything back. Anything else is not a switch
            // (the command refuses it): in doubt, count it as dangerous.
            return args.containsKey("on") && !(args.get("on") instanceof Boolean);
        }
        return false;
    }

    @Override
    public Set<String> wakingCommands() {
        return WAKING;
    }

    // From the command and its arguments only, like isDangerous
    @Override
    public boolean wakesApps(String method, Bundle args) {
        if (WAKING.contains(method)) return true;
        switch (method) {
            case TRIP_AUTO:
                // On: a trip may start at once or at a later look, and its apps wake. Only a
                // clear "off" wakes nothing.
                return !Boolean.FALSE.equals(args.get("on"));
            case PACK_ADD: {
                // An app added to a trip pack wakes with the trip later (by hand or by country).
                // Taking an app out, or adding one to a country pack, wakes nothing.
                if (Boolean.FALSE.equals(args.get("on"))) return false;
                GuidePacks.Pack pack = GuidePacks.find(str(args, "pack"));
                return pack == null || pack.trip != null;
            }
            default:
                return false;
        }
    }

    @Override
    public Set<String> textArgs() {
        return TEXT_ARGS;
    }

    @Override
    public Set<String> asyncAlarms() {
        return ASYNC_ALARMS;
    }

    @Override
    public void onReschedule(Context context) {
        GuideKillTest.reschedule(context);
        GuideSelf.schedule(context);
        if (Utility.isProfileOwner(context)) {
            GuideKeeper.schedule(context);
            if (GuidePacks.anyTripAuto()) {
                // After a flight the phone is often switched on in the other country. Look in a
                // minute (the trip alarm runs on a thread of its own, and after a restart the
                // phone needs a moment to find the mobile network).
                GuidePacks.scheduleTrips(context, GuidePacks.TRIP_CHECK_SOON);
            } else {
                GuidePacks.scheduleTrips(context);
            }
        }
    }

    @Override
    public boolean onAlarm(Context context, String action, Intent intent) {
        switch (action) {
            case GuideKillTest.ACTION:
                GuideKillTest.onAlarm(context, data(intent));
                return true;
            case GuideSelf.ACTION_HISTORY:
                GuideSelf.onAlarm(context);
                return true;
            case GuideKeeper.ACTION:
                if (Utility.isProfileOwner(context)) GuideKeeper.onAlarm(context);
                return true;
            case GuidePacks.ACTION_TRIP:
                if (Utility.isProfileOwner(context)) {
                    try {
                        GuidePacks.checkTrips(context);
                    } finally {
                        GuidePacks.scheduleTrips(context);
                    }
                }
                return true;
            default:
                return false;
        }
    }

    private static String data(Intent intent) {
        Uri uri = intent.getData();
        if (uri == null || uri.getLastPathSegment() == null) return null;
        return Uri.decode(uri.getLastPathSegment());
    }

    // Work profile: the user changed what is shared with the personal side on purpose, through
    // Shelter's own controls (calendar access, connected apps, widgets). The sharing keeper keeps
    // the new choice instead of putting the old one back at night. kind is one of SHARING_*;
    // pkg the app switched (null: the whole list changed), on whether it is shared now.
    public static void sharingChangedByUser(Context context, String kind, String pkg, boolean on) {
        try {
            GuideKeeper.userChanged(context, kind, pkg, on);
        } catch (RuntimeException e) {
            // Never break the sharing control itself
            DebugLog.e("Keeper: could not note a sharing change", e);
        }
    }

    // Run a work-profile command through Shelter's command screen in the work profile, so that
    // it can open screens there (settings, the app store, an app). Fire and forget: the answer
    // stays in the work profile. Must be called from Shelter's own code (the request is signed).
    public static boolean runInWork(Context context, String method, Bundle args) {
        try {
            Intent intent = new Intent(net.typeblog.shelter.ui.DummyActivity.RUN_COMMAND);
            Utility.transferIntentToProfile(context, intent);
            intent.putExtra("method", method);
            intent.putExtra("args", args == null ? new Bundle() : args);
            // Answer with a result instead of messages (the way automation apps are answered)
            intent.putExtra("quiet", true);
            Utility.attachLink(context, intent);
            if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Guide: could not run " + method + " in the work profile", e);
            return false;
        }
    }
}
