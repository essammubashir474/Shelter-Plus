package net.typeblog.shelter.plus;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import net.typeblog.shelter.util.DebugLog;

// Dialling *#*#7435837#*#* ("SHELTER" on the keypad) in the phone app opens Shelter. The phone
// app announces such codes to the apps that listen for them; this receiver is switched off until
// the user switches the code on (Shelter Plus, Safety), and only ever on the personal side.
// Some phone makers' dialers do not announce codes; Shelter's page asks for one test call first.
public class SafetySecretCodeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent.getData() == null || !SafetyMain.DIAL_CODE.equals(intent.getData().getHost())) return;
        DebugLog.d("Safety: dial code");
        try {
            // Its notification comes in Shelter's own language (util/AppLocales)
            SafetyMain.onDialled(net.typeblog.shelter.util.AppLocales.appContext(context));
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not open Shelter from the dial code", e);
        }
    }
}
