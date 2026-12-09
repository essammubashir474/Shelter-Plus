// IShizukuShell.aidl
package net.typeblog.shelter.services;

// Implemented by ShizukuShellService, which Shizuku runs for us with shell (ADB) identity
interface IShizukuShell {
    // Reserved transaction id used by Shizuku to tear the service down
    void destroy() = 16777114;

    // Runs "pm install-existing" for the given package and user.
    // Returns the exit code on the first line followed by the command output.
    String installExisting(String packageName, int userId) = 1;

    // Installs an app from its APK file(s) for the given user: one file, or the base and its
    // splits. The files are read from the descriptors; nothing has to be readable by the shell.
    String installApks(int userId, in ParcelFileDescriptor[] apks, in long[] sizes) = 2;

    // Runs "pm enable" / "pm disable-user" for an app of the given user
    String setAppEnabled(String packageName, int userId, boolean enabled) = 3;

    // Runs "ime enable" and "ime set" so that the keyboard is switched on and selected for the user
    String enableKeyboard(String imeId, int userId) = 4;

    // Gives Shelter itself (no other app) one of the special accesses a user would otherwise
    // have to switch on in Settings: "usage", "all_files", "overlay" or "write_settings"
    // (Modify system settings). Runs "appops set".
    String grantOwnAccess(String access, int userId) = 5;

    // Shelter Plus. Each runs one fixed command with checked arguments.
    // Turns a profile off (quiet = true) or on, like the system's "Work apps" switch
    String setQuietMode(int userId, boolean quiet) = 6;

    // "appops set --user <user> <package> <op> <mode>" for one app; op and mode from a short list
    // (WRITE_SETTINGS only for Shelter itself)
    String setAppOp(String packageName, int userId, String op, String mode) = 7;

    // "pm suspend" / "pm unsuspend" for apps of the given user (personal apps cannot be paused
    // by the profile owner)
    String setPackagesSuspended(in String[] packages, int userId, boolean suspended) = 8;

    // New methods go at the end, with the next number, so older callers keep working.

    // "am force-stop --user <user> <package>": stops one app of the given user. Never Shelter
    // itself, Shizuku, or the system.
    String forceStop(String packageName, int userId) = 9;

    // "am set-standby-bucket --user <user> <package> <bucket>"; bucket is one of active,
    // working_set, frequent, rare, restricted (Android 11+). Shelter itself only active or working_set.
    String setStandbyBucket(String packageName, int userId, String bucket) = 10;

    // "cmd deviceidle whitelist +<package>" (on) or "-<package>" (off): the battery
    // optimisation exemption. Android keeps this list for all users together.
    String setPowerAllowlisted(String packageName, boolean on) = 11;

    // "pm grant" (on) or "pm revoke" (off) of android.permission.INTERACT_ACROSS_USERS for
    // the Samsung Keyboard port (com.samsung.android.honeyboard) of the given user, so that its
    // clipboard lists of the two profiles can follow each other. The package and the permission
    // are fixed: nothing else can be granted through here.
    String setKeyboardClipSync(int userId, boolean on) = 12;
}
