package net.typeblog.shelter.services;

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
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startActivityAndCollapse(PendingIntent.getActivity(this, action().hashCode(), intent,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
                } else {
                    startActivityAndCollapse(intent);
                }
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
            tile.setState(SettingsManager.getInstance().getScreenshotSyncEnabled()
                    ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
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
}
