package net.typeblog.shelter.services;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import net.typeblog.shelter.ui.ActionActivity;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.SettingsManager;

// The Quick Settings tiles. Each one only starts an ActionActivity, which does the work.
public class Tiles {
    // Open a screen from a tile and close the Quick Settings panel. Android 14 and later need a
    // PendingIntent for this (the Intent variant throws for apps that target 14); before 14 only
    // the Intent variant exists. requestCode: the PendingIntent's, one per screen.
    // (Lint warns about the Intent variant whatever the version check around it says.)
    @SuppressLint("StartActivityAndCollapseDeprecated")
    @SuppressWarnings("deprecation")
    public static void startAndCollapse(TileService tile, Intent intent, int requestCode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            tile.startActivityAndCollapse(PendingIntent.getActivity(tile, requestCode, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        } else {
            tile.startActivityAndCollapse(intent);
        }
    }

    private static abstract class Base extends TileService {
        protected abstract String action();

        @Override
        public void onStartListening() {
            Tile tile = getQsTile();
            if (tile == null) return;
            tile.setState(Tile.STATE_INACTIVE);
            tile.updateTile();
        }

        @Override
        public void onClick() {
            if (needsUnlock() && isLocked()) {
                unlockAndRun(this::start);
            } else {
                start();
            }
        }

        // Whether the phone has to be unlocked before the tile does anything
        protected boolean needsUnlock() {
            return false;
        }

        private void start() {
            try {
                Intent intent = ActionActivity.intent(this, action())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startAndCollapse(this, intent, action().hashCode());
            } catch (RuntimeException e) {
                DebugLog.e("Tile " + action() + " failed", e);
            }
        }
    }

    public static class FreezeAll extends Base {
        @Override
        protected String action() {
            return ActionActivity.FREEZE_ALL;
        }
    }

    public static class FreezeAndLock extends Base {
        @Override
        protected String action() {
            return ActionActivity.FREEZE_ALL_AND_LOCK;
        }
    }

    public static class UnfreezeAll extends Base {
        @Override
        protected String action() {
            return ActionActivity.UNFREEZE_ALL;
        }
    }

    public static class ScreenshotSync extends Base {
        @Override
        protected String action() {
            return ActionActivity.SCREENSHOT_SYNC_TOGGLE;
        }

        @Override
        public void onStartListening() {
            Tile tile = getQsTile();
            if (tile == null) return;
            // Before Android 10 there is no screenshot sync to switch on
            tile.setState(!ScreenshotSyncService.isSupported() ? Tile.STATE_UNAVAILABLE
                    : SettingsManager.getInstance().getScreenshotSyncEnabled() ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            tile.updateTile();
        }
    }

    public static class Panic extends Base {
        @Override
        protected String action() {
            return ActionActivity.PANIC;
        }

        @Override
        protected boolean needsUnlock() {
            return true;
        }
    }

    // Ask the system to redraw the tiles that show a state
    public static void refresh(Context context) {
        try {
            TileService.requestListeningState(context, new ComponentName(context, ScreenshotSync.class));
        } catch (RuntimeException e) {
            // The tile has not been added; nothing to refresh
        }
    }

    // Shelter Plus: switch modes or start a focus session (feature 21)
    public static class Mode extends TileService {
        @Override
        public void onStartListening() {
            Tile tile = getQsTile();
            if (tile == null) return;
            String mode = net.typeblog.shelter.plus.PlusConditionsMain.mode();
            tile.setState(mode.isEmpty() && !net.typeblog.shelter.plus.PlusConditionsMain.focusRunning()
                    ? Tile.STATE_INACTIVE : Tile.STATE_ACTIVE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setSubtitle(mode.isEmpty() ? null : mode);
            }
            tile.updateTile();
        }

        @Override
        public void onClick() {
            try {
                Intent intent = new Intent(this, net.typeblog.shelter.ui.ModeChooserActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startAndCollapse(this, intent, 0x5e23);
            } catch (RuntimeException e) {
                DebugLog.e("Mode tile failed", e);
            }
        }
    }
}
