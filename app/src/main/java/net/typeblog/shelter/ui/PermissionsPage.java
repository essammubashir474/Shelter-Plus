package net.typeblog.shelter.ui;

import android.os.Bundle;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;

import java.util.ArrayList;
import java.util.List;

// What each work app may use, with one tap to refuse (feature 5)
public class PermissionsPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.quarantine_overview;
    }

    // A short title that fits the title bar; the search still finds the page by its long one
    @Override
    protected CharSequence titleText() {
        return ShortText.pick(requireContext(), R.string.permissions_title_short, R.string.quarantine_overview);
    }

    @Override
    protected int pageColor() {
        return R.color.cat_quarantine;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_tune;
    }

    // One section, the list of work apps: nothing to fold (openSections() stays null)

    static String groupLabel(PlusPage page, String group) {
        int id = page.getResources().getIdentifier("group_" + group, "string", page.requireContext().getPackageName());
        return id == 0 ? group : page.getString(id);
    }

    private String join(List<String> groups) {
        List<String> names = new ArrayList<>();
        for (String g : groups) names.add(groupLabel(this, g));
        return ShortText.join(requireContext(), names);
    }

    private static boolean any(ArrayList<String> list) {
        return list != null && !list.isEmpty();
    }

    @Override
    protected void build(PreferenceScreen screen) {
        HeroPreference hero = hero(screen, R.string.permissions_lead, R.string.permissions_intro);
        Bundle result = work(PlusCommands.Q_OVERVIEW, null);
        ArrayList<Bundle> apps = result == null ? null : result.getParcelableArrayList("apps");
        if (apps == null) {
            hero.status(getString(R.string.plus_work_unreachable_short), HeroPreference.TONE_ALERT);
            return;
        }
        hero.status(getResources().getQuantityString(R.plurals.permissions_status_n, apps.size(), apps.size()),
                HeroPreference.TONE_NORMAL);
        PreferenceCategory cat = section(screen, R.string.permissions_apps);
        // Apps that may use something now first, then by name
        java.text.Collator byName = java.text.Collator.getInstance();
        List<Bundle> sorted = new ArrayList<>(apps);
        sorted.sort((a, b) -> {
            boolean ga = any(a.getStringArrayList("granted")), gb = any(b.getStringArrayList("granted"));
            if (ga != gb) return ga ? -1 : 1;
            return byName.compare(String.valueOf(a.getString("label")), String.valueOf(b.getString("label")));
        });
        for (Bundle app : sorted) {
            ArrayList<String> granted = app.getStringArrayList("granted");
            ArrayList<String> refused = app.getStringArrayList("refused");
            ArrayList<String> ask = app.getStringArrayList("ask");
            // Whole texts joined with " · "
            List<String> parts = new ArrayList<>();
            if (any(granted)) parts.add(getString(R.string.permissions_granted, join(granted)));
            if (any(ask)) parts.add(getString(R.string.permissions_ask, join(ask)));
            if (any(refused)) parts.add(getString(R.string.permissions_refused, join(refused)));
            boolean nothing = parts.isEmpty();
            if (nothing) parts.add(getString(R.string.permissions_nothing));
            // Nothing to refuse: a row that only says so. What an app may use is never cut.
            androidx.preference.Preference row = item(cat, app.getString("label"), String.join(" · ", parts),
                    R.drawable.ic_p_tune, nothing ? null : () -> edit(app));
            row.getExtras().putBoolean(EXTRA_KEEP, true);
            // The app's own icon (the page's symbol until it is loaded)
            AppIcons.set(this, row, app.getString("package"));
        }
    }

    private void edit(Bundle app) {
        List<String> groups = new ArrayList<>();
        for (String key : new String[]{"granted", "ask", "refused"}) {
            ArrayList<String> g = app.getStringArrayList(key);
            if (g != null) groups.addAll(g);
        }
        if (groups.isEmpty()) return;
        ArrayList<String> refusedList = app.getStringArrayList("refused");
        String[] labels = new String[groups.size()];
        boolean[] refused = new boolean[groups.size()];
        for (int i = 0; i < groups.size(); i++) {
            labels[i] = groupLabel(this, groups.get(i));
            refused[i] = refusedList != null && refusedList.contains(groups.get(i));
        }
        boolean[] before = refused.clone();
        new AlertDialog.Builder(requireContext())
                .setCustomTitle(dialogTitle(getString(R.string.permissions_refuse_title, app.getString("label"))))
                .setMultiChoiceItems(labels, refused, (d, i, c) -> refused[i] = c)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    for (int i = 0; i < groups.size(); i++) {
                        if (refused[i] != before[i]) {
                            work(PlusCommands.Q_APP_GROUP, args("package", app.getString("package"),
                                    "group", groups.get(i), "deny", refused[i]));
                        }
                    }
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
