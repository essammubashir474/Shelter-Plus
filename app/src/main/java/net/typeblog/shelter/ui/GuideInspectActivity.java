package net.typeblog.shelter.ui;

import android.app.Activity;
import android.os.Bundle;
import android.widget.Toast;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatGuide;
import net.typeblog.shelter.util.AppLock;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

// Opened by the inspection tile (plus/GuideTile): asks for Shelter's app lock if it guards work
// apps, then has the work profile unfreeze the chosen app for ten minutes and open it. No screen.
public class GuideInspectActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Recreated (the manifest keeps this rare): the first one's prompt or request is gone with
        // it, so do not stay on top as an invisible screen that swallows every touch
        if (savedInstanceState != null) {
            finish();
            return;
        }
        if (Utility.isProfileOwner(this) || !LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_HAS_SETUP)) {
            Toast.makeText(this, R.string.work_profile_not_found, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        // Waking a work app is behind the same check as opening one
        if (AppLock.isLaunchLocked() && !AppLock.recentlyUnlocked()) {
            AppLock.authenticate(this, getString(R.string.app_lock_launch_title), this::run, this::finish);
        } else {
            run();
        }
    }

    private void run() {
        if (!FeatGuide.runInWork(this, FeatGuide.INSPECT, new Bundle())) {
            Toast.makeText(this, R.string.work_profile_unreachable, Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
