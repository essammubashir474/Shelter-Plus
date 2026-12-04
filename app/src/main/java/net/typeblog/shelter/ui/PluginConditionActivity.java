package net.typeblog.shelter.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.LocalStorageManager;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

// "Condition" plugin for MacroDroid, Tasker and other Locale-protocol apps (feature 74):
// "a Shelter mode is on" or "a focus session is running".
public class PluginConditionActivity extends Activity {
    static final String EXTRA_BUNDLE = "com.twofortyfouram.locale.intent.extra.BUNDLE";
    static final String EXTRA_BLURB = "com.twofortyfouram.locale.intent.extra.BLURB";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        List<String> labels = new ArrayList<>();
        List<String[]> values = new ArrayList<>(); // condition, mode name
        labels.add(getString(R.string.condition_focus));
        values.add(new String[]{"focus", ""});
        labels.add(getString(R.string.condition_no_mode));
        values.add(new String[]{"mode", ""});
        try {
            JSONArray modes = new JSONArray(LocalStorageManager.getInstance().getString(ModesPage.PREF_MODE_CACHE, "[]"));
            for (int i = 0; i < modes.length(); i++) {
                String name = modes.getJSONObject(i).getString("name");
                labels.add(getString(R.string.condition_mode, name));
                values.add(new String[]{"mode", name});
            }
        } catch (Exception e) {
            // No modes known yet
        }
        // The framework dialog: this screen has a plain translucent theme, and the AppCompat
        // dialog refuses to show without an AppCompat one
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.condition_title)
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    Bundle b = new Bundle();
                    b.putString("condition", values.get(which)[0]);
                    b.putString("mode", values.get(which)[1]);
                    setResult(RESULT_OK, new Intent().putExtra(EXTRA_BUNDLE, b).putExtra(EXTRA_BLURB, labels.get(which)));
                    finish();
                })
                // However the dialog goes away (a choice, back, a tap outside), the screen goes too
                .setOnDismissListener(d -> finish())
                .show();
    }
}
