package net.typeblog.shelter.receivers;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusConditionsMain;
import net.typeblog.shelter.ui.ActionActivity;
import net.typeblog.shelter.ui.ModeChooserActivity;

// "Shelter Plus" home screen widget: the current mode, focus, today's time in work apps, and
// three buttons (features 21 and 31)
public class PlusWidget extends AppWidgetProvider {
    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) manager.updateAppWidget(id, build(context));
    }

    public static void updateAll(Context context) {
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(new ComponentName(context, PlusWidget.class));
            if (ids.length > 0) manager.updateAppWidget(ids, build(context));
        } catch (RuntimeException e) {
            // No widgets
        }
    }

    private static PendingIntent action(Context context, String action, int code) {
        Intent intent = ActionActivity.intent(context, action).putExtra(ActionActivity.EXTRA_MINUTES, 25)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static RemoteViews build(Context from) {
        // Android hands a widget a bare context: the application writes the widget's lines in
        // Shelter's own language, also while no screen is open (util/AppLocales)
        final Context context = net.typeblog.shelter.util.AppLocales.appContext(from);
        RemoteViews v = new RemoteViews(context.getPackageName(), R.layout.widget_plus);
        String mode = PlusConditionsMain.mode();
        v.setTextViewText(R.id.widget_plus_mode, mode.isEmpty() ? context.getString(R.string.widget_plus_no_mode)
                : context.getString(R.string.widget_plus_mode, mode));
        StringBuilder line = new StringBuilder();
        long until = PlusConditionsMain.focusUntil();
        if (until > System.currentTimeMillis()) {
            line.append(context.getString(R.string.widget_plus_focus,
                    android.text.format.DateFormat.getTimeFormat(context).format(new java.util.Date(until))));
        }
        long minutes = PlusConditionsMain.minutesToday();
        if (minutes >= 0) {
            if (line.length() > 0) line.append("  ·  ");
            line.append(context.getString(R.string.widget_plus_today, minutes / 60, minutes % 60));
        }
        v.setTextViewText(R.id.widget_plus_line, line.length() == 0 ? context.getString(R.string.widget_plus_hint) : line);
        // The buttons too: left to the layout, the home screen writes them in the phone's language
        v.setTextViewText(R.id.widget_plus_mode_button, context.getString(R.string.widget_plus_switch));
        v.setTextViewText(R.id.widget_plus_focus_button, context.getString(R.string.hub_action_focus));
        v.setTextViewText(R.id.widget_plus_freeze_button, context.getString(R.string.hub_action_freeze_all));
        Intent chooser = new Intent(context, ModeChooserActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setOnClickPendingIntent(R.id.widget_plus_mode_button, PendingIntent.getActivity(context, 0x5e20, chooser,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        v.setOnClickPendingIntent(R.id.widget_plus_focus_button, action(context,
                PlusConditionsMain.focusRunning() ? ActionActivity.FOCUS_END : ActionActivity.FOCUS, 0x5e21));
        v.setOnClickPendingIntent(R.id.widget_plus_freeze_button, action(context, ActionActivity.FREEZE_ALL, 0x5e22));
        return v;
    }
}
