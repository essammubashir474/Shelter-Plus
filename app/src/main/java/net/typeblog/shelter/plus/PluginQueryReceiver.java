package net.typeblog.shelter.plus;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

// Answers automation apps that ask whether a Shelter condition holds right now
public class PluginQueryReceiver extends BroadcastReceiver {
    static final int SATISFIED = 16, UNSATISFIED = 17, UNKNOWN = 18;

    @Override
    public void onReceive(Context context, Intent intent) {
        Bundle b = intent.getBundleExtra("com.twofortyfouram.locale.intent.extra.BUNDLE");
        if (b == null) {
            setResultCode(UNKNOWN);
            return;
        }
        boolean yes;
        if ("focus".equals(b.getString("condition"))) {
            yes = PlusConditionsMain.focusRunning();
        } else {
            yes = PlusConditionsMain.mode().equalsIgnoreCase(b.getString("mode", ""));
        }
        setResultCode(yes ? SATISFIED : UNSATISFIED);
    }
}
