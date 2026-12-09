package net.typeblog.shelter.ui;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.ScreenshotSinkService;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.AppGroups;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.Utility;

// One-shot actions that need no screen: what the Quick Settings tiles, the shortcuts on the
// launcher icon and (through the ApiActivity alias, if the user allows it) other apps such as
// MacroDroid or Tasker trigger. It lives in the main profile, turns the request into a command
// for the work profile, and is gone.
public class ActionActivity extends Activity {
    private static final String PREFIX = "net.typeblog.shelter.api.";
    public static final String FREEZE_ALL = PREFIX + "FREEZE_ALL";
    public static final String UNFREEZE_ALL = PREFIX + "UNFREEZE_ALL";
    public static final String FREEZE_EVERYTHING = PREFIX + "FREEZE_EVERYTHING";
    public static final String FREEZE_ALL_AND_LOCK = PREFIX + "FREEZE_ALL_AND_LOCK";
    public static final String LOCK = PREFIX + "LOCK";
    public static final String FREEZE_APP = PREFIX + "FREEZE_APP";
    public static final String UNFREEZE_APP = PREFIX + "UNFREEZE_APP";
    public static final String LAUNCH_APP = PREFIX + "LAUNCH_APP";
    public static final String FREEZE_GROUP = PREFIX + "FREEZE_GROUP";
    public static final String UNFREEZE_GROUP = PREFIX + "UNFREEZE_GROUP";
    public static final String SCREENSHOT_SYNC_ON = PREFIX + "SCREENSHOT_SYNC_ON";
    public static final String SCREENSHOT_SYNC_OFF = PREFIX + "SCREENSHOT_SYNC_OFF";
    public static final String SCREENSHOT_SYNC_TOGGLE = PREFIX + "SCREENSHOT_SYNC_TOGGLE";
    // Shelter Plus
    public static final String SWITCH_MODE = PREFIX + "SWITCH_MODE";   // extra "mode": its name ("" = no mode)
    public static final String FOCUS = PREFIX + "FOCUS";               // extra "minutes"
    public static final String FOCUS_END = PREFIX + "FOCUS_END";
    public static final String EXTRA_MODE = "mode";

    // Only from Shelter's own tile, never from other apps: delete the work profile
    public static final String PANIC = "net.typeblog.shelter.internal.PANIC";
    // Only from Shelter's own "Work profile paused" notice: resume the work profile
    public static final String RESUME_WORK = "net.typeblog.shelter.internal.RESUME_WORK";

    // Extras
    public static final String EXTRA_PACKAGE = "package";
    public static final String EXTRA_GROUP = "group";
    public static final String EXTRA_MINUTES = "minutes";

    public static final String PREF_EXTERNAL_CONTROL = "allow_external_control";

    // An intent for use from inside Shelter (not subject to the "other apps" switch)
    public static Intent intent(Context context, String action) {
        return new Intent(action).setComponent(new ComponentName(context, ActionActivity.class));
    }

    // The request after turning a link into its action
    private Intent mRequest;
    // The person unlocked the phone for this request (needed to leave a kids mode)
    private boolean mOwner = false;
    // Shelter's lock is asking for this request (Android's own PIN screen may cover this one)
    private boolean mWaitingForCheck = false;
    // The "Delete work profile" confirmation, while it shows
    private android.app.AlertDialog mConfirm = null;

    // Rebuilt by Android (a new theme of the wallpaper's colours, for example) while its question
    // may still be up: see check()
    private boolean mRebuilt = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mRebuilt = savedInstanceState != null;
        mRequest = getIntent();
        if (PANIC.equals(mRequest.getAction())) {
            panic();
            return;
        }
        if (RESUME_WORK.equals(mRequest.getAction())) {
            // The notice's button is this activity only so that Android closes the notification
            // shade (FeatLock.resumeButton()); the work is done by the broadcast it always sent
            if (internal() && !Utility.isProfileOwner(this)) {
                net.typeblog.shelter.plus.FeatLock.resumeFromNotice(this);
            }
            finish();
            return;
        }
        // A link or an NFC tag: turn it into the action it names first, so the checks below see
        // what it really does. Such requests count as coming from another app.
        if (Intent.ACTION_VIEW.equals(mRequest.getAction())
                || "android.nfc.action.NDEF_DISCOVERED".equals(mRequest.getAction())) {
            mRequest = fromLink(mRequest.getData());
            if (mRequest == null) {
                finish();
                return;
            }
        }
        String action = mRequest.getAction();
        boolean workSide = Utility.isProfileOwner(this);
        // Another app (or a link) while other apps may not control Shelter: refused before any
        // question, which would otherwise come up for nothing (and a pass would count as one)
        boolean external = mRequest.getComponent() == null
                || !ActionActivity.class.getName().equals(mRequest.getComponent().getClassName());
        if (!workSide && external && !LocalStorageManager.getInstance().getBoolean(PREF_EXTERNAL_CONTROL, false)) {
            handleAndFinish();
            return;
        }
        // Switching modes and ending a focus session can wake work apps too
        boolean unfreezes = UNFREEZE_ALL.equals(action) || UNFREEZE_APP.equals(action)
                || UNFREEZE_GROUP.equals(action) || SWITCH_MODE.equals(action) || FOCUS_END.equals(action);
        boolean kids = SWITCH_MODE.equals(action) && net.typeblog.shelter.plus.PlusConditionsMain.kidsMode()
                && net.typeblog.shelter.util.AppLock.isAvailable(this);
        if (!workSide && kids) {
            // Leaving a kids mode needs the owner, every time
            check(getString(R.string.modes_kids_leave), this::ownerAndFinish);
            return;
        }
        if (unfreezes && !workSide
                && net.typeblog.shelter.util.AppLock.isLaunchLocked()
                && !net.typeblog.shelter.util.AppLock.recentlyUnlocked()) {
            // Waking work apps is behind the same check as opening them
            check(getString(R.string.app_lock_launch_title), this::ownerAndFinish);
            return;
        }
        handleAndFinish();
    }

    // Shelter's lock for this request: then, or closed. Asked once this screen is in front: put
    // up while it was still on its way there (from a tile, on a slow phone), the question was
    // taken away by Android at once, which still counted the home screen as in front, and
    // Android 12 and 13 say so as if the person had cancelled it.
    // No check possible on this phone (no screen lock): nothing to wait for. Rebuilt by Android:
    // this screen is in front already, and the question the old one put up is still there (its
    // answer would go to the old screen): asked at once, in its place.
    private void check(String title, Runnable then) {
        mWaitingForCheck = true;
        if (mRebuilt || !net.typeblog.shelter.util.AppLock.isAvailable(this)) {
            ask(title, then);
            return;
        }
        whenInFront(() -> ask(title, then), () -> {
            if (mVisible) {
                // No focus after all (a phone that is locked, for example): asked all the same
                ask(title, then);
            } else {
                // Left meanwhile
                mWaitingForCheck = false;
                finish();
            }
        }, 3000);
    }

    private void ask(String title, Runnable then) {
        net.typeblog.shelter.util.AppLock.authenticate(this, title, () -> {
            mWaitingForCheck = false;
            then.run();
        }, () -> {
            mWaitingForCheck = false;
            finish();
        }, () -> {
            // Taken away by Android, not by the person (another question in its place, for
            // example): asked again once this screen is in front again, twice at most. Not in
            // front again within a few seconds (Home also takes it away): closed. On Android 10
            // a PIN screen of Android's may be left over the one taken away: the person may
            // still type the PIN there, then this screen comes back (a minute at most).
            if (++mCheckTakenAway <= 2 && !isFinishing() && !isDestroyed()) {
                // (After the focus has moved: the question that took this one's place has it)
                mCheckHandler.postDelayed(() -> {
                    mReaskUnderPin = Build.VERSION.SDK_INT == Build.VERSION_CODES.Q && !mVisible;
                    whenInFront(() -> ask(title, then), () -> {
                        mWaitingForCheck = false;
                        finish();
                    }, mReaskUnderPin ? 60_000 : 3000);
                }, 500);
                return;
            }
            mWaitingForCheck = false;
            finish();
        });
    }

    private int mCheckTakenAway = 0;
    private final android.os.Handler mCheckHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    // A question that waits until this screen has the focus (whenInFront()), what is done instead
    // once its time is up, and until when that is (elapsed time, which goes on while the phone
    // sleeps)
    private Runnable mAskWhenFocused = null;
    private Runnable mAskTimedOut = null;
    private long mAskDeadline = 0;
    // The question waiting to be asked again was taken away under a PIN screen of Android 10's
    private boolean mReaskUnderPin = false;
    // Between onStart() and onStop()
    private boolean mVisible = false;

    // ask now if this screen has the focus, or once it gets it; timedOut if not within wait (ms)
    private void whenInFront(Runnable ask, Runnable timedOut, long wait) {
        if (isFinishing() || isDestroyed()) return;
        if (hasWindowFocus()) {
            ask.run();
            return;
        }
        mAskWhenFocused = ask;
        mAskTimedOut = timedOut;
        mAskDeadline = android.os.SystemClock.elapsedRealtime() + wait;
        mCheckHandler.postDelayed(() -> {
            if (mAskWhenFocused != ask) return;
            mAskWhenFocused = null;
            mAskTimedOut = null;
            if (!isFinishing() && !isDestroyed()) timedOut.run();
        }, wait);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus || mAskWhenFocused == null) return;
        Runnable ask = mAskWhenFocused;
        Runnable timedOut = mAskTimedOut;
        mAskWhenFocused = null;
        mAskTimedOut = null;
        if (isFinishing() || isDestroyed()) return;
        if (timedOut != null && android.os.SystemClock.elapsedRealtime() > mAskDeadline) {
            // Its time ran out while the timer stood still (the phone slept meanwhile)
            timedOut.run();
        } else {
            ask.run();
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        mVisible = true;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mCheckHandler.removeCallbacksAndMessages(null);
    }

    // Left (the home screen, another app, the screen off) with nothing waiting: gone, as before
    // (it was noHistory). A confirmation left open would come back later with the next tap of
    // the tile, without the lock. Not while Android's own PIN screen for the lock covers it.
    @Override
    protected void onStop() {
        super.onStop();
        mVisible = false;
        if (isChangingConfigurations() || isFinishing()) return;
        if (mAskWhenFocused != null && !mReaskUnderPin && !behindLockScreen()) {
            // Left before its question was put up: gone at once. Kept for the few seconds that
            // wait, it took the next request of the same kind (another app's, for another app)
            // for itself, and that one was lost. (Not when it only waits for the lock screen to
            // go, or for Android 10's PIN screen left over a question taken away: the wait
            // decides then.)
            mAskWhenFocused = null;
            mAskTimedOut = null;
            mWaitingForCheck = false;
            finish();
            return;
        }
        if (mWaitingForCheck) return;
        if (mConfirm != null) mConfirm.dismiss();
        finish();
    }

    // Started (or left) behind the lock screen: the phone is unlocked a moment later, by face
    // perhaps, and the screen comes to the front then
    private boolean behindLockScreen() {
        try {
            android.app.KeyguardManager keyguard = getSystemService(android.app.KeyguardManager.class);
            return keyguard != null && keyguard.isKeyguardLocked();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void ownerAndFinish() {
        mOwner = true;
        handleAndFinish();
    }

    // The "Delete work profile" tile. One confirmation, and Shelter's own lock first if it is on.
    // Sent to this activity itself, not through the ApiActivity alias other apps can reach
    private boolean internal() {
        return getIntent().getComponent() != null
                && ActionActivity.class.getName().equals(getIntent().getComponent().getClassName());
    }

    private void panic() {
        boolean internal = internal();
        if (!internal || Utility.isProfileOwner(this)
                || !LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_HAS_SETUP)) {
            if (internal) toast(R.string.work_profile_not_found);
            finish();
            return;
        }
        if (net.typeblog.shelter.util.AppLock.isShelterLocked()
                && net.typeblog.shelter.util.AppLock.isAvailable(this)) {
            check(getString(R.string.app_lock_title), this::confirmPanic);
        } else {
            confirmPanic();
        }
    }

    private void confirmPanic() {
        // A dialog needs a live screen (it would crash Shelter otherwise)
        if (isFinishing() || isDestroyed()) return;
        mConfirm = new android.app.AlertDialog.Builder(this, ListStyle.dialogTheme(this))
                .setTitle(R.string.security_delete_profile)
                .setMessage(R.string.panic_confirm)
                .setPositiveButton(R.string.security_delete_profile_yes, (dialog, which) -> {
                    DebugLog.d("ActionActivity: deleting the work profile (tile)");
                    if (Utility.runInWorkProfile(this, ServiceCommands.WIPE_PROFILE, null, null)) {
                        LocalStorageManager.getInstance().setBoolean(LocalStorageManager.PREF_HAS_SETUP, false);
                        toast(R.string.security_profile_deleted);
                    } else {
                        toast(R.string.work_profile_unreachable);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener((dialog) -> {
                    mConfirm = null;
                    finish();
                })
                .show();
    }

    private void handleAndFinish() {
        try {
            handle(mRequest);
        } catch (RuntimeException e) {
            DebugLog.e("ActionActivity: failed to handle " + mRequest.getAction(), e);
        } finally {
            finish();
        }
    }

    private void toast(int message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    // shelterplus://freeze-all, ://unfreeze-all, ://freeze/<pkg>, ://unfreeze/<pkg>, ://launch/<pkg>,
    // ://mode/<name>, ://focus/<minutes>, ://focus-end, ://lock: the same as the actions above
    static Intent fromLink(android.net.Uri uri) {
        if (uri == null || !"shelterplus".equals(uri.getScheme())) return null;
        String host = uri.getHost() == null ? "" : uri.getHost();
        String arg = uri.getPathSegments().isEmpty() ? null : uri.getPathSegments().get(0);
        Intent i = new Intent();
        switch (host) {
            case "freeze-all": i.setAction(FREEZE_ALL); break;
            case "unfreeze-all": i.setAction(UNFREEZE_ALL); break;
            case "freeze-everything": i.setAction(FREEZE_EVERYTHING); break;
            case "lock": i.setAction(LOCK); break;
            case "freeze": i.setAction(FREEZE_APP).putExtra(EXTRA_PACKAGE, arg); break;
            case "unfreeze": i.setAction(UNFREEZE_APP).putExtra(EXTRA_PACKAGE, arg); break;
            case "launch": i.setAction(LAUNCH_APP).putExtra(EXTRA_PACKAGE, arg); break;
            case "mode": i.setAction(SWITCH_MODE).putExtra(EXTRA_MODE, arg == null ? "" : arg); break;
            case "focus":
                try {
                    i.setAction(FOCUS).putExtra(EXTRA_MINUTES, arg == null ? 25 : Integer.parseInt(arg));
                } catch (NumberFormatException e) {
                    return null;
                }
                break;
            case "focus-end": i.setAction(FOCUS_END); break;
            default: return null;
        }
        return i;
    }

    private void handle(Intent intent) {
        String action = intent.getAction();
        if (action == null || Utility.isProfileOwner(this)) return;
        LocalStorageManager storage = LocalStorageManager.getInstance();

        // Reached through the exported alias: another app is asking
        boolean external = intent.getComponent() == null
                || !ActionActivity.class.getName().equals(intent.getComponent().getClassName());
        if (external && !storage.getBoolean(PREF_EXTERNAL_CONTROL, false)) {
            DebugLog.d("ActionActivity: refused " + action + " from another app (not allowed in settings)");
            toast(R.string.api_not_allowed);
            return;
        }
        if (!storage.getBoolean(LocalStorageManager.PREF_HAS_SETUP)) {
            toast(R.string.work_profile_not_found);
            return;
        }
        DebugLog.d("ActionActivity: " + action + (external ? " (from another app)" : ""));

        // Locked after a restart (its own work PIN). Up to Android 13 Android asks for the work
        // PIN itself and then runs the request; from Android 14 the request is lost without a
        // word, so say so, and for Shelter's own tiles and shortcuts bring up the PIN screen
        // (Locking a locked profile has nothing to do, so it needs no word either)
        if (!LOCK.equals(action) && Utility.lockedWorkProfile(this) != null
                && android.os.Build.VERSION.SDK_INT >= 34) {
            DebugLog.d("ActionActivity: the work profile is locked");
            toast(R.string.work_locked_toast);
            return;
        }

        String pkg = intent.getStringExtra(EXTRA_PACKAGE);
        String group = intent.getStringExtra(EXTRA_GROUP);
        Bundle args = new Bundle();
        boolean sent = true;

        if (FREEZE_ALL.equals(action) || FREEZE_ALL_AND_LOCK.equals(action)) {
            args.putStringArray("packages",
                    storage.getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE));
            if (FREEZE_ALL.equals(action)) {
                args.putBoolean("frozen", true);
                sent = run(ServiceCommands.SET_FROZEN, args, getString(R.string.freeze_all_success));
            } else {
                sent = run(ServiceCommands.FREEZE_AND_LOCK, args, null);
            }
        } else if (UNFREEZE_ALL.equals(action)) {
            sent = Utility.runInWorkProfileCounted(this, ServiceCommands.UNFREEZE_ALL, null, R.plurals.batch_unfrozen);
        } else if (FREEZE_EVERYTHING.equals(action)) {
            args.putBoolean("all", true);
            args.putBoolean("frozen", true);
            sent = Utility.runInWorkProfileCounted(this, ServiceCommands.FREEZE_SCOPE, args, R.plurals.batch_frozen);
        } else if (LOCK.equals(action)) {
            sent = run(ServiceCommands.LOCK_NOW, null, null);
        } else if (FREEZE_APP.equals(action) || UNFREEZE_APP.equals(action)) {
            if (pkg == null) return;
            int minutes = intent.getIntExtra(EXTRA_MINUTES, 0);
            if (UNFREEZE_APP.equals(action) && minutes > 0) {
                // Unfreeze for a limited time
                args.putString("package", pkg);
                args.putInt("minutes", minutes);
                sent = run(ServiceCommands.TIMED_UNFREEZE, args, null);
            } else {
                args.putStringArray("packages", new String[]{pkg});
                args.putBoolean("frozen", FREEZE_APP.equals(action));
                sent = run(ServiceCommands.SET_FROZEN, args, null);
            }
        } else if (LAUNCH_APP.equals(action)) {
            if (pkg == null) return;
            // The same as tapping an "Unfreeze and launch" shortcut
            Intent launch = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH);
            launch.setComponent(new ComponentName(this, DummyActivity.class));
            launch.putExtra("packageName", pkg);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
        } else if (FREEZE_GROUP.equals(action) || UNFREEZE_GROUP.equals(action)) {
            if (group == null || !AppGroups.exists(group)) {
                toast(R.string.api_no_such_group);
                return;
            }
            args.putStringArray("packages", AppGroups.members(group));
            args.putBoolean("frozen", FREEZE_GROUP.equals(action));
            sent = run(ServiceCommands.SET_FROZEN, args, null);
        } else if (SWITCH_MODE.equals(action)) {
            args.putString("name", intent.getStringExtra(EXTRA_MODE) == null ? "" : intent.getStringExtra(EXTRA_MODE));
            args.putBoolean("owner", mOwner);
            sent = run(net.typeblog.shelter.plus.PlusCommands.MODE_APPLY, args, null);
        } else if (FOCUS.equals(action)) {
            args.putInt("minutes", intent.getIntExtra(EXTRA_MINUTES, 25));
            sent = run(net.typeblog.shelter.plus.PlusCommands.F_START, args, null);
        } else if (FOCUS_END.equals(action)) {
            sent = run(net.typeblog.shelter.plus.PlusCommands.F_END, null, null);
        } else if (SCREENSHOT_SYNC_ON.equals(action) || SCREENSHOT_SYNC_OFF.equals(action)
                || SCREENSHOT_SYNC_TOGGLE.equals(action)) {
            boolean enabled = SCREENSHOT_SYNC_TOGGLE.equals(action)
                    ? !SettingsManager.getInstance().getScreenshotSyncEnabled()
                    : SCREENSHOT_SYNC_ON.equals(action);
            if (enabled && !net.typeblog.shelter.services.ScreenshotSyncService.isSupported()) {
                // The tile or a command would switch on what cannot run before Android 10
                android.widget.Toast.makeText(this, getString(R.string.settings_screenshot_sync) + ": "
                        + getString(R.string.plus_needs_android, "10"), android.widget.Toast.LENGTH_LONG).show();
                return;
            }
            args.putBoolean("enabled", enabled);
            sent = run(ServiceCommands.SET_SCREENSHOT_SYNC, args,
                    getString(enabled ? R.string.api_screenshot_sync_on : R.string.api_screenshot_sync_off));
            if (sent) {
                SettingsManager.getInstance().setScreenshotSyncEnabled(enabled);
                if (enabled) {
                    ScreenshotSinkService.startIfEnabled(this);
                } else {
                    stopService(new Intent(this, ScreenshotSinkService.class));
                }
                net.typeblog.shelter.services.Tiles.refresh(this);
            }
        }

        if (!sent) toast(R.string.work_profile_unreachable);
    }

    private boolean run(String method, Bundle args, String message) {
        return Utility.runInWorkProfile(this, method, args, message);
    }
}
