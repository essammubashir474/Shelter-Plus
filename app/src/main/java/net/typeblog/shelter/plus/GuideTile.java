package net.typeblog.shelter.plus;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;

// The inspection tile (idea 87): when someone asks to see an app (the anti-fraud app, an ID
// app), one tap unfreezes it in the work profile for ten minutes and opens it. Shelter's timer
// freezes it again. The app is chosen on the "Country packs" page.
public class GuideTile extends TileService {
    // The chosen app's name, kept on the personal side for the tile's subtitle
    public static final String PREF_LABEL = "guide_inspect_label";

    @Override
    public void onStartListening() {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            String label = LocalStorageManager.getInstance().getString(PREF_LABEL, "");
            tile.setSubtitle(label.isEmpty() ? null : label);
        }
        tile.updateTile();
    }

    @Override
    public void onClick() {
        // Work apps cannot be opened while the phone is locked
        if (isLocked()) {
            unlockAndRun(this::start);
        } else {
            start();
        }
    }

    private void start() {
        try {
            Intent intent = new Intent(this, net.typeblog.shelter.ui.GuideInspectActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0x5e6170, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            } else {
                startActivityAndCollapse(intent);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Inspection tile failed", e);
        }
    }
}
