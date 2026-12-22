package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.ShizukuHelper;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

// "Samsung Keyboard: sync clipboard between profiles" (Sharing between profiles, Clipboard).
// The Samsung Keyboard port keeps one clipboard list in each profile. Its builds that make the
// two lists follow each other need Android's permission INTERACT_ACROSS_USERS, which only a
// shell can give to an app. Shelter's whole part is that grant, through Shizuku, in both
// profiles; it never touches the keyboard or what it holds.
// Nothing is saved here: the switch and the commands show what Android says at that moment.
// Only for the port, an app the person installed: a Samsung phone's own keyboard has the same
// package name, is part of the system, and is left alone.
public final class FeatKeyboard extends FeatureGroup {
    public static final String PACKAGE = "com.samsung.android.honeyboard";
    public static final String PERMISSION = "android.permission.INTERACT_ACROSS_USERS";

    // Personal side
    public static final String M_STATE = "main.keyboardClipSync";
    public static final String M_SET = "main.keyboardClipSyncSet";   // on

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // ---- what Android says now ----

    public static final class State {
        // The work profile's user id (-1: no work profile found)
        public int workUser = -1;
        // The keyboard is installed in that profile (in the work profile: frozen or not)
        public boolean personalInstalled, workInstalled;
        // It is the phone's own keyboard (part of the system), not the port: nothing is offered
        public boolean system;
        // The installed keyboard asks for the permission in its manifest. Android keeps one
        // build of an app for all profiles, so this holds for both; it can only be read while
        // the keyboard is in the personal profile.
        public boolean declares;
        // The installed build has the code that uses the permission (the port's release v5 and
        // later). null: not known (its app file could not be read, it is the phone's own
        // keyboard, or it was not asked for). See syncs().
        @Nullable
        public Boolean syncs;
        // The permission is granted to the keyboard of that profile
        public boolean personalGranted, workGranted;
        // Whether the work profile's grant could be read at all (its copy's uid is known)
        public boolean workKnown;
        // The work profile's copy is frozen (hidden by Shelter). Android's pm does not know a
        // frozen app: its permissions can be read, but not changed until it is unfrozen.
        public boolean workFrozen;

        // On: the keyboard is in both profiles and has the permission in both
        public boolean on() {
            return personalInstalled && workInstalled && personalGranted && workGranted;
        }

        // Granted somewhere
        public boolean any() {
            return personalGranted || workGranted;
        }

        // Granted somewhere, or possibly so: the work profile's grant could not be read
        // (Android 7 with the keyboard only in the work profile)
        public boolean mayHold() {
            return any() || (workInstalled && !workKnown);
        }

        // The installed build cannot sync its lists, whatever it is given
        public boolean tooOld() {
            return (personalInstalled && !declares) || Boolean.FALSE.equals(syncs);
        }

        // The row and the search entry are only there for the port
        public boolean offered() {
            return !system && (personalInstalled || workInstalled);
        }
    }

    private static boolean isSystem(ApplicationInfo info) {
        return info != null
                && (info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
    }

    // The name of the call with which the keyboard tells its copy in the other profile what was
    // deleted: every build that can sync has it in its code (the port's release v5 and later)
    static final String SYNC_CALL = "PORT_CLIP_SYNC";
    // The class of the port that records clips. Its releases since v2 have it in a small code
    // file, and the sync is in that same file: found there without the sync, it is an older one.
    // The whole name on purpose: every build has another small file of that package which never
    // has the sync.
    static final String PORT_CODE = "Lcom/samsung/android/honeyboard/patch/ClipFix;";
    // The last answer of syncs(), for one installed app file: {which file, the answer}
    private static volatile Object[] sSyncs = null;

    // Whether the installed build can sync its lists at all. Asking for the permission does not
    // tell: Samsung's own manifest does, so the port's older releases do too, and Android would
    // give it to them, but they do nothing with it. The version numbers are the same for all of
    // them as well. So the app file is looked at, which every app may read (nothing of the
    // keyboard runs or changes): some milliseconds for the port, once per start of Shelter and
    // installed build. (All of its code, tens of megabytes, only for a build that has neither
    // text in a small code file: someone else's.)
    @Nullable
    private static Boolean syncs(@Nullable ApplicationInfo info) {
        if (info == null || info.sourceDir == null) return null;
        File apk = new File(info.sourceDir);
        String which = info.sourceDir + ' ' + apk.length() + ' ' + apk.lastModified();
        Object[] known = sSyncs;
        if (known != null && which.equals(known[0])) return (Boolean) known[1];
        try {
            Boolean found = DexText.contains(apk, SYNC_CALL, PORT_CODE);
            sSyncs = new Object[]{which, found};
            return found;
        } catch (IOException | RuntimeException e) {
            // Not known, and looked at again the next time. The permission is then given as
            // asked: better one that does nothing than a build that syncs kept from it.
            DebugLog.e("Keyboard clipboard sync: could not read the keyboard's app file", e);
            return null;
        }
    }

    // The work profile's copy as the launcher service shows it to this side, or null when it
    // shows none. (Could not look at all: a RuntimeException, for the caller.)
    private static ApplicationInfo workCopy(LauncherApps launcher, UserHandle work, int flags) {
        try {
            if (launcher == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null;
            ApplicationInfo info = launcher.getApplicationInfo(PACKAGE, flags, work);
            return info != null && (info.flags & ApplicationInfo.FLAG_INSTALLED) != 0 ? info : null;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    // Whether there is anything to show for it (the settings search asks only this). Any thread.
    public static boolean offered(Context context) {
        return read(context, false).offered();
    }

    // Reads the state from the personal side. Quick, and needs neither Shizuku nor the work
    // profile's Shelter: the launcher service tells whether the work profile has the keyboard,
    // and a permission of another profile's copy of an app can be asked by that copy's uid.
    // Any thread.
    public static State read(Context context) {
        return read(context, true);
    }

    // build: also look into the app file (State.syncs)
    private static State read(Context context, boolean build) {
        State s = new State();
        PackageManager pm = context.getPackageManager();
        // The keyboard's number among the apps, the same in every profile
        int appId = -1;
        try {
            PackageInfo info = pm.getPackageInfo(PACKAGE, PackageManager.GET_PERMISSIONS);
            s.personalInstalled = true;
            s.system = isSystem(info.applicationInfo);
            if (info.requestedPermissions != null) {
                for (String p : info.requestedPermissions) {
                    if (PERMISSION.equals(p)) s.declares = true;
                }
            }
            s.personalGranted = pm.checkPermission(PERMISSION, PACKAGE) == PackageManager.PERMISSION_GRANTED;
            if (build && !s.system) s.syncs = syncs(info.applicationInfo);
            if (info.applicationInfo != null) appId = info.applicationInfo.uid % 100000;
        } catch (PackageManager.NameNotFoundException e) {
            // Not in the personal profile
        } catch (RuntimeException e) {
            DebugLog.e("Keyboard clipboard sync: could not look at the keyboard", e);
        }
        UserHandle work = AppCareShell.workHandle(context);
        if (work == null) return s;
        // UserHandle#hashCode() is the numeric id
        s.workUser = work.hashCode();
        int workUid = -1;
        try {
            LauncherApps launcher = context.getSystemService(LauncherApps.class);
            ApplicationInfo copy = workCopy(launcher, work, 0);
            if (copy == null) {
                // Frozen there (hidden by Shelter), it is still installed and keeps what it was
                // given. (Only after the first look said "none": a look that failed throws.)
                copy = workCopy(launcher, work, PackageManager.MATCH_UNINSTALLED_PACKAGES);
                s.workFrozen = copy != null;
            }
            if (copy != null) {
                s.workInstalled = true;
                workUid = copy.uid;
                if (isSystem(copy)) s.system = true;
                if (build && !s.system && !s.personalInstalled) s.syncs = syncs(copy);
            } else if (launcher != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                // Android 7: installed and switched on
                s.workInstalled = launcher.isPackageEnabled(PACKAGE, work);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Keyboard clipboard sync: could not look into the work profile", e);
        }
        // Also where the launcher service shows no copy (Android 7 shows no frozen one; a look
        // that failed): a grant left there must be seen, to be taken away
        if (workUid < 0 && appId >= 0) workUid = s.workUser * 100000 + appId;
        if (workUid >= 0) {
            try {
                s.workGranted = context.checkPermission(PERMISSION, -1, workUid) == PackageManager.PERMISSION_GRANTED;
                s.workKnown = true;
            } catch (RuntimeException e) {
                DebugLog.e("Keyboard clipboard sync: could not ask about the work profile's keyboard", e);
            }
        }
        return s;
    }

    // What stands in the way before Shizuku is asked: a text of R.string, or 0. Taking the
    // permission away needs nothing of the keyboard, except that Android cannot take it from a
    // frozen copy: when that is all there is to take, nothing can be done until it is unfrozen.
    public static int missing(State s, boolean on) {
        if (!on) return s.workFrozen && s.workGranted && !s.personalGranted ? R.string.kbclip_frozen : 0;
        if (s.workUser < 0) return R.string.work_profile_not_found;
        if (!s.personalInstalled && !s.workInstalled) return R.string.kbclip_missing_both;
        if (!s.personalInstalled) return R.string.kbclip_missing_personal;
        if (!s.workInstalled) return R.string.kbclip_missing_work;
        if (s.tooOld()) return R.string.kbclip_too_old;
        if (s.workFrozen) return R.string.kbclip_frozen;
        return 0;
    }

    // Whether the change has to reach into the work profile, which its Shelter lets the shell
    // do only while "Copy apps with Shizuku" is on. Taking it away reaches there only when
    // there is, or may be, something to take.
    public static boolean reachesWork(State s, boolean on) {
        if (s.workUser < 0) return false;
        return on || s.workGranted || (!s.workKnown && s.workInstalled);
    }

    // ---- the change ----

    public interface Done {
        // now: what Android says after the run. problem: null when it is as asked, or what to
        // tell the person. Main thread.
        void done(State now, @Nullable String problem);
    }

    // One change at a time, whoever asks (the page, an automation app): two runs side by side
    // could undo each other. The queue is the main thread's.
    private static boolean sRunning = false;
    private static final ArrayDeque<Runnable> sQueue = new ArrayDeque<>();
    // Changes asked for and not ended yet (counted from the moment they are asked, any thread)
    private static final AtomicInteger sPending = new AtomicInteger();
    // Told after every change, whoever asked for it (a page in front shows the new state)
    private static final ArrayList<Runnable> sWatchers = new ArrayList<>();

    // A change is running or waiting its turn: what read() says now may change in a moment.
    // Any thread.
    public static boolean busy() {
        return sPending.get() > 0;
    }

    // watcher runs on the main thread when a change starts and when it has ended (busy() tells
    // which, and whether another one follows). Main thread.
    public static void watch(Runnable watcher) {
        if (!sWatchers.contains(watcher)) sWatchers.add(watcher);
    }

    public static void unwatch(Runnable watcher) {
        sWatchers.remove(watcher);
    }

    private static void next() {
        Runnable job = sQueue.poll();
        if (job == null) {
            sRunning = false;
            return;
        }
        sRunning = true;
        job.run();
    }

    // Gives (on) or takes away the permission in both profiles, in one run of Shizuku's shell,
    // then reads what Android says. The caller has made sure that Shizuku can be used
    // (ShizukuHelper.isAvailable() and hasPermission()) and that nothing is missing (missing()).
    // Any thread; done runs on the main thread.
    public static void set(Context context, final boolean on, final Done done) {
        set(context, on, done, null);
    }

    // turn: for one who waits only so long for the change to start (an automation command).
    // 0 while it waits its turn, set to 1 here as it starts; set to 2 by the one who stopped
    // waiting, and the change is then not made behind their back.
    private static void set(Context context, final boolean on, final Done done, @Nullable final AtomicInteger turn) {
        final Context app = context.getApplicationContext();
        sPending.incrementAndGet();
        MAIN.post(() -> {
            sQueue.add(() -> {
                if (turn != null && !turn.compareAndSet(0, 1)) {
                    end(null, null, null);
                    return;
                }
                // (A page in front greys its row from here until the change has ended)
                tellWatchers();
                run(app, on, done);
            });
            if (!sRunning) next();
        });
    }

    private static void run(final Context app, final boolean on, final Done done) {
        final State before = read(app);
        final int personal = AppCareShell.myUser();
        final int work = before.workUser;
        if (on && work < 0) {
            end(done, before, app.getString(R.string.work_profile_not_found));
            return;
        }
        // Taken away wherever the keyboard is or still holds it. (Where the shell may not reach
        // the work profile, pm refuses that half; what Android says afterwards decides.)
        final boolean offPersonal = before.personalInstalled || before.personalGranted;
        final boolean offWork = work >= 0 && (before.workInstalled || before.workGranted);
        if (!on && !offPersonal && !offWork) {
            end(done, before, null);
            return;
        }
        // What pm answered for the personal and for the work profile ("exit code", a line
        // break, its output; null: not run)
        final String[] results = new String[2];
        final String what = "keyboard clipboard sync " + (on ? "on" : "off");
        ShizukuHelper.runInShell(what, shell -> {
            if (on) {
                results[0] = shell.setKeyboardClipSync(personal, true);
                // Not given here: not tried in the work profile either
                if (!worked(results[0])) return "1\n" + outputOf(results[0]);
                results[1] = shell.setKeyboardClipSync(work, true);
                return worked(results[1]) ? "0\n" : "1\n" + outputOf(results[1]);
            }
            // The personal profile first: that needs no way into the work profile
            if (offPersonal) results[0] = shell.setKeyboardClipSync(personal, false);
            if (offWork) results[1] = shell.setKeyboardClipSync(work, false);
            if (offPersonal && !worked(results[0])) return "1\n" + outputOf(results[0]);
            if (offWork && !worked(results[1])) return "1\n" + outputOf(results[1]);
            return "0\n";
        }, 30_000L, (success, output) -> {
            final State after = read(app);
            // Never left half on by this run, whatever went wrong on the way (pm refusing the
            // second profile, Shizuku gone in between): what Android says now decides, and what
            // this run gave is taken back. Also where it does not show yet: a run that ran out
            // of time may still be giving it.
            final boolean undoPersonal = on && !after.on() && !before.personalGranted;
            final boolean undoWork = on && !after.on() && !before.workGranted;
            if (!undoPersonal && !undoWork) {
                finish(app, on, results, output, after, done);
                return;
            }
            ShizukuHelper.runInShell(what + " (taken back)", shell -> {
                if (undoPersonal) shell.setKeyboardClipSync(personal, false);
                if (undoWork) shell.setKeyboardClipSync(work, false);
                return "0\n";
            }, 20_000L, (undone, ignored) -> finish(app, on, results, output, read(app), done));
        });
    }

    private static void finish(Context app, boolean on, String[] results, String output, State now, Done done) {
        boolean reached = on ? now.on() : !now.any();
        String problem = reached ? null : explain(app, on, results, output, now);
        if (problem != null) {
            DebugLog.d("Keyboard clipboard sync: not " + (on ? "on" : "off") + " (personal: "
                    + results[0] + ", work: " + results[1] + ", shell: " + output + ")");
            // Where it is still on (taking it away did not reach there, or what a failed run
            // gave could not be taken back): said with the reason
            int left = now.personalGranted && !now.workGranted ? R.string.kbclip_personal_only
                    : now.workGranted && !now.personalGranted ? R.string.kbclip_work_only : 0;
            if (left != 0) problem = problem + "\n\n" + app.getString(left);
        }
        end(done, now, problem);
    }

    // The end of a change (done null: one that was given up before its turn)
    private static void end(@Nullable Done done, State now, @Nullable String problem) {
        try {
            if (done != null) done.done(now, problem);
        } catch (RuntimeException e) {
            DebugLog.e("Keyboard clipboard sync: could not report the result", e);
        }
        sPending.decrementAndGet();
        tellWatchers();
        next();
    }

    private static void tellWatchers() {
        for (Runnable watcher : new ArrayList<>(sWatchers)) {
            try {
                watcher.run();
            } catch (RuntimeException e) {
                DebugLog.e("Keyboard clipboard sync: a page could not show the change", e);
            }
        }
    }

    // Did one shell command work? (the first line is the exit code)
    private static boolean worked(String result) {
        if (result == null || !result.startsWith("0\n") && !result.equals("0")) return false;
        String lower = result.toLowerCase(Locale.ROOT);
        return !lower.contains("exception") && !lower.contains("failure") && !lower.contains("error");
    }

    private static String outputOf(String result) {
        if (result == null) return "";
        int nl = result.indexOf('\n');
        return nl >= 0 ? result.substring(nl + 1).trim() : result.trim();
    }

    // Why it is not as asked, in words for the person. pm's own words are matched loosely: they
    // differ between Android versions (and Android 16's pm says nothing at all when the app
    // does not ask for the permission: missing() has told that before).
    private static String explain(Context c, boolean on, String[] results, String output, State now) {
        String personal = outputOf(results[0]);
        String work = outputOf(results[1]);
        String shell = output == null ? "" : output.trim();
        String all = (personal + "\n" + work + "\n" + shell).toLowerCase(Locale.ROOT);
        // "Package ... has not requested permission ...", or the newer "Permission ... isn't
        // requested by package ...": this build of the keyboard does not ask for it
        if (all.contains("not requested") || all.contains("isn't requested")) {
            return c.getString(R.string.kbclip_too_old);
        }
        // "Shell does not have permission to access user 10": the work profile keeps the shell
        // out. With the setting on all the same, the two sides of Shelter are out of step.
        if (all.contains("does not have permission to access user")) {
            return c.getString(SettingsManager.getInstance().getShizukuCloneEnabled()
                    ? R.string.kbclip_clone_stale : R.string.kbclip_needs_clone,
                    c.getString(R.string.settings_shizuku_clone));
        }
        // Frozen in the work profile: pm does not know a frozen app ("package not found")
        if (now.workFrozen && (on || now.workGranted)) return c.getString(R.string.kbclip_frozen);
        if (on) {
            // pm did not know the keyboard there, or it went meanwhile
            if (unknownPackage(personal)) return c.getString(R.string.kbclip_missing_personal);
            if (unknownPackage(work)) return c.getString(R.string.kbclip_missing_work);
            int missing = missing(now, true);
            if (missing != 0) return c.getString(missing);
        }
        String said = line(!work.isEmpty() ? work : !personal.isEmpty() ? personal : shell);
        return said.isEmpty() ? c.getString(R.string.kbclip_failed_silent) : c.getString(R.string.kbclip_failed, said);
    }

    private static boolean unknownPackage(String output) {
        String lower = output.toLowerCase(Locale.ROOT);
        return lower.contains("unknown package") || lower.contains("not installed for")
                || (lower.contains(PACKAGE) && lower.contains("not found"));
    }

    // The line of a shell's output that says what went wrong: the exception itself, without the
    // lines of code under it
    private static String line(String output) {
        String first = "";
        for (String l : output.split("\n")) {
            String t = l.trim();
            if (t.isEmpty() || t.startsWith("at ")) continue;
            if (first.isEmpty()) first = t;
            if (t.contains("Exception:") || t.contains("Error:")) {
                first = t;
                break;
            }
        }
        return first.length() > 300 ? first.substring(0, 300) : first;
    }

    // ---- commands (personal side) ----

    // (Answers only an automation app gets are in English, like the other commands' own; the
    // reasons the page shows too come in the app's language)
    private static final String SYSTEM_KEYBOARD = "The Samsung Keyboard on this phone is the phone's own, "
            + "not the port: Shelter leaves its permissions alone.";
    private static final String BUSY = "Shelter is still busy with a change to this from before. Send the command again.";

    @Override
    public Bundle handleMain(Context context, String method, Bundle args) {
        if (M_STATE.equals(method)) {
            // busy first: a change that ends in between is then in what is read
            boolean busy = busy();
            Bundle r = state(read(context));
            r.putBoolean("busy", busy);
            return r;
        }
        if (!M_SET.equals(method)) return null;
        Object on = args == null ? null : args.get("on");
        if (on == null) return PlusCommands.error("Missing argument: on");
        if (!(on instanceof Boolean)) return PlusCommands.error("on must be true or false");
        return setCommand(context, (Boolean) on);
    }

    private static Bundle state(State s) {
        return fill(PlusCommands.ok(), s);
    }

    private static Bundle fill(Bundle r, State s) {
        r.putBoolean("on", !s.system && s.on());
        r.putBoolean("personalInstalled", s.personalInstalled);
        r.putBoolean("workInstalled", s.workInstalled);
        r.putBoolean("workFrozen", s.workFrozen);
        r.putBoolean("systemKeyboard", s.system);
        r.putBoolean("declaresPermission", s.declares);
        if (s.syncs != null) r.putBoolean("supportsSync", s.syncs);
        r.putBoolean("personalGranted", s.personalGranted);
        r.putBoolean("workGranted", s.workGranted);
        r.putBoolean("shizuku", ShizukuHelper.isAvailable() && ShizukuHelper.hasPermission());
        return r;
    }

    // An error that still tells the state
    private static Bundle problem(String why, State s) {
        return fill(PlusCommands.error(why), s);
    }

    // main.keyboardClipSyncSet. From an automation app it runs on a thread of its own
    // (slowCommands) and waits for Shizuku's answer. No dialogs: every reason is in the answer.
    private static Bundle setCommand(Context context, boolean on) {
        final State[] after = new State[1];
        final String[] problem = new String[1];
        final CountDownLatch answered = new CountDownLatch(1);
        final AtomicInteger turn = new AtomicInteger();
        // Looked at and put in line in one step: of two commands sent at the same moment (each
        // has a thread of its own), the second then finds the first on its way
        synchronized (FeatKeyboard.class) {
            boolean busy = busy();
            State s = read(context);
            if (s.system) return problem(SYSTEM_KEYBOARD, s);
            // As asked already: nothing to run, and Shizuku is not needed. Not while another
            // change is on its way (a command sent just before this one): what is read now is
            // about to change, so this one takes its turn after it.
            if (!busy && (on ? s.on() : !s.mayHold())) return state(s);
            int missing = missing(s, on);
            if (missing != 0) return problem(context.getString(missing), s);
            if (!ShizukuHelper.isAvailable()) {
                return problem(context.getString(R.string.appcare_shizuku_not_running), s);
            }
            if (!ShizukuHelper.hasPermission()) {
                return problem(context.getString(R.string.appcare_shizuku_no_permission), s);
            }
            // Never switched on from here. (Taking it away is tried all the same: the personal
            // profile's needs no way into the work profile, and the answer says what is left.)
            if (on && !SettingsManager.getInstance().getShizukuCloneEnabled()) {
                return problem(context.getString(R.string.kbclip_needs_clone,
                        context.getString(R.string.settings_shizuku_clone)), s);
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                // Not through the automation door (which uses a thread): cannot wait here
                set(context, on, (now, why) -> { });
                Bundle r = state(s);
                r.putBoolean("started", true);
                return r;
            }
            set(context, on, (now, why) -> {
                after[0] = now;
                problem[0] = why;
                answered.countDown();
            }, turn);
        }
        try {
            // (A run takes at most 30 s, and 20 more when it takes back what it gave)
            if (!answered.await(60, TimeUnit.SECONDS)) {
                // Still waiting its turn behind another change: given up, and then not made
                // later behind the sender's back
                if (turn.compareAndSet(0, 2)) return problem(BUSY, read(context));
                // It has started: its end comes within that time
                if (!answered.await(60, TimeUnit.SECONDS)) return problem("Shizuku did not answer", read(context));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            turn.compareAndSet(0, 2);
            return problem("Interrupted", read(context));
        }
        return problem[0] != null ? problem(problem[0], after[0]) : state(after[0]);
    }

    // Giving another app a permission lets more in: "delete or expose data". Taking it away
    // (on is exactly false) and reading the state are harmless; anything else counts as giving.
    @Override
    public boolean isDangerous(String method, Bundle args) {
        return M_SET.equals(method) && !Boolean.FALSE.equals(args.get("on"));
    }

    private static final Set<String> SLOW = Collections.singleton(M_SET);

    @Override
    public Set<String> slowCommands() {
        return SLOW;
    }
}
