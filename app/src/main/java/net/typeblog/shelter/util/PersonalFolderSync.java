package net.typeblog.shelter.util;

import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import net.typeblog.shelter.services.IScreenshotLink;
import net.typeblog.shelter.services.ScreenshotSinkService;

import java.util.TreeSet;

// The folder sync in the other direction: new pictures and videos in chosen folders of the main
// profile are copied into the same folder of the work profile. Runs inside the main profile,
// hosted by ScreenshotSinkService (which keeps the process alive while the sync is on), and
// passes the files through the Binder the work profile has given us (IScreenshotLink).
public class PersonalFolderSync {
    public static final String PREF_FOLDERS = "sync_to_work_folders";
    private static final String PREF_LAST_IMAGE = "sync_to_work_last_image_id";
    private static final String PREF_LAST_VIDEO = "sync_to_work_last_video_id";
    private static final String PREF_SINCE = "sync_to_work_since";

    private static final long SCAN_DELAY = 1500;
    private static final long RETRY_DELAY = 4000;
    private static final int MAX_RETRIES = 6;
    private static final int MAX_PER_SCAN = 10;

    private static HandlerThread sThread = null;
    private static Handler sHandler = null;
    private static ContentObserver sObserver = null;
    private static Context sContext = null;
    private static int sRetries = 0;

    private static final Runnable sScan = PersonalFolderSync::scanAll;

    public static String[] folders() {
        return LocalStorageManager.getInstance().getStringList(PREF_FOLDERS);
    }

    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
    }

    public static boolean hasPermission(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_IMAGES)
                    == PackageManager.PERMISSION_GRANTED
                    && context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_VIDEO)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    // Only what appears from now on is copied, never what is in the folders already
    public static void setFolders(Context context, String[] chosen) {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        storage.setStringList(PREF_FOLDERS, chosen == null ? new String[0] : chosen);
        if (chosen != null && chosen.length > 0) {
            storage.setLong(PREF_SINCE, System.currentTimeMillis() / 1000);
            storage.setLong(PREF_LAST_IMAGE, newestId(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI));
            storage.setLong(PREF_LAST_VIDEO, newestId(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI));
        }
    }

    // The folders that hold pictures or videos in this profile right now
    public static String[] availableFolders(Context context) {
        TreeSet<String> available = new TreeSet<>();
        if (!isSupported()) return new String[0];
        for (Uri collection : new Uri[]{MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI}) {
            try (Cursor cursor = context.getContentResolver().query(collection,
                    new String[]{MediaStore.MediaColumns.RELATIVE_PATH}, null, null, null)) {
                while (cursor != null && cursor.moveToNext()) {
                    String path = cursor.getString(0);
                    if (path != null && !path.isEmpty()) available.add(path);
                }
            } catch (RuntimeException e) {
                DebugLog.e("Could not list the media folders of the main profile", e);
            }
        }
        return available.toArray(new String[0]);
    }

    public static synchronized void start(Context context) {
        if (!isSupported() || Utility.isProfileOwner(context)) return;
        if (folders().length == 0) {
            stop(context);
            return;
        }
        if (sObserver != null) return;
        sContext = context.getApplicationContext();
        sThread = new HandlerThread("PersonalFolderSync");
        sThread.start();
        sHandler = new Handler(sThread.getLooper());
        sObserver = new ContentObserver(sHandler) {
            @Override
            public void onChange(boolean selfChange) {
                sRetries = 0;
                sHandler.removeCallbacks(sScan);
                sHandler.postDelayed(sScan, SCAN_DELAY);
            }
        };
        sContext.getContentResolver().registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, sObserver);
        sContext.getContentResolver().registerContentObserver(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, sObserver);
        sHandler.postDelayed(sScan, SCAN_DELAY);
        DebugLog.d("Sync to the work profile: watching " + folders().length + " folders");
    }

    public static synchronized void stop(Context context) {
        if (sObserver == null) return;
        try {
            sContext.getContentResolver().unregisterContentObserver(sObserver);
        } catch (RuntimeException e) {
            // Not registered any more
        }
        sObserver = null;
        sThread.quitSafely();
        sThread = null;
        sHandler = null;
        DebugLog.d("Sync to the work profile: stopped");
    }

    // A (new) line to the work profile has arrived: whatever was waiting can go now
    public static synchronized void onLinkChanged(Context context) {
        if (sHandler == null) return;
        sRetries = 0;
        sHandler.removeCallbacks(sScan);
        sHandler.postDelayed(sScan, 300);
    }

    private static long newestId(Context context, Uri collection) {
        try (Cursor cursor = context.getContentResolver().query(collection,
                new String[]{MediaStore.MediaColumns._ID}, null, null, MediaStore.MediaColumns._ID + " DESC")) {
            if (cursor != null && cursor.moveToFirst()) return cursor.getLong(0);
        } catch (RuntimeException e) {
            DebugLog.e("Sync to the work profile: could not read the newest id", e);
        }
        return 0;
    }

    private static void scanAll() {
        Context context = sContext;
        Handler handler = sHandler;
        if (context == null || handler == null) return;
        if (!hasPermission(context)) {
            DebugLog.d("Sync to the work profile: no permission to read pictures and videos");
            return;
        }
        boolean again = scan(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, PREF_LAST_IMAGE);
        again |= scan(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, PREF_LAST_VIDEO);
        if (again && sRetries < MAX_RETRIES) {
            sRetries++;
            handler.removeCallbacks(sScan);
            handler.postDelayed(sScan, RETRY_DELAY);
        }
    }

    // Returns true if something is left to come back for
    private static boolean scan(final Context context, Uri collection, String lastIdPref) {
        // Never runs before Android 10 (start() checks isSupported()); said here so lint sees it
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false;
        LocalStorageManager storage = LocalStorageManager.getInstance();
        String[] folders = folders();
        long lastId = storage.getLong(lastIdPref, 0);
        long since = storage.getLong(PREF_SINCE, Long.MAX_VALUE);
        int sent = 0;

        Bundle queryArgs = new Bundle();
        queryArgs.putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION,
                MediaStore.MediaColumns._ID + " > ? AND " + MediaStore.MediaColumns.DATE_ADDED + " >= ?");
        queryArgs.putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                new String[]{String.valueOf(lastId), String.valueOf(since)});
        queryArgs.putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                MediaStore.MediaColumns._ID + " ASC");
        queryArgs.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE);

        try (Cursor cursor = context.getContentResolver().query(collection,
                new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.RELATIVE_PATH,
                        MediaStore.MediaColumns.IS_PENDING, MediaStore.MediaColumns.OWNER_PACKAGE_NAME},
                queryArgs, null)) {
            while (cursor != null && cursor.moveToNext()) {
                long id = cursor.getLong(0);
                String name = cursor.getString(1);
                String mime = cursor.getString(2);
                String path = cursor.getString(3);
                if (cursor.getInt(4) != 0) return true; // still being written

                // What Shelter itself stored here came from the work profile; never send it back
                boolean ours = context.getPackageName().equals(cursor.getString(5));
                boolean wanted = false;
                if (!ours && path != null) {
                    for (String folder : folders) {
                        if (!folder.isEmpty() && path.startsWith(folder)) wanted = true;
                    }
                }
                if (wanted) {
                    if (sent >= MAX_PER_SCAN) return true;
                    IScreenshotLink link = ScreenshotSinkService.getWorkLink();
                    if (link == null) {
                        // The work profile gets in touch again by itself (after a restart of
                        // either side); keep the file for then
                        DebugLog.d("Sync to the work profile: no line to the work profile yet, keeping " + name);
                        return true;
                    }
                    final Uri uri = ContentUris.withAppendedId(collection, id);
                    IUriOpener.Stub opener = new IUriOpener.Stub() {
                        @Override
                        public ParcelFileDescriptor openFile(String mode) {
                            try {
                                return context.getContentResolver().openFileDescriptor(uri, "r");
                            } catch (Exception e) {
                                DebugLog.e("Sync to the work profile: could not open " + uri, e);
                                return null;
                            }
                        }
                    };
                    boolean stored;
                    try {
                        stored = link.store(opener, name, mime, path);
                    } catch (Exception e) {
                        DebugLog.d("Sync to the work profile: the line is dead (" + e + ")");
                        return true;
                    }
                    DebugLog.d("Sync to the work profile: " + name + " (stored: " + stored + ")");
                    if (stored) sent++;
                }
                storage.setLong(lastIdPref, id);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Sync to the work profile: scan failed", e);
        }
        return false;
    }
}
