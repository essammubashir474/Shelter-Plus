package net.typeblog.shelter.plus;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.Utility;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

// Listeners the watcher holds while Plus needs them: shaking, and the events rules wait for
public final class Triggers {
    // Broadcast when the phone network's country changes (TelephonyManager, Android 10 and later)
    private static final String ACTION_COUNTRY = "android.telephony.action.NETWORK_COUNTRY_CHANGED";
    // Old, still sent by most phones when a SIM goes in or out
    private static final String ACTION_SIM = "android.intent.action.SIM_STATE_CHANGED";
    private static final long APP_POLL = 4000, STATE_POLL = 60_000L, PHONE_DELAY = 3000;

    private final Context mContext;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private Shake mShake = null;
    private boolean mReceiving = false;
    private ConnectivityManager.NetworkCallback mWifi = null, mNetwork = null;
    // Written by the network callbacks (on a thread of ConnectivityManager) and by startWifi()
    private volatile boolean mWifiUp = false;
    // What the current registration listens for
    private boolean mPhone = false, mApps = false, mStates = false;

    public Triggers(Context context) {
        mContext = context;
    }

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;
            switch (action) {
                case Intent.ACTION_POWER_CONNECTED:
                    Rules.fire(context, "charging_on");
                    break;
                case Intent.ACTION_POWER_DISCONNECTED:
                    Rules.fire(context, "charging_off");
                    break;
                case AudioManager.ACTION_HEADSET_PLUG:
                    // Sent once when registering, with the current state: not an event
                    if (isInitialStickyBroadcast()) return;
                    Rules.fire(context, intent.getIntExtra("state", 0) == 1 ? "headset_on" : "headset_off");
                    break;
                case BluetoothDevice.ACTION_ACL_CONNECTED:
                    Rules.fire(context, "bt_on");
                    break;
                case BluetoothDevice.ACTION_ACL_DISCONNECTED:
                    Rules.fire(context, "bt_off");
                    break;
                case Intent.ACTION_SCREEN_ON:
                    // ("screen_on" itself is fired by the watcher.) Look again at what may have
                    // changed while the screen was off, and start looking regularly again.
                    if (mPhone) phoneSoon();
                    startPolls();
                    break;
                case Intent.ACTION_SCREEN_OFF:
                    stopPolls();
                    // Whatever was on screen has been left now
                    if (mApps && ownAppPoll()) {
                        mResumed.clear();
                        Rules.onScreen(context, new HashSet<>());
                    }
                    break;
                case ACTION_COUNTRY:
                case ACTION_SIM:
                case Intent.ACTION_AIRPLANE_MODE_CHANGED:
                    if (isInitialStickyBroadcast()) return;
                    phoneSoon();
                    break;
                default:
                    break;
            }
        }
    };

    public void sync() {
        boolean shake = Shake.enabled();
        if (shake && mShake == null) {
            mShake = new Shake(mContext);
            mShake.start();
        } else if (!shake && mShake != null) {
            mShake.stop();
            mShake = null;
        }

        boolean rules = Rules.anyInWork();
        boolean phone = rules && Rules.usesPhone();
        boolean usesApps = Rules.usesApps();
        boolean apps = rules && usesApps;
        boolean states = rules && Rules.anyStateRule();
        // Nothing looks at the screen any more: what was last seen there would only get old
        if (!usesApps) Rules.forgetScreen();
        // Listen again when what is needed changed (a rule was added or removed)
        if (mReceiving && (!rules || phone != mPhone || apps != mApps || states != mStates)) stopRules();
        if (rules && !mReceiving) {
            mPhone = phone;
            mApps = apps;
            mStates = states;
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_POWER_CONNECTED);
            filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
            filter.addAction(AudioManager.ACTION_HEADSET_PLUG);
            filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
            filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
            if (phone || apps || states) {
                filter.addAction(Intent.ACTION_SCREEN_ON);
                filter.addAction(Intent.ACTION_SCREEN_OFF);
            }
            if (phone) {
                filter.addAction(ACTION_COUNTRY);
                filter.addAction(ACTION_SIM);
                filter.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    mContext.registerReceiver(mReceiver, filter, Context.RECEIVER_EXPORTED);
                } else {
                    mContext.registerReceiver(mReceiver, filter);
                }
                mReceiving = true;
            } catch (RuntimeException e) {
                DebugLog.e("Rules: could not listen for events", e);
            }
            startWifi();
            if (phone) {
                startNetwork();
                phoneSoon();
            }
        }
        // Whether the app rules need a look of their own may have changed too
        if (mReceiving && screenOn()) startPolls();
    }

    // Is there a Wi-Fi connection right now? (What the callback below listens for: Wi-Fi, not a
    // VPN running over it)
    @SuppressWarnings("deprecation")
    static boolean wifiConnected(ConnectivityManager cm) {
        if (cm == null) return false;
        try {
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                        && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
            }
        } catch (RuntimeException e) {
            DebugLog.e("Rules: could not read the Wi-Fi state", e);
        }
        return false;
    }

    private void startWifi() {
        ConnectivityManager cm = mContext.getSystemService(ConnectivityManager.class);
        if (cm == null || mWifi != null) return;
        // The state when listening starts is not an event. The callback reports a connection
        // that is already there right away; knowing it beforehand tells that report apart from a
        // real change (and a first connection after starting with Wi-Fi off does count).
        mWifiUp = wifiConnected(cm);
        // The callbacks come on a thread of ConnectivityManager: rules run on the main thread,
        // like those of every other trigger, so that two of them never run side by side
        mWifi = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                final ConnectivityManager.NetworkCallback self = this;
                mHandler.post(() -> {
                    // Not after listening stopped
                    if (mWifi != self || mWifiUp) return;
                    mWifiUp = true;
                    Rules.fire(mContext, "wifi_on");
                });
            }

            @Override
            public void onLost(Network network) {
                final ConnectivityManager.NetworkCallback self = this;
                mHandler.post(() -> {
                    if (mWifi != self || !mWifiUp) return;
                    mWifiUp = false;
                    Rules.fire(mContext, "wifi_off");
                });
            }
        };
        try {
            cm.registerNetworkCallback(new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), mWifi);
        } catch (RuntimeException e) {
            DebugLog.e("Rules: could not watch Wi-Fi", e);
            mWifi = null;
        }
    }

    // ---- the phone network: country, roaming, SIM ----

    private final Runnable mPhoneCheck = new Runnable() {
        @Override
        public void run() {
            try {
                Rules.checkPhone(mContext);
            } catch (RuntimeException e) {
                DebugLog.e("Rules: could not look at the network", e);
            }
        }
    };

    // Look at the network in a moment (several signals usually come together)
    private void phoneSoon() {
        mHandler.removeCallbacks(mPhoneCheck);
        mHandler.postDelayed(mPhoneCheck, PHONE_DELAY);
    }

    // Mobile networks come and go with the country and with roaming
    private void startNetwork() {
        ConnectivityManager cm = mContext.getSystemService(ConnectivityManager.class);
        if (cm == null || mNetwork != null) return;
        mNetwork = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                mHandler.post(Triggers.this::phoneSoon);
            }

            @Override
            public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                mHandler.post(Triggers.this::phoneSoon);
            }

            @Override
            public void onLost(Network network) {
                mHandler.post(Triggers.this::phoneSoon);
            }
        };
        try {
            cm.registerNetworkCallback(new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).build(), mNetwork);
        } catch (RuntimeException e) {
            DebugLog.e("Rules: could not watch the mobile network", e);
            mNetwork = null;
        }
    }

    // ---- regular looks while the screen is on ----

    private boolean screenOn() {
        PowerManager power = mContext.getSystemService(PowerManager.class);
        return power == null || power.isInteractive();
    }

    // The watcher itself reads which work apps are on screen while one of these features is on;
    // otherwise app rules need a look of their own
    private static boolean ownAppPoll() {
        return !FreezeAutomation.watchesClosing() && !Watch.wantsForeground();
    }

    private final Runnable mStatePoll = new Runnable() {
        @Override
        public void run() {
            if (!screenOn()) return;
            if (mPhone) mPhoneCheck.run();
            if (mStates) Rules.checkStates(mContext);
            mHandler.postDelayed(this, STATE_POLL);
        }
    };

    private final Runnable mAppPoll = new Runnable() {
        @Override
        public void run() {
            if (!screenOn()) return;
            pollApps();
            mHandler.postDelayed(this, APP_POLL);
        }
    };

    private void startPolls() {
        stopPolls();
        if (mPhone || mStates) mHandler.postDelayed(mStatePoll, STATE_POLL);
        if (mApps && ownAppPoll()) mHandler.postDelayed(mAppPoll, APP_POLL);
    }

    private void stopPolls() {
        mHandler.removeCallbacks(mStatePoll);
        mHandler.removeCallbacks(mAppPoll);
    }

    // Which work apps are on screen, from the usage log (needs usage access in the work profile)
    private final Map<String, Set<String>> mResumed = new HashMap<>();
    private long mLastQuery = 0;

    private void pollApps() {
        try {
            if (!Utility.checkUsageStatsPermission(mContext)) return;
            long now = System.currentTimeMillis();
            long from = mLastQuery == 0 ? now - 2 * 3600 * 1000L : mLastQuery;
            UsageEvents events = mContext.getSystemService(UsageStatsManager.class).queryEvents(from, now);
            mLastQuery = now;
            UsageEvents.Event event = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                String pkg = event.getPackageName();
                if (pkg == null) continue;
                String activity = event.getClassName() == null ? "" : event.getClassName();
                int type = event.getEventType();
                if (type == UsageEvents.Event.ACTIVITY_RESUMED) {
                    Set<String> set = mResumed.get(pkg);
                    if (set == null) {
                        set = new HashSet<>();
                        mResumed.put(pkg, set);
                    }
                    set.add(activity);
                } else if (type == UsageEvents.Event.ACTIVITY_PAUSED
                        || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && type == UsageEvents.Event.ACTIVITY_STOPPED)) {
                    Set<String> set = mResumed.get(pkg);
                    if (set != null) {
                        set.remove(activity);
                        if (set.isEmpty()) mResumed.remove(pkg);
                    }
                }
            }
            Rules.onScreen(mContext, new HashSet<>(mResumed.keySet()));
        } catch (RuntimeException e) {
            DebugLog.e("Rules: could not read the usage log", e);
        }
    }

    private void stopRules() {
        try {
            mContext.unregisterReceiver(mReceiver);
        } catch (RuntimeException e) {
            // Not registered
        }
        mReceiving = false;
        stopPolls();
        mHandler.removeCallbacks(mPhoneCheck);
        ConnectivityManager cm = mContext.getSystemService(ConnectivityManager.class);
        for (ConnectivityManager.NetworkCallback cb : new ConnectivityManager.NetworkCallback[]{mWifi, mNetwork}) {
            if (cb == null) continue;
            try {
                cm.unregisterNetworkCallback(cb);
            } catch (RuntimeException e) {
                // Gone
            }
        }
        mWifi = null;
        mNetwork = null;
        mResumed.clear();
        mLastQuery = 0;
    }

    public void stop() {
        if (mShake != null) mShake.stop();
        mShake = null;
        if (mReceiving) stopRules();
        // The watcher stops: nobody keeps the list of what is on screen fresh any more
        Rules.forgetScreen();
    }
}
