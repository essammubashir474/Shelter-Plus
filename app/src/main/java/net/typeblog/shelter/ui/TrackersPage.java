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
    protected int pageIcon() {
        return R.drawable.ic_p_search;
    }

    // What was found; what you can do about it is listed under "More on this page"
    @Override
    protected int[] openSections() {
        return new int[]{R.string.trackers_found, R.string.trackers_clean};
    }

    @Override
    protected void build(PreferenceScreen screen) {
        HeroPreference hero = hero(screen, R.string.trackers_lead, R.string.trackers_intro);
        if (mResult == null) {
            // The scan runs in the background; the page is built again when it is done
            hero.status(getString(R.string.trackers_scanning), HeroPreference.TONE_NORMAL);
            if (!mScanning) scan();
            return;
        }
        int clean = 0, withTrackers = 0;
        PreferenceCategory found = section(screen, R.string.trackers_found);
        for (Bundle app : mResult) {
            ArrayList<String> names = app.getStringArrayList("trackers");
            if (names == null || names.isEmpty()) {
                clean++;
                continue;
            }
            withTrackers++;
            List<String> ads = new ArrayList<>(), stats = new ArrayList<>(), crash = new ArrayList<>();
            for (String n : names) {
                String kind = Trackers.kindOf(n);
                if ("a".equals(kind)) ads.add(n);
                else if ("c".equals(kind)) crash.add(n);
                else stats.add(n);
            }
            // Whole texts joined with " · " (a long press shows all of it)
            List<String> parts = new ArrayList<>();
            if (!ads.isEmpty()) parts.add(getString(R.string.trackers_ads, String.join(", ", ads)));
            if (!stats.isEmpty()) parts.add(getString(R.string.trackers_stats, String.join(", ", stats)));
            if (!crash.isEmpty()) parts.add(getString(R.string.trackers_crash, String.join(", ", crash)));
            item(found, getResources().getQuantityString(R.plurals.trackers_app_title, names.size(),
                    app.getString("label"), names.size()), String.join(" · ", parts), R.drawable.ic_p_search, null);
        }
        if (withTrackers > 0) {
            hero.status(getResources().getQuantityString(R.plurals.trackers_status_apps, withTrackers, withTrackers),
                    HeroPreference.TONE_WARN);
        } else {
            hero.status(getString(R.string.trackers_status_none), HeroPreference.TONE_GOOD);
        }
        if (found.getPreferenceCount() == 0) text(found, getString(R.string.trackers_none_found));
        if (clean > 0) {
            PreferenceCategory none = section(screen, R.string.trackers_clean);
            StringBuilder names = new StringBuilder();
            for (Bundle app : mResult) {
                ArrayList<String> t = app.getStringArrayList("trackers");
                if (t == null || t.isEmpty()) names.append(names.length() > 0 ? ", " : "").append(app.getString("label"));
            }
            // A list, not an explanation: it stays on the page however long it is
            text(none, names.toString()).getExtras().putBoolean(EXTRA_KEEP, true);
        }
        // What you can do: rows that go there, the old paragraph behind the section's (i)
        // (Titles and summaries are the shorter texts where this language has them.)
        PreferenceCategory what = section(screen, R.string.trackers_next);
        summary(link(what, R.string.quarantine_add, 0, R.drawable.ic_p_quarantine,
                QuarantinePage.class, R.string.quarantine_apps), R.string.quarantine_add_desc, R.string.quarantine_add_desc_short);
        androidx.preference.Preference internet = retitle(link(what, R.string.quarantine_fg_net, 0, R.drawable.ic_p_network,
                QuarantinePage.class, R.string.quarantine_walls), R.string.quarantine_fg_net_short);
        if (ShortText.translated(requireContext(), R.string.trackers_do_internet_desc)) {
            internet.setSummary(R.string.trackers_do_internet_desc);
        }
        summary(retitle(link(what, R.string.netplus_filter, 0, R.drawable.ic_p_network,
                        WorkSettingsFragments.NetworkFragment.class, R.string.netplus_category), R.string.trackers_do_filter),
                R.string.netplus_filter_desc, R.string.trackers_do_filter_desc);
        note(what, getString(R.string.trackers_next_desc));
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
