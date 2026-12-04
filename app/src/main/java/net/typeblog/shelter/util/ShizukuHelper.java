package net.typeblog.shelter.util;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import net.typeblog.shelter.BuildConfig;
import net.typeblog.shelter.services.IShizukuShell;
import net.typeblog.shelter.services.ShizukuShellService;

import rikka.shizuku.Shizuku;

// Cloning through Shizuku.
// The normal way of cloning (a PackageInstaller session committed inside the target profile)
// depends on the system's installer UI. On some vendor ROMs that UI misbehaves inside a work
// profile; e.g. on Honor MagicOS it asks for the lock screen credential for apps unknown to
// its app market and then never accepts the answer, looping forever.
// With Shizuku we can instead ask the package manager, with shell identity, to make the
// already-installed package available to the other profile ("pm install-existing").
// No APK is copied and no installer UI is involved.
public class ShizukuHelper {
    public interface PermissionCallback {
        void onResult(boolean granted);
    }

    public interface InstallCallback {
        // Always invoked on the main thread
        void onResult(boolean success, String output);
    }

    private static final int REQUEST_CODE = 0x5e17;
    private static final long TIMEOUT_MS = 60 * 1000;
    private static final Handler sHandler = new Handler(Looper.getMainLooper());

    // Is the Shizuku service running and reachable from this profile?
    public static boolean isAvailable() {
        try {
            return Shizuku.pingBinder() && !Shizuku.isPreV11();
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean hasPermission() {
        try {
            return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable e) {
            return false;
        }
    }

    public static void requestPermission(PermissionCallback callback) {
        if (hasPermission()) {
            callback.onResult(true);
            return;
        }

        try {
            Shizuku.addRequestPermissionResultListener(new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(int requestCode, int grantResult) {
                    if (requestCode != REQUEST_CODE) return;
                    Shizuku.removeRequestPermissionResultListener(this);
                    sHandler.post(() -> callback.onResult(grantResult == PackageManager.PERMISSION_GRANTED));
                }
            });
            Shizuku.requestPermission(REQUEST_CODE);
        } catch (Throwable e) {
            DebugLog.e("Shizuku permission request failed", e);
            callback.onResult(false);
        }
    }

    // What to ask the shell service for; returns "exit code\noutput"
    public interface ShellAction {
        String run(IShizukuShell shell) throws Exception;
    }

    // Make an installed package available to the given user (profile)
    public static void installExisting(String packageName, int userId, InstallCallback callback) {
        runInShell("install-existing " + packageName + " for user " + userId,
                (shell) -> shell.installExisting(packageName, userId), callback);
    }

    // Did "pm install-existing" work? result: IShizukuShell.installExisting's "exit code\noutput".
    // Android 10 and later (Shelter passes --wait there) answer "Installing package ... Received
    // intent for package install" and give the outcome only in the exit code; older versions
    // answer "Package ... installed for user".
    public static boolean installExistingWorked(String result) {
        if (result == null || !(result.startsWith("0\n") || result.equals("0"))) return false;
        String lower = result.toLowerCase(java.util.Locale.ROOT);
        if (lower.contains("exception") || lower.contains("failure") || lower.contains("error")) return false;
        return lower.contains("installed for user") || lower.contains("received intent for package install");
    }

    // Binds the shell service, runs one action in it and reports the outcome on the main thread
    public static void runInShell(final String what, final ShellAction action, InstallCallback callback) {
        runInShell(what, action, TIMEOUT_MS, callback);
    }

    // Runs that use the shell service right now (main thread only). They all share one service,
    // so it is stopped only when the last of them ends: otherwise two commands in a row (or
    // "Restrict several apps", which runs two) would stop the service under the second one.
    private static int sRunning = 0;

    public static void runInShell(final String what, final ShellAction action, long timeout, InstallCallback callback) {
        // On the main thread, so that starting and stopping the service never overlap
        sHandler.post(() -> startInShell(what, action, timeout, callback));
    }

    private static void startInShell(final String what, final ShellAction action, long timeout, InstallCallback callback) {
        final Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                new ComponentName(BuildConfig.APPLICATION_ID, ShizukuShellService.class.getName()))
                .daemon(false)
                .processNameSuffix("shell")
                .debuggable(BuildConfig.DEBUG)
                .version(BuildConfig.VERSION_CODE);

        // Whichever of "result", "service died" and "timeout" comes first wins
        final boolean[] finished = new boolean[]{false};
        // Shizuku tells every connection again when another run binds: run the action once
        final boolean[] started = new boolean[]{false};
        final ServiceConnection[] connection = new ServiceConnection[1];
        final InstallCallback once = (success, output) -> sHandler.post(() -> {
            if (finished[0]) return;
            finished[0] = true;
            sRunning--;
            if (sRunning <= 0) {
                sRunning = 0;
                stopShell(args);
            }
            DebugLog.d("Shizuku " + what + " -> success=" + success + ", output=" + output);
            callback.onResult(success, output);
        });

        connection[0] = new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder binder) {
                if (started[0] || finished[0]) return;
                started[0] = true;
                if (binder == null || !binder.pingBinder()) {
                    once.onResult(false, "Shizuku returned a dead service");
                    return;
                }
                IShizukuShell shell = IShizukuShell.Stub.asInterface(binder);
                new Thread(() -> {
                    try {
                        String result = action.run(shell);
                        int newline = result.indexOf('\n');
                        String code = newline >= 0 ? result.substring(0, newline) : result;
                        String output = newline >= 0 ? result.substring(newline + 1) : "";
                        // "pm" may report a failure while still exiting with 0
                        boolean ok = "0".equals(code.trim())
                                && !output.contains("Exception")
                                && !output.toLowerCase().contains("failure")
                                && !output.toLowerCase().contains("error");
                        once.onResult(ok, output);
                    } catch (Throwable e) {
                        once.onResult(false, e.toString());
                    }
                }).start();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                once.onResult(false, "The Shizuku service disconnected");
            }
        };

        sRunning++;
        try {
            Shizuku.bindUserService(args, connection[0]);
            sHandler.postDelayed(() -> once.onResult(false, "Timed out waiting for Shizuku"), timeout);
        } catch (Throwable e) {
            once.onResult(false, e.toString());
        }
    }

    // Stops the shell service. Our connections to it are dropped first, so that a run starting
    // right after this gets a new service instead of the one being stopped.
    private static void stopShell(Shizuku.UserServiceArgs args) {
        try {
            Shizuku.unbindUserService(args, null, false);
        } catch (Throwable e) {
            // The service may be gone already
        }
        try {
            Shizuku.unbindUserService(args, null, true);
        } catch (Throwable e) {
            // The service may be gone already
        }
    }
}
