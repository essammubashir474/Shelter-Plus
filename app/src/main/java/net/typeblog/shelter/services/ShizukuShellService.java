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
// The interface is intentionally narrow: it can do exactly that one thing.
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
        if (packageName == null || !PACKAGE_NAME.matcher(packageName).matches() || userId < 0) {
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

    // Shelter Plus: app-ops that may be changed, and their modes
    private static final java.util.Set<String> APP_OPS = new java.util.HashSet<>(java.util.Arrays.asList(
            "RUN_ANY_IN_BACKGROUND", "RUN_IN_BACKGROUND", "WAKE_LOCK", "START_FOREGROUND",
            "SCHEDULE_EXACT_ALARM", "SYSTEM_ALERT_WINDOW", "GET_USAGE_STATS", "REQUEST_INSTALL_PACKAGES"));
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
                || !APP_OPS.contains(op) || !APP_OP_MODES.contains(mode)) {
            return "-1\nInvalid arguments";
        }
        return run(java.util.Arrays.asList("appops", "set", "--user", String.valueOf(userId), packageName, op, mode), null, 0);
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
        } else {
            return "-1\nInvalid arguments";
        }
        if (userId < 0) return "-1\nInvalid arguments";
        return run(java.util.Arrays.asList("appops", "set", "--user", String.valueOf(userId),
                net.typeblog.shelter.BuildConfig.APPLICATION_ID, op, "allow"), null, 0);
    }
}
