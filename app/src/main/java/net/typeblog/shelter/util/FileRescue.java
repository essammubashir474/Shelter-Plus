package net.typeblog.shelter.util;

import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import net.typeblog.shelter.services.IFileReceiver;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

// "Rescue files": hands every file in the shared storage of the work profile to the main
// profile, for example before the work profile is deleted. Runs inside the work profile.
//
// With access to all files that is everything except the two folders Android keeps from
// everybody (Android/data and Android/obb, the apps' private files). Without it, it is the
// pictures and videos MediaStore knows about.
public class FileRescue {
    private static volatile boolean sRunning = false;
    private static volatile boolean sCancelled = false;

    private static class Item {
        File file;      // with access to all files
        Uri uri;        // through MediaStore
        String name, mime, path;
    }

    public static void cancel() {
        sCancelled = true;
    }

    // Returns false if a rescue is running already
    public static synchronized boolean start(final Context context, final IFileReceiver receiver,
                                             final boolean countOnly) {
        if (sRunning) return false;
        sRunning = true;
        sCancelled = false;
        final Context appContext = context.getApplicationContext();
        new Thread(() -> {
            int copied = 0, failed = 0;
            boolean allFiles = FileStore.hasAllFilesAccess();
            try {
                List<Item> items = allFiles ? listFiles() : listMedia(appContext);
                DebugLog.d("Rescue: " + items.size() + " files to hand over (all files: " + allFiles + ")");
                receiver.progress(0, items.size());
                if (!countOnly) {
                    for (int i = 0; i < items.size() && !sCancelled; i++) {
                        final Item item = items.get(i);
                        IUriOpener.Stub opener = new IUriOpener.Stub() {
                            @Override
                            public ParcelFileDescriptor openFile(String mode) {
                                try {
                                    return item.file != null
                                            ? ParcelFileDescriptor.open(item.file, ParcelFileDescriptor.MODE_READ_ONLY)
                                            : appContext.getContentResolver().openFileDescriptor(item.uri, "r");
                                } catch (Exception e) {
                                    DebugLog.e("Rescue: could not open " + item.name, e);
                                    return null;
                                }
                            }
                        };
                        if (receiver.store(opener, item.name, item.mime, item.path)) {
                            copied++;
                        } else {
                            failed++;
                        }
                        receiver.progress(i + 1, items.size());
                    }
                }
            } catch (Exception e) {
                // The main profile went away, or the storage could not be read
                DebugLog.e("Rescue: stopped", e);
            } finally {
                sRunning = false;
                DebugLog.d("Rescue: " + copied + " copied, " + failed + " failed");
                try {
                    receiver.finished(copied, failed, !allFiles);
                } catch (Exception e) {
                    // Nobody is listening any more
                }
            }
        }, "FileRescue").start();
        return true;
    }

    private static String mimeOf(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) return "application/octet-stream";
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase());
        return mime == null ? "application/octet-stream" : mime;
    }

    private static List<Item> listFiles() {
        List<Item> items = new ArrayList<>();
        File root = Environment.getExternalStorageDirectory();
        walk(root, "", items, 0);
        return items;
    }

    private static void walk(File dir, String relative, List<Item> items, int depth) {
        if (depth > 24 || sCancelled) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File child : children) {
            String name = child.getName();
            if (child.isDirectory()) {
                String lower = (relative + name).toLowerCase();
                // Not readable by anyone but the app they belong to
                if (lower.equals("android/data") || lower.equals("android/obb")) continue;
                // Thumbnail caches are rebuilt by the gallery
                if (name.equals(".thumbnails") || name.equals(".trashed")) continue;
                walk(child, relative + name + "/", items, depth + 1);
            } else if (child.isFile() && child.length() > 0 && !name.equals(".nomedia")) {
                Item item = new Item();
                item.file = child;
                item.name = name;
                item.mime = mimeOf(name);
                item.path = relative;
                items.add(item);
            }
        }
    }

    private static List<Item> listMedia(Context context) {
        List<Item> items = new ArrayList<>();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return items;
        for (Uri collection : new Uri[]{MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI}) {
            try (Cursor cursor = context.getContentResolver().query(collection,
                    new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                            MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.RELATIVE_PATH},
                    null, null, MediaStore.MediaColumns._ID + " ASC")) {
                while (cursor != null && cursor.moveToNext()) {
                    Item item = new Item();
                    item.uri = ContentUris.withAppendedId(collection, cursor.getLong(0));
                    item.name = cursor.getString(1);
                    item.mime = cursor.getString(2);
                    item.path = cursor.getString(3);
                    if (item.name != null) items.add(item);
                }
            } catch (RuntimeException e) {
                DebugLog.e("Rescue: could not list " + collection, e);
            }
        }
        return items;
    }
}
