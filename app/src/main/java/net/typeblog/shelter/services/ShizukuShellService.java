package net.typeblog.shelter.services;

import android.content.Context;
import android.os.Build;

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

        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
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
            return exitCode + "\n" + output.toString("UTF-8").trim();
        } catch (Exception e) {
            return "-1\n" + e;
        }
    }
}
