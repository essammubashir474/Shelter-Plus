package net.typeblog.shelter.services;

import android.content.Context;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import androidx.annotation.Keep;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

// This class does NOT run inside the Shelter process. Shizuku starts it in a process of its own
// that carries the shell (ADB) identity, which is allowed to make an already installed
// application available to another user / profile without going through the system installer UI.
// The interface is intentionally narrow: each method runs one fixed command, with every argument
// checked first (package names against a strict pattern, other values against short lists), and
// nothing is ever handed to a shell to interpret. There is no way to uninstall an app here.
@Keep
public class ShizukuShellService extends IShizukuShell.Stub {
    private static final Pattern PACKAGE_NAME = Pattern.compile("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+");

    @Keep
    public ShizukuShellService() {
    }

    @Keep
    public ShizukuShellService(Context context) {
    }

    @Override
    public void destroy() {
        System.exit(0);
    }

    @Override
    public String installExisting(String packageName, int userId) {
        if (packageName == null || !PACKAGE_NAME.matcher(packageName).matches() || userId < 0) {
            return "-1\nInvalid arguments";
        }

        List<String> command = new ArrayList<>();
        command.add("pm");
        command.add("install-existing");
        command.add("--user");
        command.add(String.valueOf(userId));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            command.add("--wait");
        }
        command.add(packageName);

        return run(command, null, 0);
    }

    // Runs a command and returns "exit code\noutput". If input is given, exactly size bytes of
    // it are fed to the command.
    private static String run(List<String> command, ParcelFileDescriptor input, long size) {
        try {
            final Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            Thread feeder = null;
            if (input != null) {
                feeder = new Thread(() -> {
                    try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(input);
                         java.io.OutputStream out = process.getOutputStream()) {
                        byte[] buffer = new byte[65536];
                        long left = size;
                        int n;
                        while (left > 0 && (n = in.read(buffer, 0, (int) Math.min(buffer.length, left))) > -1) {
                            out.write(buffer, 0, n);
                            left -= n;
                        }
                    } catch (Exception e) {
                        // The command reports what it did not get
                    }
                });
                feeder.start();
            } else {
                process.getOutputStream().close();
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            try (InputStream is = process.getInputStream()) {
                byte[] buffer = new byte[4096];
                int n;
                // Cap the output: a failing command can print a long stack trace
                while ((n = is.read(buffer)) > -1) {
                    if (output.size() < 16 * 1024) output.write(buffer, 0, n);
                }
            }
            int exitCode = process.waitFor();
            if (feeder != null) feeder.join(5000);
            return exitCode + "\n" + output.toString("UTF-8").trim();
        } catch (Exception e) {
            return "-1\n" + e;
        }
    }

    private static boolean failed(String result) {
        String lower = result.toLowerCase();
        return !result.startsWith("0\n") || lower.contains("failure") || lower.contains("exception")
                || lower.contains("error");
    }

    @Override
    public String installApks(int userId, ParcelFileDescriptor[] apks, long[] sizes) {
        if (userId < 0 || apks == null || sizes == null || apks.length == 0 || apks.length != sizes.length) {
            return "-1\nInvalid arguments";
        }
        long total = 0;
        for (long size : sizes) {
            if (size <= 0) return "-1\nInvalid arguments";
            total += size;
        }

        // 1. A session for that user
        String created = run(java.util.Arrays.asList("pm", "install-create", "--user", String.valueOf(userId),
                "-r", "-S", String.valueOf(total)), null, 0);
        java.util.regex.Matcher matcher = Pattern.compile("\\[(\\d+)\\]").matcher(created);
        if (failed(created) || !matcher.find()) {
            closeAll(apks);
            return created;
        }
        String session = matcher.group(1);

        // 2. Every file into it
        for (int i = 0; i < apks.length; i++) {
            String written = run(java.util.Arrays.asList("pm", "install-write", "-S", String.valueOf(sizes[i]),
                    session, "split" + i + ".apk", "-"), apks[i], sizes[i]);
            if (failed(written)) {
                run(java.util.Arrays.asList("pm", "install-abandon", session), null, 0);
                for (int j = i + 1; j < apks.length; j++) closeQuietly(apks[j]);
                return written;
            }
        }

        // 3. Install
        return run(java.util.Arrays.asList("pm", "install-commit", session), null, 0);
    }

    private static void closeAll(ParcelFileDescriptor[] descriptors) {
        for (ParcelFileDescriptor descriptor : descriptors) closeQuietly(descriptor);
    }

    private static void closeQuietly(ParcelFileDescriptor descriptor) {
        try {
            if (descriptor != null) descriptor.close();
        } catch (Exception e) {
            // Nothing to do about it
        }
    }

    @Override
    public String setAppEnabled(String packageName, int userId, boolean enabled) {
        if (packageName == null || !PACKAGE_NAME.matcher(packageName).matches() || userId < 0
                || (!enabled && NEVER_STOP.contains(packageName))) {
            return "-1\nInvalid arguments";
        }
        return run(java.util.Arrays.asList("pm", enabled ? "enable" : "disable-user",
                "--user", String.valueOf(userId), packageName), null, 0);
    }

    @Override
    public String enableKeyboard(String imeId, int userId) {
        // "package/service", as listed by "ime list"
        if (imeId == null || userId < 0 || !Pattern.compile("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+").matcher(imeId).matches()) {
            return "-1\nInvalid arguments";
        }
        String enabled = run(java.util.Arrays.asList("ime", "enable", "--user", String.valueOf(userId), imeId), null, 0);
        if (failed(enabled)) return enabled;
        return run(java.util.Arrays.asList("ime", "set", "--user", String.valueOf(userId), imeId), null, 0);
    }

    // Shelter Plus: app-ops that may be changed, and their modes. The names are the ones
    // "appops set" knows (AppOpsManager's short names). USE_FULL_SCREEN_INTENT is the call
    // screen of Android 14+; WRITE_SETTINGS ("Modify system settings") only for Shelter itself.
    private static final java.util.Set<String> APP_OPS = new java.util.HashSet<>(java.util.Arrays.asList(
            "RUN_ANY_IN_BACKGROUND", "RUN_IN_BACKGROUND", "WAKE_LOCK", "START_FOREGROUND",
            "SCHEDULE_EXACT_ALARM", "SYSTEM_ALERT_WINDOW", "GET_USAGE_STATS", "REQUEST_INSTALL_PACKAGES",
            "USE_FULL_SCREEN_INTENT", "WRITE_SETTINGS"));
    private static final java.util.Set<String> OWN_ONLY_APP_OPS = new java.util.HashSet<>(java.util.Collections.singletonList(
            "WRITE_SETTINGS"));
    private static final java.util.Set<String> APP_OP_MODES = new java.util.HashSet<>(java.util.Arrays.asList(
            "allow", "ignore", "deny", "default", "foreground"));

    @Override
    public String setQuietMode(int userId, boolean quiet) {
        if (userId <= 0) return "-1\nInvalid arguments";
        // This process has the shell's identity (MANAGE_USERS, MODIFY_QUIET_MODE) but no app
        // context of its own, so the user service is called directly. Android checks that the
        // package named in the call belongs to the caller: for the shell that is com.android.shell.
        // Turning a profile back on still asks for its PIN if it has one: no flag skips that here.
        try {
            android.os.IBinder binder = (android.os.IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "user");
            if (binder == null) return "-1\nThe user service is not available";
            Object um = Class.forName("android.os.IUserManager$Stub")
                    .getMethod("asInterface", android.os.IBinder.class).invoke(null, binder);
            // Android 9 and later: requestQuietModeEnabled(callingPackage, enable, userId, target[, flags]);
            // Android 7 and 8: setQuietModeEnabled(userId, enable[, target])
            java.lang.reflect.Method request = null, legacy = null;
            for (java.lang.reflect.Method m : um.getClass().getMethods()) {
                if (m.getName().equals("requestQuietModeEnabled")) request = m;
                else if (m.getName().equals("setQuietModeEnabled")) legacy = m;
            }
            java.lang.reflect.Method method = request != null ? request : legacy;
            if (method == null) return "-1\nThis Android version cannot pause a profile";
            Class<?>[] types = method.getParameterTypes();
            Object[] values = new Object[types.length];
            boolean userGiven = false;
            for (int i = 0; i < types.length; i++) {
                if (types[i] == String.class) {
                    values[i] = "com.android.shell";
                } else if (types[i] == boolean.class) {
                    values[i] = quiet;
                } else if (types[i] == int.class) {
                    // The first number is the user, a second one the flags (none)
                    values[i] = userGiven ? 0 : userId;
                    userGiven = true;
                } else {
                    // The IntentSender to start afterwards: none
                    values[i] = null;
                }
            }
            Object result = method.invoke(um, values);
            // false: Android is asking for the profile's PIN before turning it on
            return Boolean.FALSE.equals(result) ? "0\nconfirm" : "0\ndone";
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            String hint = android.os.Process.myUid() == 0
                    ? " (Shizuku runs as root here; pausing needs Shizuku started through wireless debugging or adb)" : "";
            return "-1\n" + cause + hint;
        } catch (Throwable e) {
            return "-1\n" + e;
        }
    }

    @Override
    public String setAppOp(String packageName, int userId, String op, String mode) {
        if (packageName == null || !PACKAGE_NAME.matcher(packageName).matches() || userId < 0
                || !APP_OPS.contains(op) || !APP_OP_MODES.contains(mode)
                || (OWN_ONLY_APP_OPS.contains(op) && !OWN_PACKAGE.equals(packageName))) {
            return "-1\nInvalid arguments";
        }
        return run(java.util.Arrays.asList("appops", "set", "--user", String.valueOf(userId), packageName, op, mode), null, 0);
    }

    private static final String OWN_PACKAGE = net.typeblog.shelter.BuildConfig.APPLICATION_ID;

    // Apps that are never stopped or switched off: Shelter itself (its filter, alarms and safety features would
    // stop with it), Shizuku (this very process), and the core of the system
    private static final java.util.Set<String> NEVER_STOP = new java.util.HashSet<>(java.util.Arrays.asList(
            OWN_PACKAGE, "moe.shizuku.privileged.api", "com.android.systemui", "com.android.phone",
            "com.android.shell", "com.android.settings"));

    @Override
    public String forceStop(String packageName, int userId) {
        if (packageName == null || !PACKAGE_NAME.matcher(packageName).matches() || userId < 0
                || NEVER_STOP.contains(packageName)) {
            return "-1\nInvalid arguments";
        }
        return run(java.util.Arrays.asList("am", "force-stop", "--user", String.valueOf(userId), packageName), null, 0);
    }

    // The names "am set-standby-bucket" takes. "never" is left out: it is for apps never used.
    private static final java.util.Set<String> STANDBY_BUCKETS = new java.util.HashSet<>(java.util.Arrays.asList(
            "active", "working_set", "frequent", "rare", "restricted"));

    @Override
    public String setStandbyBucket(String packageName, int userId, String bucket) {
        if (packageName == null || !PACKAGE_NAME.matcher(packageName).matches() || userId < 0
                || bucket == null || !STANDBY_BUCKETS.contains(bucket)) {
            return "-1\nInvalid arguments";
        }
        // Shelter's own alarms and jobs must keep running
        if (OWN_PACKAGE.equals(packageName) && !"active".equals(bucket) && !"working_set".equals(bucket)) {
            return "-1\nInvalid arguments";
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return "-1\nNeeds Android 9 or later";
        if ("restricted".equals(bucket) && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return "-1\nThe restricted bucket needs Android 11 or later";
        }
        return run(java.util.Arrays.asList("am", "set-standby-bucket", "--user", String.valueOf(userId),
                packageName, bucket), null, 0);
    }

    @Override
    public String setPowerAllowlisted(String packageName, boolean on) {
        if (packageName == null || !PACKAGE_NAME.matcher(packageName).matches()) {
            return "-1\nInvalid arguments";
        }
        String result = run(java.util.Arrays.asList("cmd", "deviceidle", "whitelist",
                (on ? "+" : "-") + packageName), null, 0);
        // Exits with 0 even when it did not know the app
        if (result.startsWith("0\n") && result.contains("Unknown package")) return "1\n" + result.substring(2);
        return result;
    }

    // The Samsung Keyboard port and the one permission it may be given here (the same names as
    // plus/FeatKeyboard, which runs in Shelter's own process)
    private static final String KEYBOARD = "com.samsung.android.honeyboard";
    private static final String KEYBOARD_PERMISSION = "android.permission.INTERACT_ACROSS_USERS";

    @Override
    public String setKeyboardClipSync(int userId, boolean on) {
        if (userId < 0) return "-1\nInvalid arguments";
        return run(java.util.Arrays.asList("pm", on ? "grant" : "revoke", "--user", String.valueOf(userId),
                KEYBOARD, KEYBOARD_PERMISSION), null, 0);
    }

    @Override
    public String setPackagesSuspended(String[] packages, int userId, boolean suspended) {
        if (packages == null || packages.length == 0 || userId < 0) return "-1\nInvalid arguments";
        java.util.List<String> cmd = new java.util.ArrayList<>(java.util.Arrays.asList("pm",
                suspended ? "suspend" : "unsuspend", "--user", String.valueOf(userId)));
        for (String p : packages) {
            if (p == null || !PACKAGE_NAME.matcher(p).matches()) return "-1\nInvalid arguments";
            cmd.add(p);
        }
        return run(cmd, null, 0);
    }

    @Override
    public String grantOwnAccess(String access, int userId) {
        if ("notification_listener".equals(access) && userId >= 0) {
            // Shelter Plus: Shelter's own listener of work notifications, nothing else
            return run(java.util.Arrays.asList("cmd", "notification", "allow_listener",
                    net.typeblog.shelter.BuildConfig.APPLICATION_ID + "/net.typeblog.shelter.plus.WorkNotificationService",
                    String.valueOf(userId)), null, 0);
        }
        final String op;
        if ("usage".equals(access)) {
            op = "GET_USAGE_STATS";
        } else if ("all_files".equals(access)) {
            op = "MANAGE_EXTERNAL_STORAGE";
        } else if ("overlay".equals(access)) {
            op = "SYSTEM_ALERT_WINDOW";
        } else if ("write_settings".equals(access)) {
            // "Modify system settings", for a work sound or a mode's brightness
            op = "WRITE_SETTINGS";
        } else {
            return "-1\nInvalid arguments";
        }
        if (userId < 0) return "-1\nInvalid arguments";
        return run(java.util.Arrays.asList("appops", "set", "--user", String.valueOf(userId),
                net.typeblog.shelter.BuildConfig.APPLICATION_ID, op, "allow"), null, 0);
    }
}
