package net.typeblog.shelter.util;

import android.content.Context;
import android.os.RemoteException;
import android.util.Log;

import net.typeblog.shelter.services.ILogSink;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

// A tiny file-backed debug log.
// Some vendor ROMs silence logcat for third-party apps entirely, which makes failures across
// the profile boundary impossible to diagnose. Everything logged here goes to logcat and to
// "shelter-debug.log" in the app's external files directory. The process inside the work profile
// forwards its lines to the main profile (through a sink registered on ShelterService), so that
// one file in the main profile holds the whole story.
public class DebugLog {
    private static final String TAG = "Shelter";
    private static final String FILE_NAME = "shelter-debug.log";
    private static final int MAX_BUFFERED_LINES = 300;
    private static final long MAX_FILE_SIZE = 512 * 1024;

    private static final ArrayDeque<String> sBuffer = new ArrayDeque<>();
    private static long sNextSeq = 0;      // sequence number of the next buffered line
    private static long sForwardedSeq = 0; // every line below this has been sent to the sink
    private static File sFile = null;
    private static String sSide = "?";
    private static ILogSink sSink = null;

    public static synchronized void initialize(Context context) {
        try {
            sSide = Utility.isProfileOwner(context) ? "work" : "main";
        } catch (RuntimeException e) {
            sSide = "?";
        }
        try {
            File dir = context.getExternalFilesDir(null);
            if (dir != null) sFile = new File(dir, FILE_NAME);
        } catch (RuntimeException e) {
            sFile = null;
        }

        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            e("Uncaught exception on thread " + thread.getName(), throwable);
            if (previous != null) previous.uncaughtException(thread, throwable);
        });
    }

    // The log file of this profile, or null if there is no place to write one
    public static synchronized File getFile() {
        return sFile;
    }

    public static void d(String message) {
        log(message, null);
    }

    public static void e(String message, Throwable throwable) {
        log(message, throwable);
    }

    // Lines coming from the other profile; they already carry their own prefix
    public static synchronized void appendForeign(String line) {
        writeToFile(line);
    }

    // Register (or clear) the sink in the other profile and flush what it has not seen yet
    public static synchronized void setSink(ILogSink sink) {
        sSink = sink;
        if (sink == null) return;
        long seq = sNextSeq - sBuffer.size();
        for (String line : sBuffer) {
            if (seq >= sForwardedSeq && !forward(line)) return;
            seq++;
        }
        sForwardedSeq = sNextSeq;
    }

    private static synchronized void log(String message, Throwable throwable) {
        String time = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
        String line = time + " [" + sSide + "] " + message;
        if (throwable != null) line += "\n" + Log.getStackTraceString(throwable);
        Log.i(TAG, line);

        sBuffer.add(line);
        sNextSeq++;
        while (sBuffer.size() > MAX_BUFFERED_LINES) sBuffer.removeFirst();

        if (sSink != null && forward(line)) {
            sForwardedSeq = sNextSeq;
        }
        writeToFile(line);
    }

    private static boolean forward(String line) {
        try {
            sSink.log(line);
            return true;
        } catch (RemoteException | RuntimeException e) {
            sSink = null;
            return false;
        }
    }

    private static void writeToFile(String line) {
        if (sFile == null) return;
        try {
            if (sFile.length() > MAX_FILE_SIZE) {
                File old = new File(sFile.getPath() + ".1");
                //noinspection ResultOfMethodCallIgnored
                old.delete();
                //noinspection ResultOfMethodCallIgnored
                sFile.renameTo(old);
            }
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(sFile, true), StandardCharsets.UTF_8)) {
                writer.write(line);
                writer.write('\n');
            }
        } catch (Exception e) {
            // Logging must never break the app
        }
    }
}
