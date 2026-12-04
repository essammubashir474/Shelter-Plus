package net.typeblog.shelter.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.app.ProgressDialog;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.ITransferCallback;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.IUriOpener;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.List;

// "Send to work profile" / "Send to personal profile" in the share menu of any app.
// Runs in the profile the share came from: hands the other profile a way to read each file
// (the files never leave this process as anything but an open descriptor) and waits for it to
// report back. The other side is TransferReceiverActivity.
public class SendToProfileActivity extends Activity {
    private static final String PREF_DELETE_ORIGINALS = "transfer_delete_originals";
    private static final int REQUEST_DELETE = 1;

    private final ArrayList<Uri> mUris = new ArrayList<>();
    private String mText = null;
    private boolean mToWork = false;
    private String mTarget = null;
    private ProgressDialog mProgress = null;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mToWork = !Utility.isProfileOwner(this);

        Intent intent = getIntent();
        try {
            if (Intent.ACTION_SEND.equals(intent.getAction())) {
                Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
                if (uri != null) mUris.add(uri);
            } else if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
                ArrayList<Uri> uris = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (uris != null) {
                    for (Uri uri : uris) if (uri != null) mUris.add(uri);
                }
            }
            CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if (text != null && text.length() > 0) mText = text.toString();
            // Shelter Plus: shared to "<app> (work)" in the share menu
            String shortcut = intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID);
            if (shortcut != null && shortcut.startsWith("share_")) mTarget = shortcut.substring("share_".length());
        } catch (RuntimeException e) {
            DebugLog.e("Send to profile: could not read what was shared", e);
        }

        // Only files the sharing app handed over itself, with a read grant: content:// addresses
        // of other apps. Never a file path, one of Shelter's own files, another user's (profile's)
        // files, or anything Shelter's own permissions open: otherwise any app could have Shelter
        // carry files it cannot read itself into the other profile. Same check as Quick Share.
        int refused = 0;
        if (!mUris.isEmpty()) {
            boolean granted = (intent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0;
            for (Uri uri : new ArrayList<>(mUris)) {
                if (granted && QuickShareActivity.handedOver(this, uri)) continue;
                DebugLog.d("Send to profile: left out " + uri.getScheme() + "://" + uri.getAuthority());
                mUris.remove(uri);
                refused++;
            }
        }

        if (mUris.isEmpty() && mText == null) {
            Toast.makeText(this, refused > 0 ? R.string.life_qs_refused : R.string.transfer_nothing,
                    Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (refused > 0) Toast.makeText(this, R.string.life_qs_some_refused, Toast.LENGTH_LONG).show();
        // Clipboard-sized text only; this is not a way to move documents
        if (mText != null && mText.length() > 100_000) mText = mText.substring(0, 100_000);

        String what = mUris.isEmpty()
                ? getString(R.string.transfer_what_text)
                : getResources().getQuantityString(R.plurals.transfer_what_files, mUris.size(), mUris.size());
        // Name the files, so the user sees what is about to be copied
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < mUris.size() && i < 5; i++) {
            String name = displayName(mUris.get(i));
            names.append("\n· ").append(name == null ? "?" : name);
        }
        if (mUris.size() > 5) names.append("\n…");
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(mToWork ? R.string.send_to_work : R.string.send_to_personal)
                .setMessage(getString(mUris.isEmpty() ? R.string.transfer_confirm_text
                        : R.string.transfer_confirm_files, what, TransferReceiverActivity.FOLDER) + names)
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> finish())
                .setOnCancelListener((dialog) -> finish());

        final CheckBox delete = new CheckBox(this);
        if (!mUris.isEmpty()) {
            delete.setText(R.string.transfer_delete_originals);
            delete.setChecked(LocalStorageManager.getInstance().getBoolean(PREF_DELETE_ORIGINALS, false));
            FrameLayout frame = new FrameLayout(this);
            int padding = (int) (20 * getResources().getDisplayMetrics().density);
            frame.setPadding(padding, 0, padding, 0);
            frame.addView(delete);
            builder.setView(frame);
        }
        builder.setPositiveButton(R.string.transfer_send, (dialog, which) -> {
            boolean deleteOriginals = !mUris.isEmpty() && delete.isChecked();
            if (!mUris.isEmpty()) {
                LocalStorageManager.getInstance().setBoolean(PREF_DELETE_ORIGINALS, deleteOriginals);
            }
            send(deleteOriginals);
        });
        builder.show();
    }

    private void send(final boolean deleteOriginals) {
        final ContentResolver resolver = getContentResolver();
        Bundle extra = new Bundle();
        extra.putInt("count", mUris.size());
        if (mTarget != null) extra.putString("target", mTarget);
        final boolean strip = LocalStorageManager.getInstance().getBoolean(QuarantinePage.PREF_STRIP_LOCATION, true);
        if (mText != null) extra.putString("text", mText);
        for (int i = 0; i < mUris.size(); i++) {
            final Uri uri = mUris.get(i);
            extra.putBinder("opener_" + i, new IUriOpener.Stub() {
                @Override
                public ParcelFileDescriptor openFile(String mode) {
                    try {
                        // Shelter Plus: photos lose their location and camera details on the way
                        if (strip) {
                            ParcelFileDescriptor clean = net.typeblog.shelter.plus.PhotoPrivacy.stripped(
                                    getApplicationContext(), uri, resolver.getType(uri));
                            if (clean != null) return clean;
                        }
                        // Reading is all the other profile ever gets
                        return resolver.openFileDescriptor(uri, "r");
                    } catch (FileNotFoundException | RuntimeException e) {
                        DebugLog.e("Send to profile: cannot open " + uri, e);
                        return null;
                    }
                }
            });
            extra.putString("name_" + i, displayName(uri));
            String mime = null;
            try {
                mime = resolver.getType(uri);
            } catch (RuntimeException e) {
                // Unknown
            }
            if (mime == null && mUris.size() == 1) mime = getIntent().getType();
            extra.putString("mime_" + i, mime);
        }
        extra.putBinder("callback", new ITransferCallback.Stub() {
            @Override
            public void done(int copied, int failed) {
                net.typeblog.shelter.plus.Stats.count(net.typeblog.shelter.plus.Stats.FILES_SENT, copied);
                runOnUiThread(() -> onDone(copied, failed, deleteOriginals));
            }
        });

        try {
            Intent intent = new Intent(TransferReceiverActivity.receiveAction(this));
            Utility.transferIntentToProfile(this, intent);
            intent.putExtra("extra", extra);
            startActivity(intent);
        } catch (RuntimeException e) {
            DebugLog.e("Send to profile: the other profile cannot be reached", e);
            Toast.makeText(this, R.string.work_profile_unreachable, Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        // Stay around: the other profile reads the files through us
        mProgress = new ProgressDialog(this);
        mProgress.setMessage(getString(R.string.transfer_sending));
        mProgress.setCancelable(false);
        mProgress.setButton(ProgressDialog.BUTTON_NEGATIVE, getString(android.R.string.cancel),
                (dialog, which) -> finish());
        mProgress.show();
    }

    private void onDone(int copied, int failed, boolean deleteOriginals) {
        if (isFinishing() || isDestroyed()) return;
        if (mProgress != null) {
            try {
                mProgress.dismiss();
            } catch (RuntimeException e) {
                // Already gone
            }
        }
        if (deleteOriginals && failed == 0 && copied > 0 && !mUris.isEmpty()) {
            deleteOriginals();
        } else {
            finish();
        }
    }

    // "Move": remove the originals once every one of them has arrived on the other side.
    // An app only gets to delete what the sharing app lets it; pictures and videos of the
    // gallery need the user's confirmation, which Android asks for itself.
    private void deleteOriginals() {
        List<Uri> media = new ArrayList<>();
        int failed = 0;
        for (Uri uri : mUris) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && MediaStore.AUTHORITY.equals(uri.getAuthority())) {
                media.add(uri);
                continue;
            }
            boolean deleted = false;
            try {
                if (DocumentsContract.isDocumentUri(this, uri)) {
                    deleted = DocumentsContract.deleteDocument(getContentResolver(), uri);
                } else {
                    deleted = getContentResolver().delete(uri, null, null) > 0;
                }
            } catch (Exception e) {
                DebugLog.d("Send to profile: " + uri.getAuthority() + " does not let its file be deleted");
            }
            if (!deleted) failed++;
        }
        if (failed > 0) {
            Toast.makeText(this, getResources().getQuantityString(R.plurals.transfer_delete_failed, failed, failed),
                    Toast.LENGTH_LONG).show();
        }
        if (!media.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                PendingIntent request = MediaStore.createDeleteRequest(getContentResolver(), media);
                startIntentSenderForResult(request.getIntentSender(), REQUEST_DELETE, null, 0, 0, 0);
                return; // finishes in onActivityResult()
            } catch (Exception e) {
                DebugLog.e("Send to profile: could not ask to delete the originals", e);
            }
        }
        finish();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_DELETE) finish();
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        } catch (RuntimeException e) {
            // Fall through
        }
        String last = uri.getLastPathSegment();
        return last == null ? null : last.substring(last.lastIndexOf('/') + 1);
    }
}
