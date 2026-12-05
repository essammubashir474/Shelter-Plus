package net.typeblog.shelter.ui;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.widget.Toast;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.ITransferCallback;
import net.typeblog.shelter.util.AuthenticationUtility;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.IUriOpener;

import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

// The receiving end of "Send to work / personal profile" and "Open in work / personal profile".
// It is started across the profile boundary by the Shelter of the other profile (signed, like
// every such request), stores what it is handed in this profile, and reports back.
public class TransferReceiverActivity extends Activity {
    // One action per direction. With a single action that may cross both ways, the request
    // arriving in the other profile could also be sent straight back, and Android would ask
    // the user to choose.
    public static final String ACTION_RECEIVE_IN_WORK = "net.typeblog.shelter.action.RECEIVE_TRANSFER_IN_WORK";
    public static final String ACTION_RECEIVE_IN_PERSONAL = "net.typeblog.shelter.action.RECEIVE_TRANSFER_IN_PERSONAL";
    public static final String ACTION_OPEN_LINK_IN_WORK = "net.typeblog.shelter.action.OPEN_LINK_IN_WORK";
    public static final String ACTION_OPEN_LINK_IN_PERSONAL = "net.typeblog.shelter.action.OPEN_LINK_IN_PERSONAL";

    // The action that reaches the profile on the other side of the caller
    public static String receiveAction(android.content.Context context) {
        return net.typeblog.shelter.util.Utility.isProfileOwner(context)
                ? ACTION_RECEIVE_IN_PERSONAL : ACTION_RECEIVE_IN_WORK;
    }

    public static String openLinkAction(android.content.Context context) {
        return net.typeblog.shelter.util.Utility.isProfileOwner(context)
                ? ACTION_OPEN_LINK_IN_PERSONAL : ACTION_OPEN_LINK_IN_WORK;
    }
    // Where received files go, below Pictures / Movies / Music / Download
    public static final String FOLDER = "Shelter";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        if (!AuthenticationUtility.checkIntent(intent)) {
            DebugLog.d("Transfer: rejected a request without a valid signature");
            finish();
            return;
        }

        // Each profile only accepts what is addressed to it
        boolean work = net.typeblog.shelter.util.Utility.isProfileOwner(this);
        String action = intent.getAction();
        if ((work ? ACTION_OPEN_LINK_IN_WORK : ACTION_OPEN_LINK_IN_PERSONAL).equals(action)) {
            openLink(intent.getStringExtra("url"));
            finish();
        } else if ((work ? ACTION_RECEIVE_IN_WORK : ACTION_RECEIVE_IN_PERSONAL).equals(action)) {
            receive(intent.getBundleExtra("extra"));
        } else {
            finish();
        }
    }

    // ---- links ----
    private void openLink(String url) {
        if (url == null) return;
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return;
        Intent view = new Intent(Intent.ACTION_VIEW, uri)
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            // Never hand the link back to ourselves: Shelter's own "open in the other profile"
            // entry of this profile would send it straight back
            PackageManager pm = getPackageManager();
            ResolveInfo preferred = pm.resolveActivity(view, PackageManager.MATCH_DEFAULT_ONLY);
            String target = null;
            if (preferred != null && preferred.activityInfo != null
                    && !preferred.activityInfo.packageName.equals(getPackageName())
                    && !preferred.activityInfo.packageName.equals("android")) {
                target = preferred.activityInfo.packageName;
            } else {
                List<ResolveInfo> candidates = pm.queryIntentActivities(view, PackageManager.MATCH_DEFAULT_ONLY);
                for (ResolveInfo candidate : candidates) {
                    String pkg = candidate.activityInfo.packageName;
                    if (!pkg.equals(getPackageName()) && !pkg.equals("android")) {
                        target = pkg;
                        break;
                    }
                }
            }
            if (target == null) {
                Toast.makeText(this, R.string.open_link_no_browser, Toast.LENGTH_LONG).show();
                return;
            }
            view.setPackage(target);
            startActivity(view);
            DebugLog.d("Transfer: opened a link with " + target);
        } catch (RuntimeException e) {
            DebugLog.e("Transfer: could not open the link", e);
            Toast.makeText(this, R.string.open_link_no_browser, Toast.LENGTH_LONG).show();
        }
    }

    // ---- files and text ----
    private void receive(Bundle extra) {
        if (extra == null) {
            finish();
            return;
        }
        final IBinder callbackBinder = extra.getBinder("callback");
        final ITransferCallback callback = callbackBinder == null
                ? null : ITransferCallback.Stub.asInterface(callbackBinder);

        final String text = extra.getString("text");
        final int count = extra.getInt("count", 0);
        if (count == 0) {
            int copied = 0;
            if (text != null) {
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Shelter", text));
                Toast.makeText(this, R.string.transfer_text_received, Toast.LENGTH_LONG).show();
                DebugLog.d("Transfer: text placed on the clipboard (" + text.length() + " characters)");
                copied = 1;
            }
            report(callback, copied, 0);
            finish();
            return;
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Toast.makeText(this, R.string.transfer_needs_android_10, Toast.LENGTH_LONG).show();
            report(callback, 0, count);
            finish();
            return;
        }

        final ProgressDialog progress = new ProgressDialog(this);
        progress.setMessage(getString(R.string.transfer_receiving));
        progress.setCancelable(false);
        progress.setMax(count);
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.show();

        final String target = extra.getString("target");
        final java.util.ArrayList<Uri> storedUris = new java.util.ArrayList<>();
        final java.util.ArrayList<String> storedMimes = new java.util.ArrayList<>();
        new Thread(() -> {
            int copied = 0, failed = 0;
            for (int i = 0; i < count; i++) {
                IBinder binder = extra.getBinder("opener_" + i);
                try {
                    if (binder == null) throw new IllegalStateException("Nothing to read from");
                    Uri stored = store(IUriOpener.Stub.asInterface(binder),
                            extra.getString("name_" + i), extra.getString("mime_" + i));
                    copied++;
                    if (stored != null) {
                        storedUris.add(stored);
                        storedMimes.add(extra.getString("mime_" + i));
                    }
                    if (count == 1) offerContactImport(stored, extra.getString("name_" + i), extra.getString("mime_" + i));
                } catch (Exception e) {
                    DebugLog.e("Transfer: could not store item " + i, e);
                    failed++;
                }
                final int done = i + 1;
                runOnUiThread(() -> progress.setProgress(done));
            }
            final int finalCopied = copied, finalFailed = failed;
            DebugLog.d("Transfer: received " + copied + " files, " + failed + " failed");
            report(callback, finalCopied, finalFailed);
            runOnUiThread(() -> {
                try {
                    progress.dismiss();
                } catch (RuntimeException e) {
                    // The window is already gone
                }
                if (text != null) {
                    getSystemService(ClipboardManager.class)
                            .setPrimaryClip(ClipData.newPlainText("Shelter", text));
                }
                Toast.makeText(this, finalFailed == 0
                        ? getResources().getQuantityString(R.plurals.transfer_received, finalCopied, finalCopied, FOLDER)
                        : getResources().getQuantityString(R.plurals.transfer_received_partly_n,
                                finalCopied + finalFailed, finalCopied, finalCopied + finalFailed),
                        Toast.LENGTH_LONG).show();
                // Shelter Plus: shared to a chosen work app: give the files to it
                if (target != null && !storedUris.isEmpty()) shareTo(target, storedUris, storedMimes, text);
                finish();
            });
        }).start();
    }

    private void shareTo(String pkg, java.util.ArrayList<Uri> uris, java.util.ArrayList<String> mimes, String text) {
        try {
            Intent send;
            if (uris.size() == 1) {
                send = new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.get(0));
                send.setType(mimes.get(0) == null ? "*/*" : mimes.get(0));
            } else {
                send = new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                send.setType("*/*");
            }
            if (text != null) send.putExtra(Intent.EXTRA_TEXT, text);
            send.setPackage(pkg);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            ClipData clip = ClipData.newRawUri("", uris.get(0));
            for (int i = 1; i < uris.size(); i++) clip.addItem(new ClipData.Item(uris.get(i)));
            send.setClipData(clip);
            startActivity(send);
        } catch (RuntimeException e) {
            DebugLog.e("Transfer: could not hand the files to " + pkg, e);
        }
    }

    private static void report(ITransferCallback callback, int copied, int failed) {
        if (callback == null) return;
        try {
            callback.done(copied, failed);
        } catch (Exception e) {
            // The sender is gone; nothing to tell
        }
    }

    // The name comes from the other profile; keep it a plain file name
    private static String sanitize(String name) {
        if (name == null || name.trim().isEmpty()) name = "file_" + System.currentTimeMillis();
        name = name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_");
        if (name.length() > 120) name = name.substring(name.length() - 120);
        return name;
    }

    // A single contact file (shared from the Contacts app of the other profile) is handed to the
    // contacts app of this profile right away, which offers to import it
    private void offerContactImport(final Uri stored, String name, String mime) {
        boolean vcard = (mime != null && mime.toLowerCase().contains("vcard"))
                || (name != null && name.toLowerCase().endsWith(".vcf"));
        if (!vcard || stored == null) return;
        runOnUiThread(() -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(stored, "text/x-vcard")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException e) {
                DebugLog.d("Transfer: no app in this profile offers to import contacts");
            }
        });
    }

    private Uri store(IUriOpener opener, String name, String mime) throws Exception {
        // receive() never gets here before Android 10; said here again so that lint sees it
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw new IllegalStateException("Needs Android 10");
        name = sanitize(name);
        if (mime == null || mime.isEmpty()) mime = "application/octet-stream";
        ContentResolver resolver = getContentResolver();

        Uri collection;
        String directory;
        if (mime.startsWith("image/")) {
            collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            directory = Environment.DIRECTORY_PICTURES;
        } else if (mime.startsWith("video/")) {
            collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            directory = Environment.DIRECTORY_MOVIES;
        } else if (mime.startsWith("audio/")) {
            collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            directory = Environment.DIRECTORY_MUSIC;
        } else {
            collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            directory = Environment.DIRECTORY_DOWNLOADS;
        }

        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, directory + "/" + FOLDER);
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri target = resolver.insert(collection, values);
        if (target == null) throw new IllegalStateException("The system refused the file");

        boolean copied = false;
        try (ParcelFileDescriptor pfd = opener.openFile("r")) {
            if (pfd == null) throw new IllegalStateException("The other profile could not open the file");
            try (InputStream in = new FileInputStream(pfd.getFileDescriptor());
                 OutputStream out = resolver.openOutputStream(target)) {
                if (out == null) throw new IllegalStateException("Cannot write the file");
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) > -1) out.write(buffer, 0, n);
            }
            copied = true;
        } finally {
            if (!copied) {
                // Do not leave an empty or half file behind
                resolver.delete(target, null, null);
            }
        }

        ContentValues done = new ContentValues();
        done.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(target, done, null, null);
        return target;
    }

    // Used by the manifest-declared entries to refer to this class without hard-coding its name
    static ComponentName component(android.content.Context context) {
        return new ComponentName(context, TransferReceiverActivity.class);
    }
}
