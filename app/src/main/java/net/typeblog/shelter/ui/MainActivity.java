package net.typeblog.shelter.ui;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.UserHandle;
import android.os.UserManager;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SearchView;
import androidx.fragment.app.Fragment;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;
import androidx.viewpager2.adapter.FragmentStateAdapter;
import androidx.viewpager2.widget.ViewPager2;

import android.view.ViewGroup;

import net.typeblog.shelter.R;
import net.typeblog.shelter.ShelterApplication;
import net.typeblog.shelter.services.IAppInstallCallback;
import net.typeblog.shelter.services.ILogSink;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.IStartActivityProxy;
import net.typeblog.shelter.services.KillerService;
import net.typeblog.shelter.services.ScreenshotSinkService;
import net.typeblog.shelter.util.AuthenticationUtility;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.UriForwardProxy;
import net.typeblog.shelter.util.Utility;

public class MainActivity extends AppCompatActivity {
    public static final String BROADCAST_CONTEXT_MENU_CLOSED = "net.typeblog.shelter.broadcast.CONTEXT_MENU_CLOSED";
    public static final String BROADCAST_SEARCH_FILTER_CHANGED = "net.typeblog.shelter.broadcast.SEARCH_FILTER_CHANGED";

    private final ActivityResultLauncher<Void> mStartSetup =
            registerForActivityResult(new SetupWizardActivity.SetupWizardContract(), this::setupWizardCb);
    private final ActivityResultLauncher<Void> mResumeSetup =
            registerForActivityResult(new SetupWizardActivity.ResumeSetupContract(), this::setupWizardCb);
    private final ActivityResultLauncher<Void> mSelectApk =
            registerForActivityResult(
                    new Utility.ActivityResultContractInputWrapper<>(
                            new ActivityResultContracts.OpenDocument(),
                            // Split APK bundles (.apks, .xapk, .apkm) have no type of their own
                            new String[]{"application/vnd.android.package-archive", "application/zip",
                                    "application/x-zip-compressed", "application/octet-stream"}),
                    this::onApkSelected);
    // Logic of the following intents are quite complicated; use the generic contract for more control
    private final ActivityResultLauncher<Intent> mTryStartWorkService =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::tryStartWorkServiceCb);
    private final ActivityResultLauncher<Intent> mBindWorkService =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::bindWorkServiceCb);
    // Shelter Plus: Android's question to allow notifications (FirstRun.askNotifications())
    private Runnable mAfterNotifications = null;
    private final ActivityResultLauncher<String> mNotifications =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                Runnable after = mAfterNotifications;
                mAfterNotifications = null;
                if (after != null && !isFinishing() && !isDestroyed()) after.run();
            });

    // Asks Android to allow notifications (13 and later), then runs then (may be null) whatever
    // the answer
    void requestNotifications(@Nullable Runnable then) {
        if (android.os.Build.VERSION.SDK_INT < 33) {
            if (then != null) then.run();
            return;
        }
        mAfterNotifications = then;
        mNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS);
    }

    // A cross-profile operation (clone / uninstall) that has been started and not reported back yet.
    // While one is running, the activity is expected to sit behind the system's installer UI and
    // must not treat that as "the user left, tear everything down".
    // The same goes for a short while after it has ended: the result usually arrives while some
    // system screen (installer, settings, a warning) is still on top of us, and the notification
    // that we went to the background can come in right after it.
    private static final long OPERATION_TIMEOUT = 10 * 60 * 1000;
    private static final long OPERATION_GRACE_PERIOD = 60 * 1000;
    private static volatile long sOperationStartedAt = -1;
    private static volatile long sOperationEndedAt = -1;

    // On the elapsed clock: setting the phone's date back must not change how long they last
    static void beginOperation() {
        sOperationStartedAt = android.os.SystemClock.elapsedRealtime();
    }

    public static void endOperation() {
        if (sOperationStartedAt != -1) sOperationEndedAt = android.os.SystemClock.elapsedRealtime();
        sOperationStartedAt = -1;
    }

    // A system screen Shelter opened and is still waiting for (not ended, not timed out)
    public static boolean operationPending() {
        long startedAt = sOperationStartedAt;
        return startedAt != -1 && android.os.SystemClock.elapsedRealtime() - startedAt < OPERATION_TIMEOUT;
    }

    // The same, opened in the last ms milliseconds
    public static boolean operationPendingWithin(long ms) {
        long startedAt = sOperationStartedAt;
        return startedAt != -1 && android.os.SystemClock.elapsedRealtime() - startedAt < Math.min(ms, OPERATION_TIMEOUT);
    }

    public static boolean isOperationInProgress() {
        long now = android.os.SystemClock.elapsedRealtime();
        long startedAt = sOperationStartedAt;
        long endedAt = sOperationEndedAt;
        return (startedAt != -1 && now - startedAt < OPERATION_TIMEOUT)
                || (endedAt != -1 && now - endedAt < OPERATION_GRACE_PERIOD);
    }

    private static final int REQUEST_PERMISSION_INSTALLED_APPS = 1;
    private static final int MAX_REQUEST_RETRIES = 4;
    private static final int MAX_AUTH_KEY_RESENDS = 2;

    private LocalStorageManager mStorage = null;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private boolean mAskedForInstalledApps = false;
    private int mRequestRetries = 0;
    private int mAuthKeyResends = 0;

    // Flag to avoid double-killing our services while restarting
    private boolean mRestarting = false;

    // Shelter Plus: the tab that was showing when Android recreated this screen (dark mode or
    // the app's language switched), shown again once the tabs exist; -1 for none. The only
    // thing kept across a recreation (see onSaveInstanceState()).
    private static final String STATE_TAB = "plus_main_tab";
    private int mRestoreTab = -1;
    // Whether the screen Android rebuilt had passed the lock (see init())
    private static final String STATE_UNLOCKED = "plus_unlocked";
    private boolean mWasUnlocked = false;

    // Two services running in main / work profile
    private IShelterService mServiceMain = null;
    private IShelterService mServiceWork = null;

    // Show all applications or not
    // default to false
    boolean mShowAll = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        // Deliberately do not restore any saved state.
        // The fragments of the app lists talk to services that are bound from scratch each time
        // this activity is created. If the system restored the fragments after having killed our
        // process, they would come back before those services exist and, worse, hold on to dead
        // Binders from the previous process, leaving the lists empty.
        // Only the tab that was showing is taken over (our own key, see onSaveInstanceState()).
        mRestoreTab = savedInstanceState != null ? savedInstanceState.getInt(STATE_TAB, -1) : -1;
        mWasUnlocked = savedInstanceState != null && savedInstanceState.getBoolean(STATE_UNLOCKED, false);
        super.onCreate(null);
        setContentView(R.layout.activity_main);
        setSupportActionBar(findViewById(R.id.main_toolbar));
        mStorage = LocalStorageManager.getInstance();

        if (getSystemService(DevicePolicyManager.class).isProfileOwnerApp(getPackageName())) {
            // We are now in our own profile
            // We should never start the main activity here.
            android.util.Log.d("MainActivity", "started in user profile. stopping.");
            finish();
        } else {
            init();
        }

    }

    // Turning the phone no longer rebuilds this screen (manifest). The tab pager keeps its old
    // offset for the new width and showed half of two tabs: put the current tab back in place.
    @Override
    public void onConfigurationChanged(@NonNull android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        ViewPager2 pager = findViewById(R.id.main_pager);
        if (pager == null || pager.getAdapter() == null) return;
        pager.post(() -> {
            if (pager.getChildCount() > 0 && pager.getChildAt(0) instanceof androidx.recyclerview.widget.RecyclerView) {
                ((androidx.recyclerview.widget.RecyclerView) pager.getChildAt(0)).scrollToPosition(pager.getCurrentItem());
            }
            pager.requestLayout();
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        // See onCreate(): nothing of this activity is meant to be restored. Leaving the view
        // state in would make the pager look for fragments that no longer exist.
        outState.clear();
        // Except which tab was showing: switching dark mode or the language recreates this
        // screen, which should not jump back to the Personal tab
        ViewPager2 pager = findViewById(R.id.main_pager);
        if (pager != null && pager.getAdapter() != null) {
            outState.putInt(STATE_TAB, pager.getCurrentItem());
        } else if (mRestoreTab >= 0) {
            // Recreated again before the tabs came back
            outState.putInt(STATE_TAB, mRestoreTab);
        }
        // And whether it had passed the lock (not when rebuilt to ask again, relock())
        outState.putBoolean(STATE_UNLOCKED, mUnlocked && !mRelocking);
    }

    // The screen's answers from system screens it opened. Not once it is being rebuilt to ask
    // again (AppLock), and not before a screen-off Android may still hand over (holdResults()).
    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        if (isFinishing() || isDestroyed() || mRelocking) return;
        long hold = net.typeblog.shelter.util.AppLock.holdResults();
        if (hold > 0) {
            mHandler.postDelayed(() -> {
                if (!isFinishing() && !isDestroyed() && !mRelocking) super.onActivityResult(requestCode, resultCode, data);
            }, hold);
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    // Set once the user has passed the lock (if one is set) for this instance
    private boolean mUnlocked = false;
    // The lock's question is waiting for this screen to be in front (onResume()), or is on screen
    private boolean mAskPending = false;
    private boolean mAsking = false;
    // Questions Android itself took away (another prompt, one of its own screens) in a row
    private int mAskInterrupted = 0;
    // Being rebuilt to ask again (relock())
    private boolean mRelocking = false;

    // This screen has passed the lock (or had none to pass)
    public boolean unlockedHere() {
        return mUnlocked;
    }

    // Still asking and nothing loaded yet: being away from it hides nothing (AppLock). Not an old
    // screen waiting to be rebuilt (relock()): that one still holds what it showed.
    public boolean holdsNothing() {
        return !mUnlocked && !mRelocking;
    }

    // AppLock: back after being away. This screen is rebuilt in place, in its own task, and the
    // new one asks before it shows anything. (A new task instead made Android take the question
    // away again at once: the screens changing over counted as leaving the app.)
    public void relock() {
        if (isFinishing() || isDestroyed() || mRelocking) return;
        mRelocking = true;
        mUnlocked = false;
        net.typeblog.shelter.util.AppLock.hideScreen(this);
        net.typeblog.shelter.util.AppLock.hideDialogsOf(this);
        recreate();
    }

    private void init() {
        if (isFinishing() || isDestroyed()) return;
        // Taken whatever else lets this screen through: left over, it would let a later one through
        boolean carriedOver = net.typeblog.shelter.util.AppLock.takeCarryOver();
        // Rebuilt by Android (a new theme or language, split screen) while Shelter was in front,
        // after this screen had passed: asking again then only got in the way
        boolean rebuilt = mWasUnlocked && net.typeblog.shelter.util.AppLock.stillPassed();
        mWasUnlocked = false;
        if (!mUnlocked && net.typeblog.shelter.util.AppLock.isShelterLocked()
                && mStorage.getBoolean(LocalStorageManager.PREF_HAS_SETUP)
                && net.typeblog.shelter.util.AppLock.isAvailable(this)
                && !net.typeblog.shelter.util.AppLock.recentlyUnlocked()
                && !carriedOver && !rebuilt) {
            // Nothing is loaded or shown before the phone's own check has passed
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            // Asked once this screen has the focus: a question put up while the screen was still
            // on its way to the front (from the recent apps, above all) was taken away by Android,
            // which still counted the launcher as in front, and Shelter closed instead of asking
            mAskPending = true;
            if (hasWindowFocus()) askNow();
            return;
        }
        mUnlocked = true;
        net.typeblog.shelter.util.AppLock.markPassed();
        if (mStorage.getBoolean(LocalStorageManager.PREF_IS_SETTING_UP) && !Utility.isWorkProfileAvailable(this)) {
            // System has already finished provisioning, but Shelter still
            // needs to be brought up inside the work profile
            mResumeSetup.launch(null);
        } else if (!mStorage.getBoolean(LocalStorageManager.PREF_HAS_SETUP)) {
            if (Utility.isWorkProfileAvailable(this)) {
                // A work profile managed by Shelter is already there (set up by hand from a
                // computer, for example); the call above has noted that. Connect to it.
                DebugLog.d("MainActivity: found an existing work profile managed by Shelter");
                // Set up by hand (the wizard's own adb steps): a new start like after the wizard,
                // not the note for people who had Shelter before
                FirstRun.markFreshInstall();
                init();
                return;
            }
            mStartSetup.launch(null);
        } else if (!mAskedForInstalledApps && Utility.needsInstalledAppsPermission(this)) {
            // On ROMs with this permission the app list stays empty until the user allows it.
            // Ask up front instead of presenting an empty list (once; the answer is the user's)
            mAskedForInstalledApps = true;
            requestPermissions(new String[]{Utility.PERMISSION_GET_INSTALLED_APPS}, REQUEST_PERMISSION_INSTALLED_APPS);
        } else {
            // Initialize the settings
            SettingsManager.getInstance().applyAll();
            // Initialize the app (start by binding the services)
            bindServices();
            // Shelter Plus: the first time in front after the lock was passed
            mainOpened();
        }
    }

    private void askNow() {
        if (!mAskPending || mAsking || mUnlocked || isFinishing() || isDestroyed()) return;
        // Only while this screen is in front; onWindowFocusChanged() comes back here. Put up for
        // a screen in the background, the question was taken away and Shelter closed.
        if (!hasWindowFocus()) return;
        if (net.typeblog.shelter.util.AppLock.recentlyUnlocked()) {
            // Passed a moment ago: another of Shelter's questions, or this screen's own before
            // Android rebuilt it. Asking twice in a row only gets in the way.
            mAskPending = false;
            mUnlocked = true;
            init();
            return;
        }
        mAskPending = false;
        mAsking = true;
        net.typeblog.shelter.util.AppLock.authenticate(this, getString(R.string.app_lock_title), () -> {
            mAsking = false;
            mAskInterrupted = 0;
            mUnlocked = true;
            init();
        }, () -> {
            mAsking = false;
            // Shelter Plus: someone else gets a harmless calculator instead of a closed door
            if (mStorage.getBoolean(LookPage.PREF_DECOY, false)) {
                startActivity(new Intent(this, CalculatorActivity.class));
            }
            finish();
        }, () -> {
            // Taken away by Android, not by the person: ask again when this screen has the focus
            // back (nothing is shown meanwhile)
            mAsking = false;
            if (++mAskInterrupted > 3) {
                // Taken away again and again: close, as after a refusal (no decoy: nobody refused).
                // A screen left waiting would only be an empty one with a working menu.
                DebugLog.d("MainActivity: the lock's question was taken away too often, closing");
                finish();
                return;
            }
            mAskPending = true;
            if (hasWindowFocus()) mHandler.postDelayed(this::askNow, 500);
        });
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // The lock's question (init()), or asked again after Android took it away
        if (hasFocus && mAskPending && !mUnlocked && !mRelocking) askNow();
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        // Back in front: Android may take the question away a few times again
        mAskInterrupted = 0;
    }

    // Shelter Plus: tell the feature groups the main screen is in front
    // (FeatureGroup.onMainOpened; at most once a minute, only past Shelter's lock and once set up)
    private void mainOpened() {
        if (!mUnlocked || isFinishing() || isDestroyed() || mRestarting) return;
        if (!mStorage.getBoolean(LocalStorageManager.PREF_HAS_SETUP)) return;
        try {
            net.typeblog.shelter.plus.Features.onMainOpened(this);
        } catch (RuntimeException e) {
            DebugLog.e("MainActivity: feature groups failed on opening", e);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        // Being rebuilt to ask again (AppLock): the answer would go to a screen that is going away
        if (isFinishing() || isDestroyed() || mRelocking) return;
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_PERMISSION_INSTALLED_APPS) {
            // Carry on whatever the answer was
            init();
        }
    }

    private void setupWizardCb(Boolean result) {
        if (result) {
            // Shelter Plus: a set-up that just succeeded gets the welcome and simple view (only
            // here, so it never shows to people who had Shelter before)
            FirstRun.markFreshInstall();
            net.typeblog.shelter.util.AppLock.ownerPresent();
            init();
        } else {
            finish();
        }
    }

    private void bindServices() {
        // Bind to the service provided by this app in main user
        // The service in main profile doesn't need to be foreground
        // because this activity will hold a ServiceConnection to the service
        ((ShelterApplication) getApplication()).bindShelterService(new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                // This activity may have been replaced by a newer instance in the meantime.
                // A dead instance must not talk to the work profile any more: it would use up
                // the one-time key exchange and its result would go nowhere.
                if (isFinishing() || isDestroyed()) return;
                mServiceMain = IShelterService.Stub.asInterface(service);
                tryStartWorkService();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                // dummy
            }
        }, false);
    }

    private void tryStartWorkService() {
        if (isFinishing() || isDestroyed()) return;
        // Send a dummy intent to the work profile first
        // to determine if work mode is enabled and we CAN start something in that profile.
        // If work mode is disabled when starting this app, we will receive RESULT_CANCELED
        // in the activity result, and we can then prompt the user to enable it
        Intent intent = new Intent(DummyActivity.TRY_START_SERVICE);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            Utility.transferIntentToProfile(this, intent);
        } catch (IllegalStateException e) {
            // This exception implies a missing work profile, NOT a disabled work profile
            // which means that the work profile does not even exist
            // in the first place.
            mStorage.setBoolean(LocalStorageManager.PREF_HAS_SETUP, false);
            if (Utility.isWorkProfileAvailable(this)) {
                // Not gone after all (this check marks it set up again): never restart in a loop
                Toast.makeText(this, getString(R.string.work_profile_not_found), Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            // The work profile was removed (in Android's settings, for example). Before, Shelter
            // closed with a toast and the set-up wizard came only on the next opening; now a
            // fresh main screen, with its task rebuilt as in onResume(), opens the wizard at once
            DebugLog.d("MainActivity: the work profile is gone, opening the set-up wizard");
            Intent restart = new Intent(this, MainScreenActivity.class);
            restart.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            finish();
            startActivity(restart);
            return;
        }
        mTryStartWorkService.launch(intent);
    }

    // Decide what to do about a request to the work profile that came back without success.
    // Returns true if the request is going to be repeated.
    private boolean retryWorkProfileRequest(int resultCode, Runnable request) {
        if (isFinishing() || isDestroyed()) return true;

        if (resultCode == DummyActivity.RESULT_NO_AUTH_KEY && mAuthKeyResends < MAX_AUTH_KEY_RESENDS) {
            // The other side never received our key (the first request after provisioning got
            // lost). It told us so explicitly, so it is safe to start the key exchange over.
            mAuthKeyResends++;
            DebugLog.d("MainActivity: the work profile has no authentication key, sending it again");
            AuthenticationUtility.reset();
            request.run();
            return true;
        }

        if (isWorkModeDisabled()) {
            // The user has been asked to turn work apps on; repeating would just nag
            return false;
        }

        if (mRequestRetries < MAX_REQUEST_RETRIES) {
            // The profile may still be starting up, or busy with an earlier request
            mRequestRetries++;
            DebugLog.d("MainActivity: retrying the request to the work profile (" + mRequestRetries + ")");
            mHandler.postDelayed(request, 800L * mRequestRetries);
            return true;
        }

        return false;
    }

    // The work profile is on but locked (after a restart, with its own work PIN). Before, Shelter
    // tried four times, said work mode was switched off, and closed. Now it says what is going
    // on, and Unlock opens a work app the way the launcher does, so Android asks for the work PIN.
    private void showWorkProfileLocked(UserHandle work) {
        if (isFinishing() || isDestroyed()) return;
        DebugLog.d("MainActivity: the work profile is locked");
        new AlertDialog.Builder(this)
                .setTitle(R.string.work_locked_title)
                .setMessage(R.string.work_locked_text)
                .setPositiveButton(R.string.work_locked_unlock, (d, w) -> {
                    if (!Utility.openWorkAppToUnlock(this, work)) {
                        Toast.makeText(this, R.string.work_locked_toast, Toast.LENGTH_LONG).show();
                    }
                    finish();
                })
                .setNegativeButton(android.R.string.cancel, (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }

    private boolean isWorkModeDisabled() {
        try {
            UserManager um = getSystemService(UserManager.class);
            for (UserHandle profile : um.getUserProfiles()) {
                if (!profile.equals(android.os.Process.myUserHandle()) && um.isQuietModeEnabled(profile)) {
                    return true;
                }
            }
        } catch (RuntimeException e) {
            // Assume it is enabled
        }
        return false;
    }

    private void tryStartWorkServiceCb(ActivityResult result) {
        DebugLog.d("MainActivity: TRY_START_SERVICE in work profile returned " + result.getResultCode());
        if (result.getResultCode() == RESULT_OK) {
            // RESULT_OK is from DummyActivity. The work profile is enabled!
            bindWorkService();
        } else if (!retryWorkProfileRequest(result.getResultCode(), this::tryStartWorkService)) {
            UserHandle locked = Utility.lockedWorkProfile(this);
            if (locked != null) {
                showWorkProfileLocked(locked);
                return;
            }
            // In this case, the user has been presented with a prompt
            // to enable work mode, but we have no means to distinguish
            // "ok" and "cancel", so the only way is to tell the user
            // to start again.
            Toast.makeText(this,
                    getString(R.string.work_mode_disabled), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void bindWorkService() {
        if (isFinishing() || isDestroyed()) return;
        // Bind to the ShelterService in work profile
        Intent intent = new Intent(DummyActivity.START_SERVICE);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        Utility.transferIntentToProfile(this, intent);
        mBindWorkService.launch(intent);
    }

    private void bindWorkServiceCb(ActivityResult result) {
        DebugLog.d("MainActivity: START_SERVICE in work profile returned " + result.getResultCode());
        if (result.getResultCode() == RESULT_OK && result.getData() != null) {
            Bundle extra = result.getData().getBundleExtra("extra");
            IBinder binder = extra.getBinder("service");
            mServiceWork = IShelterService.Stub.asInterface(binder);
            DebugLog.d("MainActivity: bound to the service in the work profile");
            // The work copy speaks the language chosen for this copy (Android 13+)
            // (and lists its apps again once it has taken a new one)
            net.typeblog.shelter.util.AppLocales.pushToWork(this, mServiceWork, () ->
                    LocalBroadcastManager.getInstance(this).sendBroadcast(new Intent(AppListFragment.BROADCAST_REFRESH)));
            // A page a notification asked for before the work profile answered
            if (mPendingPage != null) {
                String page = mPendingPage;
                mPendingPage = null;
                sReopenPage = null;
                getWindow().getDecorView().post(() -> openPage(page, null));
            } else {
                // The page of a settings window that lost its link (see reopenPage())
                getWindow().getDecorView().post(this::openReopenedPage);
            }
            if (net.typeblog.shelter.BuildConfig.DEBUG && mPendingDebugPage != null) {
                Intent request = mPendingDebugPage;
                mPendingDebugPage = null;
                getWindow().getDecorView().post(() -> openDebugPage(request));
            }
            try {
                // Collect the log of the other profile in our own log file
                mServiceWork.setLogSink(new ILogSink.Stub() {
                    @Override
                    public void log(String line) {
                        DebugLog.appendForeign(line);
                    }
                });
            } catch (RemoteException | RuntimeException e) {
                DebugLog.e("Could not register the log sink", e);
            }
            if (SettingsManager.getInstance().getScreenshotSyncEnabled()) {
                // Give the work profile a direct line for screenshots and keep our end alive
                try {
                    mServiceWork.setScreenshotSink(ScreenshotSinkService.getSink(this));
                    // ...and take the work profile's end, for the folders synced the other way
                    android.os.Bundle link = mServiceWork.call(
                            net.typeblog.shelter.services.ServiceCommands.GET_SYNC_LINK, null);
                    if (link != null) ScreenshotSinkService.setWorkLink(getApplicationContext(), link.getBinder("link"));
                    ScreenshotSinkService.startIfEnabled(this);
                } catch (RemoteException | RuntimeException e) {
                    DebugLog.e("Could not set up the screenshot link", e);
                }
            }
            net.typeblog.shelter.util.ShellDoor.closeIfOwed(mServiceWork);
            registerStartActivityProxies();
            startKiller();
            buildView();
        } else if (!retryWorkProfileRequest(result.getResultCode(), this::bindWorkService)) {
            // Do not leave the user in front of an empty screen
            Toast.makeText(this,
                    getString(R.string.work_mode_disabled), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void startKiller() {
        // Start the sticky KillerService to kill the ShelterService
        // for us when we are removed from tasks
        // This is a dirty hack because no lifecycle events will be
        // called when task is removed from recents
        Intent intent = new Intent(this, KillerService.class);
        Bundle bundle = new Bundle();
        bundle.putBinder("main", mServiceMain.asBinder());
        bundle.putBinder("work", mServiceWork.asBinder());
        intent.putExtra("extra", bundle);
        startService(intent);
    }

    private void buildView() {
        // Finally we can build the view
        // Find all the views
        ViewPager2 pager = findViewById(R.id.main_pager);
        PillNavBar nav = findViewById(R.id.main_bottom_navigation);
        if (nav.getChildCount() == 0) {
            // "Personal" and "Work" where this language has them, else the old "Main" and "Shelter"
            // (both new or both old, never one of each)
            boolean newNames = ShortText.pickRes(this, R.string.tab_personal, R.string.fragment_profile_main)
                    == R.string.tab_personal;
            nav.addItem(R.drawable.ic_home, getText(newNames ? R.string.tab_personal : R.string.fragment_profile_main));
            nav.addItem(R.drawable.ic_work, getText(newNames ? R.string.tab_work : R.string.fragment_profile_work));
            nav.addItem(R.drawable.ic_p_sparkle, R.string.fragment_plus);
        }
        // Keep the floating bar above the system's gesture or button bar
        final int baseMargin = (int) (10 * getResources().getDisplayMetrics().density);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(nav, (v, insets) -> {
            int bottom = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).bottom;
            ((ViewGroup.MarginLayoutParams) v.getLayoutParams()).bottomMargin = baseMargin + bottom;
            v.requestLayout();
            return insets;
        });

        // Initialize the ViewPager and the tab
        // All the remaining work will be done in the fragments
        pager.setAdapter(new FragmentStateAdapter(this) {
            @NonNull
            @Override
            public Fragment createFragment(int position) {
                if (position == 0) {
                    return AppListFragment.newInstance(false);
                } else if (position == 1) {
                    return AppListFragment.newInstance(true);
                } else if (position == 2) {
                    return new HubFragment();
                } else {
                    throw new RuntimeException("How did this happen?");
                }
            }

            @Override
            public int getItemCount() {
                return 3;
            }
        });
        // Shelter Plus: the neighbouring tab is loaded too, so switching is instant and a search
        // can count the matches of both profiles
        pager.setOffscreenPageLimit(1);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                nav.select(position, false);
            }
        });
        // Shelter Plus: sideways swipes on an app belong to the app (freeze / open); tabs are
        // switched with the bar at the bottom
        pager.setUserInputEnabled(!ListStyle.swipe() || ListStyle.grid());
        if (FirstRun.welcomePending()) {
            // Shelter Plus: just set up: the welcome, and nothing else asks for attention now
            pager.postDelayed(() -> FirstRun.maybeWelcome(this), 600);
        } else {
            // Shelter Plus: news about versions of Shelter first, else offer new personal apps
            // for the work profile
            pager.postDelayed(() -> {
                if (!UpdateNews.maybeShow(this)) askAboutNewApps();
            }, 1500);
        }
        // Shelter Plus: opened from a notification that points at a page (e.g. an update)
        pager.post(() -> openRequestedPage(getIntent()));
        // Shelter Plus: a crash last time? Offer to share what happened
        pager.postDelayed(() -> CrashReport.offer(this), 800);
        nav.setOnSelect(pager::setCurrentItem);
        // Shelter Plus: back on the tab that was showing before this screen was recreated
        if (mRestoreTab > 0 && mRestoreTab < pager.getAdapter().getItemCount()) {
            pager.setCurrentItem(mRestoreTab, false);
        }
        mRestoreTab = -1;
        // Shelter Plus: a page asked for a tab before the tabs existed
        openRequestedTab();
        if (net.typeblog.shelter.BuildConfig.DEBUG) openDebugTab(getIntent());
    }

    // Shelter Plus: a settings page asked for a tab (FirstRun.openTab(), "Open Work tab")
    private void openRequestedTab() {
        if (mStorage == null) return;
        int tab = mStorage.getInt(FirstRun.PREF_OPEN_TAB, -1);
        if (tab < 0) return;
        ViewPager2 pager = findViewById(R.id.main_pager);
        // No tabs yet: buildView() comes back here
        if (pager == null || pager.getAdapter() == null) return;
        mStorage.remove(FirstRun.PREF_OPEN_TAB);
        showTab(tab);
    }

    // Pages a notification may open (the launcher entry is exported, so nothing else: only pages
    // listed here, never other classes). A notification asks for one with the extra "plusPage"
    // (the full class name) on an intent for MainScreenActivity.
    private static final java.util.Set<String> NOTIFICATION_PAGES = new java.util.HashSet<>(java.util.Arrays.asList(
            "net.typeblog.shelter.ui.UpdatesPage", "net.typeblog.shelter.ui.AppsPage",
            // The main page of each Shelter Plus feature group
            "net.typeblog.shelter.ui.LockPlusPage",        // FeatLock
            "net.typeblog.shelter.ui.SafetyPage",          // FeatSafety
            "net.typeblog.shelter.ui.ExposurePage",        // FeatExposure (its safety alerts)
            "net.typeblog.shelter.ui.NotificationsPage",   // FeatNotify
            "net.typeblog.shelter.ui.NetPlusPage",         // FeatNet
            "net.typeblog.shelter.ui.AppCarePage",         // FeatAppCare
            "net.typeblog.shelter.ui.LifePage",            // FeatLife
            "net.typeblog.shelter.ui.PowerPage",           // FeatAuto
            "net.typeblog.shelter.ui.GuidePage",           // FeatGuide
            "net.typeblog.shelter.ui.BatteryGuidePage"));  // FeatGuide: the overnight test's result

    private String mPendingPage = null;
    // Debug builds only: a page the screenshot sweep asked for before the work profile answered
    private Intent mPendingDebugPage = null;

    // A page of the settings window to open again once the work profile is reached. Set by
    // SettingsActivity when its link to the work profile died (the work profile restarted after
    // an emergency cold lock, for example): it closes, this screen connects again and opens the
    // page the user was on. Kept in memory only, so nothing outside Shelter can ask for a page
    // this way. Main thread only.
    private static final long REOPEN_TIMEOUT = 5 * 60 * 1000;
    private static String sReopenPage = null;
    private static Bundle sReopenArgs = null;
    private static long sReopenAt = 0;

    static void reopenPage(String fragmentClass, @Nullable Bundle args) {
        sReopenPage = fragmentClass;
        sReopenArgs = args;
        sReopenAt = SystemClock.elapsedRealtime();
    }

    private void openReopenedPage() {
        String page = sReopenPage;
        Bundle args = sReopenArgs;
        sReopenPage = null;
        sReopenArgs = null;
        if (page == null || mServiceWork == null || isFinishing() || isDestroyed()) return;
        // Not after the user gave up on the work PIN and came back much later
        if (SystemClock.elapsedRealtime() - sReopenAt > REOPEN_TIMEOUT) return;
        DebugLog.d("MainActivity: opening " + page + " again after reconnecting");
        openPage(page, args);
    }

    private void openRequestedPage(Intent intent) {
        String plusPage = intent.getStringExtra("plusPage");
        if (plusPage == null) return;
        intent.removeExtra("plusPage");
        if (net.typeblog.shelter.BuildConfig.DEBUG && intent.getBooleanExtra("debugAnyPage", false)) {
            // Debug builds only (tools/ui_sweep.py through debug/TestReceiver "openPage"): any page
            Intent request = new Intent(intent).putExtra("plusPage", plusPage);
            if (mServiceWork != null) {
                openDebugPage(request);
            } else {
                mPendingDebugPage = request;
            }
            return;
        }
        if (!NOTIFICATION_PAGES.contains(plusPage)) return;
        if (mRelocking) {
            // Being rebuilt to ask again (relock()): the new screen opens it once it has passed
            reopenPage(plusPage, null);
        } else if (mServiceWork != null && mUnlocked) {
            openPage(plusPage, null);
        } else {
            mPendingPage = plusPage;
        }
    }

    // Debug builds only. "plusPage" is the full class name of any page, with an optional Bundle
    // "args", or "manage" with "package" and "label" for the page of one work app.
    private void openDebugPage(Intent request) {
        if (!net.typeblog.shelter.BuildConfig.DEBUG || mServiceWork == null) return;
        Intent intent = new Intent(this, SettingsActivity.class);
        Bundle extras = new Bundle();
        extras.putBinder("profile_service", mServiceWork.asBinder());
        intent.putExtra("extras", extras);
        intent.putExtra("page", request.getStringExtra("plusPage"));
        Bundle args = request.getBundleExtra("args");
        if (args != null) intent.putExtra("args", args);
        intent.putExtra("package", request.getStringExtra("package"));
        intent.putExtra("label", request.getStringExtra("label"));
        startActivity(intent);
    }

    // Debug builds only: the extra "debugTab" (0 Personal, 1 Work, 2 Plus) picks the tab to show
    private void openDebugTab(Intent intent) {
        if (!net.typeblog.shelter.BuildConfig.DEBUG || !intent.hasExtra("debugTab")) return;
        ViewPager2 pager = findViewById(R.id.main_pager);
        // No tabs yet: buildView() comes back here
        if (pager == null || pager.getAdapter() == null) return;
        int tab = intent.getIntExtra("debugTab", -1);
        intent.removeExtra("debugTab");
        showTab(tab);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Already running (single task): a notification asking for a page arrives here
        if (intent.getStringExtra("plusPage") != null) {
            setIntent(intent);
            openRequestedPage(intent);
        }
        if (net.typeblog.shelter.BuildConfig.DEBUG && intent.hasExtra("debugTab")) {
            setIntent(intent);
            openDebugTab(intent);
        }
    }

    private void askAboutNewApps() {
        if (isFinishing() || !mStorage.getBoolean(AppsPage.PREF_ASK_NEW, false)) return;
        java.util.List<String> fresh = AppsPage.newPersonalApps(this);
        if (fresh.isEmpty()) {
            AppsPage.rememberPersonalApps(this);
            return;
        }
        java.util.List<String> names = new java.util.ArrayList<>();
        for (String p : fresh) names.add(CloneHelper.label(this, p));
        new AlertDialog.Builder(this)
                .setTitle(R.string.apps_new_dialog_title)
                .setMessage(getString(R.string.apps_new_dialog, ShortText.join(this, names)))
                .setPositiveButton(R.string.apps_new_dialog_show, (d, w) -> openPage("net.typeblog.shelter.ui.AppsPage", null))
                .setNegativeButton(R.string.apps_new_not_now, (d, w) -> AppsPage.rememberPersonalApps(this))
                .show();
    }

    // Shelter Plus: the search as typed, for a tab that appears later
    String mSearchQuery = "";

    // Shelter Plus: while searching, each tab shows how many apps match
    void setSearchCount(boolean work, int count) {
        PillNavBar nav = findViewById(R.id.main_bottom_navigation);
        if (nav == null) return;
        nav.setBadge(work ? 1 : 0, count);
    }

    void refreshLists() {
        LocalBroadcastManager.getInstance(this).sendBroadcast(new Intent(AppListFragment.BROADCAST_REFRESH));
    }

    // Switch to a tab: 0 Personal, 1 Work, 2 Plus
    void showTab(int position) {
        ViewPager2 pager = findViewById(R.id.main_pager);
        if (pager != null && pager.getAdapter() != null && position >= 0
                && position < pager.getAdapter().getItemCount()) {
            pager.setCurrentItem(position);
        }
    }

    // Open one page of the settings window (any PreferenceFragmentCompat in this package)
    void openPage(String fragmentClass, @Nullable Bundle args) {
        if (mServiceWork == null || !mUnlocked) return;
        Intent intent = new Intent(this, SettingsActivity.class);
        Bundle extras = new Bundle();
        extras.putBinder("profile_service", mServiceWork.asBinder());
        intent.putExtra("extras", extras);
        intent.putExtra("page", fragmentClass);
        if (args != null) intent.putExtra("args", args);
        startActivity(intent);
    }

    // The service of the profile a list is showing
    // remote (work) -> work
    // main -> main
    IShelterService getService(boolean isRemote) {
        return isRemote ? mServiceWork : mServiceMain;
    }

    // Get the service on the other side
    // remote (work) -> main
    // main -> remote (work)
    IShelterService getOtherService(boolean isRemote) {
        return isRemote ? mServiceMain : mServiceWork;
    }

    // The numeric id of the user (profile) Shelter manages, or -1 if it cannot be determined
    int getWorkUserId() {
        try {
            return mServiceWork.getUserId();
        } catch (RemoteException | RuntimeException e) {
            return -1;
        }
    }

    // Start over in a new process.
    // Shizuku hands its Binder to an app when the app's process starts. If Shizuku was started
    // after us, we never get it, and the only way to do so is to begin a new process.
    void restartProcess() {
        DebugLog.d("MainActivity: restarting the process");
        doOnDestroy();
        mRestarting = true;
        startActivity(Intent.makeRestartActivityTask(new ComponentName(this, MainScreenActivity.class)));
        Runtime.getRuntime().exit(0);
    }

    IShelterService getWorkService() {
        return mServiceWork;
    }

    boolean servicesAlive() {
        try {
            mServiceMain.ping();
        } catch (Exception e) {
            return false;
        }

        try {
            mServiceWork.ping();
        } catch (Exception e) {
            return false;
        }

        return true;
    }

    private void registerStartActivityProxies() {
        try {
            mServiceMain.setStartActivityProxy(new IStartActivityProxy.Stub() {
                @Override
                public void startActivity(Intent intent) throws RemoteException {
                    MainActivity.this.startActivity(intent);
                }
            });

            mServiceWork.setStartActivityProxy(new IStartActivityProxy.Stub() {
                @Override
                public void startActivity(Intent intent) throws RemoteException {
                    // Using the full intent may cause the package manager to
                    // fail to find the DummyActivity inside profile.
                    // Instead we try to use an empty intent with only the action
                    // and then extract the correct component name
                    Intent dummyIntent = new Intent(intent.getAction());
                    Utility.transferIntentToProfileUnsigned(MainActivity.this, dummyIntent);
                    intent.setComponent(dummyIntent.getComponent());
                    MainActivity.this.startActivity(intent);
                }
            });
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mRelocking) {
            // Android 10 and 11 drop a rebuild asked for while a see-through screen of Shelter's
            // was on top (this screen started, not resumed): ask for it again now. Normally the
            // rebuild has run before this and taken the post with it (onDestroy()).
            mHandler.post(() -> {
                if (mRelocking && !isFinishing() && !isDestroyed()) recreate();
            });
            return;
        }
        // Not past the lock yet: nothing to do until it is (the question: onWindowFocusChanged())
        if (!mUnlocked) return;
        // Shelter Plus: opened: look for a new version, if that is on and the last look is old
        net.typeblog.shelter.plus.Updater.onOpen(this);
        if (mServiceMain != null && mServiceWork != null && !servicesAlive()) {
            DebugLog.d("MainActivity: services are gone on resume, restarting");
            // The process in the work profile may have died together with the operation
            endOperation();

            // First, ensure that the services are killed before we restart
            // Otherwise, the system will reuse the services and the new activity
            // will end up depending on those old services that we are going to kill
            // in onDestroy()
            doOnDestroy();

            // Tell the onDestroy() logic that we are restarting. Do not kill the
            // KillerService again because the new activity will be starting a new one
            mRestarting = true;

            // Restart the activity if the services are no longer alive
            // This might be caused by KillerService being destroyed and
            // bringing all the other services with it
            // Shelter Plus: Android stops that service a minute after Shelter left the screen
            // (Android 8 to 11 at least), also while the file picker was open. This screen has
            // passed the lock and AppLock let it back: the new one must not ask again (and
            // nothing else gets let through: the lock on opening work apps keeps asking).
            if (mUnlocked && net.typeblog.shelter.util.AppLock.isShelterLocked()) {
                net.typeblog.shelter.util.AppLock.carryOver();
            }
            // Note: simply starting our own (singleTask) intent again while finishing does not
            // create a new instance; the task has to be rebuilt explicitly, otherwise the app
            // just disappears.
            Intent intent = new Intent(this, MainScreenActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            finish();
            startActivity(intent);
            return;
        }
        // A settings window closed because its link died, while this screen's own link still
        // works: open its page again right away
        if (sReopenPage != null && mServiceWork != null) {
            getWindow().getDecorView().post(this::openReopenedPage);
        }
        mainOpened();
        openRequestedTab();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mHandler.removeCallbacksAndMessages(null);

        // DO NOT kill anything if we are restarting
        // by the time this method is called, the new
        // activity could have started those services
        // again. We will mess up the new activity
        // if we kill again.
        // Shelter Plus: nor when Android only recreates the screen (dark mode switched, screen
        // rotated): the new instance is already connecting to the same services
        if (!mRestarting && !isChangingConfigurations())
            doOnDestroy();
    }

    private void doOnDestroy() {
        DebugLog.d("MainActivity: stopping services");
        // If the activity is stopped first, then kill the KillerService
        // to avoid double-free
        stopService(new Intent(this, KillerService.class));

        Utility.killShelterServices(mServiceMain, mServiceWork);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        DebugLog.d("MainActivity: onTrimMemory(" + level + "), operation in progress=" + isOperationInProgress());
        if (level >= TRIM_MEMORY_BACKGROUND && mServiceMain != null && !isOperationInProgress()) {
            // We actually do not need to be in the background at all
            // (except when we are still waiting for provision to finish)
            // Just.. do not keep me at all.. please.
            // This is a dirty hack to ensure that the foreground service in work profile
            // will be killed along with this activity
            finish();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.main_activity_menu, menu);

        // Initialize the search button
        MenuItem searchItem = menu.findItem(R.id.main_menu_search);
        // Shelter Plus: on the Plus tab the search button searches the settings instead of apps
        searchItem.setOnActionExpandListener(new MenuItem.OnActionExpandListener() {
            @Override
            public boolean onMenuItemActionExpand(@NonNull MenuItem item) {
                ViewPager2 pager = findViewById(R.id.main_pager);
                if (pager != null && pager.getCurrentItem() == 2) {
                    openPage("net.typeblog.shelter.ui.SearchPage", null);
                    return false;
                }
                return true;
            }

            @Override
            public boolean onMenuItemActionCollapse(@NonNull MenuItem item) {
                return true;
            }
        });
        SearchView searchView = (SearchView) searchItem.getActionView();
        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                return false;
            }

            @Override
            public boolean onQueryTextChange(String newText) {
                mSearchQuery = newText.toLowerCase().trim();
                Intent intent = new Intent(BROADCAST_SEARCH_FILTER_CHANGED);
                intent.putExtra("text", newText.toLowerCase().trim());
                LocalBroadcastManager.getInstance(MainActivity.this)
                        .sendBroadcast(intent);
                return true;
            }
        });
        return true;
    }

    @Override
    public void onContextMenuClosed(Menu menu) {
        super.onContextMenuClosed(menu);
        LocalBroadcastManager.getInstance(this)
                .sendBroadcast(new Intent(BROADCAST_CONTEXT_MENU_CLOSED));
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        // Not past the lock: the toolbar is there, but nothing behind it may open (groups list
        // work apps; settings and installing need the work profile, not reached yet)
        if (!mUnlocked) return true;
        int itemId = item.getItemId();
        if (itemId == R.id.main_menu_freeze_all) {
            // This is the same as clicking on the batch freeze shortcut
            // so we just forward the request to DummyActivity
            Intent intent = new Intent(DummyActivity.PUBLIC_FREEZE_ALL);
            intent.setComponent(new ComponentName(this, DummyActivity.class));
            startActivity(intent);
            return true;
        } else if (itemId == R.id.main_menu_settings) {
            // Not before the work profile has answered (a second after opening): nothing in the
            // settings works without it, and the link below would be missing
            if (mServiceWork == null) return true;
            Intent settingsIntent = new Intent(this, SettingsActivity.class);
            Bundle extras = new Bundle();
            extras.putBinder("profile_service", mServiceWork.asBinder());
            settingsIntent.putExtra("extras", extras);
            startActivity(settingsIntent);
            return true;
        } else if (itemId == R.id.main_menu_unfreeze_all) {
            MainMenuActions.unfreezeAll(this);
            return true;
        } else if (itemId == R.id.main_menu_groups) {
            MainMenuActions.showGroups(this);
            return true;
        } else if (itemId == R.id.main_menu_sort_filter) {
            MainMenuActions.showSortAndFilter(this);
            return true;
        } else if (itemId == R.id.main_menu_essentials) {
            MainMenuActions.showEssentials(this);
            return true;
        } else if (itemId == R.id.main_menu_freeze_help) {
            MainMenuActions.showFreezeHelp(this);
            return true;
        } else if (itemId == R.id.main_menu_create_freeze_all_shortcut) {
            Intent launchIntent = new Intent(DummyActivity.PUBLIC_FREEZE_ALL);
            launchIntent.setComponent(new ComponentName(this, DummyActivity.class));
            launchIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            Utility.createLauncherShortcut(this, launchIntent,
                    Icon.createWithResource(this, R.mipmap.ic_freeze),
                    "shelter-freeze-all", getString(R.string.freeze_all_shortcut));
            return true;
        } else if (itemId == R.id.main_menu_install_app_to_profile) {
            // Shelter waits for the picker's answer (Shelter's lock and onTrimMemory too)
            beginOperation();
            try {
                mSelectApk.launch(null);
            } catch (RuntimeException e) {
                endOperation();
                Toast.makeText(this, R.string.settings_screen_unavailable, Toast.LENGTH_LONG).show();
            }
            return true;
        } else if (itemId == R.id.main_menu_show_all) {
            Runnable update = () -> {
                mShowAll = !item.isChecked();
                item.setChecked(mShowAll);
                LocalBroadcastManager.getInstance(this)
                        .sendBroadcast(new Intent(AppListFragment.BROADCAST_REFRESH));
            };

            if (!item.isChecked()) {
                new AlertDialog.Builder(this)
                        .setMessage(R.string.show_all_warning)
                        .setPositiveButton(R.string.first_run_alert_continue,
                                (dialog, which) -> update.run())
                        .setNegativeButton(R.string.first_run_alert_cancel, null)
                        .show();
            } else {
                update.run();
            }
            return true;
        } else if (itemId == R.id.main_menu_documents_ui) {
            Intent documentsUiIntent = new Intent(Intent.ACTION_VIEW);
            documentsUiIntent.setDataAndType(null, "vnd.android.document/root");
            startActivity(documentsUiIntent);
            return true;
        } else {
            return super.onOptionsItemSelected(item);
        }
    }

    private void onApkSelected(Uri uri) {
        endOperation();
        if (uri == null) return;
        // The answer reached a screen that is being rebuilt to ask again (back after the screen
        // went off): whoever picked the file has not passed the check
        if (!mUnlocked) return;
        String name = net.typeblog.shelter.util.ApkInstaller.displayName(this, uri);
        boolean bundle = net.typeblog.shelter.util.ApkInstaller.isBundle(name);
        boolean shizuku = SettingsManager.getInstance().getShizukuCloneEnabled()
                && net.typeblog.shelter.util.ShizukuHelper.isAvailable();
        if (name != null && !bundle && !name.toLowerCase().endsWith(".apk")) {
            Toast.makeText(this, R.string.apk_install_not_apk, Toast.LENGTH_LONG).show();
            return;
        }
        if (shizuku) {
            // Without the system's installer UI: the route that works on ROMs where it does not
            final int userId = getWorkUserId();
            if (userId < 0) {
                Toast.makeText(this, R.string.work_profile_unreachable, Toast.LENGTH_LONG).show();
                return;
            }
            beginOperation();
            net.typeblog.shelter.util.ApkInstaller.install(this, uri, userId, () -> {
                try {
                    mServiceWork.setShellAccessAllowed(true);
                } catch (RemoteException | RuntimeException e) {
                    DebugLog.e("Could not prepare the work profile for Shizuku", e);
                }
            }, (success, message) -> {
                endOperation();
                if (isFinishing() || isDestroyed()) {
                    // This screen was closed meanwhile: no window for a dialog, a toast says it
                    android.content.Context app = getApplicationContext();
                    Toast.makeText(app, success ? app.getString(R.string.install_app_to_profile_success)
                            : app.getString(R.string.apk_install_failed) + ": " + message, Toast.LENGTH_LONG).show();
                    return;
                }
                if (success) {
                    Toast.makeText(this, R.string.install_app_to_profile_success, Toast.LENGTH_LONG).show();
                    LocalBroadcastManager.getInstance(this)
                            .sendBroadcast(new Intent(AppListFragment.BROADCAST_REFRESH));
                } else {
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.apk_install_failed)
                            .setMessage(message)
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                }
            });
            return;
        }
        if (bundle) {
            new AlertDialog.Builder(this)
                    .setMessage(R.string.apk_install_bundle_needs_shizuku)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        if (mServiceWork == null) {
            Toast.makeText(this, R.string.work_profile_unreachable, Toast.LENGTH_LONG).show();
            return;
        }
        UriForwardProxy proxy = new UriForwardProxy(getApplicationContext(), uri);

        try {
            mServiceWork.installApk(proxy, new IAppInstallCallback.Stub() {
                @Override
                public void callback(int result) {
                    runOnUiThread(() -> {
                        // The other side will have closed the Fd for us
                        if (result == RESULT_OK)
                            Toast.makeText(MainActivity.this,
                                    R.string.install_app_to_profile_success, Toast.LENGTH_LONG).show();
                    });
                }
            });
        } catch (RemoteException e) {
            // Well, I don't know what to do then
        }
    }
}
