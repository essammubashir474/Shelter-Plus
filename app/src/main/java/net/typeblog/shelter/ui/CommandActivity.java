package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.Api;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.plus.PlusConditionsMain;
import net.typeblog.shelter.plus.Updater;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.AppLock;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

// The door for automation apps (MacroDroid, Tasker, Automate, adb): runs one command of the
// automation API (plus/Api.java, docs/AUTOMATION.md) and broadcasts the answer. Has no screen;
// it only stays until the work profile has answered, or until the lock was answered.
public class CommandActivity extends Activity {
    private static final int REQUEST_WORK = 0x5e1;

    private String mCommand, mRequestId;
    // The command as the caller named it (main.group runs setFrozen under the hood)
    private String mAsked;
    private Bundle mArgs;
    private boolean mDone = false;
    // The app that sent the command, as Android names it (null: not known), and whether the
    // answer must not go to everyone (a delete/expose command): see Api.sendResult
    private String mCaller;
    private boolean mPrivate = false;

    // Switches of the personal side that automation apps may flip (main.setBool)
    private static final Set<String> MAIN_BOOLS = new HashSet<>(Arrays.asList(
            ListStyle.PREF_GRID, ListStyle.PREF_COMPACT, ListStyle.PREF_SWIPE, ListStyle.PREF_GREY,
            ListStyle.PREF_HAPTICS, ListStyle.PREF_SOUNDS, ListStyle.PREF_EGG, ListStyle.PREF_SIMPLE,
            net.typeblog.shelter.plus.Seasons.PREF, Updater.PREF_AUTO, QuarantinePage.PREF_STRIP_LOCATION,
            Api.PREF_EVENTS));

    // Commands that only the owner may send while a kids mode is on: they switch modes, or could
    // end the kids mode later (a changed or deleted mode, the calendar mode, a new, changed or
    // deleted rule, an import).
    // The work side refuses them (kidsLocked) unless the owner unlocked the phone first.
    // The feature groups add their own (FeatureGroup.kidsOwnerCommands).
    private static final Set<String> KIDS_OWNER = new HashSet<>(Arrays.asList(
            PlusCommands.MODE_APPLY, PlusCommands.MODE_PUT, PlusCommands.MODE_DELETE,
            PlusCommands.F_CALENDAR, PlusCommands.R_PUT, PlusCommands.R_DELETE, PlusCommands.IMPORT));

    private static boolean ownerOnlyInKids(String command) {
        return KIDS_OWNER.contains(command) || net.typeblog.shelter.plus.Features.isKidsOwnerCommand(command);
    }
    // The owner was already asked for this request
    private boolean mOwnerAsked = false;

    // ---- slow commands (main.updateCheck, FeatureGroup.slowCommands) ----
    // They run on a thread of their own. The answer goes to whichever copy of this screen is
    // waiting for it (Android may recreate the screen meanwhile); if none is, it is sent from
    // here. All of this is touched on the main thread only.
    private static final Map<String, CommandActivity> sSlowWaiting = new HashMap<>();
    // Still working on these
    private static final Set<String> sSlowRunning = new HashSet<>();
    // Answers already sent while no screen was waiting (a recreated screen then just closes)
    private static final Set<String> sSlowSent = new HashSet<>();
    private String mSlowToken = null;

    private interface SlowWork {
        Bundle run() throws Exception;
    }

    private void runSlow(SlowWork work) {
        final String token = java.util.UUID.randomUUID().toString();
        mSlowToken = token;
        sSlowWaiting.put(token, this);
        sSlowRunning.add(token);
        final android.content.Context app = getApplicationContext();
        final String asked = mAsked == null ? "" : mAsked;
        final String request = mRequestId;
        final boolean isPrivate = mPrivate;
        final String caller = mCaller;
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Bundle r;
            try {
                r = work.run();
            } catch (Exception e) {
                DebugLog.e("API: " + asked + " failed", e);
                r = PlusCommands.error(e.toString());
            }
            final Bundle answer = r != null ? r : PlusCommands.error("Unknown command " + asked);
            main.post(() -> {
                sSlowRunning.remove(token);
                CommandActivity waiting = sSlowWaiting.remove(token);
                if (waiting != null && !waiting.isDestroyed()) {
                    waiting.done(answer);
                } else {
                    // Nobody on screen waits for it: answer the automation app from here
                    Api.sendResult(app, asked, request, answer, isPrivate, caller);
                    if (sSlowSent.size() > 20) sSlowSent.clear();
                    sSlowSent.add(token);
                }
            });
        }, "Shelter API").start();
        letTouchesThrough();
    }

    // A slow command can take up to a minute. This screen stays meanwhile (it keeps Shelter
    // running at full speed), but it must not take the user's taps: they go to the app below.
    // Android 12 and later only let taps through another app's window when it is fully
    // transparent, so it is made so. Back still closes it; the answer is then sent anyway.
    private void letTouchesThrough() {
        android.view.Window window = getWindow();
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
        android.view.WindowManager.LayoutParams params = window.getAttributes();
        params.alpha = 0f;
        window.setAttributes(params);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Never keep a closed screen around; a recreated one takes over (see onCreate)
        if (mSlowToken != null && sSlowWaiting.get(mSlowToken) == this) sSlowWaiting.remove(mSlowToken);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            // Recreated (rotation) while waiting: the answer still arrives here
            mCommand = savedInstanceState.getString("command");
            mAsked = savedInstanceState.getString("asked", mCommand);
            mRequestId = savedInstanceState.getString("request");
            mArgs = savedInstanceState.getBundle("args");
            mSlowToken = savedInstanceState.getString("slow");
            mOwnerAsked = savedInstanceState.getBoolean("ownerAsked", false);
            mCaller = savedInstanceState.getString("caller");
            // Unknown: the safe side
            mPrivate = savedInstanceState.getBoolean("private", true);
            if (mSlowToken != null) {
                if (sSlowSent.remove(mSlowToken)) {
                    // Answered while the screen was being recreated
                    mDone = true;
                    finish();
                } else if (sSlowRunning.contains(mSlowToken)) {
                    sSlowWaiting.put(mSlowToken, this);
                    letTouchesThrough();
                } else {
                    // Shelter was restarted meanwhile: the work was lost
                    done(PlusCommands.error("Shelter was restarted before the answer was ready. Send the command again."));
                }
            }
            return;
        }
        Intent in = getIntent();
        mCommand = in.getStringExtra(Api.EXTRA_COMMAND);
        mAsked = mCommand;
        mRequestId = in.getStringExtra(Api.EXTRA_REQUEST);
        mCaller = callerPackage();
        // By the name until the arguments are known (then again below)
        mPrivate = Api.isPrivateAnswer(mCommand, null);
        if (Utility.isProfileOwner(this)) {
            // Automation apps talk to the personal side; it passes work commands on
            finish();
            return;
        }
        if (!Api.allowed()) {
            Toast.makeText(this, R.string.api_not_allowed, Toast.LENGTH_LONG).show();
            done(PlusCommands.error(getString(R.string.api_not_allowed)));
            return;
        }
        if (!LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_HAS_SETUP)) {
            done(PlusCommands.error(getString(R.string.work_profile_not_found)));
            return;
        }
        try {
            mArgs = Api.argsFrom(in);
        } catch (IllegalArgumentException e) {
            done(PlusCommands.error(e.getMessage()));
            return;
        }
        // Judged once, on the request as it came (later steps add arguments of their own)
        mPrivate = Api.isPrivateAnswer(mCommand, mArgs);
        switch (Api.access(mCommand, mArgs)) {
            case UNKNOWN:
                done(PlusCommands.error("No command given (extra \"command\")"));
                return;
            case NEVER:
                done(PlusCommands.error(mCommand + " is not available to other apps"));
                return;
            case DANGEROUS:
                if (!Api.dangerousAllowed()) {
                    done(PlusCommands.error(getString(R.string.api_dangerous_off)));
                    return;
                }
                break;
            default:
                break;
        }
        String invalid = Api.validate(mCommand, mArgs);
        if (invalid != null) {
            done(PlusCommands.error(invalid));
            return;
        }
        if (PlusCommands.MODE_APPLY.equals(mCommand)) mArgs.putBoolean("automation", true);

        // Leaving a kids mode, or changing what could end it, needs the owner, every time
        if (ownerOnlyInKids(mCommand) && PlusConditionsMain.kidsMode() && AppLock.isAvailable(this)) {
            askOwner(null);
            return;
        }
        // Waking work apps is behind the same check as opening them
        if (Api.wakesApps(mCommand, mArgs) && AppLock.isLaunchLocked() && !AppLock.recentlyUnlocked()) {
            AppLock.authenticate(this, getString(R.string.app_lock_launch_title), this::run,
                    () -> done(PlusCommands.error(getString(R.string.api_lock_refused))));
            return;
        }
        run();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("command", mCommand);
        outState.putString("asked", mAsked);
        outState.putString("request", mRequestId);
        outState.putBundle("args", mArgs);
        outState.putString("slow", mSlowToken);
        outState.putBoolean("ownerAsked", mOwnerAsked);
        outState.putString("caller", mCaller);
        outState.putBoolean("private", mPrivate);
    }

    // The app that sent this command, as Android names it: the caller when this screen was
    // started for a result, otherwise the app that started it. Not when the intent names a
    // referrer itself (any app can write that). null: not known.
    private String callerPackage() {
        try {
            String calling = getCallingPackage();
            if (calling != null && !calling.isEmpty()) return calling;
            Intent in = getIntent();
            if (in.hasExtra(Intent.EXTRA_REFERRER) || in.hasExtra(Intent.EXTRA_REFERRER_NAME)) return null;
            android.net.Uri referrer = getReferrer();
            if (referrer != null && "android-app".equals(referrer.getScheme())) {
                String host = referrer.getHost();
                if (host != null && !host.isEmpty()) return host;
            }
        } catch (RuntimeException e) {
            DebugLog.d("API: could not tell which app sent the command: " + e);
        }
        return null;
    }

    private void run() {
        DebugLog.d("API: " + mCommand + " (from another app)");
        // A private event of this request may come back before its answer (Api.emit)
        if (mPrivate) Api.privateRequestRuns(mCaller);
        if (mCommand.startsWith("main.")) {
            runMain();
            return;
        }
        Intent work = new Intent(DummyActivity.RUN_COMMAND);
        try {
            Utility.transferIntentToProfile(this, work);
        } catch (RuntimeException e) {
            done(PlusCommands.error(getString(R.string.work_profile_unreachable)));
            return;
        }
        work.putExtra("method", mCommand);
        work.putExtra("args", mArgs);
        work.putExtra("quiet", true);
        Utility.attachLink(this, work);
        try {
            startActivityForResult(work, REQUEST_WORK);
        } catch (RuntimeException e) {
            done(PlusCommands.error(getString(R.string.work_profile_unreachable)));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_WORK) return;
        Bundle result = data != null ? data.getBundleExtra("result") : null;
        // The work side knows best whether a kids mode is on (this side's copy can be old):
        // if it refused for that reason, ask the owner and send the command once more
        if (result != null && result.getBoolean("kidsLocked", false) && ownerOnlyInKids(mCommand)
                && !mOwnerAsked && !isFinishing() && AppLock.isAvailable(this)) {
            askOwner(result);
            return;
        }
        done(result != null ? result : PlusCommands.error(getString(R.string.work_profile_unreachable)));
    }

    // Shelter's lock for a command only the owner may send in a kids mode; then sends it on the
    // owner's behalf. refused: the work side's answer to give if the lock is not answered (null:
    // a refusal made here, with kidsLocked=true like the work side's).
    private void askOwner(@Nullable Bundle refused) {
        mOwnerAsked = true;
        String title = getString(PlusCommands.MODE_APPLY.equals(mCommand)
                ? R.string.modes_kids_leave : R.string.modes_kids_owner_title);
        AppLock.authenticate(this, title, () -> {
            mArgs.putBoolean("owner", true);
            run();
        }, () -> {
            if (refused != null) {
                done(refused);
                return;
            }
            Bundle r = PlusCommands.error(getString(PlusCommands.MODE_APPLY.equals(mCommand)
                    ? R.string.modes_kids_locked : R.string.api_lock_refused));
            r.putBoolean("kidsLocked", true);
            done(r);
        });
    }

    // ---- commands the personal side answers itself ----
    private void runMain() {
        LocalStorageManager storage = LocalStorageManager.getInstance();
        switch (mCommand) {
            case "main.status": {
                Bundle r = PlusCommands.ok();
                r.putString("mode", PlusConditionsMain.mode());
                r.putBoolean("kids", PlusConditionsMain.kidsMode());
                r.putBoolean("focus", PlusConditionsMain.focusRunning());
                r.putLong("focusUntil", PlusConditionsMain.focusUntil());
                r.putLong("minutesToday", PlusConditionsMain.minutesToday());
                r.putString("notificationCounts", storage.getString(PlusConditionsMain.PREF_COUNTS, "{}"));
                r.putString("version", Updater.currentVersion(this));
                r.putInt("apiVersion", Api.VERSION);
                r.putBoolean("dangerousAllowed", Api.dangerousAllowed());
                r.putBoolean("eventsOn", storage.getBoolean(Api.PREF_EVENTS, true));
                r.putBoolean("receiversOnly", Api.receiversRestricted());
                r.putBoolean("link", net.typeblog.shelter.util.SettingsManager.getInstance().getScreenshotSyncEnabled());
                done(r);
                return;
            }
            case Api.CMD_RECEIVERS: {
                // Who may receive answers and events, and which app Shelter saw sending this
                Bundle r = Api.receiversAnswer(this);
                r.putString("caller", mCaller == null ? "" : mCaller);
                done(r);
                return;
            }
            case Api.CMD_SET_RECEIVERS: {
                // only: just the chosen apps (default when packages are given) or everyone.
                // packages: the chosen apps, replacing the list (without it the list is kept).
                Object only = mArgs.get("only");
                if (only != null && !(only instanceof Boolean)) {
                    done(PlusCommands.error("only must be true or false"));
                    return;
                }
                String[] list = null;
                if (mArgs.containsKey("packages")) {
                    Object value = mArgs.get("packages");
                    if (!(value instanceof String[])) {
                        done(PlusCommands.error("packages must be a list of package names"));
                        return;
                    }
                    list = (String[]) value;
                }
                String error = Api.setReceivers(only == null || (Boolean) only, list);
                if (error != null) {
                    done(PlusCommands.error(error));
                    return;
                }
                // The answer already follows the new choice
                Bundle r = Api.receiversAnswer(this);
                r.putString("caller", mCaller == null ? "" : mCaller);
                done(r);
                return;
            }
            case "main.setBool": {
                String key = mArgs.getString("key", "");
                if (!MAIN_BOOLS.contains(key)) {
                    done(PlusCommands.error("Unknown switch " + key));
                    return;
                }
                boolean value = mArgs.getBoolean("value");
                storage.setBoolean(key, value);
                if (Updater.PREF_AUTO.equals(key)) Updater.schedule(this);
                if (QuarantinePage.PREF_STRIP_LOCATION.equals(key)) {
                    // The work profile's copy decides for photos sent from work apps
                    Bundle a = new Bundle();
                    a.putString("key", key);
                    a.putBoolean("value", value);
                    toWork(PlusCommands.SET_BOOL, a);
                }
                done(PlusCommands.ok());
                return;
            }
            case "main.setTheme": {
                int theme = mArgs.getInt("theme", -1);
                if (theme < 0 || theme > 2) {
                    done(PlusCommands.error("theme must be 0 (system), 1 (light) or 2 (dark)"));
                    return;
                }
                storage.setInt(LookPage.PREF_THEME, theme);
                LookPage.applyTheme();
                done(PlusCommands.ok());
                return;
            }
            case "main.launch": {
                // Unfreeze a work app and open it, like its home-screen shortcut
                Intent launch = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH);
                launch.setComponent(new android.content.ComponentName(this, DummyActivity.class));
                launch.putExtra("packageName", mArgs.getString("package"));
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(launch);
                    done(PlusCommands.ok());
                } catch (RuntimeException e) {
                    done(PlusCommands.error(e.toString()));
                }
                return;
            }
            case "main.groups": {
                // The app groups (kept on the personal side) and their members
                Bundle r = PlusCommands.ok();
                String[] names = net.typeblog.shelter.util.AppGroups.names();
                r.putStringArray("names", names);
                Bundle members = new Bundle();
                for (String n : names) members.putStringArray(n, net.typeblog.shelter.util.AppGroups.members(n));
                r.putBundle("members", members);
                done(r);
                return;
            }
            case "main.group": {
                // Freeze or unfreeze every app of a group
                String name = mArgs.getString("name", "");
                if (!net.typeblog.shelter.util.AppGroups.exists(name)) {
                    done(PlusCommands.error(getString(R.string.api_no_such_group)));
                    return;
                }
                mCommand = ServiceCommands.SET_FROZEN;
                mArgs.putStringArray("packages", net.typeblog.shelter.util.AppGroups.members(name));
                run();
                return;
            }
            case "main.autoFreezeList": {
                // Read, or (with "packages") replace, the Auto Freeze list
                if (mArgs.containsKey("packages")) {
                    String[] list = mArgs.getStringArray("packages");
                    if (list == null) list = new String[0];
                    storage.setStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE, list);
                    Bundle a = new Bundle();
                    a.putStringArray(net.typeblog.shelter.util.FreezeAutomation.PREF_LIST, list);
                    // If this fails, the work profile gets the list the next time the Automation
                    // page opens
                    toWork(ServiceCommands.SET_AUTOMATION, a);
                    // The home screen widget shows the Auto Freeze list when there is one
                    net.typeblog.shelter.util.WidgetData.refresh(this);
                }
                Bundle r = PlusCommands.ok();
                r.putStringArray("packages", storage.getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE));
                done(r);
                return;
            }
            case "main.setQuietMode": {
                // Pause (enabled=true) or resume the work profile from the personal side, which
                // also works while the work profile is paused
                int workUser = -1;
                android.os.UserManager um = getSystemService(android.os.UserManager.class);
                for (android.os.UserHandle h : um.getUserProfiles()) {
                    if (!h.equals(android.os.Process.myUserHandle())) workUser = h.hashCode();
                }
                Bundle a = new Bundle();
                a.putBoolean("enabled", mArgs.getBoolean("enabled"));
                a.putInt("userId", workUser);
                done(ServiceCommands.handle(this, ServiceCommands.SET_QUIET_MODE, a));
                return;
            }
            case "main.updateCheck": {
                final android.content.Context app = getApplicationContext();
                runSlow(() -> {
                    Updater.Release release = Updater.fetchLatest();
                    Bundle r = PlusCommands.ok();
                    r.putString("latest", release.tag);
                    r.putString("installed", Updater.currentVersion(app));
                    r.putBoolean("newer", Updater.isNewer(app, release));
                    return r;
                });
                return;
            }
            default: {
                // The feature groups (plus/Features.java). Slow ones run on a thread of their own
                // and get the Application, not this screen (FeatureGroup.slowCommands).
                if (net.typeblog.shelter.plus.Features.isSlowCommand(mCommand)) {
                    final android.content.Context app = getApplicationContext();
                    final String command = mCommand;
                    // A copy: the screen may save its own while the thread works
                    final Bundle args = new Bundle(mArgs);
                    runSlow(() -> net.typeblog.shelter.plus.Features.handleMain(app, command, args));
                    return;
                }
                Bundle r = net.typeblog.shelter.plus.Features.handleMain(this, mCommand, mArgs);
                done(r != null ? r : PlusCommands.error("Unknown command " + mCommand));
            }
        }
    }

    // Hands a command to the work profile as an automation request, without waiting for its
    // answer: the work side checks it like one. (Utility.runInWorkProfile only gets the few
    // commands of the tiles and shortcuts through.)
    private void toWork(String method, Bundle args) {
        try {
            Intent work = new Intent(DummyActivity.RUN_COMMAND);
            Utility.transferIntentToProfile(this, work);
            work.putExtra("method", method);
            work.putExtra("args", args);
            work.putExtra("quiet", true);
            Utility.attachLink(this, work);
            startActivity(work);
        } catch (RuntimeException e) {
            DebugLog.e("API: could not hand " + method + " to the work profile", e);
        }
    }

    private void done(Bundle result) {
        if (mDone) return;
        mDone = true;
        Api.sendResult(this, mAsked == null ? "" : mAsked, mRequestId, result, mPrivate, mCaller);
        finish();
    }
}
