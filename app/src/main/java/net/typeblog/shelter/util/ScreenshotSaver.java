package net.typeblog.shelter.util;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

// Stores a screenshot that came from the work profile: one copy in the gallery of this (main)
// profile and one on its clipboard. Deliberately silent: no toast, no notification.
public class ScreenshotSaver {
    private static final String FILE_PROVIDER_AUTHORITY = "net.typeblog.shelter.files";
    private static final String CLIP_DIR = "clip";

    public static synchronized void save(Context context, IUriOpener opener, String name, String mime)
            throws Exception {
        name = sanitize(name);
        if (mime == null || !mime.startsWith("image/")) mime = "image/jpeg";

        ContentResolver resolver = context.getContentResolver();

        // 1. A copy in the gallery of this profile
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/Screenshots");
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        }
        Uri target = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (target == null) throw new IllegalStateException("MediaStore refused the picture");

        // 2. A private copy that the clipboard can hand out
        File clipDir = new File(context.getCacheDir(), CLIP_DIR);
        //noinspection ResultOfMethodCallIgnored
        clipDir.mkdirs();
        File[] old = clipDir.listFiles();
        if (old != null) {
            for (File f : old) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        File clipFile = new File(clipDir, name);

        boolean copied = false;
        try (ParcelFileDescriptor pfd = opener.openFile("r")) {
            if (pfd == null) throw new IllegalStateException("The work profile could not open the picture");
            try (InputStream in = new FileInputStream(pfd.getFileDescriptor());
                 OutputStream gallery = resolver.openOutputStream(target);
                 OutputStream clip = new FileOutputStream(clipFile)) {
                if (gallery == null) throw new IllegalStateException("Cannot write to the gallery");
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) > -1) {
                    gallery.write(buffer, 0, n);
                    clip.write(buffer, 0, n);
                }
            }
            copied = true;
        } finally {
            if (!copied) {
                // Do not leave a broken picture behind
                resolver.delete(target, null, null);
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(target, done, null, null);
        }

        // 3. On the clipboard of this profile
        Uri clipUri = FileProvider.getUriForFile(context, FILE_PROVIDER_AUTHORITY, clipFile);
        ClipData clip = ClipData.newUri(resolver, name, clipUri);
        context.getSystemService(ClipboardManager.class).setPrimaryClip(clip);

        DebugLog.d("Screenshot sync: stored " + name + " in the gallery and on the clipboard");
    }

    // Stores a picture or video from the work profile in the same folder of this profile.
    // No clipboard, no message.
    public static synchronized void saveFile(Context context, IUriOpener opener, String name, String mime,
                                             String relativePath) throws Exception {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw new IllegalStateException("Needs Android 10");
        name = sanitize(name);
        boolean video = mime != null && mime.startsWith("video/");
        if (mime == null || !(video || mime.startsWith("image/"))) mime = "image/jpeg";

        // The folder comes from the other profile; only accept the places such media may go
        String path = relativePath == null ? "" : relativePath.replace('\\', '/');
        while (path.startsWith("/")) path = path.substring(1);
        boolean allowed = !path.contains("..") && (path.startsWith("DCIM/") || path.startsWith("Pictures/")
                || (video && path.startsWith("Movies/")));
        if (!allowed) path = (video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES) + "/Shelter/";

        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, path);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri target = resolver.insert(video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (target == null) throw new IllegalStateException("MediaStore refused the file");

        boolean copied = false;
        try (ParcelFileDescriptor pfd = opener.openFile("r")) {
            if (pfd == null) throw new IllegalStateException("The work profile could not open the file");
            try (InputStream in = new FileInputStream(pfd.getFileDescriptor());
                 OutputStream out = resolver.openOutputStream(target)) {
                if (out == null) throw new IllegalStateException("Cannot write the file");
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) > -1) out.write(buffer, 0, n);
            }
            copied = true;
        } finally {
            if (!copied) resolver.delete(target, null, null);
        }

        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(target, done, null, null);
        DebugLog.d("Sync: stored " + name + " in " + path);
    }

    // The name comes from the other profile; keep it a plain file name
    private static String sanitize(String name) {
        if (name == null || name.isEmpty()) name = "Screenshot_" + System.currentTimeMillis() + ".jpg";
        name = name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_");
        if (name.length() > 120) name = name.substring(name.length() - 120);
        return name;
    }
}
