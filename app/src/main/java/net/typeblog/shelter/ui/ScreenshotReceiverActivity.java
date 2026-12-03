package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.ScreenshotSyncService;
import net.typeblog.shelter.util.AuthenticationUtility;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.IUriOpener;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.Utility;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

// The main profile's end of the screenshot sync (see ScreenshotSyncService).
// It is an activity only because an activity is the one thing that can be started across the
// profile boundary. It has no window (Theme.NoDisplay): it stores the picture and is gone.
public class ScreenshotReceiverActivity extends Activity {
    private static final String FILE_PROVIDER_AUTHORITY = "net.typeblog.shelter.files";
    private static final String CLIP_DIR = "clip";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            handle(getIntent());
        } catch (Exception e) {
            DebugLog.e("Screenshot sync: could not store the picture", e);
        } finally {
            // Theme.NoDisplay requires this before onResume()
            finish();
        }
    }

    private void handle(Intent intent) throws Exception {
        if (!ScreenshotSyncService.ACTION_SYNC_SCREENSHOT.equals(intent.getAction())) return;
        // Only the main profile receives
        if (Utility.isProfileOwner(this)) return;
        // Only our own instance in the work profile may send, and only while the feature is on
        if (!AuthenticationUtility.checkIntent(intent)) {
            DebugLog.d("Screenshot sync: rejected a request without a valid signature");
            return;
        }
        if (!SettingsManager.getInstance().getScreenshotSyncEnabled() || !ScreenshotSyncService.isSupported()) {
            return;
        }

        Bundle extra = intent.getBundleExtra("extra");
        if (extra == null || extra.getBinder("opener") == null) return;
        IUriOpener opener = IUriOpener.Stub.asInterface(extra.getBinder("opener"));
        String name = sanitize(intent.getStringExtra("name"));
        String mime = intent.getStringExtra("mime");
        if (mime == null || !mime.startsWith("image/")) mime = "image/jpeg";

        ContentResolver resolver = getContentResolver();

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
        File clipDir = new File(getCacheDir(), CLIP_DIR);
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
        Uri clipUri = FileProvider.getUriForFile(this, FILE_PROVIDER_AUTHORITY, clipFile);
        ClipData clip = ClipData.newUri(resolver, name, clipUri);
        getSystemService(ClipboardManager.class).setPrimaryClip(clip);

        DebugLog.d("Screenshot sync: stored " + name + " in the gallery and on the clipboard");
        Toast.makeText(getApplicationContext(), R.string.screenshot_sync_done, Toast.LENGTH_SHORT).show();
    }

    // The name comes from the other profile; keep it a plain file name
    private static String sanitize(String name) {
        if (name == null || name.isEmpty()) name = "Screenshot_" + System.currentTimeMillis() + ".jpg";
        name = name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_");
        if (name.length() > 120) name = name.substring(name.length() - 120);
        return name;
    }
}
