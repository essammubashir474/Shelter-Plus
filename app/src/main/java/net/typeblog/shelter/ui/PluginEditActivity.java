package net.typeblog.shelter.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;

import androidx.annotation.Nullable;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.AppGroups;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;
import net.typeblog.shelter.util.WidgetData;

import java.util.List;

// The setup screen of Shelter's plugin for automation apps that speak the "Locale plugin"
// protocol: MacroDroid, Tasker, Automate and others list Shelter among their plugin actions and
// open this to let the user pick what the action should do. The choice travels back to the
// automation app as a small Bundle; PluginFireReceiver gets it again when the action runs.
public class PluginEditActivity extends Activity {
    public static final String ACTION_EDIT = "com.twofortyfouram.locale.intent.action.EDIT_SETTING";
    public static final String ACTION_FIRE = "com.twofortyfouram.locale.intent.action.FIRE_SETTING";
    public static final String EXTRA_BUNDLE = "com.twofortyfouram.locale.intent.extra.BUNDLE";
    public static final String EXTRA_BLURB = "com.twofortyfouram.locale.intent.extra.BLURB";

    // Keys inside the Bundle
    public static final String KEY_ACTION = "action";
    public static final String KEY_PACKAGE = "package";
    public static final String KEY_GROUP = "group";
    public static final String KEY_MINUTES = "minutes";

    private static final int NEEDS_NOTHING = 0, NEEDS_APP = 1, NEEDS_GROUP = 2;

    private static final String[] ACTIONS = new String[]{
            ActionActivity.FREEZE_ALL, ActionActivity.UNFREEZE_ALL, ActionActivity.FREEZE_EVERYTHING,
            ActionActivity.FREEZE_ALL_AND_LOCK, ActionActivity.LOCK,
            ActionActivity.FREEZE_APP, ActionActivity.UNFREEZE_APP, ActionActivity.LAUNCH_APP,
            ActionActivity.FREEZE_GROUP, ActionActivity.UNFREEZE_GROUP,
            ActionActivity.SCREENSHOT_SYNC_ON, ActionActivity.SCREENSHOT_SYNC_OFF,
    };
    private static final int[] LABELS = new int[]{
            R.string.plugin_freeze_all, R.string.plugin_unfreeze_all, R.string.plugin_freeze_everything,
            R.string.plugin_freeze_and_lock, R.string.plugin_lock,
            R.string.plugin_freeze_app, R.string.plugin_unfreeze_app, R.string.plugin_launch_app,
            R.string.plugin_freeze_group, R.string.plugin_unfreeze_group,
            R.string.plugin_sync_on, R.string.plugin_sync_off,
    };
    private static final int[] NEEDS = new int[]{
            NEEDS_NOTHING, NEEDS_NOTHING, NEEDS_NOTHING, NEEDS_NOTHING, NEEDS_NOTHING,
            NEEDS_APP, NEEDS_APP, NEEDS_APP, NEEDS_GROUP, NEEDS_GROUP,
            NEEDS_NOTHING, NEEDS_NOTHING,
    };

    private boolean mDone = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setResult(RESULT_CANCELED);
        if (Utility.isProfileOwner(this)
                || !LocalStorageManager.getInstance().getBoolean(LocalStorageManager.PREF_HAS_SETUP)) {
            message(getString(R.string.plugin_no_profile));
            return;
        }
        checkAllowed();
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setOnDismissListener((d) -> {
                    // Every dialog either opens the next one or ends the screen
                    if (!mDone && !mNext) finish();
                    mNext = false;
                });
    }

    private boolean mNext = false;

    private void message(String text) {
        dialog().setMessage(text).setPositiveButton(android.R.string.ok, null).show();
    }

    // 1. Other apps may only control Shelter if the user has said so
    private void checkAllowed() {
        if (LocalStorageManager.getInstance().getBoolean(ActionActivity.PREF_EXTERNAL_CONTROL, false)) {
            checkBackground();
            return;
        }
        dialog().setMessage(R.string.plugin_enable_question)
                .setPositiveButton(R.string.plugin_enable_yes, (d, which) -> {
                    LocalStorageManager.getInstance().setBoolean(ActionActivity.PREF_EXTERNAL_CONTROL, true);
                    mNext = true;
                    checkBackground();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // 2. Reaching the work profile means opening a (invisible) screen. Android only lets an app
    // do that from the background if it may display over other apps.
    private void checkBackground() {
        if (Settings.canDrawOverlays(this)) {
            chooseAction();
            return;
        }
        dialog().setMessage(R.string.plugin_overlay_needed)
                .setPositiveButton(R.string.access_open_settings, (d, which) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    } catch (RuntimeException e) {
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
                    }
                    mNext = true;
                    mWaitingForOverlay = true;
                })
                .setNeutralButton(R.string.plugin_continue_anyway, (d, which) -> {
                    mNext = true;
                    chooseAction();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private boolean mWaitingForOverlay = false;

    @Override
    protected void onResume() {
        super.onResume();
        if (mWaitingForOverlay) {
            mWaitingForOverlay = false;
            chooseAction();
        }
    }

    // 3. What to do
    private void chooseAction() {
        String[] labels = new String[LABELS.length];
        for (int i = 0; i < labels.length; i++) labels[i] = getString(LABELS[i]);
        dialog().setTitle(R.string.plugin_choose_action)
                .setItems(labels, (d, which) -> {
                    mNext = true;
                    if (NEEDS[which] == NEEDS_APP) {
                        chooseApp(which);
                    } else if (NEEDS[which] == NEEDS_GROUP) {
                        chooseGroup(which);
                    } else {
                        done(which, null, null, 0);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseApp(final int index) {
        final List<WidgetData.Entry> apps = WidgetData.allEntries();
        if (apps.isEmpty()) {
            message(getString(R.string.plugin_no_apps));
            return;
        }
        String[] labels = new String[apps.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = apps.get(i).label;
        dialog().setTitle(LABELS[index])
                .setItems(labels, (d, which) -> {
                    mNext = true;
                    if (ActionActivity.UNFREEZE_APP.equals(ACTIONS[index])) {
                        chooseMinutes(index, apps.get(which));
                    } else {
                        done(index, apps.get(which), null, 0);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // Unfreeze for good, or only for a while
    private void chooseMinutes(final int index, final WidgetData.Entry app) {
        final int[] values = new int[]{0, 5, 15, 30, 60, 120};
        String[] labels = new String[values.length];
        labels[0] = getString(R.string.plugin_unfreeze_for_good);
        for (int i = 1; i < values.length; i++) {
            labels[i] = getResources().getQuantityString(R.plurals.plugin_unfreeze_minutes, values[i], values[i]);
        }
        dialog().setTitle(app.label)
                .setItems(labels, (d, which) -> done(index, app, null, values[which]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseGroup(final int index) {
        final String[] groups = AppGroups.names();
        if (groups.length == 0) {
            message(getString(R.string.plugin_no_groups));
            return;
        }
        dialog().setTitle(LABELS[index])
                .setItems(groups, (d, which) -> done(index, null, groups[which], 0))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void done(int index, WidgetData.Entry app, String group, int minutes) {
        Bundle bundle = new Bundle();
        bundle.putString(KEY_ACTION, ACTIONS[index]);
        String blurb = getString(LABELS[index]);
        if (app != null) {
            bundle.putString(KEY_PACKAGE, app.packageName);
            blurb += ": " + app.label;
        }
        if (group != null) {
            bundle.putString(KEY_GROUP, group);
            blurb += ": " + group;
        }
        if (minutes > 0) {
            bundle.putInt(KEY_MINUTES, minutes);
            blurb += " (" + getResources().getQuantityString(R.plurals.plugin_unfreeze_minutes, minutes, minutes) + ")";
        }
        Intent result = new Intent();
        result.putExtra(EXTRA_BUNDLE, bundle);
        result.putExtra(EXTRA_BLURB, blurb);
        setResult(RESULT_OK, result);
        mDone = true;
        finish();
    }
}
