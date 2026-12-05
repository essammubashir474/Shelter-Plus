package net.typeblog.shelter.plus;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import java.util.concurrent.atomic.AtomicBoolean;

// Alarms and notification buttons of the Plus features, in both profiles
public class PlusReceiver extends BroadcastReceiver {
    public static final String ACTION_UNDO = "net.typeblog.shelter.plus.UNDO";
    public static final String ACTION_UNINSTALL_RESULT = "net.typeblog.shelter.plus.UNINSTALL_RESULT";
    public static final String ACTION_COPY_CODE = "net.typeblog.shelter.plus.COPY_CODE";

    private static String data(Intent intent) {
        Uri uri = intent.getData();
        if (uri == null || uri.getLastPathSegment() == null) return null;
        return Uri.decode(uri.getLastPathSegment());
    }

    @Override
    public void onReceive(Context received, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        // The notifications made from here come in Shelter's own language (util/AppLocales)
        final Context context = net.typeblog.shelter.util.AppLocales.appContext(received);
        try {
            // Work profile: any alarm is a chance to see whether the work notification listener
            // went deaf (at most every 30 minutes, only while it is wanted)
            WorkNotificationService.rebindIfDeafNowAndThen(context);
            if (ACTION_COPY_CODE.equals(action)) {
                CodeRelay.copy(context, intent.getStringExtra("code"));
                return;
            }
            if (Intent.ACTION_PACKAGE_FULLY_REMOVED.equals(action)) {
                // An app was uninstalled from this profile: forget its settings
                AppLeftovers.onPackageFullyRemoved(context, intent);
                return;
            }
            if (Updater.ACTION_CHECK.equals(action)) {
                Updater.backgroundCheck(context, goAsync());
                return;
            }
            if (Updater.ACTION_INSTALLED.equals(action)) {
                Updater.onInstallResult(context, intent);
                return;
            }
            if (Intent.ACTION_TIME_CHANGED.equals(action) || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
                // Schedules are kept as moments in time: after the clock was set or the phone
                // travelled to another time zone, work out again when "08:00" is
                DebugLog.d("Plus: " + action + ", setting the alarms again");
                rescheduleAll(context);
                // ...and Shelter's own daily freeze / unfreeze times
                if (Utility.isProfileOwner(context)) net.typeblog.shelter.util.FreezeAutomation.apply(context);
                return;
            }
            // The feature groups (Features.java), in both profiles. Actions a group listed in
            // asyncAlarms() run on a thread of their own.
            if (Features.isAsyncAlarm(action)) {
                runAsync(context, action, intent);
                return;
            }
            if (Features.onAlarm(context, action, intent)) return;
            if (!Utility.isProfileOwner(context)) return;
            switch (action) {
                case ACTION_UNDO:
                    Undo.undo(context, intent);
                    break;
                case ACTION_UNINSTALL_RESULT: {
                    int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                    String pkg = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME);
                    DebugLog.d("Uninstall of " + pkg + ": status " + status);
                    if (pkg == null) break;
                    String label = Plus.store().getString("plus_disposable_label_" + pkg, pkg);
                    int id = PlusNotify.ID_DISPOSABLE + pkg.hashCode();
                    if (status == PackageInstaller.STATUS_SUCCESS) {
                        PlusNotify.post(context, id,
                                context.getString(net.typeblog.shelter.R.string.disposable_removed_title, label),
                                context.getString(net.typeblog.shelter.R.string.disposable_removed_desc), null);
                    } else if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                        // Android wants the user to confirm. Popping that up from the background
                        // would come out of nowhere: freeze the app, and let a tap on the
                        // notification open the confirmation.
                        Plus.setFrozen(context, java.util.Collections.singletonList(pkg), true);
                        Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                        android.app.PendingIntent tap = confirm == null ? null : android.app.PendingIntent.getActivity(
                                context, pkg.hashCode(), confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
                        PlusNotify.post(context, id,
                                context.getString(net.typeblog.shelter.R.string.disposable_frozen_title, label),
                                context.getString(net.typeblog.shelter.R.string.disposable_confirm_desc), tap);
                    }
                    break;
                }
                case Modes.ACTION_SCHEDULE:
                    Modes.onAlarm(context, data(intent));
                    break;
                case Quarantine.ACTION_DISPOSABLE:
                    Quarantine.checkDisposable(context);
                    break;
                case Quarantine.ACTION_INCOGNITO:
                    Quarantine.checkIncognito(context);
                    break;
                case Focus.ACTION_MIDNIGHT:
                    Focus.onMidnight(context);
                    break;
                case Focus.ACTION_FOCUS_END:
                    Focus.endSession(context, true);
                    break;
                case Focus.ACTION_WEEKLY:
                    Focus.onWeekly(context);
                    break;
                case NetSchedule.ACTION:
                    NetSchedule.onAlarm(context);
                    break;
                case Rules.ACTION_TIME:
                    Rules.onTimeAlarm(context, data(intent));
                    break;
                default:
                    break;
            }
        } catch (RuntimeException e) {
            DebugLog.e("Plus: could not handle " + action, e);
        }
    }

    // How long a feature group's alarm may hold the broadcast. Android gives a broadcast 60
    // seconds in the background and 10 in the foreground before it reports the app as not
    // responding; stay well below that.
    static final long ASYNC_LIMIT = 40_000L;
    static final long ASYNC_LIMIT_FOREGROUND = 8_000L;

    // Run a feature group's alarm on a thread of its own, holding the broadcast (goAsync) until
    // it returns or the time is up, whichever comes first
    private void runAsync(Context context, String action, Intent intent) {
        final PendingResult pending = goAsync();
        final Context app = context.getApplicationContext();
        final AtomicBoolean finished = new AtomicBoolean(false);
        final Handler main = new Handler(Looper.getMainLooper());
        final Runnable finish = () -> {
            if (!finished.compareAndSet(false, true)) return;
            try {
                pending.finish();
            } catch (RuntimeException e) {
                // Already let go
            }
        };
        long limit = (intent.getFlags() & Intent.FLAG_RECEIVER_FOREGROUND) != 0
                ? ASYNC_LIMIT_FOREGROUND : ASYNC_LIMIT;
        main.postDelayed(() -> {
            if (!finished.get()) {
                DebugLog.d("Plus: " + action + " is taking long, letting the broadcast go");
                finish.run();
            }
        }, limit);
        new Thread(() -> {
            try {
                if (!Features.onAlarm(app, action, intent)) DebugLog.d("Plus: nobody handled " + action);
            } catch (RuntimeException e) {
                DebugLog.e("Plus: could not handle " + action, e);
            } finally {
                finish.run();
            }
        }, "Shelter alarm").start();
    }

    // After a reboot or an update every alarm is gone; after a clock or time zone change they are
    // at the wrong time of day
    public static void rescheduleAll(Context context) {
        try {
            if (!Utility.isProfileOwner(context)) {
                // The personal profile only has the daily update check, which has no time of day
                Updater.schedule(context);
                Features.onReschedule(context);
                return;
            }
            Features.onReschedule(context);
            Modes.schedule(context);
            Quarantine.scheduleDisposable(context);
            Quarantine.scheduleIncognito(context);
            // The midnight alarm may have been missed (work profile paused, phone off)
            Focus.releaseIfNewDay(context);
            Focus.scheduleMidnight(context);
            Focus.scheduleWeekly(context);
            Rules.schedule(context);
            NetSchedule.schedule(context);
            net.typeblog.shelter.services.BlockVpnService.apply(context);
            if (Focus.sessionUntil() > 0) {
                Plus.setAlarm(context, Focus.sessionUntil(), Plus.alarmIntent(context, Focus.ACTION_FOCUS_END, null, 0));
            } else if (Plus.store().getLong(Focus.PREF_FOCUS_UNTIL, 0) > 0) {
                Focus.endSession(context, true);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Plus: could not reschedule", e);
        }
    }
}
