package net.typeblog.shelter.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PathPermission;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.Process;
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
// Asks first, and only passes on files the sharing app handed over itself.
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
        // Only what the sharing app handed over itself: nothing that only Shelter's own rights open
        boolean granted = (intent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0;
        int refused = 0;
        for (Uri uri : new ArrayList<>(mUris)) {
            if (granted && handedOver(this, uri)) continue;
            DebugLog.d("Quick Share: left out " + uri.getScheme() + "://" + uri.getAuthority());
            mUris.remove(uri);
            refused++;
        }
        if (mUris.isEmpty()) {
            Toast.makeText(this, R.string.life_qs_refused, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        if (refused > 0) Toast.makeText(this, R.string.life_qs_some_refused, Toast.LENGTH_LONG).show();
        String target = LifeChecks.quickSharePackage(this);
        if (target.isEmpty()) {
            Toast.makeText(this, R.string.life_qs_missing, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        confirm(target);
    }

    // Like "Send to personal profile": nothing is read before the user says yes, so another app
    // cannot start this to copy files into the personal profile behind the user's back
    private void confirm(String target) {
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < mUris.size() && i < 5; i++) {
            String name = displayName(mUris.get(i));
            names.append("\n· ").append(name == null ? "?" : name);
        }
        if (mUris.size() > 5) names.append("\n…");
        String what = getResources().getQuantityString(R.plurals.transfer_what_files, mUris.size(), mUris.size());
        new AlertDialog.Builder(this)
                .setTitle(R.string.life_qs_label)
                .setMessage(getString(R.string.life_qs_confirm, what) + "\n" + names)
                .setPositiveButton(R.string.transfer_send, (d, w) -> send(target))
                .setNegativeButton(android.R.string.cancel, (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }

    // A file the sharing app could hand over itself: a content:// address of another app, not a
    // file path (that would be read with Shelter's own rights), not one of Shelter's own files, and
    // not one that Shelter's own permissions open (contacts, calendars). Public, so that "Send to
    // personal profile" can use the same check.
    public static boolean handedOver(Context context, Uri uri) {
        if (uri == null || !ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) return false;
        String authority = uri.getAuthority();
        // "10@media" points into another user (profile)
        if (authority == null || authority.isEmpty() || authority.contains("@")) return false;
        ProviderInfo info;
        try {
            info = context.getPackageManager().resolveContentProvider(authority, 0);
        } catch (RuntimeException e) {
            return false;
        }
        // Not visible to Shelter at all: it can only be read through the grant that came with it
        if (info == null) return true;
        if (context.getPackageName().equals(info.packageName)) return false;
        if (info.applicationInfo != null && info.applicationInfo.uid == Process.myUid()) return false;
        if (holds(context, info.readPermission)) return false;
        if (info.pathPermissions != null) {
            for (PathPermission p : info.pathPermissions) if (holds(context, p.getReadPermission())) return false;
        }
        return true;
    }

    private static boolean holds(Context context, String permission) {
        return permission != null && context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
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
