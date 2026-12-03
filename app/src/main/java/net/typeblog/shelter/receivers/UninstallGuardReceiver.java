package net.typeblog.shelter.receivers;

import android.app.admin.DeviceAdminReceiver;

// A device admin that asks for no rights at all. Android refuses to uninstall an app while one
// of its device admins is active, which is the only thing this is for: removing Shelter from
// the main profile by accident would leave the work profile without its manager.
public class UninstallGuardReceiver extends DeviceAdminReceiver {
}
