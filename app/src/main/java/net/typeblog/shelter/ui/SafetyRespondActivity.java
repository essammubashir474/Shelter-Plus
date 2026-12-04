package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;

import net.typeblog.shelter.plus.FeatSafety;
import net.typeblog.shelter.plus.SafetyRoute;
import net.typeblog.shelter.util.AuthenticationUtility;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

// Work profile: carries out the duress code's or a panic app's response, sent by the personal side
// (plus/SafetyRoute). Declared "show when locked" with no display: Android starts it without asking
// for the work profile's own PIN first, so nothing appears on the screen. Only requests signed by
// Shelter of the personal side are obeyed, like DummyActivity's.
public class SafetyRespondActivity extends Activity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = getIntent();
        boolean trusted = false;
        try {
            // A key must have been agreed on before: never take a new one through this door
            trusted = Utility.isProfileOwner(this) && AuthenticationUtility.hasKey()
                    && AuthenticationUtility.checkIntent(intent);
        } catch (RuntimeException e) {
            DebugLog.e("Safety: could not check a response request", e);
        }
        if (trusted) {
            final String response = intent.getStringExtra(SafetyRoute.EXTRA_RESPONSE);
            final String reason = intent.getStringExtra(SafetyRoute.EXTRA_REASON);
            final Context app = getApplicationContext();
            // Freezing apps takes a moment: not on the main thread
            new Thread(() -> FeatSafety.respond(app, response, reason), "SafetyRespond").start();
        } else {
            DebugLog.d("Safety: refused a response request without a valid signature");
        }
        // A window-less activity must finish before it would be shown
        finish();
    }
}
