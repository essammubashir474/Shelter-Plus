package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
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
import java.util.HashSet;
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

    // Switches of the personal side that automation apps may flip (main.setBool)
    private static final Set<String> MAIN_BOOLS = new HashSet<>(Arrays.asList(
            ListStyle.PREF_GRID, ListStyle.PREF_COMPACT, ListStyle.PREF_SWIPE, ListStyle.PREF_GREY,
            ListStyle.PREF_HAPTICS, ListStyle.PREF_SOUNDS, ListStyle.PREF_EGG, ListStyle.PREF_SIMPLE,
            net.typeblog.shelter.plus.Seasons.PREF, Updater.PREF_AUTO, QuarantinePage.PREF_STRIP_LOCATION,
            Api.PREF_EVENTS));

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            // Recreated (rotation) while waiting: the answer still arrives here
            mCommand = savedInstanceState.getString("command");
            mAsked = savedInstanceState.getString("asked", mCommand);
            mRequestId = savedInstanceState.getString("request");
            mArgs = savedInstanceState.getBundle("args");
            return;
        }
        Intent in = getIntent();
        mCommand = in.getStringExtra(Api.EXTRA_COMMAND);
        mAsked = mCommand;
        mRequestId = in.getStringExtra(Api.EXTRA_REQUEST);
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

        // Leaving a kids mode needs the owner, every time
        if (PlusCommands.MODE_APPLY.equals(mCommand) && PlusConditionsMain.kidsMode() && AppLock.isAvailable(this)) {
            AppLock.authenticate(this, getString(R.string.modes_kids_leave), () -> {
                mArgs.putBoolean("owner", true);
                run();
            }, () -> done(PlusCommands.error(getString(R.string.api_lock_refused))));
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
    }

    private void run() {
        DebugLog.d("API: " + mCommand + " (from another app)");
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
        done(result != null ? result : PlusCommands.error(getString(R.string.work_profile_unreachable)));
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
                r.putBoolean("link", net.typeblog.shelter.util.SettingsManager.getInstance().getScreenshotSyncEnabled());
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
                    Utility.runInWorkProfile(this, PlusCommands.SET_BOOL, a, null);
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
                    Utility.runInWorkProfile(this, ServiceCommands.SET_AUTOMATION, a, null);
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
                new Thread(() -> {
                    Bundle r;
                    try {
                        Updater.Release release = Updater.fetchLatest();
                        r = PlusCommands.ok();
                        r.putString("latest", release.tag);
                        r.putString("installed", Updater.currentVersion(this));
                        r.putBoolean("newer", Updater.isNewer(this, release));
                    } catch (Exception e) {
                        r = PlusCommands.error(e.toString());
                    }
                    final Bundle answer = r;
                    runOnUiThread(() -> done(answer));
                }).start();
                return;
            }
            default: {
                // The feature groups (plus/Features.java)
                Bundle r = net.typeblog.shelter.plus.Features.handleMain(this, mCommand, mArgs);
                done(r != null ? r : PlusCommands.error("Unknown command " + mCommand));
            }
        }
    }

    private void done(Bundle result) {
        if (mDone) return;
        mDone = true;
        Api.sendResult(this, mAsked == null ? "" : mAsked, mRequestId, result);
        finish();
    }
}
