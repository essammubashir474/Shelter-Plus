package net.typeblog.shelter.ui;

import android.app.Activity;
import android.os.Bundle;

import net.typeblog.shelter.util.Utility;

// Home screen shortcut "Work downloads": opens the Files app of the work profile (feature 66)
public class WorkDownloadsActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Utility.openWorkProfileSettings(this, "downloads", null);
        finish();
    }
}
