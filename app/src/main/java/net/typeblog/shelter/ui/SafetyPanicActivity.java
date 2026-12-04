package net.typeblog.shelter.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.os.Bundle;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.SafetyMain;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

// Shelter as a "panic responder" for PanicKit apps (Ripple, PanicButton and others).
// - CONNECT: the panic app asks to be the one that may trigger Shelter; the user says yes or no.
// - DISCONNECT: the connected app lets go.
// - TRIGGER: the panic button was pressed. Only the connected app is obeyed. Shelter then does
//   what was chosen in Shelter Plus, Safety: lock, hide the apps and lock, or delete the profile.
// Panic apps start this with startActivityForResult, which tells Shelter who is calling.
public class SafetyPanicActivity extends Activity {
    static final String ACTION_CONNECT = "info.guardianproject.panic.action.CONNECT";
    static final String ACTION_DISCONNECT = "info.guardianproject.panic.action.DISCONNECT";
    static final String ACTION_TRIGGER = "info.guardianproject.panic.action.TRIGGER";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String action = getIntent().getAction();
        String caller = getCallingPackage();
        if (action == null || Utility.isProfileOwner(this)
                || !LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_HAS_SETUP)) {
            finish();
            return;
        }
        switch (action) {
            case ACTION_TRIGGER:
                try {
                    SafetyMain.onPanicTrigger(this, caller);
                } catch (RuntimeException e) {
                    DebugLog.e("Panic: could not respond", e);
                }
                finish();
                break;
            case ACTION_DISCONNECT:
                if (caller != null && caller.equals(SafetyMain.panicApp())) {
                    SafetyMain.setPanicApp(null);
                    setResult(RESULT_OK);
                }
                finish();
                break;
            case ACTION_CONNECT:
                connect(caller);
                break;
            default:
                finish();
        }
    }

    private void connect(String caller) {
        if (caller == null || caller.equals(getPackageName())) {
            finish();
            return;
        }
        String label = caller;
        try {
            PackageManager pm = getPackageManager();
            label = pm.getApplicationLabel(pm.getApplicationInfo(caller, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            // Keep the package name
        }
        String response = SafetyMain.panicResponse();
        int what = "wipe".equals(response) ? R.string.safety_panic_response_wipe
                : "lock".equals(response) ? R.string.safety_panic_response_lock : R.string.safety_panic_response_freeze;
        new AlertDialog.Builder(this, ListStyle.dialogTheme(this))
                .setTitle(R.string.safety_panic_connect_title)
                .setMessage(getString(R.string.safety_panic_connect_text, label, getString(what)))
                .setPositiveButton(R.string.safety_panic_connect_yes, (d, w) -> {
                    SafetyMain.setPanicApp(caller);
                    setResult(RESULT_OK);
                })
                .setNegativeButton(android.R.string.cancel, (d, w) -> setResult(RESULT_CANCELED))
                .setOnDismissListener(d -> finish())
                .show();
    }
}
