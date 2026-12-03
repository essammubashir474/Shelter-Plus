package net.typeblog.shelter.services;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.IBinder;

import androidx.annotation.Nullable;

import net.typeblog.shelter.ui.MainActivity;
import net.typeblog.shelter.util.Utility;

// KillerService is a dirty fix to the fact that
// Activities cannot receive any event about their
// removal from recent tasks.
// Since we need to kill the process inside work profile
// when the app is closed by any means, we have to ensure
// its being killed in every possible circumstance.
public class KillerService extends Service {
    private IShelterService mServiceMain = null;
    private IShelterService mServiceWork = null;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || intent.getBundleExtra("extra") == null) {
            // Redelivered after our process was killed: the binders are gone with it
            stopSelf();
            return START_NOT_STICKY;
        }
        Bundle extras = intent.getBundleExtra("extra");
        mServiceMain = IShelterService.Stub.asInterface(extras.getBinder("main"));
        mServiceWork = IShelterService.Stub.asInterface(extras.getBinder("work"));
        return START_REDELIVER_INTENT;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        // Sitting behind the system's installer UI during a clone is not a reason to tear down
        if (level >= TRIM_MEMORY_BACKGROUND && !MainActivity.isOperationInProgress()) {
            killEverything();
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        killEverything();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        killEverything();
    }

    private void killEverything() {
        Utility.killShelterServices(mServiceMain, mServiceWork);
        // Kill this service itself
        stopSelf();
    }
}
