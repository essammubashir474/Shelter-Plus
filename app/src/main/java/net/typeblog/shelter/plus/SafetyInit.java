package net.typeblog.shelter.plus;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

// Holds no data. Android creates every content provider when the app's process starts, which
// gives FeatSafety one call per process, in both profiles:
// - work profile: listen again for theft signs and unlocks if they are switched on (a restarted
//   process has lost its receivers), and keep the quiet way in open (SafetyRoute);
// - personal side: keep Shelter's screens out of the recent apps, if that is switched on.
public class SafetyInit extends ContentProvider {
    @Override
    public boolean onCreate() {
        Context context = getContext();
        if (context == null) return true;
        final Context app = context.getApplicationContext();
        // Runs after Application.onCreate(), once the settings can be read
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                if (Utility.isProfileOwner(app)) {
                    SafetyWatch.sync(app);
                    // Keep the quiet way in open for the duress code and panic apps
                    if (app instanceof Application) SafetyRoute.onProcessStart((Application) app);
                } else if (app instanceof Application) {
                    SafetyMain.onProcessStart((Application) app);
                }
            } catch (RuntimeException e) {
                DebugLog.e("Safety: could not start", e);
            }
        });
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
