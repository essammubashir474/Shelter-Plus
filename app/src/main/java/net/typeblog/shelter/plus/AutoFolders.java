package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;

import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;

import net.typeblog.shelter.R;
import net.typeblog.shelter.ui.WorkFolderActivity;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.ShortcutKeeper;
import net.typeblog.shelter.util.Utility;
import net.typeblog.shelter.util.WidgetData;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// Personal side: "work folders" (a home-screen shortcut that opens a folder of work apps over the
// home screen, for launchers without a work tab) and work-app shortcuts with their own name and
// colour. Everything here works without the work profile answering: names and icons come from
// what Shelter's own screens saved (WidgetData) or from the app's package, which both profiles see.
public final class AutoFolders {
    private AutoFolders() {
    }

    static final String PREF = "plus_auto_folders";
    // The folder of every work app Shelter knows of
    public static final String ALL = "all";

    public static final String[] COLOR_NAMES = {"orange", "red", "pink", "purple", "blue", "teal", "green", "grey"};
    public static final int[] COLORS = {0xFFF57C00, 0xFFE53935, 0xFFD81B60, 0xFF8E24AA, 0xFF1E88E5, 0xFF00897B,
            0xFF43A047, 0xFF757575};

    public static final class Entry {
        public final String pkg, label;

        Entry(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    // ---- folders ----

    static JSONArray folders() {
        return Plus.getArray(PREF);
    }

    static JSONObject folder(String id) {
        JSONArray all = folders();
        for (int i = 0; i < all.length(); i++) {
            JSONObject f = all.optJSONObject(i);
            if (f != null && f.optString("id").equals(id)) return f;
        }
        return null;
    }

    public static String name(Context context, String id) {
        if (ALL.equals(id)) return context.getString(R.string.auto_folder_all);
        JSONObject f = folder(id);
        return f == null ? null : f.optString("name", "?");
    }

    // The apps of the "All work apps" folder: the work apps the user put there, as the Plus tab
    // counts them (not the Play Store that comes with every work profile)
    private static List<WidgetData.Entry> allWorkApps() {
        List<WidgetData.Entry> out = new ArrayList<>();
        for (WidgetData.Entry e : WidgetData.allEntries()) {
            if (!Plus.comesWithProfile(e.packageName)) out.add(e);
        }
        return out;
    }

    static Bundle list(Context context) {
        Bundle r = PlusCommands.ok();
        ArrayList<Bundle> out = new ArrayList<>();
        Bundle all = new Bundle();
        all.putString("id", ALL);
        all.putString("name", context.getString(R.string.auto_folder_all));
        List<String> allPkgs = new ArrayList<>();
        for (WidgetData.Entry e : allWorkApps()) allPkgs.add(e.packageName);
        all.putStringArray("packages", allPkgs.toArray(new String[0]));
        out.add(all);
        JSONArray folders = folders();
        for (int i = 0; i < folders.length(); i++) {
            JSONObject f = folders.optJSONObject(i);
            if (f == null) continue;
            Bundle b = new Bundle();
            b.putString("id", f.optString("id"));
            b.putString("name", f.optString("name"));
            JSONArray apps = f.optJSONArray("apps");
            String[] pkgs = new String[apps == null ? 0 : apps.length()];
            for (int j = 0; j < pkgs.length; j++) pkgs[j] = apps.optString(j);
            b.putStringArray("packages", pkgs);
            out.add(b);
        }
        r.putParcelableArrayList("folders", out);
        return r;
    }

    // Create (no id) or change a folder; labels: names of the apps as the work profile knows them
    static Bundle put(String id, String name, String[] packages, Bundle labels) {
        if (name == null || name.trim().isEmpty()) return PlusCommands.error("Missing argument: name");
        if (packages == null || packages.length == 0) return PlusCommands.error("Missing argument: packages");
        if (ALL.equals(id)) return PlusCommands.error("The folder of all work apps cannot be changed");
        if (id == null || id.isEmpty()) id = Long.toString(System.currentTimeMillis(), 36);
        try {
            JSONObject f = new JSONObject();
            f.put("id", id);
            f.put("name", name.trim());
            JSONArray apps = new JSONArray();
            JSONObject names = new JSONObject();
            JSONObject old = folder(id);
            JSONObject oldNames = old == null ? null : old.optJSONObject("labels");
            for (String p : packages) {
                if (p == null || p.isEmpty()) continue;
                apps.put(p);
                String label = labels == null ? null : labels.getString(p);
                if (label == null && oldNames != null) label = oldNames.optString(p, null);
                if (label != null) names.put(p, label);
            }
            f.put("apps", apps);
            f.put("labels", names);
            JSONArray all = folders(), out = new JSONArray();
            boolean replaced = false;
            for (int i = 0; i < all.length(); i++) {
                JSONObject o = all.optJSONObject(i);
                if (o == null) continue;
                if (o.optString("id").equals(id)) {
                    out.put(f);
                    replaced = true;
                } else {
                    out.put(o);
                }
            }
            if (!replaced) out.put(f);
            Plus.putArray(PREF, out);
        } catch (JSONException e) {
            return PlusCommands.error(e.toString());
        }
        Bundle r = PlusCommands.ok();
        r.putString("id", id);
        return r;
    }

    static Bundle delete(String id) {
        if (folder(id) == null) return PlusCommands.error("No folder with the id " + id);
        JSONArray all = folders(), out = new JSONArray();
        for (int i = 0; i < all.length(); i++) {
            JSONObject o = all.optJSONObject(i);
            if (o != null && !o.optString("id").equals(id)) out.put(o);
        }
        Plus.putArray(PREF, out);
        return PlusCommands.ok();
    }

    // The apps of a folder, with their names, sorted by name
    public static List<Entry> entries(Context context, String id) {
        List<Entry> out = new ArrayList<>();
        if (ALL.equals(id)) {
            for (WidgetData.Entry e : allWorkApps()) out.add(new Entry(e.packageName, e.label));
        } else {
            JSONObject f = folder(id);
            if (f == null) return out;
            JSONArray apps = f.optJSONArray("apps");
            JSONObject names = f.optJSONObject("labels");
            if (apps != null) {
                for (int i = 0; i < apps.length(); i++) {
                    String pkg = apps.optString(i);
                    String label = names == null ? null : names.optString(pkg, null);
                    out.add(new Entry(pkg, label != null ? label : label(context, pkg)));
                }
            }
        }
        out.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    // ---- names and icons of work apps, on the personal side ----

    static String label(Context context, String pkg) {
        for (WidgetData.Entry e : WidgetData.allEntries()) if (e.packageName.equals(pkg)) return e.label;
        try {
            PackageManager pm = context.getPackageManager();
            return net.typeblog.shelter.util.AppLocales.label(pm, pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)).toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return pkg;
        }
    }

    // The app's icon as saved by Shelter's list, or read from its package
    public static Bitmap icon(Context context, String pkg) {
        Bitmap saved = WidgetData.loadIcon(context, pkg);
        if (saved != null) return saved;
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES);
            Drawable d = info.loadUnbadgedIcon(pm);
            return Utility.drawableToBitmap(d);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
    }

    // A folder's icon: up to four app icons on a rounded square
    static Bitmap folderIcon(Context context, String id) {
        int size = 192;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFFECEFF1);
        canvas.drawRoundRect(new RectF(0, 0, size, size), size * 0.28f, size * 0.28f, paint);
        List<Entry> apps = entries(context, id);
        // A 2 x 2 grid with a margin around it and a gap between the cells
        int margin = size * 12 / 100, gap = size * 6 / 100;
        int cell = (size - 2 * margin - gap) / 2;
        Paint iconPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        int n = 0;
        for (Entry e : apps) {
            if (n >= 4) break;
            Bitmap icon = icon(context, e.pkg);
            if (icon == null) continue;
            int left = margin + (n % 2) * (cell + gap), top = margin + (n / 2) * (cell + gap);
            canvas.drawBitmap(icon, null, new Rect(left, top, left + cell, top + cell), iconPaint);
            n++;
        }
        return Utility.badgeWorkIcon(context, out);
    }

    public static Intent openIntent(Context context, String id) {
        return new Intent(context, WorkFolderActivity.class)
                .setAction(WorkFolderActivity.ACTION_OPEN)
                .putExtra(WorkFolderActivity.EXTRA_FOLDER, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
    }

    // Ask the launcher to put the folder on the home screen. False: the launcher cannot.
    static boolean pinFolder(Context context, String id) {
        String name = name(context, id);
        if (name == null) return false;
        ShortcutInfoCompat info = new ShortcutInfoCompat.Builder(context, "shelter-folder-" + id)
                .setShortLabel(name)
                .setIcon(IconCompat.createWithBitmap(folderIcon(context, id)))
                .setIntent(openIntent(context, id))
                .build();
        try {
            return ShortcutManagerCompat.requestPinShortcut(context, info, null);
        } catch (RuntimeException e) {
            DebugLog.e("Work folder: could not pin", e);
            return false;
        }
    }

    // ---- shortcuts with their own name and colour ----

    // "orange", "#ff8800" or "" (no colour). Returns 0 for none, or null if not understood.
    public static Integer parseColor(String s) {
        if (s == null || s.trim().isEmpty() || "none".equalsIgnoreCase(s.trim())) return 0;
        String t = s.trim().toLowerCase(Locale.ROOT);
        for (int i = 0; i < COLOR_NAMES.length; i++) if (COLOR_NAMES[i].equals(t)) return COLORS[i];
        try {
            return android.graphics.Color.parseColor(t.startsWith("#") ? t : "#" + t) | 0xFF000000;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // The app's icon on a disc of the colour (0: the icon as it is), with the work badge
    public static Bitmap colouredIcon(Context context, Bitmap icon, int color) {
        int size = 192;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (color != 0) {
            paint.setColor(color);
            canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
            int inset = (int) (size * 0.17f);
            if (icon != null) canvas.drawBitmap(icon, null, new Rect(inset, inset, size - inset, size - inset), paint);
        } else if (icon != null) {
            canvas.drawBitmap(icon, null, new Rect(0, 0, size, size), paint);
        }
        return Utility.badgeWorkIcon(context, out);
    }

    // Ask the launcher for a shortcut that unfreezes and opens a work app, with its own name
    // and colour. False: the launcher cannot.
    static boolean pinApp(Context context, String pkg, String label, int color) {
        Bitmap icon = icon(context, pkg);
        String id = "shelter-custom-" + pkg + "-" + Integer.toHexString((label + color).hashCode());
        ShortcutInfoCompat info = new ShortcutInfoCompat.Builder(context, id)
                .setShortLabel(label)
                .setIcon(icon == null ? IconCompat.createWithResource(context, R.mipmap.ic_freeze)
                        : IconCompat.createWithBitmap(colouredIcon(context, icon, color)))
                .setIntent(ShortcutKeeper.launchIntent(context, pkg, null))
                .build();
        try {
            // Remembered with the others, so it can be put back if the launcher loses it: only
            // once the launcher has added it (the user may cancel)
            return ShortcutManagerCompat.requestPinShortcut(context, info,
                    ShortcutKeeper.whenPinned(context, id, pkg, label, null));
        } catch (RuntimeException e) {
            DebugLog.e("Shortcut: could not pin", e);
            return false;
        }
    }
}
