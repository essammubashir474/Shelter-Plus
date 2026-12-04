package net.typeblog.shelter.plus;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.telephony.TelephonyManager;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

// Work profile: what the theft triggers (wrong unlocks included), the dead-man's switch, border mode
// and the duress code's deferred lock listen for while they are switched on. These broadcasts only
// reach running apps, so the receiver lives as long as the process does (kept alive by the
// watcher, see FeatSafety.wantsWatcher) and is put back when the process starts again
// (FeatSafety.onProcessStart), by the watcher's ticks and by an alarm every three hours (which
// also runs the dead-man's switch, on a thread of its own).
final class SafetyWatch {
    private SafetyWatch() {
    }

    static final String ACTION_CHECK = "net.typeblog.shelter.plus.SAFETY.CHECK";
    private static final String USB_STATE = "android.hardware.usb.action.USB_STATE";
    private static final String SIM_STATE = "android.intent.action.SIM_STATE_CHANGED";
    private static final long CHECK_EVERY = 3 * 3600_000L;

    // What "normal" looked like when the owner last unlocked
    private static final String S_SIM = "plus_state_safety_sim";

    private static BroadcastReceiver sReceiver = null;
    // Is a computer (a USB host) connected? null until known
    private static Boolean sUsb = null;

    // Wrong unlocks reach the device admin receiver by themselves, but an unlock by fingerprint or
    // face that should start their count again only arrives here (ACTION_USER_PRESENT). The
    // duress code's deferred cold lock waits for the screen to go off.
    static boolean wanted() {
        return Plus.store().getBoolean(FeatSafety.PREF_THEFT_SIM, false)
                || Plus.store().getBoolean(FeatSafety.PREF_THEFT_AIRPLANE, false)
                || Plus.store().getBoolean(FeatSafety.PREF_THEFT_USB, false)
                || Plus.store().getInt(FeatSafety.PREF_THEFT_UNLOCKS, 0) > 0
                || FeatSafety.deadmanOn() || FeatSafety.borderActive() || FeatSafety.lockPending();
    }

    // Listen, or stop listening, to match the settings; keep the alarm in step
    static synchronized void sync(Context context) {
        final Context app = context.getApplicationContext();
        if (!Utility.isProfileOwner(app)) return;
        boolean want = wanted();
        if (want && sReceiver == null) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_USER_PRESENT);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
            filter.addAction(USB_STATE);
            filter.addAction(SIM_STATE);
            BroadcastReceiver receiver = new Receiver();
            try {
                // All of these are protected broadcasts: only the system can send them
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    app.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
                } else {
                    app.registerReceiver(receiver, filter);
                }
                sReceiver = receiver;
                DebugLog.d("Safety: listening for theft signs and unlocks");
                // Started while the owner is using the phone: that is "normal"
                if (!FeatSafety.locked(app)) learnBaseline(app);
            } catch (RuntimeException e) {
                DebugLog.e("Safety: could not listen", e);
            }
        } else if (!want && sReceiver != null) {
            try {
                app.unregisterReceiver(sReceiver);
            } catch (RuntimeException e) {
                // Not registered any more
            }
            sReceiver = null;
            sUsb = null;
        }
        schedule(app, want);
    }

    // The watcher's tick (work profile only): cheap unless the receiver is missing or extra
    static void tick(Context context) {
        if ((sReceiver != null) != wanted()) sync(context);
    }

    // When the alarm is due, as far as this process knows (0 = not set by this process)
    private static long sAlarmAt = 0;

    private static void schedule(Context context, boolean want) {
        long now = System.currentTimeMillis();
        // Keep an alarm that is due within one period. If it lies further ahead, the clock was set
        // back (the alarm keeps its old wall-clock time and would come that much later): set it anew.
        if (want && sAlarmAt > now && sAlarmAt - now <= CHECK_EVERY) return;
        android.app.PendingIntent pi = Plus.alarmIntent(context, ACTION_CHECK, null, 0x5afe);
        if (want) {
            sAlarmAt = now + CHECK_EVERY;
            Plus.setAlarm(context, sAlarmAt, pi);
        } else if (sAlarmAt != -1) {
            sAlarmAt = -1;
            Plus.cancelAlarm(context, pi);
        }
    }

    private static final class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;
            try {
                switch (action) {
                    case Intent.ACTION_USER_PRESENT:
                        FeatSafety.onUnlocked(context);
                        break;
                    case Intent.ACTION_SCREEN_OFF:
                        // Before the next unlock, make sure border mode's block is in place
                        FeatSafety.reassertBorder(context);
                        // ...and the cold lock the duress code put off, if any
                        FeatSafety.lockIfPending(context);
                        break;
                    case Intent.ACTION_SCREEN_ON:
                        // Someone picks up a locked phone: was the SIM taken out meanwhile?
                        checkStates(context);
                        break;
                    case Intent.ACTION_AIRPLANE_MODE_CHANGED:
                        if (intent.getBooleanExtra("state", false)
                                && Plus.store().getBoolean(FeatSafety.PREF_THEFT_AIRPLANE, false)) {
                            FeatSafety.onTheftSign(context, "airplane", true);
                        }
                        break;
                    case USB_STATE: {
                        boolean connected = intent.getBooleanExtra("connected", false);
                        boolean was = sUsb != null && sUsb;
                        boolean known = sUsb != null;
                        sUsb = connected;
                        // Sent once on registering with the current state: not an event
                        if (isInitialStickyBroadcast() || !known) break;
                        if (connected && !was && Plus.store().getBoolean(FeatSafety.PREF_THEFT_USB, false)) {
                            FeatSafety.onTheftSign(context, "usb", true);
                        }
                        break;
                    }
                    case SIM_STATE:
                        if (!isInitialStickyBroadcast()) checkSim(context);
                        break;
                    default:
                        break;
                }
            } catch (RuntimeException e) {
                DebugLog.e("Safety: could not handle " + action, e);
            }
        }
    }

    // ---- states ----

    // The owner unlocked: take the phone as it is now as normal
    static void learnBaseline(Context context) {
        try {
            Plus.store().setString(S_SIM, simSnapshot(context));
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not read the SIM state", e);
        }
    }

    // Called on screen-on and by the alarm
    static void checkStates(Context context) {
        if (!Plus.store().getBoolean(FeatSafety.PREF_THEFT_SIM, false)) return;
        checkSim(context);
    }

    private static void checkSim(Context context) {
        String now = simSnapshot(context);
        String before = Plus.store().getString(S_SIM, null);
        if (before == null || !FeatSafety.locked(context)) {
            // The owner changed it, or nothing known yet
            Plus.store().setString(S_SIM, now);
            return;
        }
        if (Plus.store().getBoolean(FeatSafety.PREF_THEFT_SIM, false) && simTaken(before, now)) {
            DebugLog.d("Safety: SIM changed while locked (" + before + " -> " + now + ")");
            FeatSafety.onTheftSign(context, "sim", true);
        }
    }

    // "state of slot 1,state of slot 2,...;network of the SIM" (no permission needed)
    @SuppressWarnings("deprecation")
    static String simSnapshot(Context context) {
        TelephonyManager tm = context.getSystemService(TelephonyManager.class);
        if (tm == null) return "";
        int slots = 1;
        try {
            slots = Math.max(1, Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? tm.getActiveModemCount() : tm.getPhoneCount());
        } catch (RuntimeException e) {
            // One slot
        }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < slots && i < 4; i++) {
            int state;
            try {
                state = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? tm.getSimState(i)
                        : (i == 0 ? tm.getSimState() : TelephonyManager.SIM_STATE_UNKNOWN);
            } catch (RuntimeException e) {
                state = TelephonyManager.SIM_STATE_UNKNOWN;
            }
            if (i > 0) b.append(',');
            b.append(state);
        }
        String operator = "";
        try {
            operator = tm.getSimOperator();
        } catch (RuntimeException e) {
            // Unknown
        }
        return b.append(';').append(operator == null ? "" : operator).toString();
    }

    // A SIM that was there is gone, or a SIM of another network is in its place. Passing states
    // (not ready, PIN needed, unknown) do not count.
    static boolean simTaken(String before, String now) {
        String[] b = before.split(";", -1), n = now.split(";", -1);
        String[] bs = b[0].split(","), ns = n[0].split(",");
        boolean allReady = true;
        for (int i = 0; i < bs.length && i < ns.length; i++) {
            int was = parse(bs[i]), is = parse(ns[i]);
            if (was == TelephonyManager.SIM_STATE_READY && is == TelephonyManager.SIM_STATE_ABSENT) return true;
            if (is != TelephonyManager.SIM_STATE_READY && was == TelephonyManager.SIM_STATE_READY) allReady = false;
        }
        String opBefore = b.length > 1 ? b[1] : "", opNow = n.length > 1 ? n[1] : "";
        return allReady && !opBefore.isEmpty() && !opNow.isEmpty() && !opBefore.equals(opNow);
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return TelephonyManager.SIM_STATE_UNKNOWN;
        }
    }
}
