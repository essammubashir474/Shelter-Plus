package net.typeblog.shelter.ui;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.app.ProgressDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.StrictMode;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;

import net.typeblog.shelter.R;
import net.typeblog.shelter.ShelterApplication;
import net.typeblog.shelter.receivers.ShelterDeviceAdminReceiver;
import net.typeblog.shelter.services.FreezeService;
import net.typeblog.shelter.services.IAppInstallCallback;
import net.typeblog.shelter.services.IFileShuttleService;
import net.typeblog.shelter.services.IFileShuttleServiceCallback;
import net.typeblog.shelter.util.AuthenticationUtility;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FileProviderProxy;
import net.typeblog.shelter.util.InstallationProgressListener;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.Utility;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.UUID;

// DummyActivity does nothing about presenting any UI
// It is a wrapper over various different operations
// that might be required to perform across user profiles
// which is only possible through Intents that are in
// the crossProfileIntentFilter
public class DummyActivity extends Activity {
    public static final String FINALIZE_PROVISION = "net.typeblog.shelter.action.FINALIZE_PROVISION";
    public static final String START_SERVICE = "net.typeblog.shelter.action.START_SERVICE";
    public static final String TRY_START_SERVICE = "net.typeblog.shelter.action.TRY_START_SERVICE";
    public static final String INSTALL_PACKAGE = "net.typeblog.shelter.action.INSTALL_PACKAGE";
    public static final String UNINSTALL_PACKAGE = "net.typeblog.shelter.action.UNINSTALL_PACKAGE";
    public static final String UNFREEZE_AND_LAUNCH = "net.typeblog.shelter.action.UNFREEZE_AND_LAUNCH";
    public static final String PUBLIC_UNFREEZE_AND_LAUNCH = "net.typeblog.shelter.action.PUBLIC_UNFREEZE_AND_LAUNCH";
    public static final String PUBLIC_FREEZE_ALL = "net.typeblog.shelter.action.PUBLIC_FREEZE_ALL";
    public static final String FREEZE_ALL_IN_LIST = "net.typeblog.shelter.action.FREEZE_ALL_IN_LIST";
    // If we use the same intent for parent -> profile and profile -> parent, the user will
    // be prompted with the action chooser with only one choice in it when the intent is
    // forwarded by Utility.transferIntentToProfile()
    // This is a bad experience, so we use two to avoid this.
    public static final String START_FILE_SHUTTLE = "net.typeblog.shelter.action.START_FILE_SHUTTLE";
    public static final String START_FILE_SHUTTLE_2 = "net.typeblog.shelter.action.START_FILE_SHUTTLE_2";
    public static final String SYNCHRONIZE_PREFERENCE = "net.typeblog.shelter.action.SYNCHRONIZE_PREFERENCE";
    public static final String PACKAGEINSTALLER_CALLBACK = "net.typeblog.shelter.action.PACKAGEINSTALLER_CALLBACK";
    // Opens the "display over other apps" setting from inside the work profile, so that the user
    // lands on the entry of the Shelter instance that actually needs it
    public static final String OPEN_OVERLAY_SETTINGS = "net.typeblog.shelter.action.OPEN_OVERLAY_SETTINGS";
    // Run one of the ServiceCommands inside the work profile without a bound service
    // (shortcuts, Quick Settings tiles and requests from other apps have none)
    public static final String RUN_COMMAND = "net.typeblog.shelter.action.RUN_COMMAND";
    // RUN_COMMAND: where to send the answer (a Messenger) and the token to send with it, when the
    // request reaches a DummyActivity that is busy with another request. This screen is
    // singleTask, so Android then hands it over through onNewIntent, and the activity result can
    // only go to the first request's caller.
    public static final String EXTRA_REPLY = "net.typeblog.shelter.extra.REPLY";
    public static final String EXTRA_REPLY_TOKEN = "net.typeblog.shelter.extra.REPLY_TOKEN";

    // Only these actions are allowed without a valid signature
    private static final List<String> ACTIONS_ALLOWED_WITHOUT_SIGNATURE = Arrays.asList(
            FINALIZE_PROVISION,
            PUBLIC_FREEZE_ALL,
            PUBLIC_UNFREEZE_AND_LAUNCH);

    // Only these actions are allowed to be called from the same process (pre-registered)
    // without a valid signature
    private static final List<String> ACTIONS_ALLOWED_WITHOUT_SIGNATURE_SAME_PROCESS = Arrays.asList(
            INSTALL_PACKAGE,
            UNINSTALL_PACKAGE,
            UNFREEZE_AND_LAUNCH);

    // Returned instead of RESULT_CANCELED when a request had to be rejected because this side has
    // never received the authentication key. The main profile reacts by sending the key again.
    // (This happens if the very first request after provisioning got lost.)
    public static final int RESULT_NO_AUTH_KEY = RESULT_FIRST_USER + 100;

    private static final int REQUEST_INSTALL_PACKAGE = 1;
    private static final int REQUEST_PERMISSION_EXTERNAL_STORAGE= 2;
    private static final int REQUEST_PERMISSION_POST_NOTIFICATIONS = 3;

    private static boolean sHasRequestedPermission = false;

    // A state variable to record the last time DummyActivity was informed that someone
    // in the same process needs to call an action without signature
    // Since they must be in the same process as DummyActivity, it will be totally fine
    // to share a memory state
    private static volatile long sLastSameProcessRequest = -1;

    // Register that an intent will be sent to this Activity without signature
    // from the same process. Each registration is allowed for at most 5 seconds.
    public static synchronized void registerSameProcessRequest(Intent intent) {
        sLastSameProcessRequest = new Date().getTime();
        intent.putExtra("is_same_process", true);
    }

    private static synchronized boolean checkSameProcessRequest(Intent intent) {
        if (!intent.getBooleanExtra("is_same_process", false)) return false;
        if (sLastSameProcessRequest == -1) return false;

        boolean ret = new Date().getTime() - sLastSameProcessRequest <= 5000 // Timeout 5s
                && ACTIONS_ALLOWED_WITHOUT_SIGNATURE_SAME_PROCESS.contains(intent.getAction());
        if (ret) {
            sLastSameProcessRequest = -1; // Revoke the registered request
        }

        return ret;
    }

    // Whether an installation / uninstallation driven by this process is still waiting for its result.
    // While this is the case the process must stay alive, otherwise the session is left pending
    // forever and the caller never hears back.
    private static final long INSTALL_TIMEOUT = 10 * 60 * 1000;
    private static volatile long sInstallStartedAt = -1;

    public static boolean isInstallInProgress() {
        long startedAt = sInstallStartedAt;
        return startedAt != -1 && new Date().getTime() - startedAt < INSTALL_TIMEOUT;
    }

    private boolean mIsProfileOwner = false;
    private boolean mLaunchUnlocked = false;
    private boolean mAuthenticated = false;
    private DevicePolicyManager mPolicyManager = null;
    private InstallationProgressListener mProgressListener = null;
    private int mSessionId = -1;

    // RUN_COMMAND: the command ran (it runs at once, in onCreate()), with its answer
    private boolean mRan = false;
    private Bundle mRanResult = null;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null && savedInstanceState.getBoolean("ran", false)) {
            // Rebuilt by Android after its command ran, before it closed: not run a second time.
            // (Its answer went through the reply channel already, if the request has one.)
            Bundle result = savedInstanceState.getBundle("ranResult");
            if (result != null) setResult(RESULT_OK, new Intent().putExtra("result", result));
            finish();
            return;
        }

        mPolicyManager = getSystemService(DevicePolicyManager.class);
        mIsProfileOwner = mPolicyManager.isProfileOwnerApp(getPackageName());
        if (mIsProfileOwner) {
            // If we are the profile owner, we enforce all our policies
            // so that we can make sure those are updated with our app
            Utility.enforceWorkProfilePolicies(this);
            Utility.enforceUserRestrictions(this);
            SettingsManager.getInstance().applyAll();
        }

        // Verify the request right now, before anything can delay us.
        // A signature is only accepted for a short time after it was made; checking it after
        // the user has taken their time with a permission dialog would reject a valid request.
        // First check if we have a registered request from the same process
        // if it passes, we don't have to check if it has proper signature any more
        // Otherwise check the intent signature. We might receive an auth_key from the other side
        // any time; checking ensures that the first auth_key is properly received.
        // ONLY the first received one should be stored and trusted.
        mAuthenticated = checkSameProcessRequest(getIntent()) || AuthenticationUtility.checkIntent(getIntent());
        if (mAuthenticated && mIsProfileOwner) takeLink(getIntent());

        if (mIsProfileOwner) {
            synchronized (DummyActivity.class) {
                // Only ask while starting the service for the app list UI: it is the last step of
                // bringing up the UI and the one the notification is for. Asking in the middle of
                // other requests (or during finalization, where it would conflict with the
                // provisioning UI) makes them fail in confusing ways.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !sHasRequestedPermission
                        && mAuthenticated && START_SERVICE.equals(getIntent().getAction())) {
                    // Avoid requesting permission multiple times in one session
                    // This also prevents multiple instances of DummyActivity from being blocked on each other
                    sHasRequestedPermission = true;
                    // We pretty much only send notifications to keep the process inside work profile alive
                    // as such, only request the notification permission from inside the profile
                    // (normally we have granted it to ourselves as the profile owner already)
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_PERMISSION_POST_NOTIFICATIONS);
                        // Continue once the request has been completed (see onRequestPermissionResult)
                        return;
                    }
                }
            }
        }

        init();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mRan) {
            outState.putBoolean("ran", true);
            outState.putBundle("ranResult", mRanResult);
        }
    }

    // Shelter Plus: a request from the main profile may bring the main profile's end of the
    // direct link. This process may have been restarted since the link was last set up (it exits
    // when Shelter is closed), so take it again if it is gone: events, the watch relay and state
    // reports need it. Only for requests that passed the signature check, in the work profile.
    private void takeLink(Intent intent) {
        android.os.Bundle link = intent.getBundleExtra("plus_link");
        if (link == null) return;
        if (net.typeblog.shelter.services.ScreenshotSyncService.sink() == null) {
            android.os.IBinder b = link.getBinder("sink");
            if (b != null && b.isBinderAlive()) {
                net.typeblog.shelter.services.ScreenshotSyncService.setSink(
                        net.typeblog.shelter.services.IScreenshotSink.Stub.asInterface(b));
            }
        }
        // The sync service is what keeps this process (and the link) alive once Shelter's
        // screens are closed; it may not have been started since the last update
        net.typeblog.shelter.services.ScreenshotSyncService.startIfEnabled(this);
    }

    private void init() {
        Intent intent = getIntent();
        DebugLog.d("DummyActivity: action=" + intent.getAction() + ", profile owner=" + mIsProfileOwner);

        // The request has been verified in onCreate()
        if (!mAuthenticated && !ACTIONS_ALLOWED_WITHOUT_SIGNATURE.contains(intent.getAction())) {
            // Unauthenticated! Just exit IMMEDIATELY
            DebugLog.d("DummyActivity: rejected an intent without a valid signature: " + intent.getAction()
                    + " (have a key: " + AuthenticationUtility.hasKey()
                    + ", too old: " + AuthenticationUtility.isExpired(intent) + ")");
            if (!AuthenticationUtility.hasKey()) {
                setResult(RESULT_NO_AUTH_KEY);
            }
            // An automation request waits for an answer (CommandActivity): it still gets one
            if (RUN_COMMAND.equals(intent.getAction())) reply(intent, refusal(intent));
            finish();
            return;
        }

        if (START_SERVICE.equals(intent.getAction())) {
            actionStartService();
        } else if (TRY_START_SERVICE.equals(intent.getAction())) {
            // Dummy activity with dummy intent won't ever fail :)
            // This is used for testing if work mode is disabled from MainActivity
            setResult(RESULT_OK);
            finish();
        } else if (INSTALL_PACKAGE.equals(intent.getAction())) {
            actionInstallPackage();
        } else if (UNINSTALL_PACKAGE.equals(intent.getAction())) {
            actionUninstallPackage();
        } else if (FINALIZE_PROVISION.equals(intent.getAction())) {
            actionFinalizeProvision();
        } else if (UNFREEZE_AND_LAUNCH.equals(intent.getAction()) || PUBLIC_UNFREEZE_AND_LAUNCH.equals(intent.getAction())) {
            actionUnfreezeAndLaunch();
        } else if (PUBLIC_FREEZE_ALL.equals(intent.getAction())) {
            actionPublicFreezeAll();
        } else if (FREEZE_ALL_IN_LIST.equals(intent.getAction())) {
            actionFreezeAllInList();
        } else if (START_FILE_SHUTTLE.equals(intent.getAction()) || START_FILE_SHUTTLE_2.equals(intent.getAction())) {
            actionStartFileShuttle();
        } else if (SYNCHRONIZE_PREFERENCE.equals(intent.getAction())) {
            actionSynchronizePreference();
        } else if (OPEN_OVERLAY_SETTINGS.equals(intent.getAction())) {
            actionOpenOverlaySettings();
        } else if (RUN_COMMAND.equals(intent.getAction())) {
            actionRunCommand();
        } else {
            finish();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);

        if (PACKAGEINSTALLER_CALLBACK.equals(intent.getAction()) && intent.getExtras() != null) {
            int status = intent.getExtras().getInt(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            String message = intent.getExtras().getString(PackageInstaller.EXTRA_STATUS_MESSAGE);
            DebugLog.d("PackageInstaller callback: status=" + status + ", message=" + message);

            switch (status) {
                case PackageInstaller.STATUS_PENDING_USER_ACTION:
                    try {
                        startActivity((Intent) intent.getExtras().get(Intent.EXTRA_INTENT));
                    } catch (RuntimeException e) {
                        DebugLog.e("Could not show the system's confirmation dialog", e);
                        abandonSession();
                        appInstallFinished(Activity.RESULT_CANCELED);
                    }
                    break;
                case PackageInstaller.STATUS_SUCCESS:
                    appInstallFinished(Activity.RESULT_OK);
                    break;
                default:
                    if (status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                        // Tell the user why, instead of silently returning to the list
                        Toast.makeText(this, getString(R.string.install_failed,
                                message != null ? message : String.valueOf(status)), Toast.LENGTH_LONG).show();
                    }
                    appInstallFinished(Activity.RESULT_CANCELED);
                    break;
            }
            return;
        }

        // This screen is singleTask: a request sent while it still works on an earlier one (the
        // main screen's START_SERVICE waiting for the service or a permission prompt, for
        // example) lands here instead of on a screen of its own. A command must not be lost: run
        // it now, and answer it through its own reply channel. This screen's result and its
        // finishing stay with the request it was started for.
        if (RUN_COMMAND.equals(intent.getAction())) {
            runLateCommand(intent);
        } else {
            DebugLog.d("DummyActivity: busy with " + getIntent().getAction() + ", dropped " + intent.getAction());
        }
    }

    private void runLateCommand(Intent intent) {
        if (!mIsProfileOwner) return;
        String method = intent.getStringExtra("method");
        if (!(checkSameProcessRequest(intent) || AuthenticationUtility.checkIntent(intent))) {
            DebugLog.d("DummyActivity: rejected a late request without a valid signature: " + method);
            reply(intent, refusal(intent));
            return;
        }
        takeLink(intent);
        DebugLog.d("DummyActivity: running " + method + ", which came while busy with " + getIntent().getAction());
        reply(intent, runCommand(intent));
    }

    // The answer to a RUN_COMMAND request whose signature was refused. A request that was signed
    // properly but too long ago is still refused (the check stays as it is); its answer only says
    // why: the work profile was locked, and its PIN took longer than the signature lasts.
    private Bundle refusal(Intent intent) {
        return net.typeblog.shelter.plus.PlusCommands.error(getString(AuthenticationUtility.isExpired(intent)
                ? R.string.api_work_locked_too_long : R.string.work_profile_unreachable));
    }

    // Sends the answer of a request to its reply channel, if it has one
    private static void reply(Intent intent, Bundle result) {
        try {
            android.os.Messenger to = intent.getParcelableExtra(EXTRA_REPLY);
            String token = intent.getStringExtra(EXTRA_REPLY_TOKEN);
            if (to == null || token == null) return;
            android.os.Message m = android.os.Message.obtain();
            Bundle data = new Bundle();
            data.putString("token", token);
            data.putBundle("result", result);
            m.setData(data);
            to.send(m);
        } catch (RemoteException | RuntimeException e) {
            DebugLog.e("DummyActivity: could not answer a late request", e);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_INSTALL_PACKAGE) {
            appInstallFinished(resultCode);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        if (requestCode == REQUEST_PERMISSION_EXTERNAL_STORAGE) {
            if (grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                doStartFileShuttle();
            } else {
                finish();
            }
        } else if (requestCode == REQUEST_PERMISSION_POST_NOTIFICATIONS) {
            // Regardless of the result, continue initialization
            // This is fine because most functionalities will work anyway; it will just be a bit buggy
            // and unreliable.
            init();
        } else {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
    }

    private void actionFinalizeProvision() {
        if (mIsProfileOwner) {
            // Only notify the main profile on pre-Oreo
            // After Oreo, since we use the activity-based finalization flow,
            // the setup wizard will wait until we finish finalization before returning
            // (Note: the actual finalization is done by common code in onCreate)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                // This is the action used by DeviceAdminReceiver to finalize the setup
                // The work has been finished in onCreate(), now we just have to
                // inform the main profile about this
                Intent intent = new Intent(FINALIZE_PROVISION);
                // We don't need signature for this intent
                Utility.transferIntentToProfileUnsigned(this, intent);
                startActivity(intent);
            }
            finish();
        } else {
            // Set the flag telling MainActivity that we have now finished provisioning
            LocalStorageManager.getInstance()
                    .setBoolean(LocalStorageManager.PREF_HAS_SETUP, true);
            LocalStorageManager.getInstance()
                    .setBoolean(LocalStorageManager.PREF_IS_SETTING_UP, false);
            Intent intent = new Intent(SetupWizardActivity.ACTION_PROFILE_PROVISIONED);
            intent.setComponent(new ComponentName(this, SetupWizardActivity.class));
            startActivity(intent);
            Toast.makeText(this, getString(R.string.provision_finished), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void actionStartService() {
        // This needs to be foreground because this activity won't be able to hold
        // the ServiceConnection to it.
        ((ShelterApplication) getApplication()).bindShelterService(new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                Intent data = new Intent();
                Bundle bundle = new Bundle();
                bundle.putBinder("service", service);
                data.putExtra("extra", bundle);
                setResult(RESULT_OK, data);
                finish();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                // dummy
            }
        }, true);
    }

    private void actionInstallPackage() {
        Uri uri = null;
        if (getIntent().hasExtra("package")) {
            uri = Uri.fromParts("package", getIntent().getStringExtra("package"), null);
        }
        StrictMode.VmPolicy policy = StrictMode.getVmPolicy();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O || getIntent().hasExtra("direct_install_apk")) {
            if (getIntent().hasExtra("apk")) {
                // I really have no idea about why the "package:" uri do not work
                // after Android O, anyway we fall back to using the apk path...
                // Since I have plan to support pre-O in later versions, I keep this
                // branch in case that we reduce minSDK in the future.
                uri = Uri.fromFile(new File(getIntent().getStringExtra("apk")));
            } else if (getIntent().hasExtra("direct_install_apk")) {
                // Directly install an APK inside the profile
                // The APK will be an Uri from our own FileProviderProxy
                // which points to an opened Fd in another profile.
                // We must close the Fd when we finish.
                uri = getIntent().getParcelableExtra("direct_install_apk");
            }

            // A permissive VmPolicy must be set to work around
            // the limitation on cross-application Uri
            StrictMode.setVmPolicy(new StrictMode.VmPolicy.Builder().build());
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                // For Q, since we use the more "manual" method of installation,
                // we have to also pass the split APKs ("Configuration APKs" as Google calls it)
                // Although these are available since API 26, we don't need to
                // take care of them for versions before Q since we don't actually
                // install the APKs before Q.
                actionInstallPackageQ(uri, getIntent().getStringArrayExtra("split_apks"));
            } catch (IOException | RuntimeException e) {
                DebugLog.e("Could not start the installation", e);
                abandonSession();
                Toast.makeText(this, getString(R.string.install_failed, e.toString()), Toast.LENGTH_LONG).show();
                appInstallFinished(Activity.RESULT_CANCELED);
            }
        } else {
            Intent intent = new Intent(Intent.ACTION_INSTALL_PACKAGE, uri);
            intent.putExtra(Intent.EXTRA_INSTALLER_PACKAGE_NAME, getPackageName());
            intent.putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true);
            intent.putExtra(Intent.EXTRA_RETURN_RESULT, true);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(intent, REQUEST_INSTALL_PACKAGE);
        }

        // Restore the VmPolicy anyway
        StrictMode.setVmPolicy(policy);
    }

    // On Android Q, ACTION_INSTALL_PACKAGE has been deprecated.
    // We have to switch to using PackageInstaller for the job, which isn't quite
    // as elegant because now we really need to read the entire apk and write to it
    // Keep this case only for Q for now.
    private void actionInstallPackageQ(Uri uri, String[] split_apks) throws IOException {
        PackageInstaller pi = getPackageManager().getPackageInstaller();

        // Sessions of earlier attempts that never got an answer (e.g. because the process was
        // killed while the system's confirmation dialog was showing) stay around forever.
        // Nothing is waiting for them any more, so get rid of them before starting a new one.
        try {
            for (PackageInstaller.SessionInfo info : pi.getMySessions()) {
                DebugLog.d("Abandoning stale install session " + info.getSessionId());
                pi.abandonSession(info.getSessionId());
            }
        } catch (RuntimeException e) {
            DebugLog.e("Could not clean up stale install sessions", e);
        }

        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        if (getIntent().hasExtra("package")) {
            params.setAppPackageName(getIntent().getStringExtra("package"));
        }
        int sessionId = pi.createSession(params);
        mSessionId = sessionId;
        sInstallStartedAt = new Date().getTime();
        DebugLog.d("Created install session " + sessionId + " for " + getIntent().getStringExtra("package"));

        // Show the progress dialog first
        mProgressListener = new InstallationProgressListener(this, pi, sessionId);
        mProgressListener.setOnCancelListener(() -> {
            DebugLog.d("Installation cancelled from the progress dialog");
            abandonSession();
            appInstallFinished(Activity.RESULT_CANCELED);
        });
        pi.registerSessionCallback(mProgressListener);

        PackageInstaller.Session session = pi.openSession(sessionId);
        doInstallPackageQ(uri, split_apks, session, (error) -> {
            if (isFinishing() || isDestroyed() || mSessionId != sessionId) {
                // Cancelled in the meantime
                session.close();
                return;
            }

            if (error != null) {
                // Committing a session with missing or truncated APKs can only fail in confusing ways
                DebugLog.e("Could not copy the APKs into the install session", error);
                session.close();
                abandonSession();
                Toast.makeText(this, getString(R.string.install_failed, error.toString()), Toast.LENGTH_LONG).show();
                appInstallFinished(Activity.RESULT_CANCELED);
                return;
            }

            // We have finished piping the streams, show the progress as 10%
            session.setStagingProgress(0.1f);

            // Commit the session
            Intent intent = new Intent(this, DummyActivity.class);
            intent.setAction(PACKAGEINSTALLER_CALLBACK);
            Bundle options = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // The result is delivered by the system by starting this activity again. Since
                // Android 15 a PendingIntent only starts activities if its creator says so explicitly.
                options = ActivityOptions.makeBasic()
                        .setPendingIntentCreatorBackgroundActivityStartMode(
                                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                        .toBundle();
            }
            PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent,
                    PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT, options);
            session.commit(pendingIntent.getIntentSender());
            DebugLog.d("Committed install session " + sessionId);
        });
    }

    private interface CopyCallback {
        // error is null when every APK has been written to the session
        void onFinished(IOException error);
    }

    // The background part of the installation process on Q (reading APKs etc)
    // that must be executed on another thread
    // Put them in background to avoid stalling the UI thread
    private void doInstallPackageQ(Uri baseUri, String[] split_apks, PackageInstaller.Session session, CopyCallback callback) {
        ArrayList<Uri> uris = new ArrayList<>();
        uris.add(baseUri);
        if (split_apks != null && split_apks.length > 0) {
            for (String apk : split_apks) {
                uris.add(Uri.fromFile(new File(apk)));
            }
        }

        new Thread(() -> {
            IOException error = null;
            for (Uri uri : uris) {
                try (InputStream is = getContentResolver().openInputStream(uri)) {
                    if (is == null) throw new IOException("Cannot open " + uri);
                    // The length is unknown for streams forwarded from the other profile
                    try (OutputStream os = session.openWrite(UUID.randomUUID().toString(), 0, -1)) {
                        Utility.pipe(is, os);
                        session.fsync(os);
                    }
                } catch (IOException e) {
                    error = e;
                    break;
                } catch (RuntimeException e) {
                    error = new IOException(e);
                    break;
                }
            }

            final IOException result = error;
            runOnUiThread(() -> callback.onFinished(result));
        }).start();
    }

    private void abandonSession() {
        if (mSessionId == -1) return;
        try {
            getPackageManager().getPackageInstaller().abandonSession(mSessionId);
        } catch (RuntimeException e) {
            // Already gone
        }
        mSessionId = -1;
    }

    private void actionUninstallPackage() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            actionUninstallPackageQ();
            return;
        }

        Uri uri = Uri.fromParts("package", getIntent().getStringExtra("package"), null);
        Intent intent = new Intent(Intent.ACTION_UNINSTALL_PACKAGE, uri);
        intent.putExtra(Intent.EXTRA_RETURN_RESULT, true);
        // Currently, Install & Uninstall share the same logic
        // after starting the system PackageInstaller
        // because the only thing to do is to call the callback
        // with the result code.
        // If ANY separate logic is added for any of them,
        // the request code should be separated.
        startActivityForResult(intent, REQUEST_INSTALL_PACKAGE);
    }

    private void actionUninstallPackageQ() {
        PackageInstaller pi = getPackageManager().getPackageInstaller();
        Intent intent = new Intent(this, DummyActivity.class);
        intent.setAction(PACKAGEINSTALLER_CALLBACK);
        Bundle options = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            options = ActivityOptions.makeBasic()
                    .setPendingIntentCreatorBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    .toBundle();
        }
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, intent,
                PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT, options);
        sInstallStartedAt = new Date().getTime();
        pi.uninstall(getIntent().getStringExtra("package"), pendingIntent.getIntentSender());
    }

    private void appInstallFinished(int resultCode) {
        DebugLog.d("Install / uninstall finished with result " + resultCode);
        sInstallStartedAt = -1;
        mSessionId = -1;
        if (mProgressListener != null) {
            mProgressListener.dismiss();
            mProgressListener = null;
        }

        // Clear the fd anyway since we have finished installation.
        // Because we might have been installing an APK opened from
        // the other profile. We don't know, but just clean it.
        FileProviderProxy.clearForwardProxy();

        // Send the result code back to the caller
        Bundle callbackExtra = getIntent().getBundleExtra("callback");
        if (callbackExtra != null) {
            IAppInstallCallback callback = IAppInstallCallback.Stub
                    .asInterface(callbackExtra.getBinder("callback"));

            try {
                if (callback != null) callback.callback(resultCode);
            } catch (RemoteException | RuntimeException e) {
                // The caller is gone; nothing to report to
            }
        }

        finish();
    }

    // The system's install prompt opens on top of this activity, which pauses it
    @Override
    protected void onPause() {
        super.onPause();
        if (mProgressListener != null) mProgressListener.setCovered(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mProgressListener != null) mProgressListener.setCovered(false);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mProgressListener != null) {
            mProgressListener.dismiss();
            mProgressListener = null;
        }
    }

    private void actionUnfreezeAndLaunch() {
        // Unfreeze and launch an app
        // (actually this also works if the app is not frozen at all)
        // For now we only support apps in Work profile,
        // so we just check if we are profile owner here
        if (!mIsProfileOwner) {
            if (!mLaunchUnlocked && net.typeblog.shelter.util.AppLock.isLaunchLocked()
                    && !net.typeblog.shelter.util.AppLock.recentlyUnlocked()) {
                // The user wants the phone's own check before a work app is opened
                net.typeblog.shelter.util.AppLock.authenticate(this, getString(R.string.app_lock_launch_title), () -> {
                    mLaunchUnlocked = true;
                    actionUnfreezeAndLaunch();
                }, this::finish);
                return;
            }

            // Forward it to work profile
            Intent intent = new Intent(UNFREEZE_AND_LAUNCH);
            Utility.transferIntentToProfile(this, intent);
            String packageName = getIntent().getStringExtra("packageName");
            intent.putExtra("packageName", packageName);
            intent.putExtra("shouldFreeze",
                    SettingsManager.getInstance().getAutoFreezeServiceEnabled() &&
                            LocalStorageManager.getInstance()
                                .stringListContains(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE, packageName));
            if (getIntent().hasExtra("linkedPackages")) {
                // Multiple apps should be unfrozen here
                String[] packages = getIntent().getStringExtra("linkedPackages").split(",");
                boolean[] packagesShouldFreeze = new boolean[packages.length];

                for (int i = 0; i < packages.length; i++) {
                    // Apps in linkedPackages may also need to be auto-frozen
                    // thus, we loop through them and fetch the settings
                    packagesShouldFreeze[i] = SettingsManager.getInstance().getAutoFreezeServiceEnabled() &&
                            LocalStorageManager.getInstance()
                                    .stringListContains(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE, packages[i]);
                }
                intent.putExtra("linkedPackages", packages);
                intent.putExtra("linkedPackagesShouldFreeze", packagesShouldFreeze);
            }
            startActivity(intent);
            finish();
            return;
        }

        // If we have multiple linked apps to unfreeze before launching the main one
        if (getIntent().hasExtra("linkedPackages")) {
            String[] packages = getIntent().getStringArrayExtra("linkedPackages");
            boolean[] packagesShouldFreeze = getIntent().getBooleanArrayExtra("linkedPackagesShouldFreeze");

            for (int i = 0; i < packages.length; i++) {
                // Unfreeze everything (counted for "Your stats" when the app was frozen)
                net.typeblog.shelter.plus.Stats.setHiddenCounted(mPolicyManager,
                        new ComponentName(this, ShelterDeviceAdminReceiver.class),
                        packages[i], false);
                // Register freeze service
                if (packagesShouldFreeze[i]) {
                    registerAppToFreeze(packages[i]);
                }
            }
        }

        // Here is the main package to launch
        String packageName = getIntent().getStringExtra("packageName");

        // Unfreeze the app first (counted for "Your stats" when it was frozen)
        net.typeblog.shelter.plus.Stats.setHiddenCounted(mPolicyManager,
                new ComponentName(this, ShelterDeviceAdminReceiver.class),
                packageName, false);
        net.typeblog.shelter.plus.Api.workFrozen(java.util.Collections.singletonList(packageName), false);

        // Query the start intent
        Intent launchIntent = getPackageManager().getLaunchIntentForPackage(packageName);

        if (launchIntent != null) {
            if (getIntent().getBooleanExtra("shouldFreeze", false)) {
                registerAppToFreeze(packageName);
            }
            startActivity(launchIntent);
        } else {
            // Acknowledge the user that the application cannot be launched
            Toast.makeText(this, getString(R.string.launch_app_fail, packageName), Toast.LENGTH_SHORT).show();
        }

        finish();
    }

    private void registerAppToFreeze(String packageName) {
        // On the keep-alive list, or "Never" on its Manage page: left alone here like everywhere else
        if (net.typeblog.shelter.util.FreezeAutomation.getRule(packageName)
                == net.typeblog.shelter.util.FreezeAutomation.RULE_NEVER) return;
        FreezeService.registerAppToFreeze(packageName);
        startService(new Intent(this, FreezeService.class));
    }

    private void actionPublicFreezeAll() {
        // For now we only support freezing apps in work profile
        // so forward this to DummyActivity in work profile
        // after loading the full list to freeze
        if (!mIsProfileOwner) {
            Intent intent = new Intent(FREEZE_ALL_IN_LIST);
            Utility.transferIntentToProfile(this, intent);
            String[] list = LocalStorageManager.getInstance()
                    .getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE);
            intent.putExtra("list", list);
            startActivity(intent);
            finish();
        } else {
            throw new RuntimeException("unimplemented");
        }
    }

    private void actionFreezeAllInList() {
        if (mIsProfileOwner) {
            String[] list = getIntent().getStringArrayExtra("list");
            for (String pkg : list) {
                // Counted for "Your stats" when the app was not frozen already
                net.typeblog.shelter.plus.Stats.setHiddenCounted(mPolicyManager,
                        new ComponentName(this, ShelterDeviceAdminReceiver.class),
                        pkg, true);
            }
            net.typeblog.shelter.plus.Api.workFrozen(java.util.Arrays.asList(list), true);
            stopService(new Intent(this, FreezeService.class)); // Stop the auto-freeze service
            Toast.makeText(this, R.string.freeze_all_success, Toast.LENGTH_SHORT).show();
            finish();
        } else {
            finish();
        }
    }

    private void actionStartFileShuttle() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            // This requires the permission WRITE_EXTERNAL_STORAGE
            if (checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
                doStartFileShuttle();
            } else {
                requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_PERMISSION_EXTERNAL_STORAGE);
            }
        } else {
            // The all file access permission should have been granted when enabling File Shuttle
            // since Android R.
            if (Utility.checkAllFileAccessPermission() && Utility.checkSystemAlertPermission(this)) {
                doStartFileShuttle();
            } else {
                finish();
            }
        }
    }

    private void doStartFileShuttle() {
        ((ShelterApplication) getApplication()).bindFileShuttleService(new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                IFileShuttleService shuttle = IFileShuttleService.Stub.asInterface(service);
                IFileShuttleServiceCallback callback = IFileShuttleServiceCallback.Stub.asInterface(
                        getIntent().getBundleExtra("extra").getBinder("callback"));
                try {
                    callback.callback(shuttle);
                } catch (RemoteException e) {
                    // Do Nothing
                }

                finish();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                // Do Nothing
            }
        });
    }

    // Open a settings screen from inside the work profile, so that what the user sees belongs
    // to this profile. Which screen is chosen by the "target" extra; only the ones listed here.
    // The commands that may arrive this way. Destructive ones (deleting the profile, clearing
    // data, changing policies) are deliberately only reachable from Shelter's own screens.
    private static final List<String> RUNNABLE_COMMANDS = Arrays.asList(
            net.typeblog.shelter.plus.PlusCommands.MODE_APPLY,
            net.typeblog.shelter.plus.PlusCommands.F_START,
            net.typeblog.shelter.plus.PlusCommands.F_END,
            net.typeblog.shelter.services.ServiceCommands.SET_FROZEN,
            net.typeblog.shelter.services.ServiceCommands.SET_SUSPENDED,
            net.typeblog.shelter.services.ServiceCommands.UNFREEZE_ALL,
            net.typeblog.shelter.services.ServiceCommands.FREEZE_SCOPE,
            net.typeblog.shelter.services.ServiceCommands.FREEZE_AND_LOCK,
            net.typeblog.shelter.services.ServiceCommands.TIMED_UNFREEZE,
            net.typeblog.shelter.services.ServiceCommands.LOCK_NOW,
            net.typeblog.shelter.services.ServiceCommands.SET_SCREENSHOT_SYNC,
            // Sent only by the "Delete work profile" tile, after its confirmation. Like every
            // request that arrives here it carries the signature only Shelter itself can make.
            net.typeblog.shelter.services.ServiceCommands.WIPE_PROFILE);

    private void actionRunCommand() {
        if (mIsProfileOwner) {
            Bundle result = runCommand(getIntent());
            mRan = true;
            mRanResult = result;
            setResult(RESULT_OK, new Intent().putExtra("result", result));
            // The same answer through the reply channel, if the request has one (automation
            // requests). If the work profile was locked, Android showed its PIN screen first and
            // then started this request anew, with nobody to receive this screen's result. The
            // caller takes whichever answer comes first.
            reply(getIntent(), result);
            if (getIntent().getBooleanExtra("quiet", false)) {
                // An automation request: finished a moment later, not right here. A second one
                // sent at the same time (while this process was still starting) waits on this
                // screen, and Android only hands it over (onNewIntent) after onCreate; finishing
                // now would drop it. (This screen shows nothing, and the automation request has a
                // see-through screen of its own up meanwhile anyway.)
                new android.os.Handler(android.os.Looper.getMainLooper()).post(this::finish);
                return;
            }
        }
        finish();
    }

    // Work profile: runs the command a RUN_COMMAND request carries (only a signed request gets
    // here) and returns its answer. Shows the request's message (tiles, shortcuts) unless it came
    // from the automation API.
    private Bundle runCommand(Intent intent) {
        String method = intent.getStringExtra("method");
        Bundle args = intent.getBundleExtra("args");
        if (args == null) args = new Bundle();
        // From the automation API (CommandActivity): checked there against the user's
        // switches; answered with a result instead of messages
        boolean api = intent.getBooleanExtra("quiet", false);
        net.typeblog.shelter.plus.Api.Access access = net.typeblog.shelter.plus.Api.access(method, args);
        boolean apiAllowed = api && (access == net.typeblog.shelter.plus.Api.Access.ALLOWED
                || access == net.typeblog.shelter.plus.Api.Access.DANGEROUS);
        if (!RUNNABLE_COMMANDS.contains(method) && !apiAllowed) {
            DebugLog.d("DummyActivity: refused to run " + method);
            return net.typeblog.shelter.plus.PlusCommands.error("Not available: " + method);
        }
        Bundle result = net.typeblog.shelter.services.ServiceCommands.handle(this, method, args);
        if (api) return result;
        String message = intent.getStringExtra("message");
        // A counted message (Utility.runInWorkProfileCounted): a plurals resource
        int counted = intent.getIntExtra("countedMessage", 0);
        if (counted != 0 && result.containsKey("count")) {
            try {
                int n = result.getInt("count");
                message = getResources().getQuantityString(counted, n, n);
            } catch (android.content.res.Resources.NotFoundException e) {
                message = null;
            }
        }
        if (result.getBoolean("ok", false)) {
            if (message != null && counted != 0) {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            } else if (message != null) {
                Toast.makeText(this, result.containsKey("count")
                        ? String.format(message, result.getInt("count")) : message, Toast.LENGTH_SHORT).show();
            }
        } else {
            Toast.makeText(this, getString(R.string.command_failed, result.getString("error")),
                    Toast.LENGTH_LONG).show();
        }
        return result;
    }

    private void actionOpenOverlaySettings() {
        String target = getIntent().getStringExtra("target");
        if (target == null) target = "overlay";
        String pkg = getIntent().getStringExtra("package");
        Uri self = Uri.parse("package:" + getPackageName());
        java.util.List<Intent> candidates = new ArrayList<>();
        switch (target) {
            case "overlay":
                candidates.add(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, self));
                candidates.add(new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
                break;
            case "keyboard":
                candidates.add(new Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS));
                break;
            case "lock":
                candidates.add(new Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD));
                candidates.add(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS));
                break;
            case "vpn":
                candidates.add(new Intent(android.provider.Settings.ACTION_VPN_SETTINGS));
                break;
            case "autofill":
                candidates.add(new Intent("android.settings.AUTOFILL_SETTINGS"));
                candidates.add(new Intent(android.provider.Settings.ACTION_SETTINGS));
                break;
            case "usage":
                candidates.add(new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS));
                break;
            case "downloads":
                // Shelter Plus: the Files app of the work profile, at its Download folder
                candidates.add(new Intent(Intent.ACTION_VIEW).setDataAndType(
                        android.provider.DocumentsContract.buildRootUri("com.android.providers.downloads.documents", "downloads"),
                        "vnd.android.document/root"));
                candidates.add(new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS));
                break;
            case "notification_listener":
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    candidates.add(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                    new android.content.ComponentName(this,
                                            net.typeblog.shelter.plus.WorkNotificationService.class).flattenToString()));
                }
                candidates.add(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                break;
            case "all_files":
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    candidates.add(new Intent(
                            android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, self));
                    candidates.add(new Intent(
                            android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                }
                break;
            case "battery":
                candidates.add(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                break;
            case "notifications":
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    candidates.add(new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,
                                    pkg != null ? pkg : getPackageName()));
                }
                break;
            case "app_details":
                if (pkg != null) {
                    candidates.add(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + pkg)));
                }
                break;
            case "settings":
                candidates.add(new Intent(android.provider.Settings.ACTION_SETTINGS));
                break;
            case "write_settings":
                // "Modify system settings" for Shelter itself (a work sound, a mode's brightness)
                candidates.add(new Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, self));
                candidates.add(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, self));
                break;
            case "full_screen": {
                // "Full-screen notifications" of one app (Android 14+): what a call screen needs
                Uri app = Uri.parse("package:" + (pkg != null ? pkg : getPackageName()));
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    candidates.add(new Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, app));
                }
                candidates.add(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app));
                break;
            }
            default:
                break;
        }

        boolean opened = false;
        for (Intent settings : candidates) {
            try {
                startActivity(settings);
                opened = true;
                break;
            } catch (RuntimeException e) {
                // Not available on this system; try the next candidate
            }
        }
        if (!opened) {
            DebugLog.d("No settings screen available for target " + target);
            Toast.makeText(this, R.string.settings_screen_unavailable, Toast.LENGTH_LONG).show();
        }
        finish();
    }

    private void actionSynchronizePreference() {
        String name = getIntent().getStringExtra("name");
        if (getIntent().hasExtra("boolean")) {
            LocalStorageManager.getInstance()
                    .setBoolean(name, getIntent().getBooleanExtra("boolean", false));
        } else if (getIntent().hasExtra("int")) {
            LocalStorageManager.getInstance()
                    .setInt(name, getIntent().getIntExtra("int", Integer.MIN_VALUE));
        }
        // TODO: Cases for other types
        SettingsManager.getInstance().applyAll();
        if (mIsProfileOwner) {
            // Refresh profile policies because
            // settings may have been changed
            Utility.enforceWorkProfilePolicies(this);
        }
        finish();
    }
}
