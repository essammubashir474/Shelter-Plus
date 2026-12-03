package net.typeblog.shelter.services;

import android.app.Service;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.IUriOpener;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.List;

// Runs inside the work profile only.
// Screenshots of apps in the work profile are stored in the work profile, out of reach of the
// gallery and the clipboard of the main profile. This service notices every new screenshot and
// hands it to the Shelter instance in the main profile (ScreenshotReceiverActivity), which keeps
// a copy in the main gallery and puts it on the clipboard.
// It is a foreground service so that it survives Shelter's UI being closed; BootReceiver brings
// it back after a reboot.
public class ScreenshotSyncService extends Service {
    public static final String ACTION_SYNC_SCREENSHOT = "net.typeblog.shelter.action.SYNC_SCREENSHOT";

    private static final int NOTIFICATION_ID = 0x5c4ee;
    // A screenshot is first inserted as "pending" and published a moment later
    private static final long SCAN_DELAY = 1200;
    private static final long PENDING_RETRY_DELAY = 1500;
    private static final int MAX_PENDING_RETRIES = 8;
    // Never flood the other profile, e.g. after a long time without running
    private static final int MAX_PER_SCAN = 5;
    // Give whoever started us (e.g. the settings screen) the chance to hand over a sink first
    private static final long LINK_DELAY = 6000;

    private static volatile boolean sRunning = false;

    // The direct line to the main profile, if it has given us one (see ScreenshotSinkService).
    // Passing pictures through it shows nothing on screen. It dies with the main profile's
    // process; the activity route is the fallback and also how a new line gets established.
    private static volatile IScreenshotSink sSink = null;

    public static void setSink(IScreenshotSink sink) {
        sSink = sink;
        DebugLog.d("Screenshot sync: direct link to the main profile " + (sink != null ? "established" : "cleared"));
    }

    private static final IScreenshotLink.Stub sLink = new IScreenshotLink.Stub() {
        @Override
        public void register(IScreenshotSink sink) {
            setSink(sink);
        }
    };

    private static boolean hasLiveSink() {
        IScreenshotSink sink = sSink;
        return sink != null && sink.asBinder().isBinderAlive();
    }

    public static boolean isRunning() {
        return sRunning;
    }

    public static boolean isSupported() {
        // Relies on MediaStore's RELATIVE_PATH / IS_PENDING
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
    }

    // Start the service if this is the work profile and the user has turned the feature on
    public static void startIfEnabled(Context context) {
        try {
            if (!isSupported() || !Utility.isProfileOwner(context)) return;
            if (!LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_SCREENSHOT_SYNC)) return;
            Intent intent = new Intent(context, ScreenshotSyncService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Could not start the screenshot sync", e);
        }
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, ScreenshotSyncService.class));
    }

    private HandlerThread mThread = null;
    private Handler mHandler = null;
    private ContentObserver mObserver = null;
    private int mPendingRetries = 0;
    // The other profile opens the pictures through these; keep them referenced while in use
    private final List<IBinder> mOpeners = new ArrayList<>();

    private final Runnable mScan = this::scan;

    @Override
    public void onCreate() {
        super.onCreate();
        sRunning = true;

        android.app.Notification notification = Utility.buildNotification(this,
                getString(R.string.app_name),
                getString(R.string.screenshot_sync_notification_title),
                getString(R.string.screenshot_sync_notification_desc),
                R.drawable.ic_notification_white_24dp);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }

        mThread = new HandlerThread("ScreenshotSync");
        mThread.start();
        mHandler = new Handler(mThread.getLooper());

        // Only screenshots taken from now on are synced, never the existing ones
        LocalStorageManager storage = LocalStorageManager.getInstance();
        if (storage.getLong(LocalStorageManager.PREF_SCREENSHOT_SYNC_LAST_ID, -1) == -1) {
            storage.setLong(LocalStorageManager.PREF_SCREENSHOT_SYNC_LAST_ID, queryNewestId());
        }
        if (storage.getLong(LocalStorageManager.PREF_SCREENSHOT_SYNC_SINCE, -1) == -1) {
            storage.setLong(LocalStorageManager.PREF_SCREENSHOT_SYNC_SINCE, System.currentTimeMillis() / 1000);
        }

        mObserver = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange) {
                mPendingRetries = 0;
                mHandler.removeCallbacks(mScan);
                mHandler.postDelayed(mScan, SCAN_DELAY);
            }
        };
        getContentResolver().registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, mObserver);
        DebugLog.d("Screenshot sync started, last id="
                + storage.getLong(LocalStorageManager.PREF_SCREENSHOT_SYNC_LAST_ID, -1));

        // Anything taken while we were not running (e.g. killed by the system)
        mHandler.postDelayed(mScan, SCAN_DELAY);

        // After a boot or an update nobody has given us a direct line yet. Ask for one now,
        // rather than at the first screenshot, so that the system's cross-profile message shows
        // up here instead of on top of what the user is doing then.
        mHandler.postDelayed(() -> {
            if (!hasLiveSink()) sendThroughActivity(null, null, null);
        }, LINK_DELAY);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Ask to be restarted if the system kills us
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        sRunning = false;
        if (mObserver != null) getContentResolver().unregisterContentObserver(mObserver);
        if (mThread != null) mThread.quitSafely();
        DebugLog.d("Screenshot sync stopped");
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private long queryNewestId() {
        try (Cursor cursor = getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID},
                null, null, MediaStore.MediaColumns._ID + " DESC")) {
            if (cursor != null && cursor.moveToFirst()) return cursor.getLong(0);
        } catch (RuntimeException e) {
            DebugLog.e("Screenshot sync: could not read the newest picture id", e);
        }
        return 0;
    }

    // Look for pictures newer than the last one we handled
    private void scan() {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        long lastId = storage.getLong(LocalStorageManager.PREF_SCREENSHOT_SYNC_LAST_ID, 0);
        int sent = 0;
        boolean sawPending = false;

        Bundle queryArgs = new Bundle();
        // Two independent guards against ever sending pictures that existed before the user
        // turned this on: the id of the newest picture at that time, and the time itself (in
        // case the id could not be read then, e.g. because the permission arrived late)
        long since = storage.getLong(LocalStorageManager.PREF_SCREENSHOT_SYNC_SINCE, Long.MAX_VALUE);
        queryArgs.putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION,
                MediaStore.MediaColumns._ID + " > ? AND " + MediaStore.MediaColumns.DATE_ADDED + " >= ?");
        queryArgs.putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                new String[]{String.valueOf(lastId), String.valueOf(since)});
        queryArgs.putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                MediaStore.MediaColumns._ID + " ASC");
        // Without this, pictures that are still being written are invisible to us and we could
        // skip past them
        queryArgs.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE);

        try (Cursor cursor = getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{
                        MediaStore.MediaColumns._ID,
                        MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.MIME_TYPE,
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        MediaStore.MediaColumns.IS_PENDING},
                queryArgs, null)) {
            if (cursor == null) return;
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                String name = cursor.getString(1);
                String mime = cursor.getString(2);
                String path = cursor.getString(3);
                boolean pending = cursor.getInt(4) != 0;

                if (pending) {
                    // Come back for it (and everything after it) once it has been published
                    sawPending = true;
                    break;
                }

                if (isScreenshot(name, path)) {
                    if (sent >= MAX_PER_SCAN) {
                        DebugLog.d("Screenshot sync: too many at once, skipping " + name);
                    } else if (send(id, name, mime)) {
                        sent++;
                    }
                }

                lastId = id;
                storage.setLong(LocalStorageManager.PREF_SCREENSHOT_SYNC_LAST_ID, lastId);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Screenshot sync: scan failed", e);
        }

        if (sawPending && mPendingRetries < MAX_PENDING_RETRIES) {
            mPendingRetries++;
            mHandler.removeCallbacks(mScan);
            mHandler.postDelayed(mScan, PENDING_RETRY_DELAY);
        }
    }

    private static boolean isScreenshot(String name, String relativePath) {
        String lowerName = name == null ? "" : name.toLowerCase();
        String lowerPath = relativePath == null ? "" : relativePath.toLowerCase();
        return lowerPath.contains("screenshot") || lowerName.startsWith("screenshot");
    }

    // Hand one picture to the main profile
    private boolean send(long id, String name, String mime) {
        final Uri uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
        // The picture itself does not travel in the call; the other side pulls it through
        // this Binder, the same way APKs are passed across profiles
        IUriOpener.Stub opener = new IUriOpener.Stub() {
            @Override
            public ParcelFileDescriptor openFile(String mode) {
                try {
                    return getContentResolver().openFileDescriptor(uri, "r");
                } catch (FileNotFoundException | RuntimeException e) {
                    DebugLog.e("Screenshot sync: could not open " + uri, e);
                    return null;
                }
            }
        };
        synchronized (mOpeners) {
            mOpeners.add(opener);
            while (mOpeners.size() > 8) mOpeners.remove(0);
        }

        // Preferred: the direct line. Nothing appears on screen.
        IScreenshotSink sink = sSink;
        if (sink != null) {
            try {
                sink.onScreenshot(opener, name, mime);
                DebugLog.d("Screenshot sync: passed " + name + " through the direct link");
                return true;
            } catch (android.os.RemoteException | RuntimeException e) {
                // The main profile's process is gone; fall back and get a new line
                DebugLog.d("Screenshot sync: the direct link is dead (" + e + ")");
                sSink = null;
            }
        }

        return sendThroughActivity(opener, name, mime);
    }

    // The fallback route: start our receiver in the main profile through the system's
    // cross-profile forwarder. Also hands over sLink so that the next one can go directly.
    // With a null opener this only (re-)establishes the direct line.
    private boolean sendThroughActivity(IUriOpener.Stub opener, String name, String mime) {
        try {
            Intent intent = new Intent(ACTION_SYNC_SCREENSHOT);
            // Resolves to the system's forwarder into the main profile and signs the request
            Utility.transferIntentToProfile(this, intent);

            Bundle extra = new Bundle();
            if (opener != null) extra.putBinder("opener", opener);
            extra.putBinder("link", sLink);
            intent.putExtra("extra", extra);
            if (name != null) intent.putExtra("name", name);
            if (mime != null) intent.putExtra("mime", mime);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(intent);
            DebugLog.d("Screenshot sync: " + (opener != null ? "sent " + name : "asked for a direct link")
                    + " through the cross-profile activity");
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Screenshot sync: could not reach the main profile", e);
            return false;
        }
    }
}
