package net.typeblog.shelter.util;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import net.typeblog.shelter.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

// Installs an APK file, or a bundle of split APKs (.apks, .xapk, .apkm), into a profile through
// Shizuku. Nothing of the system's installer UI is involved, which is the whole point on ROMs
// whose installer does not work inside a work profile.
public class ApkInstaller {
    public interface Callback {
        // Always invoked on the main thread
        void onResult(boolean success, String message);
    }

    private static final String WORK_DIR = "install";
    private static final long INSTALL_TIMEOUT = 5 * 60 * 1000;

    public static String displayName(Context context, Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        } catch (RuntimeException e) {
            // Fall through
        }
        return uri.getLastPathSegment();
    }

    public static boolean isBundle(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase();
        return lower.endsWith(".apks") || lower.endsWith(".xapk") || lower.endsWith(".apkm")
                || lower.endsWith(".zip");
    }

    private static void clear(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    // prepareProfile runs on the main thread right before the install (it lifts the block that
    // keeps the shell out of the work profile); userId is the profile to install into.
    public static void install(final Activity activity, final Uri uri, final int userId,
                               final Runnable prepareProfile, final Callback callback) {
        final ProgressDialog progress = new ProgressDialog(activity);
        progress.setMessage(activity.getString(R.string.apk_install_preparing));
        progress.setCancelable(false);
        progress.show();

        final Callback done = (success, message) -> activity.runOnUiThread(() -> {
            try {
                progress.dismiss();
            } catch (RuntimeException e) {
                // The window is gone already
            }
            callback.onResult(success, message);
        });

        new Thread(() -> {
            final File dir = new File(activity.getCacheDir(), WORK_DIR);
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            clear(dir);
            final List<File> files = new ArrayList<>();
            try {
                String name = displayName(activity, uri);
                try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IllegalStateException("Cannot open the file");
                    if (isBundle(name)) {
                        // The APKs inside the bundle; everything else in it (icons, json, obb) is ignored
                        try (ZipInputStream zip = new ZipInputStream(in)) {
                            ZipEntry entry;
                            while ((entry = zip.getNextEntry()) != null) {
                                if (entry.isDirectory() || !entry.getName().toLowerCase().endsWith(".apk")) continue;
                                File out = new File(dir, "split" + files.size() + ".apk");
                                copy(zip, out);
                                files.add(out);
                            }
                        }
                    } else {
                        File out = new File(dir, "base.apk");
                        copy(in, out);
                        files.add(out);
                    }
                }
                if (files.isEmpty()) {
                    done.onResult(false, activity.getString(R.string.apk_install_no_apk));
                    return;
                }
            } catch (Exception e) {
                DebugLog.e("APK install: could not read the file", e);
                clear(dir);
                done.onResult(false, e.toString());
                return;
            }

            activity.runOnUiThread(() -> ShizukuHelper.requestPermission((granted) -> {
                if (!granted) {
                    clear(dir);
                    done.onResult(false, activity.getString(R.string.shizuku_permission_denied));
                    return;
                }
                try {
                    prepareProfile.run();
                } catch (RuntimeException e) {
                    DebugLog.e("APK install: could not prepare the profile", e);
                }
                progress.setMessage(activity.getString(R.string.apk_install_installing));
                ShizukuHelper.runInShell("install of " + files.size() + " APK file(s) for user " + userId, (shell) -> {
                    ParcelFileDescriptor[] descriptors = new ParcelFileDescriptor[files.size()];
                    long[] sizes = new long[files.size()];
                    for (int i = 0; i < descriptors.length; i++) {
                        descriptors[i] = ParcelFileDescriptor.open(files.get(i), ParcelFileDescriptor.MODE_READ_ONLY);
                        sizes[i] = files.get(i).length();
                    }
                    try {
                        return shell.installApks(userId, descriptors, sizes);
                    } finally {
                        for (ParcelFileDescriptor descriptor : descriptors) {
                            try {
                                descriptor.close();
                            } catch (Exception e) {
                                // Already closed
                            }
                        }
                    }
                }, INSTALL_TIMEOUT, (success, output) -> {
                    clear(dir);
                    done.onResult(success, output);
                });
            }));
        }).start();
    }

    private static void copy(InputStream in, File target) throws Exception {
        try (OutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[65536];
            int n;
            while ((n = in.read(buffer)) > -1) out.write(buffer, 0, n);
        }
    }
}
