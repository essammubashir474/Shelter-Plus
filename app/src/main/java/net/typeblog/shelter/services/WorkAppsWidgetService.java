package net.typeblog.shelter.services;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.WidgetData;

import java.util.ArrayList;
import java.util.List;

// Supplies the cells of the work apps widget
public class WorkAppsWidgetService extends RemoteViewsService {
    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new Factory(getApplicationContext());
    }

    private static class Factory implements RemoteViewsFactory {
        private final Context mContext;
        private List<WidgetData.Entry> mEntries = new ArrayList<>();

        Factory(Context context) {
            mContext = context;
        }

        @Override
        public void onCreate() {
        }

        @Override
        public void onDataSetChanged() {
            mEntries = WidgetData.entries();
        }

        @Override
        public void onDestroy() {
            mEntries = new ArrayList<>();
        }

        @Override
        public int getCount() {
            return mEntries.size();
        }

        @Override
        public RemoteViews getViewAt(int position) {
            if (position < 0 || position >= mEntries.size()) return null;
            WidgetData.Entry entry = mEntries.get(position);
            RemoteViews views = new RemoteViews(mContext.getPackageName(), R.layout.widget_work_app_item);
            views.setTextViewText(R.id.widget_item_label, entry.label);
            int count = 0;
            try {
                count = new org.json.JSONObject(net.typeblog.shelter.util.LocalStorageManager.getInstance()
                        .getString(net.typeblog.shelter.plus.PlusConditionsMain.PREF_COUNTS, "{}"))
                        .optInt(entry.packageName, 0);
            } catch (Exception e) {
                // No counts
            }
            views.setViewVisibility(R.id.widget_item_badge, count > 0 ? android.view.View.VISIBLE : android.view.View.GONE);
            views.setTextViewText(R.id.widget_item_badge, count > 99 ? "99+" : String.valueOf(count));
            Bitmap icon = WidgetData.loadIcon(mContext, entry.packageName);
            if (icon != null) {
                views.setImageViewBitmap(R.id.widget_item_icon, icon);
            } else {
                views.setImageViewResource(R.id.widget_item_icon, R.drawable.ic_work);
            }
            Intent fillIn = new Intent();
            fillIn.putExtra("packageName", entry.packageName);
            views.setOnClickFillInIntent(R.id.widget_item, fillIn);
            return views;
        }

        @Override
        public RemoteViews getLoadingView() {
            return null;
        }

        @Override
        public int getViewTypeCount() {
            return 1;
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return false;
        }
    }
}
