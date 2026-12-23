package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
    public static final String M_BUCKET = "main.standbyBucket";
    public static final String M_STOP = "main.stopWorkApps";
    public static final String M_WAKELOCKS = "main.wakeLocks";
    public static final String M_COPY = "main.personalCopy";
    public static final String M_PAYMENT = "main.paymentStub";
    public static final String M_ADVICE = "main.cloneAdvice";
    public static final String M_ADVICE_SET = "main.cloneAdviceSet";

    // Shizuku commands answer at once with pending=true; the outcome follows as this event
    public static final String EVENT_DONE = "appcare_done";

    // What the work side sends over the link (handleLinkEvent): the keep-alive list, and new
    // apps for an app group of the main list
    static final String LINK_KEEP = "appcare_keep";
    static final String LINK_GROUP = "appcare_group";

    @Override
    public Bundle handleWork(Context context, String method, Bundle args) {
        return work(context, method, args == null ? new Bundle() : args);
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
        if (!method.startsWith("main.")) return null;
        // Shelter's own pages may pass no arguments
        if (args == null) args = new Bundle();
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
                List<String> pkgs = packageOrPackages(args);
                if (pkgs.isEmpty()) return PlusCommands.error("Missing argument: package (or packages)");
                String mode = word(args, "mode");
                if (mode == null) return PlusCommands.error("Missing argument: mode (default, restricted or unrestricted)");
                if (!Arrays.asList(AppCareShell.MODES).contains(mode)) {
                    return PlusCommands.error("mode must be default, restricted or unrestricted");
                }
                return start(context, method, String.join(",", pkgs),
                        done -> AppCareShell.setBackground(app, pkgs, mode, done));
            }
            case M_BACKGROUND_LIST:
                return AppCareShell.backgroundList();
            case M_BUCKET: {
                List<String> pkgs = packageOrPackages(args);
                if (pkgs.isEmpty()) return PlusCommands.error("Missing argument: package (or packages)");
                String bucket = word(args, "bucket");
                if (bucket == null || !Arrays.asList(AppCareShell.BUCKETS).contains(bucket)) {
                    return PlusCommands.error((bucket == null ? "Missing argument: bucket" : "Unknown bucket " + bucket)
                            + " (active, working_set, frequent, rare or restricted)");
                }
                // Apps on the keep-alive list stay exempt: they are left out and named in the answer
                List<String> kept = AppCareShell.keptAlive(pkgs);
                Bundle r = start(context, method, String.join(",", pkgs),
                        done -> AppCareShell.setStandbyBucket(app, pkgs, bucket, done));
                r.putStringArray("keptAlive", kept.toArray(new String[0]));
                return r;
            }
            case M_STOP: {
                // The apps named, or every work app the user put there; never the keep-alive list
                List<String> asked = packageOrPackages(args);
                Set<String> skip = new HashSet<>(AppCareTemplate.list(args, "skipPackages"));
                List<String> pkgs;
                if (asked.isEmpty()) {
                    pkgs = AppCareShell.stoppableWorkApps(context, skip);
                } else {
                    asked.removeAll(skip);
                    pkgs = AppCareShell.mayStop(context, asked);
                }
                Bundle r = start(context, method, pkgs.isEmpty() ? null : String.join(",", pkgs),
                        done -> AppCareShell.stopWorkApps(app, pkgs, done));
                r.putStringArray("packages", pkgs.toArray(new String[0]));
                r.putInt("count", pkgs.size());
                return r;
            }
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
            M_GOOGLE_BACK, M_BACKGROUND, M_BUCKET, M_STOP, M_WAKELOCKS, M_COPY));

    // Can switch off apps on the personal side, Google's among them
    private static final Set<String> DANGEROUS = new HashSet<>(Arrays.asList(M_MOVE, M_GOOGLE));
    // Always wake frozen or hidden apps. plus.updateWindowSet depends on its arguments (see
    // wakesApps). plus.fixTextSelection is not here: the only app it can show again is Xiaomi's
    // text toolbar helper, which has no icon and holds no data of the user's.
    private static final Set<String> WAKING = new HashSet<>(Arrays.asList(UW_OPEN, CLEAN_SHOW, FIX_SYSTEM));

    @Override
    public Set<String> dangerousCommands() {
        return DANGEROUS;
    }

    // main.background with "unrestricted" puts the app on Android's battery exemption list
    // through Shizuku's shell, without the system dialog the user would see. Android keeps that
    // list for the whole phone, so the personal copy of the app is exempt too. "default" and
    // "restricted" only limit apps (and take away only what Shelter gave). Anything else counts
    // as "unrestricted".
    @Override
    public boolean isDangerous(String method, Bundle args) {
        if (DANGEROUS.contains(method)) return true;
        if (M_BACKGROUND.equals(method)) {
            String mode = word(args, "mode");
            return !"default".equals(mode) && !"restricted".equals(mode);
        }
        return false;
    }

    @Override
    public Set<String> wakingCommands() {
        return WAKING;
    }

    // plus.updateWindowSet wakes apps unless it only reads or makes the window stricter: the
    // window wakes every frozen app, and these settings decide when, for how long and which.
    // Anything but a clear "on=false" or a clear "true" for wifi, charging and quiet counts.
    @Override
    public boolean wakesApps(String method, Bundle args) {
        if (WAKING.contains(method)) return true;
        if (!UW_SET.equals(method)) return false;
        for (String k : new String[]{"start", "minutes", "skipPackages"}) {
            if (args.containsKey(k)) return true;
        }
        if (args.containsKey("on") && !Boolean.FALSE.equals(args.get("on"))) return true;
        for (String k : new String[]{"wifi", "charging", "quiet"}) {
            if (args.containsKey(k) && !Boolean.TRUE.equals(args.get(k))) return true;
        }
        return false;
    }

    // An app group's name is a name, even when it looks like a number
    private static final Set<String> TEXT = new HashSet<>(Collections.singletonList("appGroup"));

    @Override
    public Set<String> textArgs() {
        return TEXT;
    }

    // Reads every app of the personal side
    private static final Set<String> SLOW = new HashSet<>(Collections.singletonList(M_PERSONAL));

    @Override
    public Set<String> slowCommands() {
        return SLOW;
    }

    // Work apps the update window never wakes, and the apps the template has seen (one that is
    // installed again counts as new), forgotten when one is uninstalled
    private static final Set<String> APP_SETTINGS = new HashSet<>(Arrays.asList(
            AppCareWindow.PREF_SKIP, AppCareTemplate.PREF_SEEN));

    @Override
    public Set<String> appSettings(Context context) {
        return Utility.isProfileOwner(context) ? APP_SETTINGS : Collections.<String>emptySet();
    }

    // The template hears of new apps only while the work profile's process runs; the watcher
    // keeps it running. It needs neither the screen's apps nor ticks while the screen is off.
    // The update window's alarms stay on the main thread (no asyncAlarms): they change the same
    // lists as the window's commands, and the main thread keeps them in order.
    @Override
    public boolean wantsWatcher() {
        return AppCareTemplate.on();
    }

    @Override
    public void watcherReasons(java.util.Set<Integer> titles) {
        if (AppCareTemplate.on()) titles.add(net.typeblog.shelter.R.string.appcare_template);
    }

    @Override
    public void onTick(Context context, long now) {
        // In case listening failed when the process started; and the link may be open now
        AppCareTemplate.ensureListening(context);
        AppCareTemplate.sendLater(context);
    }

    // Work side: the template listens for new apps from the moment the process starts, and
    // catches up with the ones installed while no process ran
    @Override
    public void onProcessStart(Context context) {
        if (AppCareTemplate.on() && Utility.isProfileOwner(context)) AppCareTemplate.onProcessStart(context);
    }

    // Personal side: what the work side sends over the link
    @Override
    public boolean handleLinkEvent(Context context, String kind, Bundle data) {
        if (LINK_KEEP.equals(kind)) {
            AppCareShell.rememberKeepAlive(data.getStringArray("packages"));
            return true;
        }
        if (LINK_GROUP.equals(kind)) {
            AppCareTemplate.joinGroup(data);
            return true;
        }
        return false;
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
                } else {
                    AppCareTemplate.ensureListening(context);
                    // The watcher keeps the process, and so the receiver, alive: start it again if
                    // Android stopped it (cheap when it runs)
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

    // "package" and "packages" together
    private static List<String> packageOrPackages(Bundle args) {
        List<String> pkgs = new ArrayList<>();
        String one = args.getString("package");
        if (one != null && !one.trim().isEmpty()) pkgs.add(one.trim());
        String[] more = packages(args);
        if (more != null) for (String p : more) if (!pkgs.contains(p)) pkgs.add(p);
        return pkgs;
    }

    // A choice from a short list of words ("restricted", "rare"), in any case; null when missing
    private static String word(Bundle args, String key) {
        Object v = args.get(key);
        if (v == null) return null;
        String t = String.valueOf(v).trim().toLowerCase(java.util.Locale.ROOT);
        return t.isEmpty() ? null : t;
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
