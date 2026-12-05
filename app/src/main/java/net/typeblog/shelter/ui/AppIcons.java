package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import androidx.preference.Preference;

import net.typeblog.shelter.services.ILoadIconCallback;
import net.typeblog.shelter.util.ApplicationInfoWrapper;
import net.typeblog.shelter.util.WidgetData;

// The icons of work apps on the rows of a page (one row per app): the app's own icon instead of
// the page's symbol. The icon comes from the copy Shelter saved for folders and shortcuts, or is
// asked from the work profile; the row keeps the page's symbol until it is there. Icons are kept
// in memory, so a page that is built again does not flicker.
final class AppIcons {
    private AppIcons() {
    }

    // The size of an app icon on a row, as the coloured tiles of the settings
    private static final int SIZE_DP = 36;

    private static final LruCache<String, Bitmap> sIcons = new LruCache<>(64);

    static void set(WorkSettingsFragments.Base page, Preference row, String pkg) {
        if (pkg == null || !page.isAdded()) return;
        Context app = page.requireContext().getApplicationContext();
        Bitmap known = sIcons.get(pkg);
        if (known == null) {
            Bitmap saved = WidgetData.loadIcon(app, pkg);
            if (saved != null) {
                known = scaled(app, saved);
                sIcons.put(pkg, known);
            }
        }
        if (known != null) {
            show(app, row, known);
            return;
        }
        if (page.mWork == null) return;
        ApplicationInfo info = new ApplicationInfo();
        info.packageName = pkg;
        Handler ui = new Handler(Looper.getMainLooper());
        try {
            page.mWork.loadIcon(new ApplicationInfoWrapper(info), new ILoadIconCallback.Stub() {
                @Override
                public void callback(Bitmap icon) {
                    if (icon == null) return;
                    Bitmap small = scaled(app, icon);
                    sIcons.put(pkg, small);
                    ui.post(() -> {
                        if (page.isAdded()) show(app, row, small);
                    });
                }
            });
        } catch (Exception | LinkageError e) {
            // The row keeps the page's symbol
        }
    }

    private static Bitmap scaled(Context c, Bitmap icon) {
        int px = ListStyle.dp(c, SIZE_DP);
        if (icon.getWidth() == px && icon.getHeight() == px) return icon;
        return Bitmap.createScaledBitmap(icon, px, px, true);
    }

    private static void show(Context c, Preference row, Bitmap icon) {
        row.setIcon(new BitmapDrawable(c.getResources(), icon));
        row.setIconSpaceReserved(true);
    }
}
