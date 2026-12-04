package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Feature group: Apps, updates and battery (ideas 45-53 of list 3).
// Commands of this group are named "plus.<name>" (work profile) or "main.<name>" (personal side).
// The work itself is in the AppCare* classes; this class answers the commands, the watcher and
// the alarms. Documented in docs/automation/appcare.md.
public final class FeatAppCare extends FeatureGroup {
    // ---- work profile ----
    public static final String UW_GET = "plus.updateWindow";
    public static final String UW_SET = "plus.updateWindowSet";
    public static final String UW_OPEN = "plus.updateWindowOpen";
    public static final String UW_CLOSE = "plus.updateWindowClose";
    public static final String CLEAN_LIST = "plus.preinstalled";
    public static final String CLEAN_HIDE = "plus.preinstalledHide";
    public static final String CLEAN_SHOW = "plus.preinstalledShow";
    public static final String KEEP_GET = "plus.keepAlive";
    public static final String KEEP_SET = "plus.keepAliveSet";
    public static final String TPL_GET = "plus.template";
    public static final String TPL_SET = "plus.templateSet";
    public static final String TPL_APPLY = "plus.templateApply";
    public static final String FIX_GET = "plus.fixups";
    public static final String FIX_SYSTEM = "plus.fixSystemApps";
    public static final String FIX_TEXT = "plus.fixTextSelection";

    // ---- personal side ----
    public static final String M_PERSONAL = "main.personalPreinstalled";
    public static final String M_MOVE = "main.moveIntoProfile";
    public static final String M_MOVE_BACK = "main.moveBack";
    public static final String M_GOOGLE = "main.googleOnlyInProfile";
    public static final String M_GOOGLE_BACK = "main.googleBack";
    public static final String M_BACKGROUND = "main.background";
    public static final String M_BACKGROUND_LIST = "main.backgroundList";
    public static final String M_WAKELOCKS = "main.wakeLocks";
    public static final String M_COPY = "main.personalCopy";
    public static final String M_PAYMENT = "main.paymentStub";
    public static final String M_ADVICE = "main.cloneAdvice";
    public static final String M_ADVICE_SET = "main.cloneAdviceSet";

    // Shizuku commands answer at once with pending=true; the outcome follows as this event
    public static final String EVENT_DONE = "appcare_done";

    @Override
    public Bundle handleWork(Context context, String method, Bundle args) {
        Bundle r = work(context, method, args);
        // Any command of ours is a chance to listen for new apps again after a restart
        if (r != null) AppCareTemplate.ensureListening(context);
        return r;
    }

    private static Bundle work(Context context, String method, Bundle args) {
        switch (method) {
            case UW_GET:
                return AppCareWindow.get(context);
            case UW_SET: {
                if (args.containsKey("start") && args.get("start") instanceof String) {
                    int m = minuteOfDay(args.getString("start"));
                    if (m < 0) return PlusCommands.error("start must be a time like 03:00, or minutes after midnight");
                    args.putInt("start", m);
                }
                for (String k : new String[]{"on", "wifi", "charging", "quiet"}) {
                    if (args.containsKey(k) && bool(args, k) == null) return PlusCommands.error(k + " must be true or false");
                    if (args.containsKey(k)) args.putBoolean(k, bool(args, k));
                }
                return AppCareWindow.set(context, args);
            }
            case UW_OPEN:
                return AppCareWindow.open(context, args.getInt("minutes",
                        Plus.store().getInt(AppCareWindow.PREF_MINUTES, AppCareWindow.DEFAULT_MINUTES)), true);
            case UW_CLOSE:
                return AppCareWindow.close(context, Boolean.TRUE.equals(bool(args, "force")));

            case CLEAN_LIST:
                return AppCareClean.list(context);
            case CLEAN_HIDE:
                return AppCareClean.hide(context, packages(args));
            case CLEAN_SHOW:
                return AppCareClean.show(context, packages(args), Boolean.TRUE.equals(bool(args, "all")));

            case KEEP_GET:
                return AppCareKeep.get(context);
            case KEEP_SET:
                return AppCareKeep.set(context, args.containsKey("packages") ? packages(args) : null);

            case TPL_GET:
                return AppCareTemplate.get(context);
            case TPL_SET: {
                for (String k : new String[]{"on", "fgNet", "quarantine", "mute"}) {
                    if (args.containsKey(k) && bool(args, k) == null) return PlusCommands.error(k + " must be true or false");
                    if (args.containsKey(k)) args.putBoolean(k, bool(args, k));
                }
                return AppCareTemplate.set(context, args);
            }
            case TPL_APPLY:
                return AppCareTemplate.apply(context, args.getString("package"));

            case FIX_GET:
                return AppCareClean.fixups(context);
            case FIX_SYSTEM:
                return AppCareClean.fixSystemApps(context, args.getString("kind"));
            case FIX_TEXT: {
                Boolean on = bool(args, "on");
                if (on == null) return PlusCommands.error("Missing argument: on (true or false)");
                return AppCareClean.fixTextSelection(context, on);
            }
            default:
                return null;
        }
    }

    @Override
    public Bundle handleMain(Context context, String method, Bundle args) {
        // The Shizuku commands: say at once when Shizuku cannot be used
        if (SHIZUKU.contains(method)) {
            String problem = AppCareShell.notReady(context);
            if (problem != null) return PlusCommands.error(problem);
        }
        Context app = context.getApplicationContext();
        switch (method) {
            case M_PERSONAL:
                return AppCareShell.personalList(context);
            case M_MOVE: {
                String pkg = args.getString("package");
                if (pkg == null) return PlusCommands.error("Missing argument: package");
                return start(context, method, pkg, done -> AppCareShell.moveIntoProfile(app, pkg, done));
            }
            case M_MOVE_BACK: {
                String pkg = args.getString("package");
                if (pkg == null) return PlusCommands.error("Missing argument: package");
                return start(context, method, pkg, done -> AppCareShell.moveBack(app, pkg, done));
            }
            case M_GOOGLE:
                return start(context, method, null, done -> AppCareShell.googleOnlyInProfile(app, done));
            case M_GOOGLE_BACK:
                return start(context, method, null, done -> AppCareShell.googleBack(app, done));
            case M_BACKGROUND: {
                List<String> pkgs = new ArrayList<>();
                if (args.getString("package") != null) pkgs.add(args.getString("package"));
                String[] more = packages(args);
                if (more != null) pkgs.addAll(Arrays.asList(more));
                if (pkgs.isEmpty()) return PlusCommands.error("Missing argument: package (or packages)");
                String mode = args.getString("mode");
                if (mode == null) return PlusCommands.error("Missing argument: mode (default or restricted)");
                if (!Arrays.asList(AppCareShell.MODES).contains(mode)) {
                    return PlusCommands.error("mode must be default or restricted");
                }
                return start(context, method, String.join(",", pkgs),
                        done -> AppCareShell.setBackground(app, pkgs, mode, done));
            }
            case M_BACKGROUND_LIST:
                return AppCareShell.backgroundList();
            case M_WAKELOCKS: {
                String pkg = args.getString("package");
                Boolean on = bool(args, "on");
                if (pkg == null) return PlusCommands.error("Missing argument: package");
                if (on == null) return PlusCommands.error("Missing argument: on (true = allowed)");
                return start(context, method, pkg, done -> AppCareShell.setWakeLocks(app, pkg, on, done));
            }
            case M_COPY: {
                String pkg = args.getString("package");
                if (pkg == null) return PlusCommands.error("Missing argument: package");
                return start(context, method, pkg, done -> AppCareShell.personalCopy(app, pkg, done));
            }
            case M_PAYMENT: {
                Boolean on = bool(args, "on");
                if (on == null) {
                    Bundle r = PlusCommands.ok();
                    r.putBoolean("on", net.typeblog.shelter.util.SettingsManager.getInstance().getPaymentStubEnabled());
                    return r;
                }
                net.typeblog.shelter.util.SettingsManager.getInstance().setPaymentStubEnabled(on);
                Bundle r = PlusCommands.ok();
                r.putBoolean("on", on);
                return r;
            }
            case M_ADVICE: {
                String pkg = args.getString("package");
                if (pkg == null) return PlusCommands.error("Missing argument: package");
                Bundle r = PlusCommands.ok();
                r.putBoolean("twoAccounts", AppCareAdvice.holdsTwoAccounts(pkg));
                String how = AppCareAdvice.how(context, pkg);
                r.putString("how", how == null ? "" : how);
                r.putBoolean("adviceOn", AppCareAdvice.enabled());
                return r;
            }
            case M_ADVICE_SET: {
                Boolean on = bool(args, "on");
                if (on == null) return PlusCommands.error("Missing argument: on (true or false)");
                AppCareAdvice.setEnabled(on);
                Bundle r = PlusCommands.ok();
                r.putBoolean("on", on);
                return r;
            }
            default:
                return null;
        }
    }

    private static final Set<String> SHIZUKU = new HashSet<>(Arrays.asList(M_MOVE, M_MOVE_BACK, M_GOOGLE,
            M_GOOGLE_BACK, M_BACKGROUND, M_WAKELOCKS, M_COPY));

    // Can switch off apps on the personal side, Google's among them
    private static final Set<String> DANGEROUS = new HashSet<>(Arrays.asList(M_MOVE, M_GOOGLE));
    // Wake frozen or hidden apps. Setting the update window counts too: it can move the window
    // to the next minute and drop its conditions, and the window wakes every frozen app.
    // plus.fixTextSelection is not here: the only app it can show again is Xiaomi's text toolbar
    // helper, which has no icon and holds no data of the user's.
    private static final Set<String> WAKING = new HashSet<>(Arrays.asList(UW_OPEN, UW_SET, CLEAN_SHOW,
            FIX_SYSTEM));

    @Override
    public Set<String> dangerousCommands() {
        return DANGEROUS;
    }

    @Override
    public Set<String> wakingCommands() {
        return WAKING;
    }

    // The template hears of new apps only while the work profile's process runs; the watcher
    // keeps it running
    @Override
    public boolean wantsWatcher() {
        return AppCareTemplate.on();
    }

    @Override
    public void onTick(Context context, long now) {
        AppCareTemplate.ensureListening(context);
    }

    @Override
    public void onReschedule(Context context) {
        if (!Utility.isProfileOwner(context)) return;
        AppCareWindow.schedule(context);
        // After a restore or an update: hand the keep-alive list to Android again
        if (!Plus.getSet(AppCareKeep.PREF_KEEP).isEmpty()) AppCareKeep.apply(context);
        // Listen for new apps again, and catch up with the ones that came in the meantime
        AppCareTemplate.sync(context);
    }

    @Override
    public boolean onAlarm(Context context, String action, Intent intent) {
        if (!action.startsWith("net.typeblog.shelter.plus.APPCARE.")) return false;
        if (!Utility.isProfileOwner(context)) return true;
        switch (action) {
            case AppCareWindow.ACTION_DAILY:
                AppCareWindow.onDaily(context);
                return true;
            case AppCareWindow.ACTION_RETRY:
                AppCareWindow.onRetry(context);
                return true;
            case AppCareWindow.ACTION_CLOSE:
                AppCareWindow.close(context, false);
                return true;
            case AppCareTemplate.ACTION_CHECK:
                if (!AppCareTemplate.on()) {
                    AppCareTemplate.sync(context);
                } else if (AppCareTemplate.ensureListening(context)) {
                    // The process had been restarted: make sure the watcher runs again too
                    Watch.sync(context);
                }
                return true;
            default:
                return true;
        }
    }

    // ---- helpers ----

    private interface ShellAction {
        void run(AppCareShell.Done done);
    }

    // Starts a Shizuku command. If it ends before it reaches Shizuku (a check failed, or there
    // was nothing to do), that outcome is the answer and no event follows. Otherwise the answer
    // says pending, and the outcome follows as the event appcare_done.
    private static Bundle start(Context context, String command, String pkg, ShellAction action) {
        AppCareShell.Done report = report(context, command, pkg);
        final Object lock = new Object();
        final boolean[] answered = {false};
        final Bundle[] early = {null};
        action.run((ok, message) -> {
            synchronized (lock) {
                if (!answered[0]) {
                    DebugLog.d("AppCare: " + command + " -> " + ok + " " + message + " (at once)");
                    early[0] = ok ? PlusCommands.ok() : PlusCommands.error(
                            message == null || message.isEmpty() ? "Failed" : message);
                    return;
                }
            }
            report.done(ok, message);
        });
        synchronized (lock) {
            answered[0] = true;
            if (early[0] != null) return early[0];
        }
        Bundle r = PlusCommands.ok();
        r.putBoolean("pending", true);
        r.putString("event", EVENT_DONE);
        return r;
    }

    // Tells automation apps how a Shizuku command ended
    private static AppCareShell.Done report(Context context, String command, String pkg) {
        Context app = context.getApplicationContext();
        return (ok, message) -> {
            DebugLog.d("AppCare: " + command + " -> " + ok + " " + message);
            Bundle ev = new Bundle();
            ev.putString("command", command);
            ev.putBoolean("ok", ok);
            ev.putString("error", ok ? "" : message);
            if (pkg != null) ev.putString("package", pkg);
            Api.emit(app, EVENT_DONE, ev);
        };
    }

    // A switch argument: true/false, 1/0, yes/no, on/off; null when missing or unreadable
    static Boolean bool(Bundle args, String key) {
        if (!args.containsKey(key)) return null;
        Object v = args.get(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Integer && ((Integer) v == 0 || (Integer) v == 1)) return (Integer) v == 1;
        if (v instanceof String) {
            String t = ((String) v).trim().toLowerCase(java.util.Locale.ROOT);
            if (t.equals("true") || t.equals("1") || t.equals("yes") || t.equals("on")) return true;
            if (t.equals("false") || t.equals("0") || t.equals("no") || t.equals("off")) return false;
        }
        return null;
    }

    // "packages" as an array, a list or one text with commas
    static String[] packages(Bundle args) {
        if (!args.containsKey("packages")) return null;
        return AppCareTemplate.list(args, "packages").toArray(new String[0]);
    }

    // "03:00" -> 180; a plain number is taken as minutes
    static int minuteOfDay(String text) {
        try {
            String t = text.trim();
            if (t.contains(":")) {
                String[] parts = t.split(":");
                int h = Integer.parseInt(parts[0].trim()), m = Integer.parseInt(parts[1].trim());
                if (h < 0 || h > 23 || m < 0 || m > 59) return -1;
                return h * 60 + m;
            }
            int m = Integer.parseInt(t);
            return m >= 0 && m < 24 * 60 ? m : -1;
        } catch (RuntimeException e) {
            return -1;
        }
    }
}
