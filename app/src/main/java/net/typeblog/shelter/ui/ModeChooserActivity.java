package net.typeblog.shelter.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusConditionsMain;
import net.typeblog.shelter.util.LocalStorageManager;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

// Switch modes or start a focus session from the Quick Settings tile and the widget (feature 21)
public class ModeChooserActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        String current = PlusConditionsMain.mode();
        try {
            JSONArray modes = new JSONArray(LocalStorageManager.getInstance().getString(ModesPage.PREF_MODE_CACHE, "[]"));
            for (int i = 0; i < modes.length(); i++) {
                final String name = modes.getJSONObject(i).getString("name");
                labels.add((name.equalsIgnoreCase(current) ? "● " : "") + name);
                actions.add(() -> run(ActionActivity.SWITCH_MODE, name, 0));
            }
        } catch (Exception e) {
            // No modes known yet
        }
        labels.add(getString(R.string.modes_none));
        actions.add(() -> run(ActionActivity.SWITCH_MODE, "", 0));
        if (PlusConditionsMain.focusRunning()) {
            labels.add(getString(R.string.chooser_focus_end));
            actions.add(() -> run(ActionActivity.FOCUS_END, null, 0));
        } else {
            labels.add(getString(R.string.chooser_focus, 25));
            actions.add(() -> run(ActionActivity.FOCUS, null, 25));
        }
        // The framework dialog: this screen has a plain translucent theme, and the AppCompat
        // dialog refuses to show without an AppCompat one
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.chooser_title)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setOnDismissListener(d -> finish())
                .show();
    }

    private void run(String action, String mode, int minutes) {
        startActivity(ActionActivity.intent(this, action)
                .putExtra(ActionActivity.EXTRA_MODE, mode)
                .putExtra(ActionActivity.EXTRA_MINUTES, minutes));
        finish();
    }
}
