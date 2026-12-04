package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.UserHandle;
import android.os.UserManager;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.ShizukuHelper;
import net.typeblog.shelter.util.Utility;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// Personal profile: what needs Shizuku (the shell), because a profile owner has no say over the
// personal side or over another app's battery settings. Moving preinstalled apps into the
// profile, Google only in the profile, background limits of work apps, and a switched-off
// personal copy for apps that need one. Every action runs in Shizuku's process and answers later.
public final class AppCareShell {
    private AppCareShell() {
    }

    public interface Done {
        // On the main thread
        void done(boolean ok, String message);
    }

    static final String PREF_MOVED = "appcare_moved";                // moved into the profile
    static final String PREF_GOOGLE_OFF = "appcare_google_off";      // switched off on this side
    static final String PREF_BACKGROUND = "appcare_background";      // package -> mode
    static final String PREF_WAKELOCKS = "appcare_wakelocks_off";
    static final String PREF_COPIES = "appcare_personal_copies";

    // Preinstalled apps people most often want out of the personal side
    static final Set<String> SUGGESTED_MOVES = new HashSet<>(Arrays.asList(
            "ru.oneme.app",                 // MAX, preinstalled in Russia since September 2025
            "ru.vk.store",                  // RuStore
            "com.facebook.katana", "com.facebook.appmanager", "com.facebook.services", "com.facebook.system",
            "com.instagram.android", "com.linkedin.android", "com.netflix.mediaclient", "com.spotify.music",
            "com.amazon.mShop.android.shopping", "com.microsoft.skydrive"));

    // Google only in the profile: these keep working in the profile, and go off on this side
    static final String[] GOOGLE = {"com.android.vending", "com.google.android.gsf", "com.google.android.gms"};
    // ...and Meta's hidden preinstall services just go off
    static final String[] META = {"com.facebook.appmanager", "com.facebook.services", "com.facebook.system"};

    // Never switched off on the personal side: calls, messages, the keyboard and the like
    private static final String[] NEVER_MOVE_WORDS = {"dialer", "incall", "telecom", "phone", "contacts", "mms",
            "messag", "keyboard", "input", "camera", "clock", "shizuku"};

    // "default": not restricted (Android's normal setting, "Optimized"); "restricted": Android's
    // "Restricted". Android's "Unrestricted" (no battery optimization at all) is a system list
    // that the shell commands Shelter may run do not reach; it is set on the app's battery page.
    public static final String[] MODES = {"default", "restricted"};

    // ---- users ----

    static int myUser() {
        return android.os.Process.myUid() / 100000;
    }

    // The work profile's user id, seen from the personal side
    public static int workUser(Context context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                android.content.pm.CrossProfileApps cpa = context.getSystemService(android.content.pm.CrossProfileApps.class);
                // The profiles that have Shelter: the work profile, not a private space
                List<UserHandle> targets = cpa == null ? null : cpa.getTargetUserProfiles();
                // UserHandle#hashCode() is the numeric id
                if (targets != null && !targets.isEmpty()) return targets.get(0).hashCode();
            }
            UserManager um = context.getSystemService(UserManager.class);
            for (UserHandle h : um.getUserProfiles()) {
                if (!h.equals(android.os.Process.myUserHandle())) return h.hashCode();
            }
        } catch (RuntimeException e) {
            DebugLog.e("AppCare: could not find the work profile", e);
        }
        return -1;
    }

    // Null when Shizuku can be used right now, or why not
    public static String notReady(Context context) {
        if (!ShizukuHelper.isAvailable()) return context.getString(R.string.appcare_shizuku_not_running);
        if (!ShizukuHelper.hasPermission()) return context.getString(R.string.appcare_shizuku_no_permission);
        return null;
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

    private static boolean installedHere(Context context, String pkg) {
        try {
            context.getPackageManager().getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // Installed, not frozen (hidden) and switched on in the given profile of this user. Asked
    // through the launcher service, which may look into this user's own profiles.
    private static boolean usableInProfile(Context context, String pkg, int user) {
        try {
            LauncherApps launcher = context.getSystemService(LauncherApps.class);
            // The handle of any app id in that user (Android 7's public way to get one)
            UserHandle handle = UserHandle.getUserHandleForUid(user * 100000 + android.os.Process.myUid() % 100000);
            return launcher != null && launcher.isPackageEnabled(pkg, handle);
        } catch (RuntimeException e) {
            DebugLog.e("AppCare: could not look at " + pkg + " in the profile", e);
            return false;
        }
    }

    private static boolean enabledHere(Context context, String pkg) {
        try {
            return context.getPackageManager().getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS).enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // Runs a list of shell steps in Shizuku; the whole outcome is reported once
    private interface Steps {
        // Returns null when everything worked, or what went wrong
        String run(net.typeblog.shelter.services.IShizukuShell shell, StringBuilder log) throws Exception;
    }

    private static void runSteps(Context context, String what, Steps steps, Done done) {
        String problem = notReady(context);
        if (problem != null) {
            done.done(false, problem);
            return;
        }
        final String[] failure = new String[1];
        ShizukuHelper.runInShell(what, shell -> {
            StringBuilder log = new StringBuilder();
            failure[0] = steps.run(shell, log);
            DebugLog.d("AppCare " + what + ": " + log);
            return failure[0] == null ? "0\n" : "1\n" + failure[0];
        }, 3 * 60_000L, (success, output) -> {
            if (failure[0] != null) done.done(false, failure[0]);
            else done.done(success, success ? "" : output);
        });
    }

    // ---- moving preinstalled apps into the profile ----

    static boolean neverMove(Context context, String pkg) {
        if (AppCareClean.never(context, pkg)) return true;
        for (String g : GOOGLE) if (g.equals(pkg)) return true;
        String p = pkg.toLowerCase(Locale.ROOT);
        for (String w : NEVER_MOVE_WORDS) if (p.contains(w)) return true;
        return Utility.isInputMethod(context, pkg);
    }

    // Preinstalled apps of the personal side that could go into the profile
    public static Bundle personalList(Context context) {
        PackageManager pm = context.getPackageManager();
        Set<String> withIcon = new HashSet<>(), home = new HashSet<>();
        int flags = PackageManager.MATCH_DISABLED_COMPONENTS;
        for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER), flags)) withIcon.add(ri.activityInfo.packageName);
        for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME), flags)) home.add(ri.activityInfo.packageName);
        Set<String> moved = Plus.getSet(PREF_MOVED);
        List<Object[]> rows = new ArrayList<>();
        for (ApplicationInfo info : pm.getInstalledApplications(flags)) {
            String pkg = info.packageName;
            boolean suggested = SUGGESTED_MOVES.contains(pkg);
            boolean system = (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            if (!suggested && !moved.contains(pkg) && (!system || !withIcon.contains(pkg))) continue;
            if (home.contains(pkg) || neverMove(context, pkg)) continue;
            rows.add(new Object[]{pkg, pm.getApplicationLabel(info).toString(), info.enabled,
                    moved.contains(pkg), suggested});
        }
        rows.sort((a, b) -> {
            boolean sa = (Boolean) a[4], sb = (Boolean) b[4];
            if (sa != sb) return sa ? -1 : 1;
            return ((String) a[1]).compareToIgnoreCase((String) b[1]);
        });
        int n = rows.size();
        String[] pkgs = new String[n], labels = new String[n];
        boolean[] enabled = new boolean[n], isMoved = new boolean[n], suggested = new boolean[n];
        for (int i = 0; i < n; i++) {
            pkgs[i] = (String) rows.get(i)[0];
            labels[i] = (String) rows.get(i)[1];
            enabled[i] = (Boolean) rows.get(i)[2];
            isMoved[i] = (Boolean) rows.get(i)[3];
            suggested[i] = (Boolean) rows.get(i)[4];
        }
        Bundle r = PlusCommands.ok();
        r.putStringArray("packages", pkgs);
        r.putStringArray("labels", labels);
        r.putBooleanArray("enabled", enabled);
        r.putBooleanArray("moved", isMoved);
        r.putBooleanArray("suggested", suggested);
        r.putStringArray("googleOff", Plus.toArray(Plus.getSet(PREF_GOOGLE_OFF)));
        return r;
    }

    // Make the app available in the profile, then switch off the personal one
    public static void moveIntoProfile(Context context, String pkg, Done done) {
        if (!installedHere(context, pkg)) {
            done.done(false, context.getString(R.string.appcare_not_installed_here, pkg));
            return;
        }
        if (neverMove(context, pkg)) {
            done.done(false, context.getString(R.string.appcare_move_refused));
            return;
        }
        int work = workUser(context), me = myUser();
        if (work < 0) {
            done.done(false, context.getString(R.string.appcare_no_work_profile));
            return;
        }
        runSteps(context, "move " + pkg, (shell, log) -> {
            String r = shell.installExisting(pkg, work);
            log.append(r).append('\n');
            if (!worked(r) || !r.contains("installed for user")) {
                return context.getString(R.string.appcare_move_failed_work, outputOf(r));
            }
            r = shell.setAppEnabled(pkg, work, true);
            log.append(r).append('\n');
            if (!worked(r)) return context.getString(R.string.appcare_move_failed_work, outputOf(r));
            r = shell.setAppEnabled(pkg, me, false);
            log.append(r);
            if (!worked(r)) return context.getString(R.string.appcare_move_failed_personal, outputOf(r));
            return null;
        }, (ok, message) -> {
            if (ok) {
                Set<String> moved = Plus.getSet(PREF_MOVED);
                moved.add(pkg);
                Plus.putSet(PREF_MOVED, moved);
            }
            done.done(ok, message);
        });
    }

    // Switch the personal one on again. The copy in the profile stays; freeze or remove it there.
    public static void moveBack(Context context, String pkg, Done done) {
        int me = myUser();
        runSteps(context, "move back " + pkg, (shell, log) -> {
            String r = shell.setAppEnabled(pkg, me, true);
            log.append(r);
            return worked(r) ? null : outputOf(r);
        }, (ok, message) -> {
            if (ok) {
                Set<String> moved = Plus.getSet(PREF_MOVED);
                moved.remove(pkg);
                Plus.putSet(PREF_MOVED, moved);
            }
            done.done(ok, message);
        });
    }

    // ---- Google only in the profile ----

    public static void googleOnlyInProfile(Context context, Done done) {
        int work = workUser(context), me = myUser();
        if (work < 0) {
            done.done(false, context.getString(R.string.appcare_no_work_profile));
            return;
        }
        List<String> google = new ArrayList<>(), meta = new ArrayList<>();
        for (String p : GOOGLE) if (installedHere(context, p)) google.add(p);
        for (String p : META) if (installedHere(context, p)) meta.add(p);
        if (google.isEmpty() && meta.isEmpty()) {
            done.done(false, context.getString(R.string.appcare_google_none));
            return;
        }
        List<String> off = new ArrayList<>();
        runSteps(context, "Google only in the profile", (shell, log) -> {
            // 1. They must work in the profile, or the phone would be left without them
            for (String p : google) {
                String r = shell.installExisting(p, work);
                log.append(r).append('\n');
                if (!worked(r) || !r.contains("installed for user")) {
                    return context.getString(R.string.appcare_move_failed_work, p + ": " + outputOf(r));
                }
                r = shell.setAppEnabled(p, work, true);
                log.append(r).append('\n');
                if (!worked(r)) return context.getString(R.string.appcare_move_failed_work, p + ": " + outputOf(r));
            }
            // "installed" is also the answer for an app that is there but frozen (hidden) in the
            // profile, which the shell cannot undo: look at each one before anything goes off
            for (String p : google) {
                if (!usableInProfile(context, p, work)) {
                    log.append(p).append(" is frozen or off in the profile");
                    return context.getString(R.string.appcare_google_frozen_in_work, Plus.label(context, p));
                }
            }
            // 2. Off on this side (the Store first, Play services last)
            StringBuilder failed = new StringBuilder();
            for (String p : google) {
                String r = shell.setAppEnabled(p, me, false);
                log.append(r).append('\n');
                if (worked(r)) off.add(p);
                else failed.append(p).append(": ").append(outputOf(r)).append('\n');
            }
            for (String p : meta) {
                String r = shell.setAppEnabled(p, me, false);
                log.append(r).append('\n');
                if (worked(r)) off.add(p);
                else failed.append(p).append(": ").append(outputOf(r)).append('\n');
            }
            return failed.length() == 0 ? null : failed.toString().trim();
        }, (ok, message) -> {
            Set<String> recorded = Plus.getSet(PREF_GOOGLE_OFF);
            recorded.addAll(off);
            Plus.putSet(PREF_GOOGLE_OFF, recorded);
            done.done(ok, message);
        });
    }

    public static void googleBack(Context context, Done done) {
        Set<String> recorded = Plus.getSet(PREF_GOOGLE_OFF);
        // Also anything of the set that is off now, in case the list was lost
        for (String p : GOOGLE) if (installedHere(context, p) && !enabledHere(context, p)) recorded.add(p);
        if (recorded.isEmpty()) {
            done.done(true, "");
            return;
        }
        int me = myUser();
        List<String> on = new ArrayList<>();
        // Play services first, the Store last
        List<String> order = new ArrayList<>(recorded);
        order.sort((a, b) -> Integer.compare(rank(b), rank(a)));
        runSteps(context, "Google back on the personal side", (shell, log) -> {
            StringBuilder failed = new StringBuilder();
            for (String p : order) {
                String r = shell.setAppEnabled(p, me, true);
                log.append(r).append('\n');
                if (worked(r)) on.add(p);
                else failed.append(p).append(": ").append(outputOf(r)).append('\n');
            }
            return failed.length() == 0 ? null : failed.toString().trim();
        }, (ok, message) -> {
            Set<String> left = Plus.getSet(PREF_GOOGLE_OFF);
            left.removeAll(on);
            Plus.putSet(PREF_GOOGLE_OFF, left);
            done.done(ok, message);
        });
    }

    private static int rank(String pkg) {
        for (int i = 0; i < GOOGLE.length; i++) if (GOOGLE[i].equals(pkg)) return i;
        return -1;
    }

    public static boolean googleOff() {
        return !Plus.getSet(PREF_GOOGLE_OFF).isEmpty();
    }

    // ---- background limits of work apps ----

    // Android's own default for both background app-ops is "allow" (what Settings writes for
    // "Optimized"). The app-op mode "default" would be stored as it is and count as restricted,
    // so it is never written.
    private static String opMode(String mode) {
        return "restricted".equals(mode) ? "ignore" : "allow";
    }

    public static void setBackground(Context context, List<String> packages, String mode, Done done) {
        if (!Arrays.asList(MODES).contains(mode)) {
            done.done(false, "mode must be default or restricted");
            return;
        }
        int work = workUser(context);
        if (work < 0) {
            done.done(false, context.getString(R.string.appcare_no_work_profile));
            return;
        }
        String op = opMode(mode);
        List<String> changed = new ArrayList<>();
        runSteps(context, "background " + mode, (shell, log) -> {
            StringBuilder failed = new StringBuilder();
            for (String p : packages) {
                // The battery setting "Restricted" is this app-op; the second one covers old apps
                String r = shell.setAppOp(p, work, "RUN_ANY_IN_BACKGROUND", op);
                log.append(r).append('\n');
                if (!worked(r)) {
                    failed.append(p).append(": ").append(outputOf(r)).append('\n');
                    continue;
                }
                log.append(shell.setAppOp(p, work, "RUN_IN_BACKGROUND", op)).append('\n');
                changed.add(p);
            }
            return failed.length() == 0 ? null : failed.toString().trim();
        }, (ok, message) -> {
            JSONObject modes = Plus.getObject(PREF_BACKGROUND);
            for (String p : changed) {
                try {
                    if ("default".equals(mode)) modes.remove(p);
                    else modes.put(p, mode);
                } catch (org.json.JSONException e) {
                    // Cannot happen with a text key
                }
            }
            Plus.putObject(PREF_BACKGROUND, modes);
            done.done(ok, message);
        });
    }

    public static void setWakeLocks(Context context, String pkg, boolean allowed, Done done) {
        int work = workUser(context);
        if (work < 0) {
            done.done(false, context.getString(R.string.appcare_no_work_profile));
            return;
        }
        runSteps(context, "wake locks " + pkg, (shell, log) -> {
            // "allow" is Android's own default for wake locks (the mode "default" would be stored)
            String r = shell.setAppOp(pkg, work, "WAKE_LOCK", allowed ? "allow" : "ignore");
            log.append(r);
            return worked(r) ? null : outputOf(r);
        }, (ok, message) -> {
            if (ok) {
                Set<String> off = Plus.getSet(PREF_WAKELOCKS);
                if (allowed) off.remove(pkg);
                else off.add(pkg);
                Plus.putSet(PREF_WAKELOCKS, off);
            }
            done.done(ok, message);
        });
    }

    // What Shelter set (Android does not tell other apps an app's current setting)
    public static Bundle backgroundList() {
        Bundle r = PlusCommands.ok();
        JSONObject modes = Plus.getObject(PREF_BACKGROUND);
        Bundle m = new Bundle();
        for (Iterator<String> it = modes.keys(); it.hasNext(); ) {
            String p = it.next();
            m.putString(p, modes.optString(p, "default"));
        }
        r.putBundle("modes", m);
        r.putStringArray("wakeLocksOff", Plus.toArray(Plus.getSet(PREF_WAKELOCKS)));
        return r;
    }

    // ---- a switched-off personal copy ----

    // Some apps (banks, mostly) only start in the profile if a copy exists on the personal side,
    // even a switched-off one. The copy is installed and at once switched off.
    public static void personalCopy(Context context, String pkg, Done done) {
        if (installedHere(context, pkg) && enabledHere(context, pkg)) {
            done.done(false, context.getString(R.string.appcare_copy_exists));
            return;
        }
        int me = myUser();
        runSteps(context, "personal copy " + pkg, (shell, log) -> {
            String r = shell.installExisting(pkg, me);
            log.append(r).append('\n');
            if (!worked(r) || !r.contains("installed for user")) return outputOf(r);
            r = shell.setAppEnabled(pkg, me, false);
            log.append(r);
            return worked(r) ? null : outputOf(r);
        }, (ok, message) -> {
            if (ok) {
                Set<String> copies = Plus.getSet(PREF_COPIES);
                copies.add(pkg);
                Plus.putSet(PREF_COPIES, copies);
            }
            done.done(ok, message);
        });
    }

    public static Set<String> movedApps() {
        return Plus.getSet(PREF_MOVED);
    }

    public static Set<String> personalCopies() {
        return Plus.getSet(PREF_COPIES);
    }
}
