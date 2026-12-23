package net.typeblog.shelter.util;

import android.os.RemoteException;

import net.typeblog.shelter.services.IShelterService;

// The way of the shell (Shizuku, adb) into the work profile. It is open while "Copy apps with
// Shizuku" is on. With that setting off, an action that needs it opens it here for itself, and the
// last one that ends closes it. An action that was cut off (Shelter was closed meanwhile) still
// owes the closing: that is made up for the next time Shelter reaches the work profile.
// Personal profile only.
public final class ShellDoor {
    // Nothing is owed. (Up to 2.1.1 nobody closed the door again, and this is missing then: so it
    // is closed once after the update.)
    private static final String PREF_CLOSED = "plus_shell_closed";

    // Actions that have not ended yet
    private static int sRunning = 0;

    private ShellDoor() {
    }

    // Before an action. toWork: it needs the shell inside the work profile. Counted also when this
    // throws, so end() belongs to every begin().
    public static synchronized void begin(IShelterService work, boolean toWork) throws RemoteException {
        sRunning++;
        if (!toWork) return;
        if (!SettingsManager.getInstance().getShizukuCloneEnabled())
            LocalStorageManager.getInstance().setBoolean(PREF_CLOSED, false);
        work.setShellAccessAllowed(true);
    }

    // After it, whatever came of it
    public static synchronized void end(IShelterService work) {
        if (sRunning > 0) sRunning--;
        close(work);
    }

    // When Shelter has reached the work profile
    public static void closeIfOwed(IShelterService work) {
        if (LocalStorageManager.getInstance().getBoolean(PREF_CLOSED)) return;
        new Thread(() -> close(work)).start();
    }

    private static synchronized void close(IShelterService work) {
        LocalStorageManager store = LocalStorageManager.getInstance();
        if (sRunning > 0 || store.getBoolean(PREF_CLOSED)) return;
        // (With the setting on it stays open, and switching the setting off closes it)
        if (!SettingsManager.getInstance().getShizukuCloneEnabled()) {
            try {
                work.setShellAccessAllowed(false);
            } catch (RemoteException | RuntimeException e) {
                DebugLog.e("Could not close the work profile to the shell again", e);
                return;
            }
        }
        store.setBoolean(PREF_CLOSED, true);
    }
}
