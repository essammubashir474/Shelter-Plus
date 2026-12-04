package net.typeblog.shelter.plus;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;

import net.typeblog.shelter.util.DebugLog;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

// Work profile: the long copies (contacts, busy times) that an automation app starts through the
// personal side (main.contactsSync, main.busySync). The command screen that brings them closes at
// once, and a plain thread could then be stopped half-way. A job keeps Shelter running until the
// copy is done; the data waits in a file until then, so a stopped copy is simply done again.
public class LifeJob extends JobService {
    static final int JOB_CONTACTS = 0x5e1c01;
    static final int JOB_BUSY = 0x5e1c02;
    private static final int[] JOBS = {JOB_CONTACTS, JOB_BUSY};
    // + job id: how the last copy went ("" = fine)
    private static final String PREF_ERROR = "life_job_error_";
    private static final Object LOCK = new Object();

    private static File file(Context context, int job) {
        return new File(context.getNoBackupFilesDir(), "life_job_" + job + ".json");
    }

    // Keep the data and start the job. Returns null, or what went wrong.
    static String queue(Context context, int job, String data, boolean replace) {
        try {
            JSONObject o = new JSONObject();
            o.put("data", data);
            o.put("replace", replace);
            // Tells this copy from a newer one queued while it runs
            o.put("stamp", System.nanoTime());
            synchronized (LOCK) {
                File target = file(context, job), temp = new File(target.getPath() + ".tmp");
                try (OutputStream out = new FileOutputStream(temp)) {
                    out.write(o.toString().getBytes(StandardCharsets.UTF_8));
                }
                if (!temp.renameTo(target)) throw new IOException("Cannot save " + target.getName());
            }
        } catch (JSONException | IOException e) {
            DebugLog.e("Life: could not keep the data for job " + job, e);
            return e.toString();
        }
        return schedule(context, job) ? null : "The job could not be started";
    }

    private static boolean schedule(Context context, int job) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return false;
        ComponentName service = new ComponentName(context, LifeJob.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Run right away, even in battery saver
            try {
                JobInfo info = new JobInfo.Builder(job, service).setExpedited(true).build();
                if (scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS) return true;
            } catch (RuntimeException e) {
                DebugLog.d("Life: no expedited job (" + e + "), a normal one then");
            }
        }
        try {
            // A job needs at least one condition: "now at the latest"
            JobInfo info = new JobInfo.Builder(job, service).setOverrideDeadline(0).build();
            return scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS;
        } catch (RuntimeException e) {
            DebugLog.e("Life: could not start job " + job, e);
            return false;
        }
    }

    // After a reboot or an update: copies that were not finished start again
    static void resume(Context context) {
        for (int job : JOBS) if (pending(context, job)) schedule(context, job);
    }

    static boolean pending(Context context, int job) {
        return file(context, job).exists();
    }

    static String lastError(int job) {
        return Plus.store().getString(PREF_ERROR + job, "");
    }

    private static JSONObject read(Context context, int job) {
        synchronized (LOCK) {
            File f = file(context, job);
            if (!f.exists()) return null;
            try (InputStream in = new FileInputStream(f)) {
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[16384];
                int n;
                while ((n = in.read(buffer)) > -1) bytes.write(buffer, 0, n);
                return new JSONObject(bytes.toString("UTF-8"));
            } catch (IOException | JSONException e) {
                // Unreadable: drop it, nothing can be done with it
                DebugLog.e("Life: the data of job " + job + " cannot be read", e);
                if (!f.delete()) DebugLog.d("Life: could not remove " + f.getName());
                Plus.store().setString(PREF_ERROR + job, e.toString());
                return null;
            }
        }
    }

    // Run one copy. Its file goes once the copy is done, unless a newer copy came in meanwhile.
    private static void run(Context context, int job) {
        JSONObject o = read(context, job);
        if (o == null) return;
        String data = o.optString("data", null);
        Bundle r = job == JOB_CONTACTS ? LifeContacts.write(context, data, o.optBoolean("replace", true))
                : LifeBusy.write(context, data);
        boolean ok = r.getBoolean("ok", false);
        Plus.store().setString(PREF_ERROR + job, ok ? "" : r.getString("error", "?"));
        if (!ok) DebugLog.d("Life: job " + job + " failed: " + r.getString("error"));
        synchronized (LOCK) {
            JSONObject now = read(context, job);
            if (now != null && now.optLong("stamp") == o.optLong("stamp")) {
                if (!file(context, job).delete()) DebugLog.d("Life: could not remove the data of job " + job);
            }
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        final Context context = getApplicationContext();
        final int job = params.getJobId();
        new Thread(() -> {
            try {
                run(context, job);
            } catch (RuntimeException e) {
                DebugLog.e("Life: job " + job + " failed", e);
                Plus.store().setString(PREF_ERROR + job, e.toString());
            }
            jobFinished(params, false);
        }, "LifeJob").start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        // Stopped half-way: the data is still there, so run it again later
        return true;
    }
}
