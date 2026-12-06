package net.typeblog.shelter.receivers;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.widget.RemoteViews;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.WorkAppsWidgetService;
import net.typeblog.shelter.ui.DummyActivity;

// A grid of work apps on the home screen. Tapping one does what an "Unfreeze and launch"
// shortcut does.
public class WorkAppsWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        update(context, manager, appWidgetIds);
    }

    // The whole widget again, every time. Only saying "the cells changed" goes wrong on Android 16
    // (its way of handling list widgets came with Android 15): the system then puts the new icons
    // behind the old ones it still holds, and its own copy of the cells ends up pointing at the
    // old ones, so each name shows the icon that sat in its place before. Starting from new views
    // leaves no old icons to point at.
    private static void update(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_work_apps);

            Intent adapter = new Intent(context, WorkAppsWidgetService.class);
            // Make the intent unique per widget, as the system caches factories by intent
            adapter.setData(Uri.parse("shelter-widget://" + id));
            views.setRemoteAdapter(R.id.widget_grid, adapter);
            views.setEmptyView(R.id.widget_grid, R.id.widget_empty);
            // Its words in Shelter's own language (util/AppLocales): left to the layout, the home
            // screen writes them in the phone's language
            views.setTextViewText(R.id.widget_empty, net.typeblog.shelter.util.AppLocales.appContext(context)
                    .getString(R.string.widget_empty));

            // Each cell fills in which app to open
            Intent launch = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH);
            launch.setComponent(new ComponentName(context, DummyActivity.class));
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;
            views.setPendingIntentTemplate(R.id.widget_grid,
                    PendingIntent.getActivity(context, 0, launch, flags));

            manager.updateAppWidget(id, views);
        }
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_grid);
    }

    // The work app list, an icon or (Shelter Plus) the unread counts changed
    public static void refresh(Context context) {
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(new ComponentName(context, WorkAppsWidget.class));
            if (ids != null && ids.length > 0) update(context, manager, ids);
        } catch (RuntimeException e) {
            // No widgets
        }
    }
}
