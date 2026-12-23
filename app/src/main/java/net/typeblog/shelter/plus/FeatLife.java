package net.typeblog.shelter.plus;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.ShizukuHelper;
import net.typeblog.shelter.util.Utility;

import org.json.JSONArray;
import org.json.JSONException;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

// Feature group: Contacts, files, two numbers, gig work and families (ideas 54-70 of list 3).
// Commands of this group are named "plus.<name>" (work profile) or "main.<name>" (personal side).
// Documented in docs/automation/life.md.
public final class FeatLife extends FeatureGroup {
    // ---- work profile ----
    public static final String CONTACTS_INFO = "plus.contactsInfo";
    public static final String CONTACTS_WRITE = "plus.contactsWrite";     // contacts (JSON), replace
    public static final String CONTACTS_CLEAR = "plus.contactsClear";
    public static final String BUSY_INFO = "plus.busyInfo";
    public static final String BUSY_WRITE = "plus.busyWrite";             // blocks (JSON)
    public static final String BUSY_CLEAR = "plus.busyClear";
    public static final String QUICK_SHARE = "plus.quickShare";           // on (optional)
    public static final String SIM_CHECK = "plus.simCheck";
    public static final String SIM_ALLOW = "plus.simAllowSms";            // package
    public static final String DRIVER_CHECK = "plus.driverCheck";         // package
    public static final String DRIVER_SETUP = "plus.driverSetup";         // package
    public static final String GAMES = "plus.games";
    public static final String OPEN_LIMIT = "plus.openLimit";             // package, opens (1 or more)
    public static final String OPEN_LIMIT_REMOVE = "plus.openLimitRemove"; // package
    public static final String MORE_TIME = "plus.moreTime";               // package, minutes and/or opens
    public static final String ASSISTED = "plus.assisted";                // (state only)
    public static final String ASSISTED_ON = "plus.assistedOn";
    public static final String ASSISTED_OFF = "plus.assistedOff";
    public static final String KIT_INFO = "plus.kitInfo";
    public static final String KIT_APPLY = "plus.kitApply";               // kit (JSON)
    public static final String KIT_LEAVE = "plus.kitLeave";

    // ---- personal side ----
    public static final String M_CONTACTS_CHOICE = "main.contactsChoice"; // keys, groups (optional)
    public static final String M_CONTACTS_SYNC = "main.contactsSync";
    public static final String M_BUSY_SYNC = "main.busySync";             // days, allDay (optional)
    public static final String M_P_LIMITS = "main.personalLimits";
    public static final String M_P_LIMIT = "main.personalLimit";          // package, minutes (1 or more)
    public static final String M_P_LIMIT_REMOVE = "main.personalLimitRemove"; // package
    public static final String M_P_BEDTIME = "main.personalBedtime";      // packages, from, to
    public static final String M_P_MORE = "main.personalMoreTime";        // package, minutes
    public static final String M_P_RELEASE = "main.personalReleaseAll";
    public static final String M_P_CHECK = "main.personalCheck";
    public static final String M_HELPER = "main.helperShortcut";          // name, number
    public static final String M_DRIVER_BATTERY = "main.driverBattery";   // package, on (optional)

    // Actions of this group's alarms and broadcasts (PlusReceiver)
    private static final String ACTION_PREFIX = "net.typeblog.shelter.plus.LIFE.";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    @Override
    public Bundle handleWork(Context context, String method, Bundle args) {
        switch (method) {
            case CONTACTS_INFO:
                return LifeContacts.info(context);
            case CONTACTS_WRITE: {
                String json = args.getString("contacts");
                if (json == null) return PlusCommands.error("Missing argument: contacts");
                boolean replace = args.getBoolean("replace", true);
                if (args.getBoolean("background", false)) {
                    // Sent by an automation app through the personal side: nobody waits for it,
                    // so a job does the writing (plus.contactsInfo tells how it went)
                    return queued(LifeJob.queue(context.getApplicationContext(), LifeJob.JOB_CONTACTS, json, replace));
                }
                return LifeContacts.write(context, json, replace);
            }
            case CONTACTS_CLEAR:
                return LifeContacts.clear(context);
            case BUSY_INFO:
                return LifeBusy.info(context);
            case BUSY_WRITE: {
                String json = args.getString("blocks");
                if (json == null) return PlusCommands.error("Missing argument: blocks");
                if (args.getBoolean("background", false)) {
                    return queued(LifeJob.queue(context.getApplicationContext(), LifeJob.JOB_BUSY, json, true));
                }
                return LifeBusy.write(context, json);
            }
            case BUSY_CLEAR:
                return LifeBusy.clear(context);
            case QUICK_SHARE:
                return LifeChecks.quickShare(context, args);
            case SIM_CHECK:
                return LifeChecks.simCheck(context);
            case SIM_ALLOW:
                return LifeChecks.simAllow(context, args.getString("package"));
            case DRIVER_CHECK:
                return LifeChecks.driverCheck(context, args.getString("package"));
            case DRIVER_SETUP:
                return LifeChecks.driverSetup(context, args.getString("package"));
            case GAMES:
                return LifeChecks.games(context);
            case OPEN_LIMIT:
                if (!args.containsKey("opens")) return PlusCommands.error("Missing argument: opens");
                // Lifting a limit gives a paused app back, so it is a command of its own, behind
                // the app lock
                if (args.getInt("opens") < 1) {
                    return PlusCommands.error("opens must be 1 or more; " + OPEN_LIMIT_REMOVE + " lifts the limit");
                }
                return Focus.setOpenLimit(context, args.getString("package"), args.getInt("opens"));
            case OPEN_LIMIT_REMOVE:
                return Focus.setOpenLimit(context, args.getString("package"), 0);
            case MORE_TIME:
                return Focus.grantMore(context, args.getString("package"), args.getInt("minutes", 0),
                        args.getInt("opens", 0));
            case ASSISTED: {
                Bundle r = PlusCommands.ok();
                r.putBoolean("on", LifeChecks.assistedOn());
                r.putStringArrayList("missing", LifeChecks.assistedMissing());
                return r;
            }
            case ASSISTED_ON:
                return LifeChecks.assisted(context, true);
            case ASSISTED_OFF:
                return LifeChecks.assisted(context, false);
            case KIT_INFO:
                return LifeKit.info(context);
            case KIT_APPLY:
                return LifeKit.apply(context, args.getString("kit"));
            case KIT_LEAVE:
                return LifeKit.leave(context);
            default:
                return null;
        }
    }

    @Override
    public Bundle handleMain(Context context, String method, Bundle args) {
        if (args == null) args = new Bundle();
        switch (method) {
            case M_CONTACTS_CHOICE: {
                // Read, or (with "keys" and/or "groups") replace, the chosen people and labels
                if (args.containsKey("keys")) Plus.putSet(LifeContacts.PREF_KEYS, Plus.setOf(strings(args, "keys")));
                if (args.containsKey("groups")) Plus.putSet(LifeContacts.PREF_GROUPS, Plus.setOf(strings(args, "groups")));
                Bundle r = PlusCommands.ok();
                r.putStringArray("keys", Plus.toArray(Plus.getSet(LifeContacts.PREF_KEYS)));
                r.putStringArray("groups", Plus.toArray(Plus.getSet(LifeContacts.PREF_GROUPS)));
                r.putLong("last", Plus.store().getLong(LifeContacts.PREF_LAST, 0));
                r.putBoolean("canRead", LifeContacts.canRead(context));
                return r;
            }
            case M_CONTACTS_SYNC: {
                if (!LifeContacts.canRead(context)) return PlusCommands.error(context.getString(R.string.life_contacts_read_first));
                try {
                    JSONArray contacts = LifeContacts.readChosen(context);
                    if (!sendToWork(context, CONTACTS_WRITE, queuedWrite("contacts", contacts))) {
                        return PlusCommands.error(context.getString(R.string.work_profile_unreachable));
                    }
                    // When they were last sent; plus.contactsInfo tells when they were written
                    Plus.store().setLong(LifeContacts.PREF_LAST, System.currentTimeMillis());
                    Bundle r = PlusCommands.ok();
                    r.putInt("count", contacts.length());
                    r.putBoolean("queued", true);
                    return r;
                } catch (JSONException | RuntimeException e) {
                    return PlusCommands.error(e.toString());
                }
            }
            case M_BUSY_SYNC: {
                if (!LifeBusy.canRead(context)) return PlusCommands.error(context.getString(R.string.life_busy_read_first));
                try {
                    int days = args.getInt("days", Plus.store().getInt(LifeBusy.PREF_DAYS, 14));
                    boolean allDay = args.getBoolean("allDay", Plus.store().getBoolean(LifeBusy.PREF_ALL_DAY, false));
                    JSONArray blocks = LifeBusy.readBlocks(context, days, allDay);
                    if (!sendToWork(context, BUSY_WRITE, queuedWrite("blocks", blocks))) {
                        return PlusCommands.error(context.getString(R.string.work_profile_unreachable));
                    }
                    Plus.store().setLong(LifeBusy.PREF_LAST, System.currentTimeMillis());
                    Bundle r = PlusCommands.ok();
                    r.putInt("count", blocks.length());
                    r.putBoolean("queued", true);
                    return r;
                } catch (JSONException | RuntimeException e) {
                    return PlusCommands.error(e.toString());
                }
            }
            case M_P_LIMITS:
                return LifePersonal.get(context);
            case M_P_LIMIT:
                if (!args.containsKey("minutes")) return PlusCommands.error("Missing argument: minutes");
                // Lifting a limit gives a paused app back, so it is a command of its own, behind
                // the app lock
                if (args.getInt("minutes") < 1) {
                    return PlusCommands.error("minutes must be 1 or more; " + M_P_LIMIT_REMOVE + " lifts the limit");
                }
                return LifePersonal.setLimit(context, args.getString("package"), args.getInt("minutes"));
            case M_P_LIMIT_REMOVE:
                return LifePersonal.setLimit(context, args.getString("package"), 0);
            case M_P_BEDTIME:
                if (!args.containsKey("from")) return PlusCommands.error("Missing argument: from");
                return LifePersonal.setBedtime(context, args.getStringArray("packages"), args.getInt("from", -1),
                        args.getInt("to", -1));
            case M_P_MORE:
                return LifePersonal.grantMore(context, args.getString("package"), args.getInt("minutes", 0));
            case M_P_RELEASE:
                return LifePersonal.releaseAll(context);
            case M_P_CHECK:
                LifePersonal.check(context);
                return LifePersonal.get(context);
            case M_HELPER: {
                // "number" is a text argument: sent as text (--es, or a JSON string) it arrives
                // exactly as sent. Sent as a number (--ei, --el or a JSON number) it may have lost
                // a leading 0 (07700 900123 would dial 7700900123). Rather no button than one that
                // calls a wrong number.
                Object number = args.get("number");
                if (number instanceof Number) {
                    return PlusCommands.error(context.getString(R.string.life_helper_number_as_text));
                }
                return LifeHelper.pinCallShortcut(context, args.getString("name"),
                        number == null ? null : String.valueOf(number));
            }
            case M_DRIVER_BATTERY:
                return driverBatteryCommand(context, args);
            default:
                return null;
        }
    }

    // A list argument: a JSON array (in "args"), or one text with commas. A single number is
    // taken as text too ("groups" is not a text argument for every command, see textArgs()).
    private static String[] strings(Bundle args, String key) {
        Object v = args.get(key);
        if (v instanceof String[]) return (String[]) v;
        if (v == null) return new String[0];
        String text = String.valueOf(v).trim();
        if (text.isEmpty()) return new String[0];
        return text.split("\\s*,\\s*");
    }

    // The arguments of plus.contactsWrite / plus.busyWrite for a copy that a background job in the
    // work profile writes (plus.busyWrite always replaces; it does not read "replace")
    private static Bundle queuedWrite(String key, JSONArray data) {
        Bundle a = new Bundle();
        a.putString(key, data.toString());
        a.putBoolean("replace", true);
        a.putBoolean("background", true);
        return a;
    }

    // Personal side, for automation apps (the context is then an activity): run a command of this
    // group in the work profile without waiting for the answer
    static boolean sendToWork(Context context, String method, Bundle args) {
        try {
            Intent intent = new Intent(net.typeblog.shelter.ui.DummyActivity.RUN_COMMAND);
            Utility.transferIntentToProfile(context, intent);
            intent.putExtra("method", method);
            intent.putExtra("args", args);
            intent.putExtra("quiet", true);
            Utility.attachLink(context, intent);
            if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            DebugLog.e("Life: could not reach the work profile for " + method, e);
            return false;
        }
    }

    // A background copy was handed to LifeJob (error: what went wrong, or null)
    private static Bundle queued(String error) {
        if (error != null) return PlusCommands.error(error);
        Bundle r = PlusCommands.ok();
        r.putBoolean("queued", true);
        return r;
    }

    // ---- access (Api.access, Api.wakesApps) ----

    // Always "delete or expose data", whatever the arguments
    private static final Set<String> DANGEROUS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            // Delete or overwrite the copies (writing replaces or changes them at will)
            CONTACTS_CLEAR, CONTACTS_WRITE, BUSY_CLEAR, BUSY_WRITE,
            // Grant permissions; lift the "internet only while open" block and the limits
            SIM_ALLOW, DRIVER_SETUP,
            // Weaken the assisted space
            ASSISTED_OFF,
            // A kit names the apps "leave" removes with their data; leaving removes them
            KIT_APPLY, KIT_LEAVE,
            // Through Shizuku's shell, without the system dialog the user would see: Android
            // keeps one battery exemption list for the whole phone, so it reaches the personal
            // copy of the app too (and taking one away can stop an app working in the
            // background)
            M_DRIVER_BATTERY)));

    // Unfreeze or unpause apps. Any change to bedtime can end it for some apps right away.
    private static final Set<String> WAKING = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            DRIVER_SETUP, MORE_TIME, OPEN_LIMIT_REMOVE, M_P_MORE, M_P_RELEASE, M_P_LIMIT_REMOVE, M_P_BEDTIME)));

    @Override
    public Set<String> dangerousCommands() {
        return DANGEROUS;
    }

    @Override
    public boolean isDangerous(String method, Bundle args) {
        switch (method) {
            case QUICK_SHARE:
                // Showing the share entry opens a way for work files into the personal profile.
                // Reading (no "on") and hiding (on=false) are harmless; anything else counts as
                // showing.
                return args.containsKey("on") && !Boolean.FALSE.equals(args.get("on"));
            case M_CONTACTS_CHOICE:
                // Choosing more people hands them to every work app that may read contacts. A
                // change cannot be told from a narrowing here, so any change counts; reading the
                // choice (opaque keys and label ids) is harmless.
                return args.containsKey("keys") || args.containsKey("groups");
            default:
                return DANGEROUS.contains(method);
        }
    }

    @Override
    public Set<String> wakingCommands() {
        return WAKING;
    }

    // JSON data sent as one text. ("number", "keys" and "contacts" are text for every command
    // already. "groups" is not added: plus.away reads it as a switch, and this group takes a
    // number there as one label id.)
    private static final Set<String> TEXT = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "blocks", "kit")));

    @Override
    public Set<String> textArgs() {
        return TEXT;
    }

    // Waits for Shizuku's answer, so it runs on a thread of its own when an automation app sends it
    private static final Set<String> SLOW = Collections.singleton(M_DRIVER_BATTERY);

    @Override
    public Set<String> slowCommands() {
        return SLOW;
    }

    // Personal side: daily limits and bedtime of personal apps, forgotten when one of them is
    // uninstalled
    private static final Set<String> APP_SETTINGS = new HashSet<>(Arrays.asList(
            LifePersonal.PREF_LIMITS, LifePersonal.PREF_BED_APPS));

    @Override
    public Set<String> appSettings(Context context) {
        return Utility.isProfileOwner(context) ? Collections.<String>emptySet() : APP_SETTINGS;
    }

    // ---- work profile watcher: opens per day ----

    // Opens per day count each time a limited app comes on screen: the watcher must follow the
    // screen (needs usage access in the work profile). Focus.setOpenLimit calls Watch.sync.
    @Override
    public boolean wantsForeground() {
        return !Focus.openLimits().isEmpty();
    }

    @Override
    public void watcherReasons(java.util.Set<Integer> titles) {
        if (wantsForeground()) titles.add(R.string.life_opens);
    }

    @Override
    public void onScreenChanged(Context context, Set<String> onScreen) {
        Focus.onScreenChanged(context, onScreen);
    }

    @Override
    public void onAppLeft(Context context, String pkg) {
        Focus.onAppLeft(pkg);
    }

    // ---- alarms ----

    // The personal side's alarms pause and give back personal apps through Shizuku, which answers
    // a moment later. PlusReceiver holds these broadcasts open until onAlarm returns, so that
    // Android does not stop Shelter before Shizuku has done it.
    private static final Set<String> ASYNC = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            LifePersonal.ACTION_CHECK, LifePersonal.ACTION_MIDNIGHT, LifePersonal.ACTION_BED,
            LifePersonal.ACTION_GIVE_BACK)));
    // How long such an alarm waits for Shizuku (PlusReceiver lets go after 40 seconds anyway)
    private static final long ASYNC_WAIT = 30_000L;

    @Override
    public Set<String> asyncAlarms() {
        return ASYNC;
    }

    @Override
    public void onReschedule(Context context) {
        // Work profile: copies that were cut short start again. Personal side: limits and bedtime.
        if (Utility.isProfileOwner(context)) LifeJob.resume(context);
        else LifePersonal.reschedule(context);
    }

    @Override
    public boolean onAlarm(Context context, String action, Intent intent) {
        if (!action.startsWith(ACTION_PREFIX)) return false;
        if (Utility.isProfileOwner(context)) {
            if (LifeKit.ACTION_REMOVED.equals(action)) LifeKit.onRemoved(context, intent);
            return true;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) return LifePersonal.onAlarm(context, action);
        // One of ASYNC, on PlusReceiver's thread
        return LifePersonal.onAlarmAndWait(context, action, ASYNC_WAIT);
    }

    // ---- keeping the copies up to date (personal side) ----

    // "Keep them up to date": copy again when Shelter or the page opens and the last copy is older
    public static final long AUTO_AFTER = 12 * 3600_000L;
    // How long a copy waits for Shelter's main screen to reach the work profile
    private static final long WORK_WAIT = 20_000L;
    private static final AtomicBoolean sAutoCopying = new AtomicBoolean(false);
    private static final Object GONE = new Object();

    // Quick (settings and a permission check only), for the main thread
    public static boolean contactsDue(Context context, long now) {
        return Plus.store().getBoolean(LifeContacts.PREF_AUTO, false)
                && now - Plus.store().getLong(LifeContacts.PREF_LAST, 0) > AUTO_AFTER
                && !(Plus.getSet(LifeContacts.PREF_KEYS).isEmpty() && Plus.getSet(LifeContacts.PREF_GROUPS).isEmpty())
                && LifeContacts.canRead(context);
    }

    public static boolean busyDue(Context context, long now) {
        return Plus.store().getBoolean(LifeBusy.PREF_AUTO, false)
                && now - Plus.store().getLong(LifeBusy.PREF_LAST, 0) > AUTO_AFTER
                && LifeBusy.canRead(context);
    }

    // A copy started when the main screen opened is still under way (the page then waits)
    public static boolean autoCopying() {
        return sAutoCopying.get();
    }

    // Shelter's main screen came to the front: copy contacts and busy times again if they are due,
    // so they stay up to date without opening the Second phone life page
    @Override
    public void onMainOpened(Activity activity) {
        Context app = activity.getApplicationContext();
        long now = System.currentTimeMillis();
        boolean contacts = contactsDue(app, now), busy = busyDue(app, now);
        if (!contacts && !busy) return;
        if (!sAutoCopying.compareAndSet(false, true)) return;
        WeakReference<Activity> screen = new WeakReference<>(activity);
        new Thread(() -> {
            try {
                autoCopy(app, screen, contacts, busy);
            } catch (RuntimeException e) {
                DebugLog.e("Life: keeping the copies up to date failed", e);
            } finally {
                sAutoCopying.set(false);
            }
        }, "Life copies").start();
    }

    // On a thread of its own: wait until the main screen has reached the work profile, then read
    // what is due here and hand it over; a background job there writes it. Nothing counts as
    // copied unless it was handed over, so the next opening tries again.
    private static void autoCopy(Context app, WeakReference<Activity> screen, boolean contacts, boolean busy) {
        IShelterService work = waitForWork(screen);
        if (work == null) return;
        if (contacts) {
            try {
                Bundle r = work.call(CONTACTS_WRITE, queuedWrite("contacts", LifeContacts.readChosen(app)));
                if (r != null && r.getBoolean("ok")) {
                    Plus.store().setLong(LifeContacts.PREF_LAST, System.currentTimeMillis());
                } else {
                    DebugLog.d("Life: contacts not copied: " + (r == null ? "no answer" : r.getString("error")));
                }
            } catch (Exception e) {
                DebugLog.e("Life: could not copy the contacts", e);
            }
        }
        if (busy) {
            try {
                int days = Plus.store().getInt(LifeBusy.PREF_DAYS, 14);
                boolean allDay = Plus.store().getBoolean(LifeBusy.PREF_ALL_DAY, false);
                Bundle r = work.call(BUSY_WRITE, queuedWrite("blocks", LifeBusy.readBlocks(app, days, allDay)));
                if (r != null && r.getBoolean("ok")) {
                    Plus.store().setLong(LifeBusy.PREF_LAST, System.currentTimeMillis());
                } else {
                    DebugLog.d("Life: busy times not copied: " + (r == null ? "no answer" : r.getString("error")));
                }
            } catch (Exception e) {
                DebugLog.e("Life: could not copy the busy times", e);
            }
        }
    }

    // The main screen's link to the work profile once it is there. Null if the screen closed
    // first, or after WORK_WAIT (the work profile may be off).
    private static IShelterService waitForWork(WeakReference<Activity> screen) {
        long end = SystemClock.elapsedRealtime() + WORK_WAIT;
        while (SystemClock.elapsedRealtime() < end) {
            final Object[] answer = {null};
            final CountDownLatch looked = new CountDownLatch(1);
            MAIN.post(() -> {
                try {
                    Activity a = screen.get();
                    answer[0] = a == null || a.isFinishing() || a.isDestroyed() ? GONE
                            : net.typeblog.shelter.ui.LifePage.workServiceOf(a);
                } finally {
                    looked.countDown();
                }
            });
            try {
                if (looked.await(2, TimeUnit.SECONDS)) {
                    if (answer[0] == GONE) return null;
                    if (answer[0] instanceof IShelterService) return (IShelterService) answer[0];
                }
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        DebugLog.d("Life: the work profile was not reached, the copies wait for the next time");
        return null;
    }

    // ---- battery saving for driver apps (personal side, Shizuku) ----

    // Personal side: the apps Shelter itself took off battery optimisation here. Shelter only
    // gives back an exemption it gave: one the user chose in Settings may be meant for the
    // personal copy of the app. Not "plus_": it describes this phone, not a setting to back up.
    static final String PREF_DRIVER_EXEMPT = "life_driver_exempt";

    // Take an app off battery optimisation (on = true) or put it back, through Shizuku. Android
    // keeps one list for both profiles, so this reaches the work copy too. Call on the main
    // thread; done runs on the main thread.
    public static void driverBattery(String pkg, boolean on, ShizukuHelper.InstallCallback done) {
        ShizukuHelper.runInShell((on ? "battery exemption for " : "battery saving again for ") + pkg,
                shell -> shell.setPowerAllowlisted(pkg, on), 30_000L, (ok, output) -> {
                    if (ok) {
                        Set<String> given = Plus.getSet(PREF_DRIVER_EXEMPT);
                        if (on) given.add(pkg);
                        else given.remove(pkg);
                        Plus.putSet(PREF_DRIVER_EXEMPT, given);
                    }
                    done.onResult(ok, output);
                });
    }

    // Is the app installed in the work profile (frozen or not)? Asked through the launcher
    // service, which may look into this user's own profiles. Android 7 can only tell for apps
    // that are not frozen.
    private static boolean inWorkProfile(Context context, String pkg) {
        try {
            android.os.UserHandle work = AppCareShell.workHandle(context);
            android.content.pm.LauncherApps launcher = context.getSystemService(android.content.pm.LauncherApps.class);
            if (work == null || launcher == null) return false;
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                android.content.pm.ApplicationInfo info = launcher.getApplicationInfo(pkg,
                        android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES, work);
                return info != null && (info.flags & android.content.pm.ApplicationInfo.FLAG_INSTALLED) != 0;
            }
            return launcher.isPackageEnabled(pkg, work);
        } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    // main.driverBattery. From an automation app it runs on a thread of its own (slowCommands)
    // and waits for Shizuku's answer.
    private static Bundle driverBatteryCommand(Context context, Bundle args) {
        String pkg = args.getString("package");
        if (pkg == null || pkg.trim().isEmpty()) return PlusCommands.error("Missing argument: package");
        final String name = pkg.trim();
        Object on = args.get("on");
        if (on != null && !(on instanceof Boolean)) return PlusCommands.error("on must be true or false");
        final boolean exempt = on == null || (Boolean) on;
        // Only for work apps (the driver apps this is for), never for any app of the phone
        if (!inWorkProfile(context, name)) {
            return PlusCommands.error(name + " is not an app of the work profile"
                    + (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O ? " (or it is frozen)" : ""));
        }
        PowerManager power = context.getSystemService(PowerManager.class);
        boolean exemptNow = power != null && power.isIgnoringBatteryOptimizations(name);
        boolean ours = Plus.getSet(PREF_DRIVER_EXEMPT).contains(name);
        if (exempt && exemptNow) {
            // Exempt already (by the user in Settings, or by Shelter): nothing to do, and an
            // exemption Shelter did not give does not become Shelter's to take away
            Bundle r = PlusCommands.ok();
            r.putBoolean("batteryUnrestricted", true);
            return r;
        }
        if (!exempt) {
            if (!exemptNow) {
                // Optimised already (the user may have changed it in Settings): only forgotten
                if (ours) {
                    Set<String> given = Plus.getSet(PREF_DRIVER_EXEMPT);
                    given.remove(name);
                    Plus.putSet(PREF_DRIVER_EXEMPT, given);
                }
                Bundle r = PlusCommands.ok();
                r.putBoolean("batteryUnrestricted", false);
                return r;
            }
            if (!ours) {
                return PlusCommands.error("Shelter only takes away a battery exemption it gave itself. "
                        + "Change this app on its battery page in Settings.");
            }
            if ("unrestricted".equals(Plus.getObject(AppCareShell.PREF_BACKGROUND).optString(name))) {
                return PlusCommands.error("App care keeps this app unrestricted too: "
                        + "use main.background with mode=default");
            }
        }
        if (!LifePersonal.shizukuReady()) {
            return PlusCommands.error(context.getString(R.string.life_driver_battery_needs_shizuku));
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            // Not through the automation door (which uses a thread): cannot wait here
            driverBattery(name, exempt, (ok, output) -> { });
            Bundle r = PlusCommands.ok();
            r.putBoolean("started", true);
            return r;
        }
        final boolean[] worked = {false};
        final String[] output = {""};
        final CountDownLatch answered = new CountDownLatch(1);
        MAIN.post(() -> driverBattery(name, exempt, (ok, out) -> {
            worked[0] = ok;
            output[0] = out == null ? "" : out.trim();
            answered.countDown();
        }));
        try {
            if (!answered.await(40, TimeUnit.SECONDS)) return PlusCommands.error("Shizuku did not answer");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PlusCommands.error("Interrupted");
        }
        if (!worked[0]) {
            return PlusCommands.error(context.getString(R.string.life_driver_battery_failed,
                    output[0].isEmpty() ? "?" : output[0]));
        }
        Bundle r = PlusCommands.ok();
        r.putBoolean("batteryUnrestricted", power != null && power.isIgnoringBatteryOptimizations(name));
        return r;
    }
}
