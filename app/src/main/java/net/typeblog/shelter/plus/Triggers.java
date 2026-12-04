package net.typeblog.shelter.plus;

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

import net.typeblog.shelter.util.DebugLog;

// Listeners the watcher holds while Plus needs them: shaking, and the events rules wait for
public final class Triggers {
    private final Context mContext;
    private Shake mShake = null;
    private boolean mReceiving = false;
    private ConnectivityManager.NetworkCallback mWifi = null;
    // Written by the network callbacks (on a thread of ConnectivityManager) and by startWifi()
    private volatile boolean mWifiUp = false;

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
        if (rules && !mReceiving) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_POWER_CONNECTED);
            filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
            filter.addAction(AudioManager.ACTION_HEADSET_PLUG);
            filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
            filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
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
        } else if (!rules && mReceiving) {
            stopRules();
        }
    }

    // Is there a Wi-Fi connection right now? (What the callback below listens for: Wi-Fi, not a
    // VPN running over it)
    @SuppressWarnings("deprecation")
    private static boolean wifiConnected(ConnectivityManager cm) {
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
        mWifi = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                if (!mWifiUp) {
                    mWifiUp = true;
                    Rules.fire(mContext, "wifi_on");
                }
            }

            @Override
            public void onLost(Network network) {
                if (mWifiUp) {
                    mWifiUp = false;
                    Rules.fire(mContext, "wifi_off");
                }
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

    private void stopRules() {
        try {
            mContext.unregisterReceiver(mReceiver);
        } catch (RuntimeException e) {
            // Not registered
        }
        mReceiving = false;
        if (mWifi != null) {
            try {
                mContext.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(mWifi);
            } catch (RuntimeException e) {
                // Gone
            }
            mWifi = null;
        }
    }

    public void stop() {
        if (mShake != null) mShake.stop();
        mShake = null;
        if (mReceiving) stopRules();
    }
}
