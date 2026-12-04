package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;

import net.typeblog.shelter.services.IScreenshotLink;
import net.typeblog.shelter.services.ScreenshotSinkService;
import net.typeblog.shelter.services.ScreenshotSyncService;
import net.typeblog.shelter.util.AuthenticationUtility;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.IUriOpener;
import net.typeblog.shelter.util.ScreenshotSaver;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.Utility;


// The main profile's end of the screenshot sync (see ScreenshotSyncService).
// It is an activity only because an activity is the one thing that can be started across the
// profile boundary. It has no window (Theme.NoDisplay): it stores the picture and is gone.
public class ScreenshotReceiverActivity extends Activity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            handle(getIntent());
        } catch (Exception e) {
            DebugLog.e("Screenshot sync: could not store the picture", e);
        } finally {
            // Theme.NoDisplay requires this before onResume()
            finish();
        }
    }

    private void handle(Intent intent) throws Exception {
        if (!ScreenshotSyncService.ACTION_SYNC_SCREENSHOT.equals(intent.getAction())) return;
        // Only the main profile receives
        if (Utility.isProfileOwner(this)) return;
        // Only our own instance in the work profile may send, and only while the feature is on
        if (!AuthenticationUtility.checkIntent(intent)) {
            DebugLog.d("Screenshot sync: rejected a request without a valid signature");
            return;
        }
        if (!SettingsManager.getInstance().getScreenshotSyncEnabled() || !ScreenshotSyncService.isSupported()) {
            return;
        }

        Bundle extra = intent.getBundleExtra("extra");
        if (extra == null) return;

        // From now on the work profile can reach us directly, without this activity (and
        // without the message the system shows every time it is started across profiles)
        if (extra.getBinder("link") != null) {
            try {
                IScreenshotLink.Stub.asInterface(extra.getBinder("link"))
                        .register(ScreenshotSinkService.getSink(this));
                ScreenshotSinkService.setWorkLink(getApplicationContext(), extra.getBinder("link"));
                ScreenshotSinkService.startIfEnabled(this);
            } catch (Exception e) {
                DebugLog.e("Screenshot sync: could not set up the direct link", e);
            }
        }

        if (extra.getBinder("opener") == null) return;
        IUriOpener opener = IUriOpener.Stub.asInterface(extra.getBinder("opener"));
        ScreenshotSaver.save(getApplicationContext(), opener,
                intent.getStringExtra("name"), intent.getStringExtra("mime"));
    }
}
