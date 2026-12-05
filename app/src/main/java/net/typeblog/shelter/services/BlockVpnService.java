package net.typeblog.shelter.services;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import net.typeblog.shelter.R;
import net.typeblog.shelter.receivers.ShelterDeviceAdminReceiver;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

// Cuts apps of the work profile off from the network.
// Android offers no switch for that, but it routes the traffic of chosen apps into whatever app
// is the profile's VPN. This service is a VPN that leads nowhere: what is sent into it is never
// forwarded. It occupies the work profile's one VPN slot, so it cannot be combined with a real
// VPN inside the profile.
public class BlockVpnService extends VpnService {
    public static final String PREF_MODE = "net_block_mode";
    public static final String PREF_LIST = "net_block_list";
    public static final int MODE_OFF = 0;
    public static final int MODE_LIST = 1;   // only the apps on the list
    public static final int MODE_ALL = 2;    // every app of the profile

    private ParcelFileDescriptor mTunnel = null;
    private static BlockVpnService sRunning = null;

    // What Shelter's own VPN does right now: UP_FILTER (the ad and tracker filter, every work app
    // but Shelter is in it), UP_BLOCK (apps are cut off), or "" (no tunnel). Shelter leaves
    // itself out of its own VPN, so its own network never shows this VPN: ask here instead.
    public static final String UP_FILTER = "filter";
    public static final String UP_BLOCK = "block";
    private static volatile String sUp = "";

    // Work profile: UP_FILTER, UP_BLOCK or ""
    public static String ownVpn() {
        return sUp;
    }

    void rebuild() {
        // apply() may run on a binder thread, for a call from Shelter in the main profile (the
        // Modes page switching a kids mode on or off). Android then checks the VPN's apps in the
        // caller's user, which this profile may not look into, and the tunnel was not rebuilt.
        // Our own identity is the right one here.
        long token = android.os.Binder.clearCallingIdentity();
        try {
            if (!establish()) stopSelf();
        } finally {
            android.os.Binder.restoreCallingIdentity(token);
        }
    }

    // Bring the VPN in line with the stored settings. Work profile only.
    // Returns an error message or null.
    public static String apply(Context context) {
        if (!Utility.isProfileOwner(context)) return "Only available inside the work profile";
        LocalStorageManager storage = LocalStorageManager.getInstance();
        int mode = storage.getInt(PREF_MODE, MODE_OFF);
        DevicePolicyManager dpm = context.getSystemService(DevicePolicyManager.class);
        ComponentName admin = new ComponentName(context.getApplicationContext(), ShelterDeviceAdminReceiver.class);
        String current = null;
        try {
            current = dpm.getAlwaysOnVpnPackage(admin);
        } catch (RuntimeException e) {
            // Unknown
        }

        try {
            // Apps cut off for the moment by Shelter Plus ("internet only while open")
            boolean dynamic = !net.typeblog.shelter.plus.Watch.currentlyBlocked().isEmpty()
                    || storage.getBoolean(net.typeblog.shelter.plus.DnsFilter.PREF_ON, false);
            if (!dynamic && (mode == MODE_OFF || (mode == MODE_LIST && storage.getStringList(PREF_LIST).length == 0))) {
                context.stopService(new Intent(context, BlockVpnService.class));
                if (context.getPackageName().equals(current)) {
                    dpm.setAlwaysOnVpnPackage(admin, null, false);
                }
                return null;
            }

            if (current != null && !context.getPackageName().equals(current)) {
                return "The work profile already uses " + current + " as its always-on VPN. "
                        + "Switch that off first: a profile can only have one VPN.";
            }
            // As the profile's always-on VPN we are started by the system, restarted after a
            // reboot, and need no consent dialog. No lockdown: apps outside the block list must
            // keep their normal connection.
            dpm.setAlwaysOnVpnPackage(admin, context.getPackageName(), false);
            Intent intent = new Intent(context, BlockVpnService.class);
            // Already running: build the tunnel again with the current list
            if (sRunning != null) {
                sRunning.rebuild();
                return null;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            return null;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            DebugLog.e("Could not change the network block", e);
            return e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
        }
    }

    // The notification and the name of the VPN come in Shelter's own language where the user
    // gave it one, also while no screen is open (AppLocales)
    @Override
    public android.content.res.Resources getResources() {
        return net.typeblog.shelter.util.AppLocales.resources(this, super.getResources());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        android.app.Notification notification = Utility.buildNotification(this,
                getString(R.string.app_name),
                getString(R.string.net_block_notification_title),
                getString(R.string.net_block_notification_desc),
                R.drawable.ic_notification_white_24dp);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(0xe49c4, notification,
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED);
            } else {
                startForeground(0xe49c4, notification);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Network block: could not go to the foreground", e);
        }

        sRunning = this;
        if (!establish()) stopSelf();
        return START_STICKY;
    }

    private synchronized boolean establish() {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        int mode = storage.getInt(PREF_MODE, MODE_OFF);
        java.util.Set<String> listSet = new java.util.HashSet<>();
        if (mode == MODE_LIST) listSet.addAll(java.util.Arrays.asList(storage.getStringList(PREF_LIST)));
        listSet.addAll(net.typeblog.shelter.plus.Watch.currentlyBlocked());
        // Only apps that are installed here count
        for (java.util.Iterator<String> it = listSet.iterator(); it.hasNext(); ) {
            try {
                getPackageManager().getPackageUid(it.next(), 0);
            } catch (PackageManager.NameNotFoundException e) {
                it.remove();
            }
        }
        String[] list = listSet.toArray(new String[0]);
        boolean dns = storage.getBoolean(net.typeblog.shelter.plus.DnsFilter.PREF_ON, false);
        boolean soft = storage.getBoolean(net.typeblog.shelter.plus.DnsFilter.PREF_SOFT_CUTOFF, false);
        // In a kids mode the filter (with SafeSearch and the adult lists) must never pause, or
        // cutting off one app would let every other app look up any site. Cut-off apps then get
        // the weaker block of refused lookups instead. (Modes rebuilds this when a kids mode
        // starts or ends.)
        if (dns && !soft) {
            try {
                soft = net.typeblog.shelter.plus.Modes.kidsOn();
            } catch (RuntimeException e) {
                // The user's own choice then
                DebugLog.e("Network block: could not tell whether a kids mode is on", e);
            }
        }
        if (mode == MODE_OFF && list.length > 0) mode = MODE_LIST;
        if ((mode == MODE_OFF && !dns) || !Utility.isProfileOwner(this)) {
            closeTunnel();
            return false;
        }
        boolean cutOff = mode == MODE_ALL || list.length > 0;

        // Shelter Plus: the ad and tracker filter. Only DNS lookups enter the tunnel. While apps
        // are cut off from the internet, a real block needs the whole tunnel, so the filter
        // pauses - unless the user chose to block those apps by refusing their lookups instead.
        if (dns && mode != MODE_ALL && (!cutOff || soft)) {
            if (mFilter != null && mTunnel != null) {
                // Already filtering: only the apps without lookups changed
                mFilter.setBlockedPackages(listSet);
                DebugLog.d("Network block: filter keeps running, " + listSet.size() + " apps without any lookups");
                return true;
            }
            try {
                Builder builder = new Builder()
                        .setSession(getString(R.string.net_block_session))
                        .addAddress(net.typeblog.shelter.plus.DnsFilter.TUN_IP, 32)
                        .addDnsServer(net.typeblog.shelter.plus.DnsFilter.DNS_IP)
                        .addRoute(net.typeblog.shelter.plus.DnsFilter.DNS_IP, 32);
                try {
                    builder.addDisallowedApplication(getPackageName());
                } catch (PackageManager.NameNotFoundException e) {
                    // Cannot happen for our own package
                }
                notMetered(builder);
                ParcelFileDescriptor fresh = builder.establish();
                if (fresh == null) return false;
                // The new tunnel is up: only now let go of the old one, so there is no gap
                closeTunnel();
                mTunnel = fresh;
                mFilter = new net.typeblog.shelter.plus.DnsFilter(this, mTunnel, listSet);
                mFilter.start();
                sUp = UP_FILTER;
                DebugLog.d("Network block: ad and tracker filter active, " + listSet.size() + " apps without any lookups");
                return true;
            } catch (RuntimeException e) {
                DebugLog.e("Network block: the filter could not be set up", e);
                return false;
            }
        }
        if (dns) DebugLog.d("Network block: filter paused while apps are cut off");

        try {
            Builder builder = new Builder()
                    .setSession(getString(R.string.net_block_session))
                    // Private addresses that are never routed anywhere
                    .addAddress("10.111.222.1", 32)
                    .addAddress("fd00:5e17:e2::1", 128)
                    .addRoute("0.0.0.0", 0)
                    .addRoute("::", 0);
            int count = 0;
            if (mode == MODE_ALL) {
                // Everything except Shelter itself, which has no use for the network anyway
                try {
                    builder.addDisallowedApplication(getPackageName());
                } catch (PackageManager.NameNotFoundException e) {
                    // Cannot happen for our own package
                }
                count = -1;
            } else {
                for (String pkg : list) {
                    try {
                        builder.addAllowedApplication(pkg);
                        count++;
                    } catch (PackageManager.NameNotFoundException e) {
                        // No longer installed
                    }
                }
                if (count == 0) return false;
            }
            notMetered(builder);
            ParcelFileDescriptor fresh = builder.establish();
            if (fresh == null) {
                DebugLog.d("Network block: the system did not let Shelter become the VPN");
                return false;
            }
            closeTunnel();
            mTunnel = fresh;
            sUp = UP_BLOCK;
            // Nothing ever reads from the tunnel: what the blocked apps send simply goes nowhere
            DebugLog.d("Network block: active for " + (count < 0 ? "the whole profile" : count + " apps"));
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Network block: could not be set up", e);
            return false;
        }
    }

    private net.typeblog.shelter.plus.DnsFilter mFilter = null;

    // Android 10 and later count a VPN as metered unless its app says otherwise. Every work app's
    // network is this VPN while the filter runs, so on normal Wi-Fi the whole profile would look
    // metered, and "Wi-Fi only" apps would be cut off there too. Not metered here means: as
    // metered as the real network underneath (the system's default network, as no underlying
    // network is named).
    private static void notMetered(Builder builder) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        try {
            builder.setMetered(false);
        } catch (RuntimeException e) {
            DebugLog.e("Network block: could not mark the VPN as not metered", e);
        }
    }

    private void closeTunnel() {
        sUp = "";
        if (mFilter != null) {
            mFilter.stop();
            mFilter = null;
        }
        if (mTunnel != null) {
            try {
                mTunnel.close();
            } catch (Exception e) {
                // Already closed
            }
            mTunnel = null;
        }
    }

    @Override
    public void onRevoke() {
        // Another VPN took over, or the user disconnected us in the system settings
        DebugLog.d("Network block: revoked by the system");
        closeTunnel();
        stopSelf();
        super.onRevoke();
    }

    @Override
    public void onDestroy() {
        if (sRunning == this) sRunning = null;
        closeTunnel();
        super.onDestroy();
    }
}
