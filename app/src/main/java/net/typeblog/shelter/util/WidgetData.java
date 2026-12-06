package net.typeblog.shelter.util;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import net.typeblog.shelter.R;
import net.typeblog.shelter.receivers.WorkAppsWidget;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// What the home screen widget shows. The widget lives in the main profile and cannot ask the
// work profile for anything by itself, so the names and icons of the work apps are kept here
// from the last time Shelter's own list was open.
public class WidgetData {
    private static final String PREF_APPS = "widget_apps";
    private static final String ICON_DIR = "widget_icons";
    private static final int MAX_APPS = 48;

    public static class Entry {
        public String packageName;
        public String label;
    }

    private static File iconFile(Context context, String pkg) {
        return new File(new File(context.getFilesDir(), ICON_DIR), pkg + ".png");
    }

    // Remember the apps the user put into the work profile (the ones the Plus tab counts)
    public static void saveApps(Context context, List<ApplicationInfoWrapper> apps) {
        try {
            JSONArray array = new JSONArray();
            for (ApplicationInfoWrapper app : apps) {
                if (!net.typeblog.shelter.plus.Plus.isAdded(app) || array.length() >= MAX_APPS) continue;
                JSONObject item = new JSONObject();
                item.put("p", app.getPackageName());
                item.put("l", app.getLabel());
                array.put(item);
            }
            LocalStorageManager.getInstance().setString(PREF_APPS, array.toString());
        } catch (Exception e) {
            DebugLog.e("Widget: could not remember the app list", e);
        }
    }

    public static boolean hasIcon(Context context, String pkg) {
        return iconFile(context, pkg).exists();
    }

    public static void saveIcon(Context context, String pkg, Bitmap icon) {
        if (icon == null) return;
        File file = iconFile(context, pkg);
        //noinspection ResultOfMethodCallIgnored
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            icon.compress(Bitmap.CompressFormat.PNG, 100, out);
        } catch (Exception e) {
            DebugLog.e("Widget: could not store the icon of " + pkg, e);
        }
    }

    public static Bitmap loadIcon(Context context, String pkg) {
        File file = iconFile(context, pkg);
        return file.exists() ? BitmapFactory.decodeFile(file.getPath()) : null;
    }

    // The Auto Freeze list if there is one (those are the apps opened through Shelter),
    // otherwise every app the user installed in the work profile
    public static List<Entry> entries() {
        List<Entry> all = allEntries();
        List<String> autoFreeze = Arrays.asList(LocalStorageManager.getInstance()
                .getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE));
        if (autoFreeze.isEmpty()) return all;
        List<Entry> chosen = new ArrayList<>();
        for (Entry entry : all) {
            if (autoFreeze.contains(entry.packageName)) chosen.add(entry);
        }
        return chosen.isEmpty() ? all : chosen;
    }

    // Every app the user installed in the work profile, as of the last time the list was open
    public static List<Entry> allEntries() {
        List<Entry> all = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(LocalStorageManager.getInstance().getString(PREF_APPS, "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                Entry entry = new Entry();
                entry.packageName = item.getString("p");
                entry.label = item.optString("l", entry.packageName);
                all.add(entry);
            }
        } catch (Exception e) {
            DebugLog.e("Widget: could not read the app list", e);
        }
        return all;
    }

    // Tell placed widgets that their content changed
    public static void refresh(Context context) {
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(new ComponentName(context, WorkAppsWidget.class));
            if (ids != null && ids.length > 0) manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_grid);
        } catch (RuntimeException e) {
            // No widget host; nothing to refresh
        }
    }
}
