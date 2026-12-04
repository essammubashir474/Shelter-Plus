package net.typeblog.shelter.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.plus.Trackers;

import java.util.ArrayList;
import java.util.List;

// Tracker scan of the work apps (feature 6)
public class TrackersPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.quarantine_trackers;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_quarantine;
    }

    private ArrayList<Bundle> mResult = null;
    private boolean mScanning = false;

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.trackers_intro));
        if (mResult == null) {
            text(screen, getString(R.string.trackers_scanning));
            if (!mScanning) scan();
            return;
        }
        int clean = 0;
        PreferenceCategory found = section(screen, R.string.trackers_found);
        for (Bundle app : mResult) {
            ArrayList<String> names = app.getStringArrayList("trackers");
            if (names == null || names.isEmpty()) {
                clean++;
                continue;
            }
            List<String> ads = new ArrayList<>(), stats = new ArrayList<>(), crash = new ArrayList<>();
            for (String n : names) {
                String kind = Trackers.kindOf(n);
                if ("a".equals(kind)) ads.add(n);
                else if ("c".equals(kind)) crash.add(n);
                else stats.add(n);
            }
            StringBuilder b = new StringBuilder();
            if (!ads.isEmpty()) b.append(getString(R.string.trackers_ads, String.join(", ", ads)));
            if (!stats.isEmpty()) b.append(b.length() > 0 ? "\n" : "").append(getString(R.string.trackers_stats, String.join(", ", stats)));
            if (!crash.isEmpty()) b.append(b.length() > 0 ? "\n" : "").append(getString(R.string.trackers_crash, String.join(", ", crash)));
            item(found, getResources().getQuantityString(R.plurals.trackers_app_title, names.size(),
                    app.getString("label"), names.size()), b.toString(), R.drawable.ic_p_search, null);
        }
        if (found.getPreferenceCount() == 0) text(found, getString(R.string.trackers_none_found));
        if (clean > 0) {
            PreferenceCategory none = section(screen, R.string.trackers_clean);
            StringBuilder names = new StringBuilder();
            for (Bundle app : mResult) {
                ArrayList<String> t = app.getStringArrayList("trackers");
                if (t == null || t.isEmpty()) names.append(names.length() > 0 ? ", " : "").append(app.getString("label"));
            }
            text(none, names.toString());
        }
        PreferenceCategory what = section(screen, R.string.trackers_next);
        text(what, getString(R.string.trackers_next_desc));
    }

    private void scan() {
        mScanning = true;
        new Thread(() -> {
            Bundle result = workQuiet(PlusCommands.T_SCAN, null);
            new Handler(Looper.getMainLooper()).post(() -> {
                mScanning = false;
                mResult = result != null && result.getParcelableArrayList("apps") != null
                        ? result.getParcelableArrayList("apps") : new ArrayList<>();
                refresh();
            });
        }).start();
    }
}
