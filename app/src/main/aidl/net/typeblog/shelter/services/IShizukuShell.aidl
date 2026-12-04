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
    // have to switch on in Settings: "usage", "all_files" or "overlay". Runs "appops set".
    String grantOwnAccess(String access, int userId) = 5;

    // Shelter Plus. Each runs one fixed command with checked arguments.
    // Turns a profile off (quiet = true) or on, like the system's "Work apps" switch
    String setQuietMode(int userId, boolean quiet) = 6;

    // "appops set --user <user> <package> <op> <mode>" for one app; op and mode from a short list
    String setAppOp(String packageName, int userId, String op, String mode) = 7;

    // "pm suspend" / "pm unsuspend" for apps of the given user (personal apps cannot be paused
    // by the profile owner)
    String setPackagesSuspended(in String[] packages, int userId, boolean suspended) = 8;
}
