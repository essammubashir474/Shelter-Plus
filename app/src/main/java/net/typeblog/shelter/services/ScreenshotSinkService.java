package net.typeblog.shelter.services;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.IUriOpener;
import net.typeblog.shelter.util.ScreenshotSaver;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.Utility;

// Runs inside the main profile only.
// The Shelter instance in the work profile can pass a screenshot to this profile in two ways:
// by starting an activity across the profile boundary, which makes the system show a
// "you're using this app outside of your work profile" message every time, or by calling a
// Binder it has been given before, which shows nothing. The Binder only works while this
// process is alive, and this service is what keeps it alive.
public class ScreenshotSinkService extends Service {
    private static final int NOTIFICATION_ID = 0x5c4ef;
    private static IScreenshotSink.Stub sSink = null;

    // The object the work profile calls. It does not depend on the service being started.
    public static synchronized IScreenshotSink getSink(Context context) {
        if (sSink == null) {
            final Context appContext = context.getApplicationContext();
            sSink = new IScreenshotSink.Stub() {
                @Override
                public void onScreenshot(IUriOpener opener, String name, String mime) {
                    if (!SettingsManager.getInstance().getScreenshotSyncEnabled()) return;
                    try {
                        ScreenshotSaver.save(appContext, opener, name, mime);
                    } catch (Exception e) {
                        DebugLog.e("Screenshot sync: could not store the picture", e);
                    }
                }

                @Override
                public boolean store(IUriOpener opener, String name, String mime, String relativePath,
                                     boolean toClipboard) {
                    if (!SettingsManager.getInstance().getScreenshotSyncEnabled()) return false;
                    try {
                        if (toClipboard) {
                            ScreenshotSaver.save(appContext, opener, name, mime);
                        } else {
                            ScreenshotSaver.saveFile(appContext, opener, name, mime, relativePath);
                        }
                        return true;
                    } catch (Exception e) {
                        DebugLog.e("Sync: could not store " + name, e);
                        return false;
                    }
                }

                @Override
                public android.os.Bundle event(String kind, android.os.Bundle data) {
                    return net.typeblog.shelter.plus.Link.onEvent(appContext, kind, data);
                }
            };
        }
        return sSink;
    }

    // The work profile's end, for sending pictures the other way (see PersonalFolderSync)
    private static volatile IScreenshotLink sWorkLink = null;

    public static void setWorkLink(Context context, IBinder link) {
        if (link == null) return;
        sWorkLink = IScreenshotLink.Stub.asInterface(link);
        net.typeblog.shelter.util.PersonalFolderSync.onLinkChanged(context);
    }

    public static IScreenshotLink getWorkLink() {
        IScreenshotLink link = sWorkLink;
        return link != null && link.asBinder().isBinderAlive() ? link : null;
    }

    // Start keeping the process alive if this is the main profile and the feature is on.
    // Must be called while the app is allowed to start a foreground service (from an activity).
    public static void startIfEnabled(Context context) {
        try {
            if (!ScreenshotSyncService.isSupported() || Utility.isProfileOwner(context)) return;
            if (!SettingsManager.getInstance().getScreenshotSyncEnabled()) return;
            Intent intent = new Intent(context, ScreenshotSinkService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Could not start the screenshot receiver service", e);
        }
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, ScreenshotSinkService.class));
    }

    // The notification comes in Shelter's own language where the user gave it one, also while
    // no screen is open (AppLocales)
    @Override
    public android.content.res.Resources getResources() {
        return net.typeblog.shelter.util.AppLocales.resources(this, super.getResources());
    }

    @Override
    public void onCreate() {
        super.onCreate();
        android.app.Notification notification = Utility.buildNotification(this,
                getString(R.string.app_name),
                getString(R.string.screenshot_sync_notification_title),
                getString(R.string.screenshot_sync_notification_desc),
                R.drawable.ic_notification_white_24dp);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            DebugLog.d("Screenshot receiver service started");
            net.typeblog.shelter.util.PersonalFolderSync.start(this);
        } catch (RuntimeException e) {
            DebugLog.e("Screenshot receiver service could not go to the foreground", e);
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // The folder choice may have changed
        net.typeblog.shelter.util.PersonalFolderSync.start(this);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        net.typeblog.shelter.util.PersonalFolderSync.stop(this);
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
