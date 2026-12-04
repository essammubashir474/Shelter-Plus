package net.typeblog.shelter.util;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

// Stores a file that came from the other profile at a given place in the shared storage of
// this profile. Used by "copy a folder into the work profile", the folder sync in both
// directions, and "rescue files".
//
// With access to all files the file lands exactly where it was asked to (apart from the two
// folders Android keeps from everybody, Android/data and Android/obb). Without it the file goes
// through MediaStore, which only takes pictures and videos in DCIM / Pictures / Movies, sound in
// Music and the like, and everything else below Download or Documents; anything that does not
// fit is put below Download/Shelter/ with its original path.
public class FileStore {
    public static final String FALLBACK = Environment.DIRECTORY_DOWNLOADS + "/Shelter/";

    // Never write there, whatever the other side asks for
    private static boolean forbidden(String path) {
        String lower = path.toLowerCase();
        return path.contains("..") || lower.startsWith("android/data/") || lower.startsWith("android/obb/");
    }

    private static String cleanPath(String relativePath) {
        String path = relativePath == null ? "" : relativePath.replace('\\', '/').trim();
        while (path.startsWith("/")) path = path.substring(1);
        path = path.replaceAll("/{2,}", "/").replaceAll("[:*?\"<>|\\x00-\\x1f]", "_");
        if (!path.isEmpty() && !path.endsWith("/")) path += "/";
        return path;
    }

    public static String cleanName(String name) {
        if (name == null || name.trim().isEmpty()) name = "file_" + System.currentTimeMillis();
        name = name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_");
        if (name.length() > 120) name = name.substring(name.length() - 120);
        return name;
    }

    public static boolean hasAllFilesAccess() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager();
    }

    // viaMediaStore: always go through MediaStore, even with access to all files. The folder
    // sync relies on this: MediaStore remembers that Shelter made the file, which is how the
    // sync in the other direction knows not to send it back.
    // skipExisting: leave a file alone that is already there with the same size.
    // Returns true if the file is there afterwards.
    public static boolean store(Context context, IUriOpener opener, String name, String mime,
                                String relativePath, boolean viaMediaStore, boolean skipExisting) throws Exception {
        name = cleanName(name);
        String path = cleanPath(relativePath);
        if (path.isEmpty() || forbidden(path)) path = FALLBACK;

        try (ParcelFileDescriptor pfd = opener.openFile("r")) {
            if (pfd == null) throw new IllegalStateException("The other profile could not open the file");
            long size = pfd.getStatSize();
            if (!viaMediaStore && hasAllFilesAccess()) {
                return storeAsFile(context, pfd, name, path, size, skipExisting);
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                throw new IllegalStateException("Needs Android 10 or later");
            }
            storeInMediaStore(context, pfd, name, mime, path);
            return true;
        }
    }

    private static boolean storeAsFile(Context context, ParcelFileDescriptor pfd, String name, String path,
                                       long size, boolean skipExisting) throws Exception {
        File dir = new File(Environment.getExternalStorageDirectory(), path);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("Cannot create " + path);
        File target = new File(dir, name);
        if (target.exists()) {
            if (skipExisting && size >= 0 && target.length() == size) return true;
            // Keep both
            int dot = name.lastIndexOf('.');
            String base = dot > 0 ? name.substring(0, dot) : name;
            String extension = dot > 0 ? name.substring(dot) : "";
            for (int i = 1; target.exists() && i < 1000; i++) {
                target = new File(dir, base + " (" + i + ")" + extension);
            }
        }
        boolean copied = false;
        try (InputStream in = new FileInputStream(pfd.getFileDescriptor());
             OutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[65536];
            int n;
            while ((n = in.read(buffer)) > -1) out.write(buffer, 0, n);
            copied = true;
        } finally {
            if (!copied) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
        }
        // So that galleries and file managers see it
        MediaScannerConnection.scanFile(context, new String[]{target.getPath()}, null, null);
        return true;
    }

    private static void storeInMediaStore(Context context, ParcelFileDescriptor pfd, String name, String mime,
                                          String path) throws Exception {
        String top = path.contains("/") ? path.substring(0, path.indexOf('/')) : path;
        boolean image = mime != null && mime.startsWith("image/");
        boolean video = mime != null && mime.startsWith("video/");
        boolean audio = mime != null && mime.startsWith("audio/");

        Uri collection;
        if (image && (top.equals(Environment.DIRECTORY_DCIM) || top.equals(Environment.DIRECTORY_PICTURES))) {
            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        } else if (video && (top.equals(Environment.DIRECTORY_DCIM) || top.equals(Environment.DIRECTORY_MOVIES)
                || top.equals(Environment.DIRECTORY_PICTURES))) {
            collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        } else if (audio && (top.equals(Environment.DIRECTORY_MUSIC) || top.equals(Environment.DIRECTORY_ALARMS)
                || top.equals(Environment.DIRECTORY_NOTIFICATIONS) || top.equals(Environment.DIRECTORY_PODCASTS)
                || top.equals(Environment.DIRECTORY_RINGTONES))) {
            collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        } else {
            // Everything else: the general collection, which takes any kind of file but only
            // below Download or Documents
            collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            if (!top.equals(Environment.DIRECTORY_DOWNLOADS) && !top.equals(Environment.DIRECTORY_DOCUMENTS)) {
                path = FALLBACK + path;
            }
        }

        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        if (mime != null && !mime.isEmpty()) values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, path);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri target = resolver.insert(collection, values);
        if (target == null) throw new IllegalStateException("MediaStore refused " + path + name);

        boolean copied = false;
        try (InputStream in = new FileInputStream(pfd.getFileDescriptor());
             OutputStream out = resolver.openOutputStream(target)) {
            if (out == null) throw new IllegalStateException("Cannot write " + path + name);
            byte[] buffer = new byte[65536];
            int n;
            while ((n = in.read(buffer)) > -1) out.write(buffer, 0, n);
            copied = true;
        } finally {
            if (!copied) resolver.delete(target, null, null);
        }
        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(target, done, null, null);
    }
}
