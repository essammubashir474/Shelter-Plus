package net.typeblog.shelter.ui;

import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatLock;
import net.typeblog.shelter.util.AuthenticationUtility;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.Utility;

import java.util.ArrayList;
import java.util.List;

// Shelter's own lock screens inside the work profile (FeatLock):
//   "recover"  set a new work PIN with the recovery code
//   "confirm"  type the work PIN once, which switches a new recovery code on
//   "enroll"   add a fingerprint for the work profile
// The activity may open while the work profile is locked: that is the whole point of the
// recovery screen, and it can do nothing without the recovery code. Android lets it past the work
// lock only because the manifest marks it showWhenLocked; once it is open, that is switched off
// again, so it never shows over the phone's own lock screen (it does not open there either, and
// the recovery screen closes when the screen goes off). Inside the work profile it only answers
// Shelter's own signed requests. In the personal profile it is the target of the "Forgot work
// PIN" home-screen shortcut and only passes the request on.
public class LockRecoveryActivity extends AppCompatActivity {
    private static final int REQUEST_CONFIRM = 1;
    private boolean mBusy = false;
    private AlertDialog mDialog = null;

    // The recovery code is typed in clear: the screen goes off, the screen closes
    private final BroadcastReceiver mScreenOff = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            close();
        }
    };
    private boolean mScreenOffRegistered = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Neither the code nor the new PIN may end up in a screenshot or the recents preview
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);

        if (keyguardLocked()) {
            // Over the phone's lock screen: never
            finish();
            return;
        }
        // The manifest's showWhenLocked has done its job (getting past the work lock when this
        // was started); from now on the phone's lock screen covers this like any other app
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) setShowWhenLocked(false);
        String mode = getIntent().getStringExtra("mode");
        if (mode == null) mode = "recover";

        if (!Utility.isProfileOwner(this)) {
            // Personal side: hand over to the work profile
            if (savedInstanceState == null) {
                String err = FeatLock.openWorkTool(this, "recover");
                if (err != null) {
                    showMessage(getString(R.string.lockplus_rec_title), getString(R.string.lockplus_open_err_long));
                    return;
                }
            }
            finish();
            return;
        }

        // Work side: Shelter's own signed request only (the key must be there already, so a
        // stranger's request can never plant one)
        if (savedInstanceState == null
                && !(AuthenticationUtility.hasKey() && AuthenticationUtility.checkIntent(getIntent()))) {
            DebugLog.d("LockRecoveryActivity: refused a request without a valid signature");
            finish();
            return;
        }
        if (savedInstanceState != null) {
            // Recreated (the configuration changed): start over
            finish();
            return;
        }
        switch (mode) {
            case "confirm":
                confirm();
                break;
            case "enroll":
                enroll();
                break;
            default:
                recover();
                break;
        }
    }

    private boolean keyguardLocked() {
        KeyguardManager km = getSystemService(KeyguardManager.class);
        return km != null && km.isKeyguardLocked();
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Belt and braces: never on top of the phone's lock screen
        if (keyguardLocked()) close();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Stopped because the phone is locking (rather than because the user looked at another
        // app): close, so the code typed so far is gone
        if (mDialog != null) {
            android.os.PowerManager power = getSystemService(android.os.PowerManager.class);
            if (keyguardLocked() || (power != null && !power.isInteractive())) close();
        }
    }

    @Override
    protected void onDestroy() {
        if (mScreenOffRegistered) {
            try {
                unregisterReceiver(mScreenOff);
            } catch (RuntimeException e) {
                // Already gone
            }
            mScreenOffRegistered = false;
        }
        if (mDialog != null && mDialog.isShowing()) mDialog.dismiss();
        super.onDestroy();
    }

    // Closes the recovery screen (its dialog finishes the activity)
    private void close() {
        if (mDialog != null && mDialog.isShowing()) {
            mDialog.dismiss();
        } else if (!isFinishing()) {
            finish();
        }
    }

    // ---- type the work PIN once ----
    private void confirm() {
        KeyguardManager km = getSystemService(KeyguardManager.class);
        @SuppressWarnings("deprecation")
        Intent intent = km == null ? null : km.createConfirmDeviceCredentialIntent(
                getString(R.string.lockplus_confirm_title), getString(R.string.lockplus_confirm_desc));
        if (intent == null) {
            // No lock at all: Android has switched the code on already
            reportActive();
            finish();
            return;
        }
        try {
            startActivityForResult(intent, REQUEST_CONFIRM);
        } catch (RuntimeException e) {
            DebugLog.e("LockRecoveryActivity: could not ask for the work PIN", e);
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CONFIRM) {
            reportActive();
            finish();
        }
    }

    private void reportActive() {
        boolean active = FeatLock.tokenActive(this);
        Toast.makeText(getApplicationContext(), active ? R.string.lockplus_rec_now_active
                : R.string.lockplus_rec_still_inactive, Toast.LENGTH_LONG).show();
    }

    // ---- add a fingerprint for the work profile ----
    private void enroll() {
        List<Intent> candidates = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            candidates.add(new Intent(android.provider.Settings.ACTION_BIOMETRIC_ENROLL)
                    .putExtra(android.provider.Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                            android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            candidates.add(new Intent(android.provider.Settings.ACTION_FINGERPRINT_ENROLL));
        }
        candidates.add(new Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD));
        candidates.add(new Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS));
        for (Intent i : candidates) {
            try {
                startActivity(i);
                break;
            } catch (RuntimeException e) {
                // Not on this phone; try the next one
            }
        }
        finish();
    }

    // ---- set a new work PIN with the recovery code ----
    private void recover() {
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad / 2, pad, 0);

        EditText code = new EditText(this);
        code.setHint(R.string.lockplus_rec_code_hint);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        layout.addView(code);

        EditText pin = new EditText(this);
        pin.setHint(R.string.lockplus_rec_pin_hint);
        layout.addView(pin);
        EditText again = new EditText(this);
        again.setHint(R.string.lockplus_rec_pin_again_hint);
        layout.addView(again);

        CheckBox letters = new CheckBox(this);
        letters.setText(R.string.lockplus_rec_letters);
        layout.addView(letters);
        Runnable applyType = () -> {
            int type = letters.isChecked()
                    ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                    : InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD;
            pin.setInputType(type);
            again.setInputType(type);
        };
        applyType.run();
        letters.setOnCheckedChangeListener((b, checked) -> applyType.run());

        TextView status = new TextView(this);
        status.setPadding(0, pad / 2, 0, 0);
        layout.addView(status);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(layout);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.lockplus_rec_title)
                .setMessage(R.string.lockplus_rec_screen_desc)
                .setView(scroll)
                .setPositiveButton(R.string.lockplus_rec_change, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        if (dialog.getWindow() != null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(d -> finish());
        mDialog = dialog;
        try {
            registerReceiver(mScreenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
            mScreenOffRegistered = true;
        } catch (RuntimeException e) {
            DebugLog.e("LockRecoveryActivity: could not watch the screen", e);
        }
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (mBusy) return;
            String newPin = pin.getText().toString();
            if (!newPin.equals(again.getText().toString())) {
                status.setText(R.string.lockplus_rec_err_mismatch);
                return;
            }
            if (newPin.length() < 4) {
                status.setText(R.string.lockplus_rec_err_short);
                return;
            }
            String typed = code.getText().toString();
            mBusy = true;
            status.setText(R.string.lockplus_rec_working);
            // Setting a new credential takes Android a moment
            new Thread(() -> {
                Bundle result = FeatLock.recover(getApplicationContext(), typed, newPin);
                runOnUiThread(() -> {
                    mBusy = false;
                    if (isFinishing() || isDestroyed()) return;
                    if (result.getBoolean("ok")) {
                        Toast.makeText(getApplicationContext(), R.string.lockplus_rec_done, Toast.LENGTH_LONG).show();
                        dialog.dismiss();
                    } else {
                        status.setText(result.getString("error"));
                    }
                });
            }).start();
        }));
        dialog.show();
    }

    private void showMessage(String title, String text) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(text)
                .setPositiveButton(android.R.string.ok, null)
                .create();
        dialog.setOnDismissListener(d -> finish());
        dialog.show();
    }
}
