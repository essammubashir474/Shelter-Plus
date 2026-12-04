package net.typeblog.shelter.ui;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.widget.Toast;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.LifeChecks;
import net.typeblog.shelter.services.ITransferCallback;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.IUriOpener;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

import java.io.FileNotFoundException;
import java.util.ArrayList;

// "Quick Share (via personal)" in the share menu of work apps (idea 58). Google switched Quick
// Share off inside work profiles; this hands the files to the personal profile (the same way as
// "Send to personal profile") and opens Quick Share there with them, in one step. The copies stay
// in the personal profile's Shelter folder. Only enabled in the work profile, when switched on.
public class QuickShareActivity extends Activity {
    private final ArrayList<Uri> mUris = new ArrayList<>();
    private ProgressDialog mProgress = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Utility.isProfileOwner(this)) {
            finish();
            return;
        }
        Intent intent = getIntent();
        try {
            if (Intent.ACTION_SEND.equals(intent.getAction())) {
                Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
                if (uri != null) mUris.add(uri);
            } else if (Intent.ACTION_SEND_MULTIPLE.equals(intent.getAction())) {
                ArrayList<Uri> uris = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
                if (uris != null) for (Uri uri : uris) if (uri != null) mUris.add(uri);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Quick Share: could not read what was shared", e);
        }
        if (mUris.isEmpty()) {
            // Quick Share sends files; plain text has nothing to carry
            Toast.makeText(this, R.string.life_qs_files_only, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        String target = LifeChecks.quickSharePackage(this);
        if (target.isEmpty()) {
            Toast.makeText(this, R.string.life_qs_missing, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        send(target);
    }

    private void send(String target) {
        final ContentResolver resolver = getContentResolver();
        // Photos lose their location on the way, as with "Send to personal profile"
        final boolean strip = LocalStorageManager.getInstance().getBoolean(QuarantinePage.PREF_STRIP_LOCATION, true);
        Bundle extra = new Bundle();
        extra.putInt("count", mUris.size());
        extra.putString("target", target);
        for (int i = 0; i < mUris.size(); i++) {
            final Uri uri = mUris.get(i);
            extra.putBinder("opener_" + i, new IUriOpener.Stub() {
                @Override
                public ParcelFileDescriptor openFile(String mode) {
                    try {
                        if (strip) {
                            ParcelFileDescriptor clean = net.typeblog.shelter.plus.PhotoPrivacy.stripped(
                                    getApplicationContext(), uri, resolver.getType(uri));
                            if (clean != null) return clean;
                        }
                        // Reading is all the other profile ever gets
                        return resolver.openFileDescriptor(uri, "r");
                    } catch (FileNotFoundException | RuntimeException e) {
                        DebugLog.e("Quick Share: cannot open " + uri, e);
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
                runOnUiThread(() -> finishQuietly());
            }
        });
        try {
            Intent intent = new Intent(TransferReceiverActivity.receiveAction(this));
            Utility.transferIntentToProfile(this, intent);
            intent.putExtra("extra", extra);
            startActivity(intent);
        } catch (RuntimeException e) {
            DebugLog.e("Quick Share: the personal profile cannot be reached", e);
            Toast.makeText(this, R.string.work_profile_unreachable, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        // Stay around: the personal side reads the files through this activity
        mProgress = new ProgressDialog(this);
        mProgress.setMessage(getString(R.string.transfer_sending));
        mProgress.setCancelable(false);
        mProgress.setButton(ProgressDialog.BUTTON_NEGATIVE, getString(android.R.string.cancel), (d, w) -> finish());
        mProgress.show();
    }

    private void finishQuietly() {
        if (isFinishing() || isDestroyed()) return;
        if (mProgress != null) {
            try {
                mProgress.dismiss();
            } catch (RuntimeException e) {
                // Already gone
            }
        }
        finish();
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
