package net.typeblog.shelter.services;

import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

// Runs inside the work profile while one of the rules that need a running process is switched on:
// - "freeze after the screen has been off for N minutes": screen on / off is only announced to
//   apps that are running;
// - "freeze an app N minutes after it was left": nobody announces that at all, so this service
//   reads the profile's usage log every few seconds while the screen is on (needs "usage access").
// Shelter Plus and its feature groups use it the same way (plus/Watch.java; the exact timing of
// every call is written down in plus/FeatureGroup.java).
public class AutomationService extends Service {
    private static final int NOTIFICATION_ID = 0xe49c3;
    private static final long POLL_INTERVAL = 4000;
    // How far back the first look goes, to learn what is on screen right now
    private static final long FIRST_LOOK_BACK = 2 * 3600 * 1000L;

    private static volatile boolean sRunning = false;

    // Runs in this process now: it must not be ended when Shelter's screens close
    // (ShelterService). Android started the service again each time, with a new notification.
    public static boolean isRunning() {
        return sRunning;
    }

    private static boolean wanted() {
        return wantsScreenRule() || FreezeAutomation.watchesClosing() || net.typeblog.shelter.plus.Watch.wanted();
    }

    private static boolean wantsScreenRule() {
        return LocalStorageManager.getInstance().getInt(FreezeAutomation.PREF_SCREEN_OFF_MINUTES, -1) >= 0;
    }

    // Start or stop the service so that it matches the settings
    public static void sync(Context context) {
        try {
            if (!Utility.isProfileOwner(context)) return;
            boolean wanted = wanted();
            Intent intent = new Intent(context, AutomationService.class);
            if (!wantsScreenRule()) FreezeAutomation.cancelScreenOff(context);
            if (!wanted) {
                context.stopService(intent);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Could not start the automation watcher", e);
        }
    }

    // ---- which work apps are on screen ----
    // Feeds usage events into "package -> activities currently resumed"
    private static void track(UsageEvents events, Map<String, Set<String>> resumed) {
        UsageEvents.Event event = new UsageEvents.Event();
        while (events.hasNextEvent()) {
            events.getNextEvent(event);
            String pkg = event.getPackageName();
            if (pkg == null) continue;
            String activity = event.getClassName() == null ? "" : event.getClassName();
            int type = event.getEventType();
            if (type == UsageEvents.Event.ACTIVITY_RESUMED) {
                Set<String> set = resumed.get(pkg);
                if (set == null) {
                    set = new HashSet<>();
                    resumed.put(pkg, set);
                }
                set.add(activity);
            } else if (type == UsageEvents.Event.ACTIVITY_PAUSED
                    || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && type == UsageEvents.Event.ACTIVITY_STOPPED)) {
                Set<String> set = resumed.get(pkg);
                if (set != null) {
                    set.remove(activity);
                    if (set.isEmpty()) resumed.remove(pkg);
                }
            }
        }
    }

    // A one-off look, for callers outside the service. Without usage access the answer is "no".
    public static boolean isOnScreen(Context context, String pkg) {
        try {
            if (!Utility.checkUsageStatsPermission(context)) return false;
            PowerManager power = context.getSystemService(PowerManager.class);
            if (power != null && !power.isInteractive()) return false;
            long now = System.currentTimeMillis();
            Map<String, Set<String>> resumed = new HashMap<>();
            track(context.getSystemService(UsageStatsManager.class).queryEvents(now - FIRST_LOOK_BACK, now), resumed);
            return resumed.containsKey(pkg);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Map<String, Set<String>> mResumed = new HashMap<>();
    private Set<String> mOnScreen = new HashSet<>();
    private long mLastQuery = 0;
    private boolean mPolling = false;
    private boolean mWarnedNoAccess = false;

    private final Runnable mPoll = new Runnable() {
        @Override
        public void run() {
            mPolling = false;
            poll();
            schedulePoll();
        }
    };

    private void schedulePoll() {
        if (mPolling || !watchesForeground()) return;
        PowerManager power = getSystemService(PowerManager.class);
        // Nothing changes hands while the screen is off; the screen-on event restarts this
        if (power != null && !power.isInteractive()) return;
        mPolling = true;
        mHandler.postDelayed(mPoll, POLL_INTERVAL);
    }

    // Shelter Plus: the feature groups that want the watcher get a tick about once a minute, also
    // without usage access or when nobody watches the foreground (see FeatureGroup.java). Paused
    // while the screen is off, unless a group asks for it; no wake lock either way.
    private boolean mSlowTicking = false;

    private final Runnable mSlowTick = new Runnable() {
        @Override
        public void run() {
            mSlowTicking = false;
            try {
                if (slowTickWanted()) net.typeblog.shelter.plus.Watch.slowTick(AutomationService.this);
            } catch (RuntimeException e) {
                DebugLog.e("Automation: slow tick failed", e);
            }
            scheduleSlowTick();
        }
    };

    // A group wants ticks, and the screen is on (or a group wants them in the dark too)
    private boolean slowTickWanted() {
        if (!net.typeblog.shelter.plus.Watch.groupsWantTicks()) return false;
        PowerManager power = getSystemService(PowerManager.class);
        return power == null || power.isInteractive()
                || net.typeblog.shelter.plus.Watch.ticksWhileScreenOff();
    }

    private void scheduleSlowTick() {
        if (mSlowTicking) return;
        try {
            if (!slowTickWanted()) return;
            mSlowTicking = true;
            mHandler.postDelayed(mSlowTick, net.typeblog.shelter.plus.Watch.slowTickDelay());
        } catch (RuntimeException e) {
            DebugLog.e("Automation: could not plan the slow tick", e);
        }
    }

    private void stopSlowTick() {
        mHandler.removeCallbacks(mSlowTick);
        mSlowTicking = false;
    }

    private static boolean watchesForeground() {
        return FreezeAutomation.watchesClosing() || net.typeblog.shelter.plus.Watch.wantsForeground();
    }

    private void poll() {
        try {
            if (!Utility.checkUsageStatsPermission(this)) {
                if (!mWarnedNoAccess) {
                    mWarnedNoAccess = true;
                    DebugLog.d("Automation: no usage access, cannot tell when an app is left");
                }
                return;
            }
            mWarnedNoAccess = false;
            long now = System.currentTimeMillis();
            long from = mLastQuery == 0 ? now - FIRST_LOOK_BACK : mLastQuery;
            track(getSystemService(UsageStatsManager.class).queryEvents(from, now), mResumed);
            mLastQuery = now;

            Set<String> onScreen = new HashSet<>(mResumed.keySet());
            for (String pkg : mOnScreen) {
                if (!onScreen.contains(pkg)) {
                    FreezeAutomation.onAppLeft(this, pkg);
                    net.typeblog.shelter.plus.Watch.onAppLeft(this, pkg);
                }
            }
            for (String pkg : onScreen) {
                FreezeAutomation.onAppOpened(this, pkg);
            }
            mOnScreen = onScreen;
            net.typeblog.shelter.plus.Watch.onScreenChanged(this, onScreen);
            net.typeblog.shelter.plus.Watch.tick(this);
        } catch (RuntimeException e) {
            DebugLog.e("Automation: could not read the usage log", e);
        }
    }

    private final BroadcastReceiver mScreenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                if (wantsScreenRule()) FreezeAutomation.armScreenOff(context);
                // Whatever was on screen has been left now
                if (watchesForeground()) {
                    mHandler.removeCallbacks(mPoll);
                    mPolling = false;
                    poll();
                    for (String pkg : mOnScreen) {
                        FreezeAutomation.onAppLeft(context, pkg);
                        net.typeblog.shelter.plus.Watch.onAppLeft(context, pkg);
                    }
                    mOnScreen = new HashSet<>();
                    mResumed.clear();
                    net.typeblog.shelter.plus.Watch.onScreenChanged(context, mOnScreen);
                }
                // No slow ticks in the dark unless a feature group needs them
                if (!net.typeblog.shelter.plus.Watch.ticksWhileScreenOff()) stopSlowTick();
            } else {
                // Back in use before the time was up
                FreezeAutomation.cancelScreenOff(context);
                net.typeblog.shelter.plus.Rules.fire(context, "screen_on");
                schedulePoll();
                scheduleSlowTick();
            }
        }
    };

    // The notification, and what the rules started from here say, come in Shelter's own language
    // where the user gave it one, also while no screen is open (AppLocales)
    @Override
    public android.content.res.Resources getResources() {
        return net.typeblog.shelter.util.AppLocales.resources(this, super.getResources());
    }

    // What the notification says now, so it is only replaced when that changes: Android 13 and
    // later let the user swipe it away, and it must not come back for nothing
    private String mSaid = null;

    // Title and text: the settings that need this service, by the names the user knows them by.
    // "Automatic freezing is on" was said for all of them once, also when nothing was set there
    // (GitHub issue 1). It is right when only that is on, and it stays for what must not be named
    // (FeatSafety.watcherReasons): a sentence of its own would give that away.
    private String[] notificationTexts() {
        java.util.List<Integer> reasons = net.typeblog.shelter.plus.Watch.reasons();
        if (FreezeAutomation.anyAppRule()) reasons.add(0, R.string.watch_reason_app_rules);
        boolean freezing = wantsScreenRule() || FreezeAutomation.closesAll();
        if (reasons.isEmpty()) {
            return new String[]{getString(R.string.automation_notification_title),
                    getString(R.string.automation_notification_desc)};
        }
        if (freezing) reasons.add(0, R.string.hub_automation_short);
        StringBuilder names = new StringBuilder();
        for (int title : reasons) {
            if (names.length() > 0) names.append(" · ");
            names.append(getString(title));
        }
        return new String[]{getString(R.string.watch_notification_title),
                getString(R.string.watch_notification_desc, names.toString())};
    }

    private android.app.Notification notification(String[] texts) {
        mSaid = texts[0] + "\n" + texts[1];
        return Utility.buildNotification(this, getString(R.string.app_name), texts[0], texts[1],
                R.drawable.ic_notification_white_24dp);
    }

    private void renewNotification() {
        try {
            String[] texts = notificationTexts();
            if ((texts[0] + "\n" + texts[1]).equals(mSaid)) return;
            getSystemService(android.app.NotificationManager.class).notify(NOTIFICATION_ID, notification(texts));
        } catch (RuntimeException e) {
            DebugLog.e("Automation: could not renew the notification", e);
        }
    }

    // The phone's language changed (Shelter's own: ServiceCommands.SET_APP_LOCALES)
    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        renewNotification();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sRunning = true;
        android.app.Notification notification = notification(notificationTexts());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(mScreenReceiver, filter);
        // Shelter Plus: new work apps get "strict start" before they are first opened; the feature
        // groups hear of installs, updates and removals
        net.typeblog.shelter.plus.Watch.startPackageWatch(this);
        IntentFilter packages = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addDataScheme("package");
        registerReceiver(mPackageReceiver, packages);
        DebugLog.d("Automation: watcher started");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Switched off again before this start got here, or Android started the service again by
        // itself for a setting that is gone: nothing to do, and no notification to renew
        if (!wanted()) {
            // (Not when a newer start is already on its way)
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        // Settings may have changed
        renewNotification();
        schedulePoll();
        scheduleSlowTick();
        mTriggers.sync();
        return START_STICKY;
    }

    private final android.content.BroadcastReceiver mPackageReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_PACKAGE_ADDED.equals(intent.getAction())) onAdded(context, intent);
            // The feature groups: real installs, updates and removals (not freezing)
            net.typeblog.shelter.plus.Watch.onPackageBroadcast(context, intent);
        }

        // Shelter's own handling of a new app
        private void onAdded(Context context, Intent intent) {
            if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return;
            if (intent.getData() != null) {
                String pkg = intent.getData().getSchemeSpecificPart();
                // Unfreezing an app also arrives as "added": only a fresh install counts
                boolean fresh = false;
                try {
                    fresh = System.currentTimeMillis() - context.getPackageManager()
                            .getPackageInfo(pkg, 0).firstInstallTime < 5 * 60_000L;
                } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                    // Gone again
                }
                if (fresh) {
                    android.os.Bundle ev = new android.os.Bundle();
                    ev.putString("package", pkg);
                    net.typeblog.shelter.plus.Api.workEvent("app_installed", ev);
                }
            }
            net.typeblog.shelter.plus.Watch.onPackageAdded(context);
        }
    };

    // Shake and the triggers of Plus rules (charging, headphones, Bluetooth, Wi-Fi)
    private final net.typeblog.shelter.plus.Triggers mTriggers = new net.typeblog.shelter.plus.Triggers(this);

    @Override
    public void onDestroy() {
        super.onDestroy();
        sRunning = false;
        try {
            // One renewed at the last moment would stay
            getSystemService(android.app.NotificationManager.class).cancel(NOTIFICATION_ID);
        } catch (RuntimeException e) {
            // Gone already
        }
        mHandler.removeCallbacks(mPoll);
        stopSlowTick();
        net.typeblog.shelter.plus.Watch.stopPackageWatch();
        mTriggers.stop();
        try {
            unregisterReceiver(mScreenReceiver);
            unregisterReceiver(mPackageReceiver);
        } catch (RuntimeException e) {
            // Was never registered
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
