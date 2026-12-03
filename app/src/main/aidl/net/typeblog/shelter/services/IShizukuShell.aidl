// IShizukuShell.aidl
package net.typeblog.shelter.services;

// Implemented by ShizukuShellService, which Shizuku runs for us with shell (ADB) identity
interface IShizukuShell {
    // Reserved transaction id used by Shizuku to tear the service down
    void destroy() = 16777114;

    // Runs "pm install-existing" for the given package and user.
    // Returns the exit code on the first line followed by the command output.
    String installExisting(String packageName, int userId) = 1;
}
