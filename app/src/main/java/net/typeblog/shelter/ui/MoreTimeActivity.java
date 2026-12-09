package net.typeblog.shelter.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.Toast;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatLife;
import net.typeblog.shelter.plus.Features;
import net.typeblog.shelter.plus.Plus;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.util.AppLock;
import net.typeblog.shelter.util.Utility;

// "Ask for more time" (idea 67): opened from the notification that an app reached its daily
// limit. The child picks how much more; a parent approves on the same phone with a fingerprint or
// the screen lock, and the app is back right away. Runs in the profile the limit belongs to.
public class MoreTimeActivity extends Activity {
    public static final String EXTRA_PACKAGE = "package";
    public static final String EXTRA_OPENS = "opens";

    private boolean mWaiting = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String pkg = getIntent().getStringExtra(EXTRA_PACKAGE);
        if (pkg == null) {
            finish();
            return;
        }
        boolean work = Utility.isProfileOwner(this);
        boolean opens = work && getIntent().getBooleanExtra(EXTRA_OPENS, false);
        String label = Plus.label(this, pkg);
        if (!AppLock.isAvailable(this)) {
            // Without a screen lock anyone could approve: say how to make it work
            new AlertDialog.Builder(this, ListStyle.dialogTheme(this))
                    .setTitle(getString(R.string.life_more_title, label))
                    .setMessage(R.string.life_more_no_lock)
                    .setPositiveButton(android.R.string.ok, null)
                    .setOnDismissListener(d -> finish())
                    .show();
            return;
        }
        final int[] amounts = opens ? new int[]{1, 3} : new int[]{15, 30, 60};
        String[] choices = new String[amounts.length];
        for (int i = 0; i < amounts.length; i++) {
            choices[i] = opens ? getResources().getQuantityString(R.plurals.life_more_opens, amounts[i], amounts[i])
                    : getResources().getQuantityString(R.plurals.life_more_minutes_n, amounts[i], amounts[i]);
        }
        new AlertDialog.Builder(this, ListStyle.dialogTheme(this))
                .setTitle(getString(R.string.life_more_title, label))
                .setItems(choices, (d, which) -> {
                    mWaiting = true;
                    approve(work, pkg, label, opens, amounts[which], choices[which]);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(d -> {
                    if (!mWaiting) finish();
                })
                .show();
    }

    private void approve(boolean work, String pkg, String label, boolean opens, int amount, String what) {
        // (No minute without questions after it: the child gets the phone back right away)
        AppLock.authenticateOnce(this, getString(R.string.life_more_parent, what, label), () -> {
            Bundle args = new Bundle();
            args.putString("package", pkg);
            args.putInt(opens ? "opens" : "minutes", amount);
            Bundle r = work ? PlusCommands.handleWork(this, FeatLife.MORE_TIME, args)
                    : Features.handleMain(this, FeatLife.M_P_MORE, args);
            boolean ok = r != null && r.getBoolean("ok");
            Toast.makeText(this, ok ? getString(R.string.life_more_granted, what, label)
                    : getString(R.string.command_failed, r == null ? "?" : r.getString("error")), Toast.LENGTH_LONG).show();
            finish();
        }, () -> {
            Toast.makeText(this, R.string.life_more_refused, Toast.LENGTH_SHORT).show();
            finish();
        });
    }
}
