package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.appcompat.app.AlertDialog;

import net.typeblog.shelter.R;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

// When Shelter crashes, the reason is kept on the phone; the next start offers to share it
// through any app the user chooses (feature 80). Shelter sends nothing by itself.
public final class CrashReport {
    private CrashReport() {
    }

    private static File file(Context context) {
        return new File(context.getFilesDir(), "last-crash.txt");
    }

    public static void install(Context context) {
        final Context app = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                StringWriter sw = new StringWriter();
                error.printStackTrace(new PrintWriter(sw));
                try (FileWriter w = new FileWriter(file(app))) {
                    w.write(deviceInfo(app) + "\nThread: " + thread.getName() + "\n\n" + sw);
                }
            } catch (Throwable ignored) {
                // Never let the report get in the way of the crash
            }
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    static String deviceInfo(Context context) {
        String version = "?";
        try {
            version = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            // Unknown
        }
        return "Shelter Plus " + version + "\nAndroid " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                + Build.MANUFACTURER + " " + Build.MODEL + "\n" + Build.DISPLAY;
    }

    static void offer(Activity activity) {
        File f = file(activity);
        if (activity.isFinishing() || activity.isDestroyed() || !f.exists()) return;
        String text;
        // java.nio.file needs Android 8; plain streams work everywhere. The file goes away whatever
        // happens, so a report that cannot be read never comes back at every start.
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable e) {
            text = null;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
        if (text == null || text.isEmpty()) return;
        if (text.length() > 6000) text = text.substring(0, 6000);
        final String report = text;
        new AlertDialog.Builder(activity)
                .setTitle(R.string.crash_title)
                .setMessage(R.string.crash_desc)
                .setPositiveButton(R.string.crash_share, (d, w) -> activity.startActivity(Intent.createChooser(
                        new Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_SUBJECT, "Shelter Plus crash")
                                .putExtra(Intent.EXTRA_TEXT, report), activity.getString(R.string.crash_share))))
                .setNegativeButton(R.string.crash_ignore, null)
                .show();
    }
}
