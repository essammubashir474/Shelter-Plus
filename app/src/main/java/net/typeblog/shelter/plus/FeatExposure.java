package net.typeblog.shelter.plus;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ChangedPackages;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.view.accessibility.AccessibilityManager;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import androidx.annotation.RequiresApi;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.AppLock;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.ProfilePolicies;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.Utility;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// Feature group: Who can see into the profile (ideas 20-30 of list 3).
// Commands of this group are named "plus.<name>" (work profile) or "main.<name>" (personal side).
//
// Work profile: the scam shield, the keyboard guard, the accessibility lock, the AI and
// streaming shield, password managers, the local network switch, work contacts (in the car, and
// the personal apps that may still see them), disguised notifications, and the work half of the
// exposure and leak checks.
// Personal side: the other half of those checks, the spyware and remote-access alert (a job that
// wakes up when accessibility, notification access or the keyboards change, and every half hour),
// the public stalkerware list, the safety plan's own steps and the contacts search switch.
public final class FeatExposure extends FeatureGroup {

    // ---- commands, work profile ----
    public static final String EXPOSURE = "plus.exposure";
    public static final String SCAM_SHIELD = "plus.scamShield";
    public static final String BANKING_APPS = "plus.bankingApps";
    public static final String FREEZE_BANKING = "plus.freezeBanking";
    public static final String KEYBOARDS = "plus.keyboards";
    public static final String KEYBOARD_GUARD = "plus.keyboardGuard";
    public static final String A11Y_LOCK = "plus.accessibilityLock";
    public static final String AI_SHIELD = "plus.aiShield";
    public static final String PASSWORDS = "plus.passwords";
    public static final String PASSWORD_POLICY = "plus.passwordPolicy";
    public static final String LOCAL_NETWORK = "plus.localNetwork";
    public static final String BT_CONTACTS = "plus.bluetoothContacts";
    public static final String CALENDAR_HIDE = "plus.calendarHide";
    public static final String CONTACTS_APPS = "plus.contactsApps";
    public static final String DISGUISE = "plus.disguise";

    // ---- commands, personal side ----
    public static final String M_EXPOSURE = "main.exposure";
    public static final String M_WATCH = "main.exposureWatch";
    public static final String M_CHECK = "main.exposureCheckNow";
    public static final String M_EVENTS = "main.exposureEvents";
    public static final String M_STALKERWARE = "main.stalkerwareCheck";
    public static final String M_LEAKS = "main.leakCheck";
    public static final String M_PLAN = "main.safetyPlan";
    public static final String M_PLAN_STEP = "main.safetyStep";
    public static final String M_CONTACTS_SEARCH = "main.workContactsSearch";

    // ---- what is kept, work profile ----
    static final String PREF_SCAM = "exposure_scam_on";
    static final String PREF_SCAM_SET_SCREENS = "exposure_scam_set_screens";   // the shield blocked screenshots
    static final String PREF_SCAM_SET_UNKNOWN = "exposure_scam_set_unknown";   // ...and installs from outside a store
    static final String PREF_SCAM_SET_A11Y = "exposure_scam_set_a11y";         // ...and locked accessibility
    static final String PREF_SCAM_CP_BEFORE = "exposure_scam_cp_before";       // content protection before (-1: untouched)
    static final String PREF_BANKING = "exposure_banking";
    static final String PREF_LOCALNET = "exposure_local_network";
    static final String PREF_LOCALNET_DENIED = "exposure_local_network_denied"; // apps this switch refused
    static final String PREF_LOCALNET_SEQ = "exposure_local_network_seq";      // Android's change counter...
    static final String PREF_LOCALNET_BOOT = "exposure_local_network_seq_boot"; // ...and the boot it counts in
    // Android 14+: personal apps that may still search work contacts / show work names on calls
    // while Shelter's switch blocks the others
    static final String PREF_CONTACTS_APPS = "exposure_contacts_apps";
    static final String PREF_CALLERID_APPS = "exposure_callerid_apps";
    static final String PREF_DISGUISE = "exposure_disguise";                   // work apps whose notifications are disguised

    // ---- what is kept, personal side ----
    static final String PREF_WATCH = "exposure_watch";
    static final String PREF_WATCH_BY_SHIELD = "exposure_watch_by_shield"; // only the scam shield wants the alert
    static final String PREF_EVENTS = "exposure_events";           // events may name what was found
    static final String PREF_SEEN = "exposure_seen";               // "kind:package" already known
    static final String PREF_LAST_CHECK = "exposure_last_check";
    static final String PREF_PKG_SEQ = "exposure_pkg_seq";          // "boot count:sequence" of the last app scan
    static final String PREF_STALKER_TIME = "exposure_stalker_time";
    static final String PREF_STALKER_SIZE = "exposure_stalker_size";
    static final String PREF_STALKER_FOUND = "exposure_stalker_found"; // "package|list name|how"
    static final String PREF_PLAN = "exposure_plan_done";

    // The safety plan's steps that only the user can tick off
    public static final List<String> PLAN_STEPS = Collections.unmodifiableList(Arrays.asList(
            "accounts", "cloud", "location", "support", "hide"));

    // Android 17 (API 37): finding and talking to devices on the home network is a permission
    static final String LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK";
    static final int ANDROID_17 = 37;
    static final int ANDROID_16 = 36;

    // Remote-access and screen-sharing apps that let another person see or control this phone
    // (the ones the support desks of scammers ask for). The app's own name is shown when it is installed.
    static final String[][] REMOTE_APPS = {
            {"com.anydesk.anydeskandroid", "AnyDesk"},
            {"com.teamviewer.quicksupport.market", "TeamViewer QuickSupport"},
            {"com.teamviewer.host.market", "TeamViewer Host"},
            {"com.carriez.flutter_hbb", "RustDesk"},
            {"com.sand.airdroid", "AirDroid"},
            {"com.zoho.assist.agent", "Zoho Assist"},
    };

    // The public stalkerware list of the Echap association (packages and signing certificates)
    static final String STALKERWARE_URL =
            "https://raw.githubusercontent.com/AssoEchap/stalkerware-indicators/master/ioc.yaml";
    private static final String STALKERWARE_FILE = "exposure_stalkerware.tsv";

    // The personal side's watcher (see Job below)
    static final int JOB_TRIGGER = 0x5e1a01;
    static final int JOB_PERIODIC = 0x5e1a02;
    private static final String CHANNEL = "plus_alerts";
    private static final int ID_ALERT = 0x5e2000;   // + a hash of what the alert is about

    // Disguised notifications (work profile): Shelter's neutral copies. Each copy's tag is
    // DISGUISE_TAG + the original's key, so every original has its own copy.
    private static final String CH_DISGUISE = "exposure_disguise";
    private static final String CH_DISGUISE_QUIET = "exposure_disguise_quiet";
    private static final String DISGUISE_TAG = "exposure_disguise:";
    private static final int ID_DISGUISE = 0x5e3000;
    private static final String EXTRA_DISGUISED = "net.typeblog.shelter.exposure.from";   // "package|group"
    // Android drops new notifications of an app that already shows 50: leave room for Shelter's own
    private static final int DISGUISE_ROOM = 40;
    // Notification.FLAG_AUTOGROUP_SUMMARY (hidden in the SDK, the same value since Android 7)
    private static final int FLAG_AUTOGROUP_SUMMARY = 0x400;

    // ------------------------------------------------------------------------------------------
    // The group's place in Shelter's core
    // ------------------------------------------------------------------------------------------

    @Override
    public Bundle handleWork(Context context, String method, Bundle args) {
        switch (method) {
            case EXPOSURE:
                return workReport(context);
            case SCAM_SHIELD:
                return scamShield(context, args);
            case BANKING_APPS:
                return bankingApps(args);
            case FREEZE_BANKING:
                return freezeBanking(context);
            case KEYBOARDS:
                return keyboards(context);
            case KEYBOARD_GUARD:
                return keyboardGuard(context, args);
            case A11Y_LOCK:
                return accessibilityLock(context, args);
            case AI_SHIELD:
                return aiShield(context, args);
            case PASSWORDS:
                return passwords(context);
            case PASSWORD_POLICY:
                return passwordPolicy(context, args);
            case LOCAL_NETWORK:
                return localNetwork(context, args);
            case BT_CONTACTS:
                return bluetoothContacts(context, args);
            case CALENDAR_HIDE:
                return calendarHide(context);
            case CONTACTS_APPS:
                return contactsApps(context, args);
            case DISGUISE:
                return disguise(context, args);
            default:
                return null;
        }
    }

    @Override
    public Bundle handleMain(Context context, String method, Bundle args) {
        switch (method) {
            case M_EXPOSURE:
                return personalReport(context, fromUi(args));
            case M_WATCH:
                return watch(context, args);
            case M_CHECK:
                return checkCommand(context, args);
            case M_EVENTS:
                return events(args);
            case M_STALKERWARE:
                return stalkerwareCommand(context);
            case M_LEAKS:
                return personalLeaks(context);
            case M_PLAN:
                return plan(context);
            case M_PLAN_STEP:
                return planStep(args);
            case M_CONTACTS_SEARCH:
                return contactsSearch(args);
            default:
                return null;
        }
    }

    // Access for automation apps (Api.access). Decided from the command and its arguments only,
    // as both profiles must come to the same answer. Reads and calls that only add protection are
    // normal; anything that can take a protection away, let more apps see work data, or name what
    // the alert found is "delete/expose". Anything unexpected counts as the dangerous case.
    @Override
    public boolean isDangerous(String method, Bundle args) {
        switch (method) {
            case SCAM_SHIELD:
            case LOCAL_NETWORK:
            case M_WATCH:
                // Switching on only adds protection (the shield's "keep" list only matters for an
                // accessibility lock it sets where there was none)
                return !Boolean.TRUE.equals(args.get("on"));
            case KEYBOARD_GUARD:
            case A11Y_LOCK:
                // On with what is allowed now is stricter; a list of packages may let new ones in
                return !Boolean.TRUE.equals(args.get("on")) || hasItems(args, "packages");
            case AI_SHIELD:
                // true blocks; false hands the choice back to Android
                for (String key : AI_KEYS) {
                    if (args.containsKey(key) && !Boolean.TRUE.equals(args.get(key))) return true;
                }
                return false;
            case PASSWORD_POLICY:
                // Only "autofill=false" is plain protection; a passkey mode may widen the list
                if (args.containsKey("mode")) return true;
                return args.containsKey("autofill") && !Boolean.FALSE.equals(args.get("autofill"));
            case BT_CONTACTS:
            case M_CONTACTS_SEARCH:
            case M_EVENTS:
                // on=true lets work contacts out, or lets events name the alert's finds
                return !Boolean.FALSE.equals(args.get("on"));
            case BANKING_APPS:
            case DISGUISE:
                // Reading is fine; a new list can leave apps out (no freeze in a scam call, the
                // full text of their notifications on the screen again)
                return args.containsKey("packages");
            case CONTACTS_APPS:
                // Each app on these lists may see work contacts; emptying them is fine
                return hasItems(args, "searchPackages") || hasItems(args, "callerIdPackages");
            default:
                return false;
        }
    }

    // Does an argument name at least one package? (Anything that is not clearly empty counts.)
    private static boolean hasItems(Bundle args, String key) {
        if (!args.containsKey(key)) return false;
        Object v = args.get(key);
        if (v == null) return false;
        if (v instanceof String) return !((String) v).trim().isEmpty();
        if (v instanceof String[]) {
            for (String s : (String[]) v) if (s != null && !s.trim().isEmpty()) return true;
            return false;
        }
        if (v instanceof Collection) return !((Collection<?>) v).isEmpty();
        return true;
    }

    // Shelter's own pages say fromUi (other apps cannot: Api.argsFrom removes it)
    private static boolean fromUi(Bundle args) {
        return args != null && args.getBoolean("fromUi", false);
    }

    // No slowCommands(): main.stalkerwareCheck and main.exposureCheckNow already answer other apps
    // at once and report through an event. That is on purpose: an answer is a broadcast too, and
    // the event leaves the names of finds out (forEvent). No textArgs(): the text arguments here
    // are package names and step names, which never look like a number or true / false.

    // Work profile: the local network switch has to hear about apps as they are installed
    // (onPackageAdded only arrives while the watcher runs)
    @Override
    public boolean wantsWatcher() {
        return Build.VERSION.SDK_INT >= ANDROID_17 && Plus.store().getBoolean(PREF_LOCALNET, false);
    }

    @Override
    public void watcherReasons(java.util.Set<Integer> titles) {
        // The title the row shows (ExposurePage)
        if (wantsWatcher()) titles.add(R.string.exposure_ln_switch_short);
    }

    // Work profile: a new or updated app. An update can add the local network permission, so
    // both count. Safe to run twice.
    @Override
    public void onPackageAdded(Context context, String pkg, boolean replacing) {
        if (!wantsWatcher()) return;
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                // Only the apps the first pass looks at too (Plus.userApps): not the system's own
                // apps and not Play services or WebView, which other apps need to reach nearby devices
                for (ApplicationInfo info : Plus.userApps(app)) {
                    if (info.packageName.equals(pkg)) {
                        denyLocalNetwork(app, pkg);
                        break;
                    }
                }
            } catch (RuntimeException e) {
                DebugLog.e("Exposure: local network switch could not look at " + pkg, e);
            }
        }).start();
    }

    private static long sLastLocalNetLook = 0;

    // Work profile: installs are reported as they happen (onPackageAdded). Apps installed while
    // the watcher was not running are caught up here: when the process starts, and about every
    // half hour after that (only what changed since the last look is read).
    @Override
    public void onTick(Context context, long now) {
        if (!wantsWatcher() || now - sLastLocalNetLook < 30 * 60_000L) return;
        catchUpLocalNetworkAside(context);
    }

    private static void catchUpLocalNetworkAside(Context context) {
        sLastLocalNetLook = System.currentTimeMillis();
        final Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                catchUpLocalNetwork(app);
            } catch (RuntimeException e) {
                DebugLog.e("Exposure: local network switch could not catch up", e);
            }
        }).start();
    }

    @Override
    public void onProcessStart(Context context) {
        if (!Utility.isProfileOwner(context)) return;
        if (wantsWatcher()) catchUpLocalNetworkAside(context);
    }

    @Override
    public void onReschedule(Context context) {
        if (Utility.isProfileOwner(context)) {
            // After a reboot the change counter starts again from zero: the catch-up then looks
            // at every app once
            if (wantsWatcher()) catchUpLocalNetworkAside(context);
        } else if (Plus.store().getBoolean(PREF_WATCH, false)) {
            scheduleJobs(context);
        }
    }

    // Work profile: Shelter's core has just written its own all-or-nothing contacts and caller-ID
    // values. Put the per-app exceptions back.
    @Override
    public void onPoliciesEnforced(Context context) {
        applyContactsPolicies(context);
    }

    @Override
    public boolean onNotificationPosted(Context context, StatusBarNotification sbn,
                                        NotificationListenerService service) {
        return disguiseIfChosen(context, sbn, service);
    }

    @Override
    public void onNotificationRemoved(Context context, StatusBarNotification sbn,
                                      NotificationListenerService service) {
        sDisguised.remove(sbn.getKey());
    }

    // ------------------------------------------------------------------------------------------
    // Small helpers
    // ------------------------------------------------------------------------------------------

    // A switch argument: true/false, also as text, 1/0, yes/no or on/off. Null if missing.
    static Boolean bool(Bundle args, String key) {
        if (args == null || !args.containsKey(key)) return null;
        Object v = args.get(key);
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Integer && ((Integer) v == 0 || (Integer) v == 1)) return (Integer) v == 1;
        if (v instanceof String) {
            String t = ((String) v).trim().toLowerCase(Locale.ROOT);
            if (t.equals("true") || t.equals("1") || t.equals("yes") || t.equals("on")) return true;
            if (t.equals("false") || t.equals("0") || t.equals("no") || t.equals("off")) return false;
        }
        return null;
    }

    private static Bundle missing(String key) {
        return PlusCommands.error("Missing argument: " + key + " (true or false)");
    }

    // A list of packages: a text list, a comma-separated text or nothing
    static List<String> strings(Bundle args, String key) {
        List<String> out = new ArrayList<>();
        if (args == null || !args.containsKey(key)) return out;
        Object v = args.get(key);
        if (v instanceof String[]) {
            for (String s : (String[]) v) if (s != null && !s.trim().isEmpty()) out.add(s.trim());
        } else if (v instanceof String) {
            for (String s : ((String) v).split("[,\\s]+")) if (!s.isEmpty()) out.add(s);
        } else if (v instanceof ArrayList) {
            for (Object o : (ArrayList<?>) v) if (o != null) out.add(String.valueOf(o).trim());
        }
        return out;
    }

    private static String[] array(Collection<String> values) {
        return values == null ? new String[0] : values.toArray(new String[0]);
    }

    private static boolean isSystem(ApplicationInfo info) {
        return (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
    }

    private static boolean hasInternet(Context context, String pkg) {
        return context.getPackageManager().checkPermission(android.Manifest.permission.INTERNET, pkg)
                == PackageManager.PERMISSION_GRANTED;
    }

    // Names for a sentence the user reads, as a list in the user's language
    private static String labels(Context context, Collection<String> packages) {
        List<String> names = new ArrayList<>();
        for (String p : packages) names.add(Plus.label(context, p));
        return net.typeblog.shelter.ui.ShortText.join(context, names);
    }

    private static String needs(Context context, int android) {
        return context.getString(R.string.exposure_needs_android, String.valueOf(android));
    }

    // ------------------------------------------------------------------------------------------
    // Work profile: what can see in, and what is switched on (one report for the page)
    // ------------------------------------------------------------------------------------------

    private static Bundle workReport(Context context) {
        Bundle r = PlusCommands.ok();
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        r.putInt("sdk", Build.VERSION.SDK_INT);

        try {
            r.putBoolean("screenCaptureBlocked", dpm.getScreenCaptureDisabled(admin));
        } catch (RuntimeException e) {
            r.putBoolean("screenCaptureBlocked", ProfilePolicies.get(ProfilePolicies.BLOCK_SCREENSHOTS));
        }
        // Personal apps with notification access: all of them, or only the ones listed
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                List<String> listeners = dpm.getPermittedCrossProfileNotificationListeners(admin);
                r.putBoolean("listenersAll", listeners == null);
                r.putStringArray("listenersAllowed", array(listeners));
            } catch (RuntimeException e) {
                r.putBoolean("listenersAll", true);
            }
        } else {
            r.putBoolean("listenersAll", true);
        }
        try {
            r.putStringArray("widgets", array(dpm.getCrossProfileWidgetProviders(admin)));
        } catch (RuntimeException e) {
            r.putStringArray("widgets", new String[0]);
        }
        // Work calendar in personal apps: null means every app
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                Set<String> cal = dpm.getCrossProfileCalendarPackages(admin);
                r.putString("calendar", cal == null ? "all" : cal.isEmpty() ? "none" : "some");
                r.putStringArray("calendarPackages", array(cal));
            } catch (RuntimeException e) {
                r.putString("calendar", "none");
            }
        } else {
            r.putString("calendar", "none");
        }
        contactsState(context, r);
        disguiseState(context, r);
        try {
            r.putBoolean("bluetoothContactsBlocked", dpm.getBluetoothContactSharingDisabled(admin));
        } catch (RuntimeException e) {
            r.putBoolean("bluetoothContactsBlocked", true);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                r.putStringArray("connectedApps", array(dpm.getCrossProfilePackages(admin)));
            } catch (RuntimeException e) {
                r.putStringArray("connectedApps", new String[0]);
            }
        }

        workKeyboard(context, r);
        try {
            List<String> a11y = dpm.getPermittedAccessibilityServices(admin);
            r.putBoolean("accessibilityLock", a11y != null);
            r.putStringArray("accessibilityAllowed", array(a11y));
        } catch (RuntimeException e) {
            r.putBoolean("accessibilityLock", false);
        }
        aiState(context, r);
        passwordState(context, r);

        // Scam shield
        r.putBoolean("scamShield", Plus.store().getBoolean(PREF_SCAM, false));
        r.putStringArray("bankingApps", array(Plus.getSet(PREF_BANKING)));
        r.putBoolean("unknownSourcesBlocked", ProfilePolicies.get(ProfilePolicies.BLOCK_UNKNOWN_SOURCES));
        r.putInt("contentProtection", contentProtection(dpm, admin));

        // Local network (Android 17)
        r.putBoolean("localNetworkAvailable", Build.VERSION.SDK_INT >= ANDROID_17);
        r.putBoolean("localNetwork", Plus.store().getBoolean(PREF_LOCALNET, false));
        r.putInt("localNetworkDenied", Plus.getSet(PREF_LOCALNET_DENIED).size());

        // Leak check and safety plan, work half
        r.putBoolean("lockscreenHidden", ProfilePolicies.get(ProfilePolicies.HIDE_LOCKSCREEN_NOTIFICATIONS));
        r.putBoolean("listenersBlocked", ProfilePolicies.get(ProfilePolicies.BLOCK_NOTIFICATION_LISTENERS));
        r.putBoolean("relay", Plus.store().getBoolean(WorkNotificationService.PREF_RELAY, false));
        r.putBoolean("backup", ProfilePolicies.get(ProfilePolicies.BACKUP_SERVICE));
        r.putBoolean("clipboardBlocked", ProfilePolicies.get(ProfilePolicies.BLOCK_CLIPBOARD_OUT));
        // The work apps that show in the app drawer: the apps of the profile that have an icon
        // there and are not frozen. Plus.userApps(), not addedApps(): the work profile's own Play
        // Store has an icon too, and this row must not say "fine" while it shows (as for an
        // emergency, FeatSafety.protectedApps). So this number can be above the Plus tab's. The
        // leak check's "Freeze all" freezes exactly this list (ExposurePage), so its row clears.
        // An updated part of the system without an icon (Private Compute Services) shows nowhere
        // and must never be frozen by that button, so it is not in it. The keyboard in use is in
        // neither: freezing it would leave every work app without a keyboard, so it could never be
        // cleared.
        String keyboard = r.getString("keyboard", "");
        Set<String> withIcon = new HashSet<>();
        try {
            for (ResolveInfo ri : context.getPackageManager().queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                withIcon.add(ri.activityInfo.packageName);
            }
        } catch (RuntimeException e) {
            // No icon known: nothing is counted, so nothing can be frozen by mistake
            DebugLog.e("Exposure: could not list the apps with an icon", e);
        }
        List<String> visible = new ArrayList<>();
        for (ApplicationInfo info : Plus.userApps(context)) {
            if (info.packageName.equals(keyboard) || !withIcon.contains(info.packageName)) continue;
            if (!Plus.isFrozen(context, info.packageName)) visible.add(info.packageName);
        }
        r.putInt("visibleApps", visible.size());
        r.putStringArray("visiblePackages", array(visible));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                r.putBoolean("unifiedLock", dpm.isUsingUnifiedPassword(admin));
            } catch (RuntimeException e) {
                // Unknown
            }
        }
        return r;
    }

    // all, none or some, from an Android 14 package policy (null: the older on/off value decides)
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static String policyState(android.app.admin.PackagePolicy p, boolean blockedWithout) {
        if (p == null) return blockedWithout ? "none" : "all";
        boolean empty = p.getPackageNames().isEmpty();
        if (p.getPolicyType() == android.app.admin.PackagePolicy.PACKAGE_POLICY_BLOCKLIST) {
            return empty ? "all" : "some";
        }
        return empty && p.getPolicyType() == android.app.admin.PackagePolicy.PACKAGE_POLICY_ALLOWLIST
                ? "none" : "some";
    }

    // Who may search the work contacts from personal apps: all, none or some
    @SuppressWarnings("deprecation")
    private static String contactsSearchState(DevicePolicyManager dpm, ComponentName admin) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                return policyState(dpm.getManagedProfileContactsAccessPolicy(),
                        SettingsManager.getInstance().getBlockContactsSearchingEnabled());
            }
            return dpm.getCrossProfileContactsSearchDisabled(admin) ? "none" : "all";
        } catch (RuntimeException e) {
            return "all";
        }
    }

    // Which personal apps get work names on incoming calls: all, none or some
    private static String callerIdState(DevicePolicyManager dpm) {
        boolean blocked = ProfilePolicies.get(ProfilePolicies.BLOCK_CALLER_ID);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return blocked ? "none" : "all";
        try {
            return policyState(dpm.getManagedProfileCallerIdAccessPolicy(), blocked);
        } catch (RuntimeException e) {
            return blocked ? "none" : "all";
        }
    }

    // ------------------------------------------------------------------------------------------
    // Scam shield: screen sharing sees black, no installs from outside a store, an alarm on the
    // personal side when a remote-access app appears (main.exposureWatch), and optionally no new
    // accessibility services anywhere on the phone
    // ------------------------------------------------------------------------------------------

    private static Bundle scamShield(Context context, Bundle args) {
        Boolean on = bool(args, "on");
        if (on == null) return missing("on");
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        List<String> problems = new ArrayList<>();
        if (on) {
            Boolean unknown = bool(args, "unknownSources");
            Boolean a11y = bool(args, "accessibility");
            Boolean protection = bool(args, "contentProtection");
            if (!ProfilePolicies.get(ProfilePolicies.BLOCK_SCREENSHOTS)) {
                String err = ProfilePolicies.set(context, ProfilePolicies.BLOCK_SCREENSHOTS, true);
                if (err != null) return PlusCommands.error(err);
                Plus.store().setBoolean(PREF_SCAM_SET_SCREENS, true);
            }
            if ((unknown == null || unknown) && !ProfilePolicies.get(ProfilePolicies.BLOCK_UNKNOWN_SOURCES)) {
                String err = ProfilePolicies.set(context, ProfilePolicies.BLOCK_UNKNOWN_SOURCES, true);
                if (err != null) problems.add(err);
                else Plus.store().setBoolean(PREF_SCAM_SET_UNKNOWN, true);
            }
            if (a11y != null && a11y && permittedA11y(dpm, admin) == null) {
                Bundle lock = new Bundle();
                lock.putBoolean("on", true);
                lock.putStringArray("packages", array(strings(args, "keep")));
                Bundle r = accessibilityLock(context, lock);
                if (r.getBoolean("ok")) Plus.store().setBoolean(PREF_SCAM_SET_A11Y, true);
                else problems.add(r.getString("error", ""));
            }
            // Android 15's scan for deceptive apps is off in a work profile until its owner allows it
            if ((protection == null || protection) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
                    && Plus.store().getInt(PREF_SCAM_CP_BEFORE, -1) < 0) {
                try {
                    int before = dpm.getContentProtectionPolicy(admin);
                    if (before != DevicePolicyManager.CONTENT_PROTECTION_ENABLED) {
                        dpm.setContentProtectionPolicy(admin, DevicePolicyManager.CONTENT_PROTECTION_ENABLED);
                        Plus.store().setInt(PREF_SCAM_CP_BEFORE, before);
                    }
                } catch (RuntimeException e) {
                    // Not on this phone (the feature is switched off by its maker); the rest works
                    DebugLog.d("Exposure: content protection not available: " + e);
                }
            }
            Plus.store().setBoolean(PREF_SCAM, true);
        } else {
            // Undo only what the shield itself switched on
            if (Plus.store().getBoolean(PREF_SCAM_SET_SCREENS, false)) {
                String err = ProfilePolicies.set(context, ProfilePolicies.BLOCK_SCREENSHOTS, false);
                if (err != null) problems.add(err);
                Plus.store().setBoolean(PREF_SCAM_SET_SCREENS, false);
            }
            if (Plus.store().getBoolean(PREF_SCAM_SET_UNKNOWN, false)) {
                String err = ProfilePolicies.set(context, ProfilePolicies.BLOCK_UNKNOWN_SOURCES, false);
                if (err != null) problems.add(err);
                Plus.store().setBoolean(PREF_SCAM_SET_UNKNOWN, false);
            }
            if (Plus.store().getBoolean(PREF_SCAM_SET_A11Y, false)) {
                try {
                    dpm.setPermittedAccessibilityServices(admin, null);
                } catch (RuntimeException e) {
                    problems.add(e.toString());
                }
                Plus.store().setBoolean(PREF_SCAM_SET_A11Y, false);
            }
            int before = Plus.store().getInt(PREF_SCAM_CP_BEFORE, -1);
            if (before >= 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                try {
                    dpm.setContentProtectionPolicy(admin, before);
                } catch (RuntimeException e) {
                    DebugLog.d("Exposure: content protection could not be reset: " + e);
                }
            }
            Plus.store().setInt(PREF_SCAM_CP_BEFORE, -1);
            Plus.store().setBoolean(PREF_SCAM, false);
        }
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", on);
        r.putBoolean("screenCaptureBlocked", ProfilePolicies.get(ProfilePolicies.BLOCK_SCREENSHOTS));
        r.putBoolean("unknownSourcesBlocked", ProfilePolicies.get(ProfilePolicies.BLOCK_UNKNOWN_SOURCES));
        r.putBoolean("accessibilityLock", permittedA11y(dpm, admin) != null);
        r.putInt("contentProtection", contentProtection(dpm, admin));
        r.putStringArray("problems", array(problems));
        return r;
    }

    // -1 when the phone does not know it
    private static int contentProtection(DevicePolicyManager dpm, ComponentName admin) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return -1;
        try {
            return dpm.getContentProtectionPolicy(admin);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private static Bundle bankingApps(Bundle args) {
        if (args.containsKey("packages")) Plus.putSet(PREF_BANKING, new HashSet<>(strings(args, "packages")));
        Bundle r = PlusCommands.ok();
        r.putStringArray("packages", array(Plus.getSet(PREF_BANKING)));
        return r;
    }

    private static Bundle freezeBanking(Context context) {
        Set<String> banking = Plus.getSet(PREF_BANKING);
        if (banking.isEmpty()) return PlusCommands.error(context.getString(R.string.exposure_banking_none));
        List<String> changed = Plus.setFrozen(context, banking, true);
        Bundle r = PlusCommands.ok();
        r.putInt("count", changed.size());
        r.putStringArray("packages", array(changed));
        return r;
    }

    // ------------------------------------------------------------------------------------------
    // Keyboard guard: only the keyboards you allow work inside the profile (Android's own system
    // keyboards always do; Android does not let anyone block those)
    // ------------------------------------------------------------------------------------------

    private static void workKeyboard(Context context, Bundle r) {
        String id = null;
        try {
            id = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        } catch (RuntimeException e) {
            // Unknown
        }
        ComponentName c = id == null ? null : ComponentName.unflattenFromString(id);
        if (c == null) {
            r.putString("keyboard", "");
            return;
        }
        String pkg = c.getPackageName();
        r.putString("keyboard", pkg);
        r.putString("keyboardLabel", Plus.label(context, pkg));
        r.putBoolean("keyboardInternet", hasInternet(context, pkg));
        try {
            r.putBoolean("keyboardSystem", isSystem(context.getPackageManager().getApplicationInfo(pkg, 0)));
        } catch (PackageManager.NameNotFoundException e) {
            r.putBoolean("keyboardSystem", false);
        }
        try {
            r.putBoolean("keyboardGuard", Plus.dpm(context).getPermittedInputMethods(Plus.admin(context)) != null);
        } catch (RuntimeException e) {
            r.putBoolean("keyboardGuard", false);
        }
    }

    // The keyboards of the work profile, one row per app
    private static Bundle keyboards(Context context) {
        InputMethodManager imm = context.getSystemService(InputMethodManager.class);
        PackageManager pm = context.getPackageManager();
        Set<String> enabled = new HashSet<>();
        Map<String, String> labels = new java.util.TreeMap<>();
        Map<String, Boolean> system = new HashMap<>();
        try {
            for (InputMethodInfo info : imm.getEnabledInputMethodList()) enabled.add(info.getPackageName());
            for (InputMethodInfo info : imm.getInputMethodList()) {
                String pkg = info.getPackageName();
                if (labels.containsKey(pkg)) continue;
                labels.put(pkg, Plus.label(context, pkg));
                system.put(pkg, isSystem(info.getServiceInfo().applicationInfo));
            }
        } catch (RuntimeException e) {
            return PlusCommands.error(e.toString());
        }
        List<String> pkgs = new ArrayList<>(labels.keySet());
        pkgs.sort((a, b) -> labels.get(a).compareToIgnoreCase(labels.get(b)));
        String[] names = new String[pkgs.size()];
        boolean[] sys = new boolean[pkgs.size()], on = new boolean[pkgs.size()], net = new boolean[pkgs.size()];
        for (int i = 0; i < pkgs.size(); i++) {
            String p = pkgs.get(i);
            names[i] = labels.get(p);
            sys[i] = Boolean.TRUE.equals(system.get(p));
            on[i] = enabled.contains(p);
            net[i] = hasInternet(context, p);
        }
        Bundle r = PlusCommands.ok();
        r.putStringArray("packages", array(pkgs));
        r.putStringArray("labels", names);
        r.putBooleanArray("system", sys);
        r.putBooleanArray("enabled", on);
        r.putBooleanArray("internet", net);
        List<String> permitted = null;
        try {
            permitted = Plus.dpm(context).getPermittedInputMethods(Plus.admin(context));
        } catch (RuntimeException e) {
            // As if there was no guard
        }
        r.putBoolean("guard", permitted != null);
        r.putStringArray("allowed", array(permitted));
        workKeyboard(context, r);
        return r;
    }

    // Enabled keyboards that are not part of the system
    private static List<String> enabledUserKeyboards(Context context) {
        List<String> out = new ArrayList<>();
        try {
            for (InputMethodInfo info : context.getSystemService(InputMethodManager.class).getEnabledInputMethodList()) {
                if (!isSystem(info.getServiceInfo().applicationInfo) && !out.contains(info.getPackageName())) {
                    out.add(info.getPackageName());
                }
            }
        } catch (RuntimeException e) {
            // None known
        }
        return out;
    }

    private static Bundle keyboardGuard(Context context, Bundle args) {
        Boolean on = bool(args, "on");
        if (on == null) return missing("on");
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        try {
            if (!on) {
                dpm.setPermittedInputMethods(admin, null);
                return keyboards(context);
            }
            // Without a list: exactly the keyboards that are on now
            List<String> allowed = args.containsKey("packages") ? strings(args, "packages") : enabledUserKeyboards(context);
            if (!dpm.setPermittedInputMethods(admin, allowed)) {
                List<String> mustStay = enabledUserKeyboards(context);
                mustStay.removeAll(allowed);
                Bundle e = PlusCommands.error(context.getString(R.string.exposure_kb_guard_failed, labels(context, mustStay)));
                e.putStringArray("mustAllow", array(mustStay));
                return e;
            }
        } catch (RuntimeException e) {
            DebugLog.e("Exposure: keyboard guard failed", e);
            return PlusCommands.error(e.toString());
        }
        return keyboards(context);
    }

    // ------------------------------------------------------------------------------------------
    // Accessibility lock. Set by the owner of a work profile, Android applies it to the personal
    // side too: no new accessibility service (screen readers and controllers, the favourite door
    // of spyware and banking trojans) can be switched on anywhere, except the system's own.
    // ------------------------------------------------------------------------------------------

    private static List<String> permittedA11y(DevicePolicyManager dpm, ComponentName admin) {
        try {
            return dpm.getPermittedAccessibilityServices(admin);
        } catch (RuntimeException e) {
            return null;
        }
    }

    // The accessibility services that are on. In a work profile Android answers for the
    // personal side, which is where they run.
    private static Set<String> enabledA11y(Context context) {
        Set<String> out = new LinkedHashSet<>();
        try {
            AccessibilityManager am = context.getSystemService(AccessibilityManager.class);
            for (AccessibilityServiceInfo info : am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
                if (info.getResolveInfo() != null && info.getResolveInfo().serviceInfo != null) {
                    out.add(info.getResolveInfo().serviceInfo.packageName);
                }
            }
        } catch (RuntimeException e) {
            // None known
        }
        for (ComponentName c : components(context, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, ":")) {
            out.add(c.getPackageName());
        }
        return out;
    }

    private static Bundle accessibilityLock(Context context, Bundle args) {
        Boolean on = bool(args, "on");
        if (on == null) return missing("on");
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        try {
            if (!on) {
                dpm.setPermittedAccessibilityServices(admin, null);
                Plus.store().setBoolean(PREF_SCAM_SET_A11Y, false);
            } else {
                // Everything that is on now stays allowed (Android refuses the list otherwise),
                // plus whatever the caller names
                Set<String> allowed = enabledA11y(context);
                allowed.addAll(strings(args, "packages"));
                if (!dpm.setPermittedAccessibilityServices(admin, new ArrayList<>(allowed))) {
                    return PlusCommands.error(context.getString(R.string.exposure_a11y_lock_failed));
                }
            }
        } catch (RuntimeException e) {
            DebugLog.e("Exposure: accessibility lock failed", e);
            return PlusCommands.error(e.toString());
        }
        Bundle r = PlusCommands.ok();
        List<String> now = permittedA11y(dpm, admin);
        r.putBoolean("on", now != null);
        r.putStringArray("allowed", array(now));
        return r;
    }

    // ------------------------------------------------------------------------------------------
    // AI and screen-streaming shield
    // ------------------------------------------------------------------------------------------

    private static boolean restricted(Context context, String restriction) {
        try {
            Bundle b = Plus.dpm(context).getUserRestrictions(Plus.admin(context));
            return b != null && b.getBoolean(restriction, false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Is each part available on this Android version, and is it on? (true = blocked)
    private static void aiState(Context context, Bundle r) {
        DevicePolicyManager dpm = Plus.dpm(context);
        int sdk = Build.VERSION.SDK_INT;
        r.putBoolean("assistContentAvailable", sdk >= Build.VERSION_CODES.VANILLA_ICE_CREAM);
        r.putBoolean("assistContentBlocked", sdk >= Build.VERSION_CODES.VANILLA_ICE_CREAM
                && restricted(context, UserManager.DISALLOW_ASSIST_CONTENT));
        r.putBoolean("contentCaptureAvailable", sdk >= Build.VERSION_CODES.Q);
        r.putBoolean("contentCaptureBlocked", sdk >= Build.VERSION_CODES.Q
                && restricted(context, UserManager.DISALLOW_CONTENT_CAPTURE));
        r.putBoolean("contentSuggestionsAvailable", sdk >= Build.VERSION_CODES.Q);
        r.putBoolean("contentSuggestionsBlocked", sdk >= Build.VERSION_CODES.Q
                && restricted(context, UserManager.DISALLOW_CONTENT_SUGGESTIONS));
        boolean streaming = sdk >= Build.VERSION_CODES.S;
        r.putBoolean("notificationStreamingAvailable", streaming);
        r.putBoolean("appStreamingAvailable", streaming);
        if (streaming) {
            try {
                r.putBoolean("notificationStreamingBlocked",
                        dpm.getNearbyNotificationStreamingPolicy() == DevicePolicyManager.NEARBY_STREAMING_DISABLED);
                r.putBoolean("appStreamingBlocked",
                        dpm.getNearbyAppStreamingPolicy() == DevicePolicyManager.NEARBY_STREAMING_DISABLED);
            } catch (RuntimeException e) {
                r.putBoolean("notificationStreamingAvailable", false);
                r.putBoolean("appStreamingAvailable", false);
            }
        }
        int functions = appFunctionsPolicy(dpm);
        r.putBoolean("appFunctionsAvailable", functions >= 0);
        r.putBoolean("appFunctionsBlocked", functions > 0);
    }

    // Android 16's app functions (apps offering actions to AI agents), through reflection because
    // Shelter is built against Android 15. -1: not on this phone.
    private static int appFunctionsPolicy(DevicePolicyManager dpm) {
        if (Build.VERSION.SDK_INT < ANDROID_16) return -1;
        try {
            Object v = DevicePolicyManager.class.getMethod("getAppFunctionsPolicy").invoke(dpm);
            return v instanceof Integer ? (Integer) v : -1;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
    }

    private static String setAppFunctions(DevicePolicyManager dpm, boolean block) {
        if (Build.VERSION.SDK_INT < ANDROID_16) return "unavailable";
        try {
            // Personal-side agents may not call work apps; work apps can still use them inside
            int value = DevicePolicyManager.class.getField(block ? "APP_FUNCTIONS_DISABLED_CROSS_PROFILE"
                    : "APP_FUNCTIONS_NOT_CONTROLLED_BY_POLICY").getInt(null);
            DevicePolicyManager.class.getMethod("setAppFunctionsPolicy", int.class).invoke(dpm, value);
            return null;
        } catch (java.lang.reflect.InvocationTargetException e) {
            return String.valueOf(e.getCause());
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "unavailable";
        }
    }

    private static final String[] AI_KEYS = {"assistContent", "contentCapture", "contentSuggestions",
            "notificationStreaming", "appStreaming", "appFunctions"};

    private static Bundle aiShield(Context context, Bundle args) {
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        boolean any = false;
        List<String> unavailable = new ArrayList<>(), failed = new ArrayList<>();
        for (String key : AI_KEYS) {
            Boolean block = bool(args, key);
            if (block == null) continue;
            any = true;
            String err = null;
            try {
                switch (key) {
                    case "assistContent":
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                            restrict(dpm, admin, UserManager.DISALLOW_ASSIST_CONTENT, block);
                        } else {
                            err = "unavailable";
                        }
                        break;
                    case "contentCapture":
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            restrict(dpm, admin, UserManager.DISALLOW_CONTENT_CAPTURE, block);
                        } else {
                            err = "unavailable";
                        }
                        break;
                    case "contentSuggestions":
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            restrict(dpm, admin, UserManager.DISALLOW_CONTENT_SUGGESTIONS, block);
                        } else {
                            err = "unavailable";
                        }
                        break;
                    // Off puts back Android's own default for a work profile: streaming only to a
                    // device signed in to the same work account. "Not controlled by policy" would
                    // allow every linked device, more than before the switch was used.
                    case "notificationStreaming":
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            dpm.setNearbyNotificationStreamingPolicy(block ? DevicePolicyManager.NEARBY_STREAMING_DISABLED
                                    : DevicePolicyManager.NEARBY_STREAMING_SAME_MANAGED_ACCOUNT_ONLY);
                        } else {
                            err = "unavailable";
                        }
                        break;
                    case "appStreaming":
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            dpm.setNearbyAppStreamingPolicy(block ? DevicePolicyManager.NEARBY_STREAMING_DISABLED
                                    : DevicePolicyManager.NEARBY_STREAMING_SAME_MANAGED_ACCOUNT_ONLY);
                        } else {
                            err = "unavailable";
                        }
                        break;
                    case "appFunctions":
                        err = setAppFunctions(dpm, block);
                        break;
                    default:
                        break;
                }
            } catch (RuntimeException e) {
                DebugLog.e("Exposure: " + key + " could not be changed", e);
                err = e.toString();
            }
            if ("unavailable".equals(err)) unavailable.add(key);
            else if (err != null) failed.add(key + ": " + err);
        }
        if (!any) return PlusCommands.error("Missing argument: one of " + String.join(", ", AI_KEYS) + " (true = block)");
        Bundle r = failed.isEmpty() ? PlusCommands.ok() : PlusCommands.error(String.join("; ", failed));
        r.putStringArray("unavailable", array(unavailable));
        aiState(context, r);
        return r;
    }

    private static void restrict(DevicePolicyManager dpm, ComponentName admin, String restriction, boolean on) {
        if (on) dpm.addUserRestriction(admin, restriction);
        else dpm.clearUserRestriction(admin, restriction);
    }

    // ------------------------------------------------------------------------------------------
    // Password managers and passkeys inside the profile
    // ------------------------------------------------------------------------------------------

    private static final String AUTOFILL_SERVICE = "android.service.autofill.AutofillService";
    private static final String CREDENTIAL_SERVICE = "android.service.credentials.CredentialProviderService";

    private static void services(Context context, String action, Bundle r, String prefix) {
        PackageManager pm = context.getPackageManager();
        Map<String, String> found = new java.util.TreeMap<>();
        Map<String, Boolean> sys = new HashMap<>();
        try {
            for (ResolveInfo info : pm.queryIntentServices(new Intent(action), 0)) {
                if (info.serviceInfo == null) continue;
                String pkg = info.serviceInfo.packageName;
                found.put(pkg, Plus.label(context, pkg));
                sys.put(pkg, isSystem(info.serviceInfo.applicationInfo));
            }
        } catch (RuntimeException e) {
            // None known
        }
        String[] labels = new String[found.size()];
        boolean[] system = new boolean[found.size()];
        int i = 0;
        for (Map.Entry<String, String> e : found.entrySet()) {
            labels[i] = e.getValue();
            system[i++] = Boolean.TRUE.equals(sys.get(e.getKey()));
        }
        r.putStringArray(prefix + "Packages", array(found.keySet()));
        r.putStringArray(prefix + "Labels", labels);
        r.putBooleanArray(prefix + "System", system);
    }

    private static void passwordState(Context context, Bundle r) {
        r.putBoolean("autofillAvailable", Build.VERSION.SDK_INT >= Build.VERSION_CODES.O);
        r.putBoolean("autofillBlocked", Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && restricted(context, UserManager.DISALLOW_AUTOFILL));
        boolean passkeys = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
        r.putBoolean("passkeysAvailable", passkeys);
        String mode = "any";
        List<String> listed = new ArrayList<>();
        if (passkeys) {
            try {
                android.app.admin.PackagePolicy p = Plus.dpm(context).getCredentialManagerPolicy();
                if (p != null) {
                    listed.addAll(p.getPackageNames());
                    mode = p.getPolicyType() == android.app.admin.PackagePolicy.PACKAGE_POLICY_BLOCKLIST ? "block" : "only";
                }
            } catch (RuntimeException e) {
                // As if there was no policy
            }
        }
        r.putString("passkeyMode", mode);
        r.putStringArray("passkeyPackages", array(listed));
    }

    private static Bundle passwords(Context context) {
        Bundle r = PlusCommands.ok();
        services(context, AUTOFILL_SERVICE, r, "autofill");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            services(context, CREDENTIAL_SERVICE, r, "provider");
        }
        passwordState(context, r);
        return r;
    }

    private static Bundle passwordPolicy(Context context, Bundle args) {
        Boolean autofill = bool(args, "autofill");
        String mode = args.getString("mode");
        if (autofill == null && mode == null) return PlusCommands.error("Missing argument: autofill (true or false) or mode (any, only or block)");
        DevicePolicyManager dpm = Plus.dpm(context);
        ComponentName admin = Plus.admin(context);
        try {
            if (autofill != null) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return PlusCommands.error(needs(context, 8));
                restrict(dpm, admin, UserManager.DISALLOW_AUTOFILL, !autofill);
            }
            if (mode != null) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return PlusCommands.error(needs(context, 14));
                Set<String> packages = new HashSet<>(strings(args, "packages"));
                switch (mode) {
                    case "any":
                        dpm.setCredentialManagerPolicy(null);
                        break;
                    case "only":
                        // The phone's own provider (Google Password Manager, for example) stays
                        dpm.setCredentialManagerPolicy(new android.app.admin.PackagePolicy(
                                android.app.admin.PackagePolicy.PACKAGE_POLICY_ALLOWLIST_AND_SYSTEM, packages));
                        break;
                    case "block":
                        if (packages.isEmpty()) return PlusCommands.error("Missing argument: packages");
                        dpm.setCredentialManagerPolicy(new android.app.admin.PackagePolicy(
                                android.app.admin.PackagePolicy.PACKAGE_POLICY_BLOCKLIST, packages));
                        break;
                    default:
                        return PlusCommands.error("mode must be any, only or block");
                }
            }
        } catch (RuntimeException e) {
            DebugLog.e("Exposure: password policy failed", e);
            return PlusCommands.error(e.toString());
        }
        return passwords(context);
    }

    // ------------------------------------------------------------------------------------------
    // Local network (Android 17): refuse work apps the permission to find and talk to devices on
    // the home network, for every app now and every app that comes later
    // ------------------------------------------------------------------------------------------

    private static boolean requests(Context context, String pkg, String permission) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
            if (info.requestedPermissions == null) return false;
            for (String p : info.requestedPermissions) if (permission.equals(p)) return true;
        } catch (PackageManager.NameNotFoundException e) {
            // Gone
        }
        return false;
    }

    private static void denyLocalNetwork(Context context, String pkg) {
        if (pkg == null || pkg.equals(context.getPackageName())) return;
        if (!requests(context, pkg, LOCAL_NETWORK_PERMISSION)) return;
        try {
            if (Plus.dpm(context).setPermissionGrantState(Plus.admin(context), pkg, LOCAL_NETWORK_PERMISSION,
                    DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED)) {
                Set<String> denied = Plus.getSet(PREF_LOCALNET_DENIED);
                if (denied.add(pkg)) Plus.putSet(PREF_LOCALNET_DENIED, denied);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Exposure: could not refuse the local network to " + pkg, e);
        }
    }

    private static int bootCount(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    // Every app once. The change counter is read first, so that an app installed while this runs
    // is still seen by the next catch-up.
    static synchronized void applyLocalNetworkAll(Context context) {
        ChangedPackages before = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? context.getPackageManager().getChangedPackages(0) : null;
        for (ApplicationInfo info : Plus.userApps(context)) denyLocalNetwork(context, info.packageName);
        if (before != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Plus.store().setInt(PREF_LOCALNET_SEQ, before.getSequenceNumber());
            Plus.store().setInt(PREF_LOCALNET_BOOT, bootCount(context));
        }
    }

    // Apps installed or updated since the last look. Android's change counter starts again at
    // every boot, so after a reboot (or the first time) every app is looked at once.
    static synchronized void catchUpLocalNetwork(Context context) {
        if (Build.VERSION.SDK_INT < ANDROID_17 || !Plus.store().getBoolean(PREF_LOCALNET, false)) return;
        int boot = bootCount(context);
        if (boot < 0 || boot != Plus.store().getInt(PREF_LOCALNET_BOOT, -1)) {
            applyLocalNetworkAll(context);
            return;
        }
        ChangedPackages changed = context.getPackageManager().getChangedPackages(Plus.store().getInt(PREF_LOCALNET_SEQ, 0));
        if (changed == null) return;   // nothing new
        Set<String> eligible = new HashSet<>();
        for (ApplicationInfo info : Plus.userApps(context)) eligible.add(info.packageName);
        for (String pkg : changed.getPackageNames()) {
            if (eligible.contains(pkg)) denyLocalNetwork(context, pkg);
        }
        Plus.store().setInt(PREF_LOCALNET_SEQ, changed.getSequenceNumber());
    }

    private static Bundle localNetwork(Context context, Bundle args) {
        Boolean on = bool(args, "on");
        if (on == null) return missing("on");
        if (Build.VERSION.SDK_INT < ANDROID_17) return PlusCommands.error(needs(context, 17));
        Plus.store().setBoolean(PREF_LOCALNET, on);
        if (on) {
            applyLocalNetworkAll(context);
        } else {
            // Give back only what this switch took
            for (String pkg : Plus.getSet(PREF_LOCALNET_DENIED)) {
                try {
                    Plus.dpm(context).setPermissionGrantState(Plus.admin(context), pkg, LOCAL_NETWORK_PERMISSION,
                            DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT);
                } catch (RuntimeException e) {
                    DebugLog.e("Exposure: could not give the local network back to " + pkg, e);
                }
            }
            Plus.putSet(PREF_LOCALNET_DENIED, new HashSet<>());
        }
        Watch.sync(context);
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", on);
        r.putInt("denied", Plus.getSet(PREF_LOCALNET_DENIED).size());
        return r;
    }

    // ------------------------------------------------------------------------------------------
    // Work contacts and calendar
    // ------------------------------------------------------------------------------------------

    // on = car kits and other Bluetooth devices may read work contacts
    private static Bundle bluetoothContacts(Context context, Bundle args) {
        Boolean on = bool(args, "on");
        if (on == null) return missing("on");
        try {
            Plus.dpm(context).setBluetoothContactSharingDisabled(Plus.admin(context), !on);
        } catch (RuntimeException e) {
            return PlusCommands.error(e.toString());
        }
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", on);
        return r;
    }

    private static Bundle calendarHide(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return PlusCommands.error(needs(context, 10));
        try {
            Plus.dpm(context).setCrossProfileCalendarPackages(Plus.admin(context), Collections.emptySet());
        } catch (RuntimeException e) {
            return PlusCommands.error(e.toString());
        }
        // The guide group's sharing keeper keeps this choice instead of putting the old list back
        FeatGuide.sharingChangedByUser(context, FeatGuide.SHARING_CALENDAR, null, false);
        return PlusCommands.ok();
    }

    // ---- Android 14+: personal apps that may still see work contacts ----
    //
    // Shelter's own switches ("Block contacts searching", "Show work names on incoming calls")
    // are all or nothing, and the core writes them again each time it enforces its policies. While
    // a switch blocks, the apps on these lists are let through anyway. While it allows, the lists
    // do nothing. So a list can only ever let fewer apps see work contacts than the switch alone
    // would when it is off; if the lists are lost for a moment, every app is blocked (never the
    // other way round).

    // Package names only: anything else is dropped
    private static Set<String> packageSet(Bundle args, String key) {
        Set<String> out = new HashSet<>();
        for (String s : strings(args, key)) if (s.matches("[A-Za-z0-9_.]+")) out.add(s);
        return out;
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static boolean samePolicy(android.app.admin.PackagePolicy p, int type, Set<String> packages) {
        return p != null && p.getPolicyType() == type && p.getPackageNames().equals(packages);
    }

    // Put the lists back after the core wrote its own values. Cheap when nothing changed (two
    // reads). Any thread; safe to call any number of times.
    static synchronized void applyContactsPolicies(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || !Utility.isProfileOwner(context)) return;
        DevicePolicyManager dpm = Plus.dpm(context);
        int allow = android.app.admin.PackagePolicy.PACKAGE_POLICY_ALLOWLIST;
        try {
            if (SettingsManager.getInstance().getBlockContactsSearchingEnabled()) {
                Set<String> apps = Plus.getSet(PREF_CONTACTS_APPS);
                android.app.admin.PackagePolicy now = dpm.getManagedProfileContactsAccessPolicy();
                // No list and no policy: Android's older on/off value blocks everyone already
                if (!(apps.isEmpty() && now == null) && !samePolicy(now, allow, apps)) {
                    dpm.setManagedProfileContactsAccessPolicy(new android.app.admin.PackagePolicy(allow, apps));
                }
            }
        } catch (RuntimeException e) {
            DebugLog.e("Exposure: could not put back the apps that may search work contacts", e);
        }
        try {
            if (ProfilePolicies.get(ProfilePolicies.BLOCK_CALLER_ID)) {
                Set<String> apps = Plus.getSet(PREF_CALLERID_APPS);
                android.app.admin.PackagePolicy now = dpm.getManagedProfileCallerIdAccessPolicy();
                if (!(apps.isEmpty() && now == null) && !samePolicy(now, allow, apps)) {
                    dpm.setManagedProfileCallerIdAccessPolicy(new android.app.admin.PackagePolicy(allow, apps));
                }
            }
        } catch (RuntimeException e) {
            DebugLog.e("Exposure: could not put back the apps that may show work names on calls", e);
        }
    }

    private static void contactsState(Context context, Bundle r) {
        DevicePolicyManager dpm = Plus.dpm(context);
        r.putBoolean("contactsAppsAvailable", Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE);
        r.putString("contactsSearch", contactsSearchState(dpm, Plus.admin(context)));
        r.putBoolean("contactsSearchBlocked", SettingsManager.getInstance().getBlockContactsSearchingEnabled());
        r.putStringArray("contactsSearchApps", array(Plus.getSet(PREF_CONTACTS_APPS)));
        r.putString("callerId", callerIdState(dpm));
        r.putBoolean("callerIdBlocked", ProfilePolicies.get(ProfilePolicies.BLOCK_CALLER_ID));
        r.putStringArray("callerIdApps", array(Plus.getSet(PREF_CALLERID_APPS)));
    }

    // Read or replace the lists, and put them in place (also on a plain read: it puts back what
    // something else may have overwritten)
    private static Bundle contactsApps(Context context, Bundle args) {
        boolean search = args.containsKey("searchPackages"), callerId = args.containsKey("callerIdPackages");
        if ((search || callerId) && Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return PlusCommands.error(needs(context, 14));
        }
        if (search) Plus.putSet(PREF_CONTACTS_APPS, packageSet(args, "searchPackages"));
        if (callerId) Plus.putSet(PREF_CALLERID_APPS, packageSet(args, "callerIdPackages"));
        applyContactsPolicies(context);
        Bundle r = PlusCommands.ok();
        contactsState(context, r);
        return r;
    }

    // Personal side: the existing "block contacts searching" setting. Shelter hands it to the work
    // profile at once (SettingsManager opens Shelter there for a moment, which applies it; Android
    // may ask to switch work apps on while they are paused) and applies it again every time it
    // opens there. on = personal apps may search work contacts.
    private static Bundle contactsSearch(Bundle args) {
        Boolean on = bool(args, "on");
        if (on == null) return missing("on");
        try {
            SettingsManager.getInstance().setBlockContactsSearchingEnabled(!on);
        } catch (RuntimeException e) {
            return PlusCommands.error(e.toString());
        }
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", on);
        return r;
    }

    // ------------------------------------------------------------------------------------------
    // Work profile: disguised notifications. For the work apps you pick, Shelter swaps each
    // notification for a neutral "New message" that opens the same place when tapped. Nothing is
    // ever lost: the copy is posted first, and the original is only taken away once Android shows
    // the copy. Whatever Shelter cannot copy safely stays as it came.
    // ------------------------------------------------------------------------------------------

    // Originals this group took away, until Android reports them gone (main thread only)
    private static final Set<String> sDisguised = new LinkedHashSet<>();
    // "package|group" -> when its last copy was posted (main thread only)
    private static final Map<String, Long> sRecentCopies = new HashMap<>();

    private static void disguiseState(Context context, Bundle r) {
        r.putStringArray("disguiseApps", array(Plus.getSet(PREF_DISGUISE)));
        r.putBoolean("notificationAccess", WorkNotificationService.sConnected);
        r.putBoolean("disguiseCanPost", canPost(context, CH_DISGUISE, false));
    }

    private static Bundle disguise(Context context, Bundle args) {
        if (args.containsKey("packages")) {
            Set<String> apps = packageSet(args, "packages");
            apps.remove(context.getPackageName());
            Plus.putSet(PREF_DISGUISE, apps);
        }
        Bundle r = PlusCommands.ok();
        Bundle state = new Bundle();
        disguiseState(context, state);
        r.putStringArray("packages", state.getStringArray("disguiseApps"));
        r.putBoolean("notificationAccess", state.getBoolean("notificationAccess"));
        r.putBoolean("canPost", state.getBoolean("disguiseCanPost"));
        return r;
    }

    private static void disguiseChannels(Context context, NotificationManager nm) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        if (nm.getNotificationChannel(CH_DISGUISE) == null) {
            nm.createNotificationChannel(new NotificationChannel(CH_DISGUISE,
                    context.getString(R.string.exposure_disguise_channel), NotificationManager.IMPORTANCE_HIGH));
        }
        if (nm.getNotificationChannel(CH_DISGUISE_QUIET) == null) {
            nm.createNotificationChannel(new NotificationChannel(CH_DISGUISE_QUIET,
                    context.getString(R.string.exposure_disguise_channel_quiet), NotificationManager.IMPORTANCE_LOW));
        }
    }

    // Will a notification of Shelter's on this channel be shown? create: make the channels first
    // (a report only looks: a channel that does not exist yet is made, switched on, at first use)
    private static boolean canPost(Context context, String channel, boolean create) {
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (!nm.areNotificationsEnabled()) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && nm.areNotificationsPaused()) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (create) disguiseChannels(context, nm);
                NotificationChannel ch = nm.getNotificationChannel(channel);
                if (ch == null) return !create;
                if (ch.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
            }
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Notifications Shelter leaves alone: ones that cannot be swiped away (calls, music, apps
    // running in the background), alarms and timers, maps, downloads, bubbles, and Android's own
    // bundle of an app's notifications
    private static boolean disguisable(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        if (n == null || !sbn.isClearable()) return false;
        if ((n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_NO_CLEAR
                | Notification.FLAG_FOREGROUND_SERVICE)) != 0) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && (n.flags & Notification.FLAG_BUBBLE) != 0) return false;
        if (n.fullScreenIntent != null) return false;
        // Android's own bundle of an app's notifications (tag "ranker_group" on older versions,
        // marked with a flag on all): taking it away takes every notification of the app with
        // it, calls included
        if ("ranker_group".equals(sbn.getTag()) || (n.flags & FLAG_AUTOGROUP_SUMMARY) != 0) return false;
        String c = n.category;
        return !(Notification.CATEGORY_CALL.equals(c) || Notification.CATEGORY_ALARM.equals(c)
                || Notification.CATEGORY_NAVIGATION.equals(c) || Notification.CATEGORY_TRANSPORT.equals(c)
                || Notification.CATEGORY_PROGRESS.equals(c) || Notification.CATEGORY_SERVICE.equals(c));
    }

    // The hook (main thread). true: taken over, Shelter's other notification features skip it.
    private static boolean disguiseIfChosen(Context context, StatusBarNotification sbn,
                                            NotificationListenerService service) {
        String pkg = sbn.getPackageName();
        if (!Plus.getSet(PREF_DISGUISE).contains(pkg)) return false;
        // Muted apps and apps in the digest are left to those features (a message that breaks
        // through, or one the digest gives back, then shows as it came)
        if (Plus.getSet(WorkNotificationService.PREF_MUTED).contains(pkg)) return false;
        if (NotifyDigest.on() && NotifyDigest.appIncluded(pkg)) return false;
        if (Plus.getObject(NotifyDigest.PREF_HELD).has(sbn.getKey())) return false;
        if (!disguisable(sbn)) return false;
        try {
            if ((sbn.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
                return disguiseSummary(context, sbn, service);
            }
            return disguiseOne(context, sbn, service);
        } catch (RuntimeException e) {
            // Whatever went wrong, the original is still there unless the copy was posted
            DebugLog.e("Exposure: could not disguise a notification of " + pkg, e);
            return false;
        }
    }

    // Other notifications of a summary's group (the ones Android takes away with the summary)
    private static List<StatusBarNotification> groupOf(StatusBarNotification summary, NotificationListenerService service) {
        List<StatusBarNotification> out = new ArrayList<>();
        String group = summary.getNotification().getGroup();
        StatusBarNotification[] active = service.getActiveNotifications();
        if (group == null || active == null) return out;
        for (StatusBarNotification other : active) {
            if (other.getKey().equals(summary.getKey()) || !summary.getPackageName().equals(other.getPackageName())) continue;
            Notification on = other.getNotification();
            if (on == null || (on.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || !group.equals(on.getGroup())) continue;
            out.add(other);
        }
        return out;
    }

    private static boolean ongoing(StatusBarNotification sbn) {
        return (sbn.getNotification().flags & Notification.FLAG_ONGOING_EVENT) != 0;
    }

    // A group's summary. Taking it away takes its whole group with it (except ongoing ones): so
    // first every message of the group that is still shown as it came gets its copy. If one
    // cannot, the summary stays.
    private static boolean disguiseSummary(Context context, StatusBarNotification sbn,
                                           NotificationListenerService service) {
        String pkg = sbn.getPackageName();
        String group = sbn.getNotification().getGroup();
        if (group == null) return disguiseOne(context, sbn, service);
        for (StatusBarNotification other : groupOf(sbn, service)) {
            if (ongoing(other) || sDisguised.contains(other.getKey())) continue;
            if (!disguisable(other) || !disguiseOne(context, other, service)) return false;
        }
        if (hasCopy(context, pkg, group, true)) {
            // Its messages have their copies: the summary itself goes without one, once they show
            remember(sbn.getKey());
            takeAwayWhenShown(context, service, sbn.getKey(), null, sbn, 0);
            return true;
        }
        // A summary with nothing under it is the news itself
        return disguiseOne(context, sbn, service);
    }

    // Is a copy of this app's group shown? recent: also count one posted a moment ago, which
    // Android may not list yet
    private static boolean hasCopy(Context context, String pkg, String group, boolean recent) {
        String from = pkg + "|" + group;
        Long posted = sRecentCopies.get(from);
        if (recent && posted != null && android.os.SystemClock.elapsedRealtime() - posted < 10_000L) return true;
        for (StatusBarNotification mine : context.getSystemService(NotificationManager.class).getActiveNotifications()) {
            if (mine.getTag() == null || !mine.getTag().startsWith(DISGUISE_TAG)) continue;
            Bundle e = mine.getNotification().extras;
            if (e != null && from.equals(e.getString(EXTRA_DISGUISED))) return true;
        }
        return false;
    }

    private static boolean copyShown(Context context, String tag) {
        for (StatusBarNotification mine : context.getSystemService(NotificationManager.class).getActiveNotifications()) {
            if (tag.equals(mine.getTag())) return true;
        }
        return false;
    }

    private static final Handler sMain = new Handler(Looper.getMainLooper());
    private static final long[] SHOWN_CHECKS = {100, 300, 600, 1000};   // ms between looks

    // Android posts a notification a moment after it is handed over. Take the original away only
    // once its copy is really shown (copyTag), or, for a summary (copyTag null), once every
    // message Android would take away with it has its copy shown. Otherwise, after about two
    // seconds, the original stays: shown twice at worst, never lost.
    private static void takeAwayWhenShown(Context context, NotificationListenerService service, String key,
                                          String copyTag, StatusBarNotification summary, int attempt) {
        final Context app = context.getApplicationContext();
        sMain.postDelayed(() -> {
            boolean ready;
            try {
                if (copyTag != null) {
                    ready = copyShown(app, copyTag);
                } else {
                    ready = hasCopy(app, summary.getPackageName(), summary.getNotification().getGroup(), false);
                    for (StatusBarNotification other : groupOf(summary, service)) {
                        if (!ongoing(other) && !copyShown(app, DISGUISE_TAG + other.getKey())) ready = false;
                    }
                }
                if (ready) {
                    service.cancelNotification(key);
                    return;
                }
            } catch (RuntimeException e) {
                // The listener went away: the original stays
                sDisguised.remove(key);
                DebugLog.e("Exposure: a disguised notification stays as it came", e);
                return;
            }
            if (attempt + 1 < SHOWN_CHECKS.length) {
                takeAwayWhenShown(app, service, key, copyTag, summary, attempt + 1);
            } else {
                sDisguised.remove(key);
                DebugLog.d("Exposure: the copy did not show; the original notification stays");
            }
        }, SHOWN_CHECKS[attempt]);
    }

    // Was the original quiet (no sound, no pop-up)? Then so is the copy.
    @SuppressWarnings("deprecation")
    private static boolean quiet(StatusBarNotification sbn, NotificationListenerService service) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                NotificationListenerService.Ranking rank = new NotificationListenerService.Ranking();
                if (service.getCurrentRanking().getRanking(sbn.getKey(), rank)) {
                    return rank.getImportance() <= NotificationManager.IMPORTANCE_LOW;
                }
            } catch (RuntimeException e) {
                // Not known: as if it was not quiet
            }
            return false;
        }
        return sbn.getNotification().priority <= Notification.PRIORITY_LOW;
    }

    private static void remember(String key) {
        sDisguised.add(key);
        // Removals Android did not report (the listener was disconnected) must not pile up
        Iterator<String> it = sDisguised.iterator();
        while (sDisguised.size() > 500 && it.hasNext()) {
            it.next();
            it.remove();
        }
    }

    // Post the neutral copy, then take the original away once the copy shows. Returns false (and
    // leaves the original alone) if the copy cannot be shown.
    @SuppressWarnings("deprecation")
    private static boolean disguiseOne(Context context, StatusBarNotification sbn, NotificationListenerService service) {
        Notification n = sbn.getNotification();
        String pkg = sbn.getPackageName();
        boolean quiet = quiet(sbn, service);
        String channel = quiet ? CH_DISGUISE_QUIET : CH_DISGUISE;
        if (!canPost(context, channel, true)) return false;
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        String tag = DISGUISE_TAG + sbn.getKey();
        // Android drops a new notification of an app that already shows 50; an update always fits
        StatusBarNotification[] mine = nm.getActiveNotifications();
        boolean shown = false;
        for (StatusBarNotification s : mine) if (tag.equals(s.getTag())) shown = true;
        if (!shown && mine.length >= DISGUISE_ROOM) return false;

        Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, channel)
                : new Notification.Builder(context).setPriority(quiet ? Notification.PRIORITY_LOW : Notification.PRIORITY_HIGH)
                .setDefaults(quiet ? 0 : Notification.DEFAULT_ALL);
        b.setSmallIcon(R.drawable.ic_notification_white_24dp)
                .setContentTitle(context.getString(R.string.exposure_disguise_title))
                .setWhen(n.when != 0 ? n.when : sbn.getPostTime())
                .setShowWhen(true)
                .setAutoCancel(true)
                .setOnlyAlertOnce((n.flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0);
        Bundle from = new Bundle();
        from.putString(EXTRA_DISGUISED, pkg + "|" + n.getGroup());
        b.addExtras(from);
        PendingIntent tap = n.contentIntent;
        if (tap == null) {
            // No place of its own to open: the app itself
            Intent launch = context.getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                tap = PendingIntent.getActivity(context, pkg.hashCode(), launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            }
        }
        if (tap != null) b.setContentIntent(tap);
        nm.notify(tag, ID_DISGUISE, b.build());
        if (sRecentCopies.size() > 100) sRecentCopies.clear();
        sRecentCopies.put(pkg + "|" + n.getGroup(), android.os.SystemClock.elapsedRealtime());

        // The after-hours answer of the notifications group still answers chats of these apps
        if (NotifyAway.on()) {
            try {
                Bundle e = n.extras == null ? new Bundle() : n.extras;
                CharSequence title = e.getCharSequence(Notification.EXTRA_TITLE);
                CharSequence body = e.getCharSequence(Notification.EXTRA_BIG_TEXT);
                if (body == null || body.length() == 0) body = e.getCharSequence(Notification.EXTRA_TEXT);
                NotifyAway.maybeReply(context, sbn, Plus.label(context, pkg),
                        title == null ? "" : title.toString(), body == null ? "" : body.toString());
            } catch (RuntimeException ex) {
                DebugLog.e("Exposure: after-hours answer failed for a disguised notification", ex);
            }
        }

        remember(sbn.getKey());
        takeAwayWhenShown(context, service, sbn.getKey(), tag, null, 0);
        return true;
    }

    // ------------------------------------------------------------------------------------------
    // Personal side: what can see in from here
    // ------------------------------------------------------------------------------------------

    // Components in a secure setting like "pkg/cls:pkg/cls" (keyboards add ";subtype" parts)
    static List<ComponentName> components(Context context, String setting, String separator) {
        List<ComponentName> out = new ArrayList<>();
        String flat;
        try {
            flat = Settings.Secure.getString(context.getContentResolver(), setting);
        } catch (RuntimeException e) {
            return out;
        }
        if (flat == null || flat.isEmpty()) return out;
        for (String part : flat.split(separator)) {
            int semi = part.indexOf(';');
            if (semi >= 0) part = part.substring(0, semi);
            ComponentName c = ComponentName.unflattenFromString(part.trim());
            if (c != null) out.add(c);
        }
        return out;
    }

    // One app that can see in: its kind (accessibility, listener, admin, keyboard, remote,
    // stalkerware) and what Shelter can tell about it
    private static Bundle door(Context context, String kind, String pkg, String note) {
        Bundle b = new Bundle();
        b.putString("kind", kind);
        b.putString("package", pkg);
        PackageManager pm = context.getPackageManager();
        String label = pkg;
        boolean visible = true, system = false, noIcon = false;
        try {
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            label = net.typeblog.shelter.util.AppLocales.label(pm, info).toString();
            if (label.isEmpty() || label.equals(pkg)) label = serviceLabel(pm, pkg, label);
            system = isSystem(info);
            noIcon = pm.getLaunchIntentForPackage(pkg) == null;
            visible = visibleWithoutServiceQueries(pm, pkg);
        } catch (PackageManager.NameNotFoundException e) {
            // Shelter may only see apps that have a screen to open; this one has none
            visible = false;
            String name = a11yLabel(context, pkg);
            if (name != null) label = name;
        }
        b.putString("label", label);
        b.putBoolean("system", system);
        b.putBoolean("visible", visible);
        b.putBoolean("noIcon", noIcon);
        // Spyware hides its icon; an app that is invisible to Shelter has no screen at all
        b.putBoolean("suspicious", !system && (noIcon || !visible));
        if (note != null) b.putString("note", note);
        return b;
    }

    // Shelter's manifest lists accessibility services and notification listeners in <queries>
    // only so that such apps can be named in alerts: spyware often has no screen, and Android
    // then hides it from other apps, which left only its package name. Those entries must not
    // change what "visible" means. So an app counts as visible as before: it has a screen (the
    // MAIN entry of <queries>), a VPN service, or neither of those two services (then the new
    // entries are not why Shelter sees it). Any thread.
    private static final int ALL_COMPONENTS = PackageManager.MATCH_DISABLED_COMPONENTS
            | PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;

    private static boolean visibleWithoutServiceQueries(PackageManager pm, String pkg) {
        try {
            if (!pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).setPackage(pkg), ALL_COMPONENTS).isEmpty()) {
                return true;
            }
            if (!pm.queryIntentServices(new Intent(android.net.VpnService.SERVICE_INTERFACE).setPackage(pkg),
                    ALL_COMPONENTS).isEmpty()) {
                return true;
            }
            return pm.queryIntentServices(new Intent(android.accessibilityservice.AccessibilityService.SERVICE_INTERFACE)
                    .setPackage(pkg), ALL_COMPONENTS).isEmpty()
                    && pm.queryIntentServices(new Intent(NotificationListenerService.SERVICE_INTERFACE)
                    .setPackage(pkg), ALL_COMPONENTS).isEmpty();
        } catch (RuntimeException e) {
            return true;
        }
    }

    // An app without a name of its own: the name of its accessibility service or notification
    // listener, if it has one; otherwise fallback
    private static String serviceLabel(PackageManager pm, String pkg, String fallback) {
        try {
            for (String action : new String[]{android.accessibilityservice.AccessibilityService.SERVICE_INTERFACE,
                    NotificationListenerService.SERVICE_INTERFACE}) {
                for (ResolveInfo ri : pm.queryIntentServices(new Intent(action).setPackage(pkg), ALL_COMPONENTS)) {
                    String name = ri.loadLabel(pm).toString().trim();
                    if (!name.isEmpty() && !name.equals(pkg)) return name;
                }
            }
        } catch (RuntimeException e) {
            // Keep the fallback
        }
        return fallback;
    }

    // An app Shelter cannot see at all: the name Android gives with its accessibility service,
    // where it gives one (the app's own name, else the service's). null if none.
    private static String a11yLabel(Context context, String pkg) {
        try {
            PackageManager pm = context.getPackageManager();
            AccessibilityManager am = context.getSystemService(AccessibilityManager.class);
            for (AccessibilityServiceInfo info : am.getInstalledAccessibilityServiceList()) {
                ResolveInfo ri = info.getResolveInfo();
                if (ri == null || ri.serviceInfo == null || !pkg.equals(ri.serviceInfo.packageName)) continue;
                String name = ri.serviceInfo.applicationInfo == null ? ""
                        : ri.serviceInfo.applicationInfo.loadLabel(pm).toString().trim();
                if (name.isEmpty() || name.equals(pkg)) name = ri.loadLabel(pm).toString().trim();
                if (!name.isEmpty() && !name.equals(pkg)) return name;
            }
        } catch (RuntimeException e) {
            // Not known
        }
        return null;
    }

    private static ArrayList<Bundle> doors(Context context, String kind, Collection<String> packages) {
        ArrayList<Bundle> out = new ArrayList<>();
        Set<String> done = new HashSet<>();
        for (String pkg : packages) {
            if (pkg.equals(context.getPackageName()) || !done.add(pkg)) continue;
            out.add(door(context, kind, pkg, null));
        }
        return out;
    }

    private static List<String> packagesOf(List<ComponentName> components) {
        List<String> out = new ArrayList<>();
        for (ComponentName c : components) out.add(c.getPackageName());
        return out;
    }

    // The keyboards that are switched on. Apps that target Android 14 or later may no longer read
    // the setting itself (Android throws), so ask the keyboard service; the setting is only a
    // fallback for older phones.
    private static List<String> enabledKeyboards(Context context) {
        List<String> out = new ArrayList<>();
        try {
            for (InputMethodInfo info : context.getSystemService(InputMethodManager.class).getEnabledInputMethodList()) {
                if (!out.contains(info.getPackageName())) out.add(info.getPackageName());
            }
        } catch (RuntimeException e) {
            // Try the setting below
        }
        if (out.isEmpty()) out.addAll(packagesOf(components(context, Settings.Secure.ENABLED_INPUT_METHODS, ":")));
        return out;
    }

    private static List<String> activeAdmins(Context context) {
        List<String> out = new ArrayList<>();
        try {
            List<ComponentName> admins = context.getSystemService(DevicePolicyManager.class).getActiveAdmins();
            if (admins != null) out.addAll(packagesOf(admins));
        } catch (RuntimeException e) {
            // None known
        }
        return out;
    }

    private static List<String> installedRemoteApps(Context context) {
        List<String> out = new ArrayList<>();
        PackageManager pm = context.getPackageManager();
        for (String[] app : REMOTE_APPS) {
            try {
                pm.getApplicationInfo(app[0], 0);
                out.add(app[0]);
            } catch (PackageManager.NameNotFoundException e) {
                // Not installed
            }
        }
        return out;
    }

    // full: for Shelter's own pages and checks. Answers to other apps are broadcasts that every app
    // can read, spyware included: the stalkerware finds only go into them while the user lets this
    // group name its finds (main.exposureEvents). Their number is always there.
    private static Bundle personalReport(Context context, boolean full) {
        Bundle r = personalReport(context);
        ArrayList<Bundle> stalker = r.getParcelableArrayList("stalkerware");
        r.putInt("stalkerwareCount", stalker == null ? 0 : stalker.size());
        if (!full && !Plus.store().getBoolean(PREF_EVENTS, false)) r.remove("stalkerware");
        return r;
    }

    private static Bundle personalReport(Context context) {
        Bundle r = PlusCommands.ok();
        r.putParcelableArrayList("accessibility", doors(context, "accessibility",
                packagesOf(components(context, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, ":"))));
        r.putParcelableArrayList("listeners", doors(context, "listener",
                packagesOf(components(context, "enabled_notification_listeners", ":"))));
        r.putParcelableArrayList("admins", doors(context, "admin", activeAdmins(context)));
        r.putParcelableArrayList("keyboards", doors(context, "keyboard", enabledKeyboards(context)));
        r.putParcelableArrayList("remote", doors(context, "remote", installedRemoteApps(context)));
        ArrayList<Bundle> stalker = new ArrayList<>();
        for (String line : Plus.getSet(PREF_STALKER_FOUND)) {
            String[] p = line.split("\\|", -1);
            if (p.length < 3) continue;
            try {
                context.getPackageManager().getApplicationInfo(p[0], 0);
            } catch (PackageManager.NameNotFoundException e) {
                continue;   // removed since
            }
            stalker.add(door(context, "stalkerware", p[0], p[1] + " (" + p[2] + ")"));
        }
        r.putParcelableArrayList("stalkerware", stalker);
        // The personal keyboard
        List<ComponentName> def = new ArrayList<>(components(context, Settings.Secure.DEFAULT_INPUT_METHOD, ":"));
        String kb = def.isEmpty() ? "" : def.get(0).getPackageName();
        r.putString("keyboard", kb);
        if (!kb.isEmpty()) {
            r.putString("keyboardLabel", Plus.label(context, kb));
            r.putBoolean("keyboardInternet", hasInternet(context, kb));
        }
        r.putBoolean("watch", Plus.store().getBoolean(PREF_WATCH, false));
        r.putBoolean("events", Plus.store().getBoolean(PREF_EVENTS, false));
        r.putLong("lastCheck", Plus.store().getLong(PREF_LAST_CHECK, 0));
        r.putLong("listUpdated", Plus.store().getLong(PREF_STALKER_TIME, 0));
        r.putInt("listSize", Plus.store().getInt(PREF_STALKER_SIZE, 0));
        return r;
    }

    // ------------------------------------------------------------------------------------------
    // Personal side: the spyware and remote-access alert
    // ------------------------------------------------------------------------------------------

    // "shield" (optional): the call comes from the scam shield. On: remember that the shield
    // switched the alert on (if it was off). Off: switch it off only if the shield had switched it on.
    private static Bundle watch(Context context, Bundle args) {
        Boolean on = bool(args, "on");
        if (on == null) return missing("on");
        boolean byShield = Boolean.TRUE.equals(bool(args, "shield"));
        final boolean was = Plus.store().getBoolean(PREF_WATCH, false);
        boolean shieldOwns = Plus.store().getBoolean(PREF_WATCH_BY_SHIELD, false);
        if (!on && byShield && !shieldOwns) {
            // You had the alert on before the shield (or switched it on yourself since): it stays
            Bundle r = PlusCommands.ok();
            r.putBoolean("on", was);
            return r;
        }
        Plus.store().setBoolean(PREF_WATCH_BY_SHIELD, on && byShield && (!was || shieldOwns));
        Plus.store().setBoolean(PREF_WATCH, on);
        if (on) {
            // Just switched on: what is there now is known, only what comes later is news.
            // Already on: nothing is swallowed, anything still waiting is reported now.
            // Then (keep) watching. Looking at every app may take a moment: not on the main thread.
            final Context app = context.getApplicationContext();
            Runnable start = () -> {
                try {
                    check(app, was, true);
                } catch (RuntimeException e) {
                    DebugLog.e("Exposure watch: the first look failed", e);
                }
                if (Plus.store().getBoolean(PREF_WATCH, false)) scheduleJobs(app);
            };
            if (Looper.myLooper() == Looper.getMainLooper()) new Thread(start).start();
            else start.run();
        } else {
            cancelJobs(context);
        }
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", on);
        return r;
    }

    // Everything that counts for the alert, by "kind:package". System apps are left out of
    // accessibility, notification access, device admins and keyboards: spyware cannot be one.
    private static Map<String, Bundle> snapshot(Context context) {
        Map<String, Bundle> now = new HashMap<>();
        Bundle report = personalReport(context);
        for (String list : new String[]{"accessibility", "listeners", "admins", "keyboards", "remote"}) {
            ArrayList<Bundle> items = report.getParcelableArrayList(list);
            if (items == null) continue;
            for (Bundle b : items) {
                if (b.getBoolean("system") && !"remote".equals(b.getString("kind"))) continue;
                now.put(b.getString("kind") + ":" + b.getString("package"), b);
            }
        }
        for (Map.Entry<String, String[]> e : stalkerScan(context, false).entrySet()) {
            Bundle b = door(context, "stalkerware", e.getKey(), e.getValue()[0] + " (" + e.getValue()[1] + ")");
            now.put("stalkerware:" + e.getKey(), b);
        }
        return now;
    }

    // Compare with what was there last time. Returns what is new.
    // alert: tell the user about what is new (and remember it as known).
    // record: remember what is there now as known, so it is not news again. A check that neither
    // alerts nor records only looks: it can never swallow an alert that is still to come.
    static synchronized List<Bundle> check(Context context, boolean alert, boolean record) {
        Map<String, Bundle> now = snapshot(context);
        Set<String> seen = Plus.getSet(PREF_SEEN);
        List<Bundle> fresh = new ArrayList<>();
        for (Map.Entry<String, Bundle> e : now.entrySet()) {
            if (!seen.contains(e.getKey())) fresh.add(e.getValue());
        }
        if (alert || record) {
            // Forget what went away, so that it counts as news if it comes back
            Plus.putSet(PREF_SEEN, now.keySet());
        }
        Plus.store().setLong(PREF_LAST_CHECK, System.currentTimeMillis());
        if (alert) {
            for (Bundle b : fresh) alert(context, b);
        }
        if (!fresh.isEmpty()) DebugLog.d("Exposure watch: " + fresh.size() + " new");
        return fresh;
    }

    // Check now. From Shelter's page (a background thread) this answers with what is new; from an
    // automation app (main thread) it answers at once with started=true and sends
    // "exposure_checked" when done.
    // "alert" (optional): notify about what is new; by default only while the alert is on.
    // Shelter's page shows the finds itself and says alert=false (and fromUi, which other apps
    // cannot send): the user has seen them, so they count as known. For anyone else a check
    // without an alert only looks; otherwise it could silence the alert that is still to come.
    private static Bundle checkCommand(Context context, Bundle args) {
        Boolean asked = bool(args, "alert");
        final boolean alert = asked != null ? asked : Plus.store().getBoolean(PREF_WATCH, false);
        final boolean record = alert || (args != null && args.getBoolean("fromUi", false));
        if (Looper.myLooper() == Looper.getMainLooper()) {
            final Context app = context.getApplicationContext();
            new Thread(() -> Api.emit(app, "exposure_checked",
                    forEvent(checkNow(app, alert, record), "new"))).start();
            Bundle r = PlusCommands.ok();
            r.putBoolean("started", true);
            return r;
        }
        return checkNow(context, alert, record);
    }

    // What automation apps hear about a check. Events are broadcasts that every app on the phone
    // can receive, spyware included: the names of finds go out only if the user switched that on.
    private static Bundle forEvent(Bundle result, String listKey) {
        Bundle ev = new Bundle(result);
        if (!Plus.store().getBoolean(PREF_EVENTS, false)) {
            ev.remove(listKey);
            ev.remove("labels");
        }
        return ev;
    }

    // Personal side: may the events of this group name what was found? (Off by default.)
    private static Bundle events(Bundle args) {
        Boolean on = bool(args, "on");
        if (on == null) return missing("on");
        Plus.store().setBoolean(PREF_EVENTS, on);
        Bundle r = PlusCommands.ok();
        r.putBoolean("on", on);
        return r;
    }

    static Bundle checkNow(Context context, boolean alert, boolean record) {
        List<Bundle> fresh;
        try {
            fresh = check(context, alert, record);
        } catch (RuntimeException e) {
            DebugLog.e("Exposure: the check failed", e);
            return PlusCommands.error(e.toString());
        }
        Bundle r = PlusCommands.ok();
        r.putParcelableArrayList("new", new ArrayList<>(fresh));
        r.putInt("newCount", fresh.size());
        List<String> names = new ArrayList<>();
        for (Bundle b : fresh) names.add(b.getString("label"));
        r.putString("labels", String.join(", ", names));
        return r;
    }

    private static void alert(Context context, Bundle door) {
        String kind = door.getString("kind", "");
        String pkg = door.getString("package", "");
        String label = door.getString("label", pkg);
        String title, text;
        Intent tap;
        switch (kind) {
            case "accessibility":
                title = context.getString(R.string.exposure_alert_a11y_title, label);
                text = context.getString(R.string.exposure_alert_a11y_text);
                tap = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                break;
            case "listener":
                title = context.getString(R.string.exposure_alert_listener_title, label);
                text = context.getString(R.string.exposure_alert_listener_text);
                tap = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                break;
            case "admin":
                title = context.getString(R.string.exposure_alert_admin_title, label);
                text = context.getString(R.string.exposure_alert_admin_text);
                tap = new Intent(Settings.ACTION_SECURITY_SETTINGS);
                break;
            case "keyboard":
                title = context.getString(R.string.exposure_alert_ime_title, label);
                text = context.getString(R.string.exposure_alert_ime_text);
                tap = new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS);
                break;
            case "remote":
                title = context.getString(R.string.exposure_alert_remote_title, label);
                text = context.getString(R.string.exposure_alert_remote_text);
                tap = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
                break;
            case "stalkerware":
                title = context.getString(R.string.exposure_alert_stalker_title, label);
                text = context.getString(R.string.exposure_alert_stalker_text, door.getString("note", ""));
                tap = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
                break;
            default:
                return;
        }
        if (door.getBoolean("suspicious")) text = text + "\n" + context.getString(R.string.exposure_alert_hidden);
        notifyAlert(context, ID_ALERT + ((kind + pkg).hashCode() & 0xfff), title, text, tap);
        // Every app on the phone can receive events, the spyware too: it could learn that it was
        // found and warn whoever installed it. So only if the user asked for these events.
        if (!Plus.store().getBoolean(PREF_EVENTS, false)) return;
        Bundle ev = new Bundle();
        ev.putString("kind", kind);
        ev.putString("package", pkg);
        ev.putString("label", label);
        ev.putBoolean("suspicious", door.getBoolean("suspicious"));
        Api.emit(context, "exposure_alert", ev);
    }

    private static void notifyAlert(Context context, int id, String title, String text, Intent tap) {
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm.getNotificationChannel(CHANNEL) == null) {
                // Its own channel, so that these can make a sound while the other Plus notices do not
                nm.createNotificationChannel(new NotificationChannel(CHANNEL,
                        context.getString(R.string.exposure_alert_channel), NotificationManager.IMPORTANCE_HIGH));
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(context, CHANNEL) : legacyBuilder(context);
            b.setSmallIcon(R.drawable.ic_notification_white_24dp)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setAutoCancel(true);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
            if (tap != null) {
                b.setContentIntent(PendingIntent.getActivity(context, id, tap.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags));
            }
            // Shelter's "Who can see in" page (one of the pages MainActivity opens from a notification)
            Intent open = new Intent().setClassName(context, "net.typeblog.shelter.ui.MainScreenActivity")
                    .putExtra("plusPage", "net.typeblog.shelter.ui.ExposurePage")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            b.addAction(new Notification.Action.Builder(null, context.getString(R.string.exposure_alert_open),
                    PendingIntent.getActivity(context, id + 0x1000, open, flags)).build());
            nm.notify(id, b.build());
        } catch (RuntimeException e) {
            // Notifications may be switched off
        }
    }

    @SuppressWarnings("deprecation")
    private static Notification.Builder legacyBuilder(Context context) {
        return new Notification.Builder(context).setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_ALL);
    }

    // ---- the jobs that run the check ----

    static void scheduleJobs(Context context) {
        try {
            JobScheduler js = context.getSystemService(JobScheduler.class);
            js.schedule(new JobInfo.Builder(JOB_PERIODIC, new ComponentName(context, Job.class))
                    .setPeriodic(30 * 60_000L)
                    .setPersisted(true)
                    .build());
            scheduleTrigger(context);
        } catch (RuntimeException e) {
            DebugLog.e("Exposure watch: could not schedule", e);
        }
    }

    // Runs within seconds of a change to the accessibility services, notification access or the
    // keyboards; such a job is used up when it runs, so it is set again each time
    static void scheduleTrigger(Context context) {
        try {
            JobInfo.Builder b = new JobInfo.Builder(JOB_TRIGGER, new ComponentName(context, Job.class));
            for (String setting : new String[]{Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    "enabled_notification_listeners", Settings.Secure.ENABLED_INPUT_METHODS}) {
                b.addTriggerContentUri(new JobInfo.TriggerContentUri(Settings.Secure.getUriFor(setting), 0));
            }
            b.setTriggerContentUpdateDelay(2000);
            b.setTriggerContentMaxDelay(10_000);
            context.getSystemService(JobScheduler.class).schedule(b.build());
        } catch (RuntimeException e) {
            DebugLog.e("Exposure watch: could not watch the settings", e);
        }
    }

    static void cancelJobs(Context context) {
        try {
            JobScheduler js = context.getSystemService(JobScheduler.class);
            js.cancel(JOB_PERIODIC);
            js.cancel(JOB_TRIGGER);
        } catch (RuntimeException e) {
            // Nothing scheduled
        }
    }

    // The personal side's watcher. Device admins and new apps have no change signal, so the
    // half-hourly job looks at those; the trigger job reacts to the settings at once.
    public static class Job extends android.app.job.JobService {
        @Override
        public boolean onStartJob(JobParameters params) {
            final Context context = getApplicationContext();
            new Thread(() -> {
                boolean on = Plus.store().getBoolean(PREF_WATCH, false);
                try {
                    if (on && !Utility.isProfileOwner(context)) check(context, true, true);
                } catch (RuntimeException e) {
                    DebugLog.e("Exposure watch: the check failed", e);
                }
                jobFinished(params, false);
                if (on && params.getJobId() == JOB_TRIGGER) scheduleTrigger(context);
            }).start();
            return true;
        }

        @Override
        public boolean onStopJob(JobParameters params) {
            return false;
        }
    }

    // ------------------------------------------------------------------------------------------
    // Personal side: the public stalkerware list
    // ------------------------------------------------------------------------------------------

    static final class StalkerList {
        final Map<String, String> packages = new HashMap<>();   // package -> name on the list
        final Map<String, String> certificates = new HashMap<>();   // SHA-1 (upper case) -> name
        long modified;
    }

    private static StalkerList sList;

    static synchronized StalkerList stalkerList(Context context) {
        File f = new File(context.getFilesDir(), STALKERWARE_FILE);
        if (sList != null && sList.modified == f.lastModified()) return sList;
        StalkerList list = new StalkerList();
        list.modified = f.lastModified();
        if (f.exists()) {
            try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
                String line;
                while ((line = in.readLine()) != null) {
                    String[] p = line.split("\t", -1);
                    if (p.length < 3) continue;
                    if ("p".equals(p[0])) list.packages.put(p[1], p[2]);
                    else if ("c".equals(p[0])) list.certificates.put(p[1], p[2]);
                }
            } catch (IOException e) {
                DebugLog.e("Exposure: could not read the stalkerware list", e);
            }
        }
        sList = list;
        return list;
    }

    // Reads the list's YAML (entries "- name:", with "  packages:" and "  certificates:" lists)
    static void parseList(BufferedReader in, Map<String, String> packages, Map<String, String> certificates)
            throws IOException {
        String name = "?", line;
        int mode = 0;   // 1: packages, 2: certificates
        long read = 0;
        while ((line = in.readLine()) != null) {
            read += line.length();
            if (read > 8_000_000L) throw new IOException("The list is too large");
            if (line.startsWith("- ")) {
                mode = 0;
                if (line.startsWith("- name:")) name = clean(line.substring(7));
            } else if (line.startsWith("  - ")) {
                String v = clean(line.substring(4));
                if (mode == 1 && v.matches("[A-Za-z0-9_.]+")) packages.put(v, name);
                else if (mode == 2 && v.matches("[0-9A-Fa-f]{40}")) certificates.put(v.toUpperCase(Locale.ROOT), name);
            } else if (line.startsWith("  ") && !line.startsWith("   ")) {
                String key = line.trim();
                int colon = key.indexOf(':');
                if (colon > 0) key = key.substring(0, colon);
                mode = key.equals("packages") ? 1 : key.equals("certificates") ? 2 : 0;
            }
        }
    }

    private static String clean(String s) {
        s = s.trim();
        if (s.length() >= 2 && (s.charAt(0) == '"' || s.charAt(0) == '\'') && s.charAt(s.length() - 1) == s.charAt(0)) {
            s = s.substring(1, s.length() - 1);
        }
        return s.replace('\t', ' ').trim();
    }

    // Fetch the list (only when the user asks for it) and keep it for the alert's later checks
    static int downloadList(Context context) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(STALKERWARE_URL).openConnection();
        c.setRequestProperty("User-Agent", "Shelter-Plus");
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        Map<String, String> packages = new HashMap<>(), certificates = new HashMap<>();
        try {
            if (c.getResponseCode() != 200) throw new IOException("GitHub answered " + c.getResponseCode());
            try (BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                parseList(in, packages, certificates);
            }
        } finally {
            c.disconnect();
        }
        if (packages.isEmpty()) throw new IOException("The list was empty");
        File tmp = new File(context.getFilesDir(), STALKERWARE_FILE + ".new");
        try (Writer out = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> e : packages.entrySet()) out.write("p\t" + e.getKey() + "\t" + e.getValue() + "\n");
            for (Map.Entry<String, String> e : certificates.entrySet()) out.write("c\t" + e.getKey() + "\t" + e.getValue() + "\n");
        }
        File f = new File(context.getFilesDir(), STALKERWARE_FILE);
        if (!tmp.renameTo(f)) throw new IOException("Could not save the list");
        Plus.store().setLong(PREF_STALKER_TIME, System.currentTimeMillis());
        Plus.store().setInt(PREF_STALKER_SIZE, packages.size());
        return packages.size();
    }

    @SuppressWarnings("deprecation")
    private static List<String> signers(PackageManager pm, String pkg) {
        List<String> out = new ArrayList<>();
        try {
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageInfo info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                if (info.signingInfo == null) return out;
                sigs = info.signingInfo.hasMultipleSigners() ? info.signingInfo.getApkContentsSigners()
                        : info.signingInfo.getSigningCertificateHistory();
            } else {
                sigs = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures;
            }
            if (sigs == null) return out;
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            for (Signature s : sigs) {
                StringBuilder hex = new StringBuilder();
                for (byte x : md.digest(s.toByteArray())) hex.append(String.format(Locale.ROOT, "%02X", x));
                out.add(hex.toString());
            }
        } catch (PackageManager.NameNotFoundException | NoSuchAlgorithmException | RuntimeException e) {
            // Unknown
        }
        return out;
    }

    // Installed apps on the list, by package name or by the certificate they were signed with.
    // "full" looks at every app's certificate; otherwise only apps that changed since last time
    // (the change counter of Android 8 and later) are looked at again, and earlier finds are kept.
    static Map<String, String[]> stalkerScan(Context context, boolean full) {
        Map<String, String[]> found = new HashMap<>();
        StalkerList list = stalkerList(context);
        if (list.packages.isEmpty()) return found;
        PackageManager pm = context.getPackageManager();
        Set<String> changed = null;
        String bootSeq = Plus.store().getString(PREF_PKG_SEQ, "");
        if (!full && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            int boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            String[] p = bootSeq.split(":");
            if (p.length == 2 && p[0].equals(String.valueOf(boot))) {
                try {
                    ChangedPackages ch = pm.getChangedPackages(Integer.parseInt(p[1]));
                    changed = new HashSet<>();
                    if (ch != null) changed.addAll(ch.getPackageNames());
                } catch (NumberFormatException e) {
                    changed = null;
                }
            }
        }
        if (changed != null && changed.isEmpty()) {
            // Nothing was installed or updated: what was found before still stands
            for (String line : Plus.getSet(PREF_STALKER_FOUND)) {
                String[] p = line.split("\\|", -1);
                if (p.length >= 3) found.put(p[0], new String[]{p[1], p[2]});
            }
            return found;
        }
        for (ApplicationInfo info : pm.getInstalledApplications(0)) {
            if (isSystem(info) || info.packageName.equals(context.getPackageName())) continue;
            String byName = list.packages.get(info.packageName);
            if (byName != null) {
                found.put(info.packageName, new String[]{byName, "package"});
                continue;
            }
            if (list.certificates.isEmpty() || (changed != null && !changed.contains(info.packageName))) continue;
            for (String sha : signers(pm, info.packageName)) {
                String byCert = list.certificates.get(sha);
                if (byCert != null) {
                    found.put(info.packageName, new String[]{byCert, "certificate"});
                    break;
                }
            }
        }
        if (changed != null) {
            // Apps that did not change keep an earlier certificate find
            for (String line : Plus.getSet(PREF_STALKER_FOUND)) {
                String[] p = line.split("\\|", -1);
                if (p.length >= 3 && !changed.contains(p[0]) && !found.containsKey(p[0])) {
                    try {
                        pm.getApplicationInfo(p[0], 0);
                        found.put(p[0], new String[]{p[1], p[2]});
                    } catch (PackageManager.NameNotFoundException e) {
                        // Removed
                    }
                }
            }
        }
        Set<String> keep = new HashSet<>();
        for (Map.Entry<String, String[]> e : found.entrySet()) keep.add(e.getKey() + "|" + e.getValue()[0] + "|" + e.getValue()[1]);
        Plus.putSet(PREF_STALKER_FOUND, keep);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ChangedPackages now = pm.getChangedPackages(0);
            int boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            if (now != null) Plus.store().setString(PREF_PKG_SEQ, boot + ":" + now.getSequenceNumber());
        }
        return found;
    }

    // Download the list and look at every app. From Shelter's page (a background thread) this
    // answers when done; from an automation app (main thread) it answers at once with
    // started=true and sends the event "stalkerware_checked" when done.
    private static Bundle stalkerwareCommand(Context context) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            final Context app = context.getApplicationContext();
            new Thread(() -> Api.emit(app, "stalkerware_checked",
                    forEvent(stalkerwareCheck(app), "matches"))).start();
            Bundle r = PlusCommands.ok();
            r.putBoolean("started", true);
            return r;
        }
        return stalkerwareCheck(context);
    }

    static Bundle stalkerwareCheck(Context context) {
        int size;
        try {
            size = downloadList(context);
        } catch (IOException | RuntimeException e) {
            DebugLog.e("Exposure: could not fetch the stalkerware list", e);
            return PlusCommands.error(context.getString(R.string.exposure_list_failed, String.valueOf(e.getMessage())));
        }
        Map<String, String[]> found = stalkerScan(context, true);
        ArrayList<Bundle> matches = new ArrayList<>();
        for (Map.Entry<String, String[]> e : found.entrySet()) {
            matches.add(door(context, "stalkerware", e.getKey(), e.getValue()[0] + " (" + e.getValue()[1] + ")"));
        }
        Bundle r = PlusCommands.ok();
        r.putInt("listSize", size);
        r.putInt("count", matches.size());
        r.putParcelableArrayList("matches", matches);
        List<String> names = new ArrayList<>();
        for (Bundle b : matches) names.add(b.getString("label"));
        r.putString("labels", String.join(", ", names));
        return r;
    }

    // ------------------------------------------------------------------------------------------
    // Personal side: the leak check and the safety plan
    // ------------------------------------------------------------------------------------------

    private static int widgets(Context context, String provider) {
        try {
            int[] ids = AppWidgetManager.getInstance(context).getAppWidgetIds(new ComponentName(context, provider));
            return ids == null ? 0 : ids.length;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static Bundle personalLeaks(Context context) {
        Bundle r = PlusCommands.ok();
        r.putBoolean("disguised", Utility.isDisguised(context));
        r.putBoolean("shelterLocked", AppLock.isShelterLocked());
        r.putInt("widgets", widgets(context, "net.typeblog.shelter.receivers.PlusWidget")
                + widgets(context, "net.typeblog.shelter.receivers.WorkAppsWidget"));
        int shortcuts = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            try {
                shortcuts = context.getSystemService(android.content.pm.ShortcutManager.class).getPinnedShortcuts().size();
            } catch (RuntimeException e) {
                // Unknown
            }
        }
        r.putInt("shortcuts", shortcuts);
        r.putBoolean("screenshotSync", SettingsManager.getInstance().getScreenshotSyncEnabled());
        boolean notifications = true;
        try {
            notifications = context.getSystemService(NotificationManager.class).areNotificationsEnabled();
        } catch (RuntimeException e) {
            // Unknown
        }
        r.putBoolean("notifications", notifications);
        r.putBoolean("contactsSearchBlocked", SettingsManager.getInstance().getBlockContactsSearchingEnabled());
        return r;
    }

    private static Bundle plan(Context context) {
        Bundle r = personalLeaks(context);
        r.putStringArray("done", array(Plus.getSet(PREF_PLAN)));
        r.putStringArray("steps", array(PLAN_STEPS));
        // How many apps outside the system can watch from the personal side
        int watching = 0;
        Bundle report = personalReport(context);
        for (String list : new String[]{"accessibility", "listeners", "admins", "remote", "stalkerware"}) {
            ArrayList<Bundle> items = report.getParcelableArrayList(list);
            if (items == null) continue;
            for (Bundle b : items) if (!b.getBoolean("system")) watching++;
        }
        r.putInt("watching", watching);
        r.putBoolean("watch", Plus.store().getBoolean(PREF_WATCH, false));
        return r;
    }

    private static Bundle planStep(Bundle args) {
        String step = args.getString("step");
        if (step == null) return PlusCommands.error("Missing argument: step");
        if (!PLAN_STEPS.contains(step)) return PlusCommands.error("step must be one of " + String.join(", ", PLAN_STEPS));
        Boolean done = bool(args, "done");
        if (done == null) return missing("done");
        Set<String> set = Plus.getSet(PREF_PLAN);
        if (done) set.add(step);
        else set.remove(step);
        Plus.putSet(PREF_PLAN, set);
        Bundle r = PlusCommands.ok();
        r.putStringArray("done", array(set));
        return r;
    }
}
