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

    @Override
    protected int pageColor() {
        return R.color.cat_quarantine;
    }

    static String groupLabel(PlusPage page, String group) {
        int id = page.getResources().getIdentifier("group_" + group, "string", page.requireContext().getPackageName());
        return id == 0 ? group : page.getString(id);
    }

    private String join(List<String> groups) {
        List<String> names = new ArrayList<>();
        for (String g : groups) names.add(groupLabel(this, g));
        return String.join(", ", names);
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.permissions_intro));
        Bundle result = work(PlusCommands.Q_OVERVIEW, null);
        ArrayList<Bundle> apps = result == null ? null : result.getParcelableArrayList("apps");
        if (apps == null) return;
        PreferenceCategory cat = section(screen, R.string.permissions_apps);
        for (Bundle app : apps) {
            ArrayList<String> granted = app.getStringArrayList("granted");
            ArrayList<String> refused = app.getStringArrayList("refused");
            ArrayList<String> ask = app.getStringArrayList("ask");
            StringBuilder b = new StringBuilder();
            if (granted != null && !granted.isEmpty()) b.append(getString(R.string.permissions_granted, join(granted)));
            if (ask != null && !ask.isEmpty()) b.append(b.length() > 0 ? "\n" : "").append(getString(R.string.permissions_ask, join(ask)));
            if (refused != null && !refused.isEmpty()) b.append(b.length() > 0 ? "\n" : "").append(getString(R.string.permissions_refused, join(refused)));
            if (b.length() == 0) b.append(getString(R.string.permissions_nothing));
            item(cat, app.getString("label"), b.toString(), R.drawable.ic_p_tune, () -> edit(app));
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
                .setTitle(getString(R.string.permissions_refuse_title, app.getString("label")))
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
