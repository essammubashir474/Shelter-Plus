package net.typeblog.shelter.ui;

import android.os.Bundle;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;

import java.util.ArrayList;

// "When this happens, do that" without another app (feature 77), and undo (78)
public class RulesPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.rules_title;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_automation;
    }

    static final String[] TRIGGERS = {"charging_on", "charging_off", "wifi_on", "wifi_off", "bt_on", "bt_off",
            "headset_on", "headset_off", "screen_on", "time"};
    static final int[] TRIGGER_LABELS = {R.string.rule_charging_on, R.string.rule_charging_off, R.string.rule_wifi_on,
            R.string.rule_wifi_off, R.string.rule_bt_on, R.string.rule_bt_off, R.string.rule_headset_on,
            R.string.rule_headset_off, R.string.rule_screen_on, R.string.rule_time};

    private String triggerLabel(String trigger, int minute) {
        for (int i = 0; i < TRIGGERS.length; i++) {
            if (TRIGGERS[i].equals(trigger)) {
                return "time".equals(trigger) ? getString(R.string.rule_time_at, timeOfDay(Math.max(0, minute)))
                        : getString(TRIGGER_LABELS[i]);
            }
        }
        return trigger;
    }

    private ArrayList<Bundle> modes() {
        Bundle r = workQuiet(PlusCommands.MODES_LIST, null);
        return r == null || r.getParcelableArrayList("modes") == null ? new ArrayList<>() : r.getParcelableArrayList("modes");
    }

    private String actionLabel(String action, ArrayList<Bundle> modes) {
        if (action == null) return "?";
        if (action.startsWith("mode:")) {
            String id = action.substring(5);
            for (Bundle m : modes) if (m.getString("id").equals(id)) return getString(R.string.rule_do_mode, m.getString("name"));
            return getString(R.string.rule_do_mode, "?");
        }
        if (action.startsWith("focus:")) return getString(R.string.rule_do_focus, action.substring(6));
        switch (action) {
            case "freeze_auto":
                return getString(R.string.rule_do_freeze_auto);
            case "freeze_all":
                return getString(R.string.rule_do_freeze_all);
            case "unfreeze_all":
                return getString(R.string.rule_do_unfreeze_all);
            default:
                return action;
        }
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.rules_intro));
        ArrayList<Bundle> modes = modes();
        Bundle list = work(PlusCommands.R_LIST, null);
        ArrayList<Bundle> rules = list == null || list.getParcelableArrayList("rules") == null
                ? new ArrayList<>() : list.getParcelableArrayList("rules");

        PreferenceCategory cat = section(screen, R.string.rules_yours);
        if (rules.isEmpty()) text(cat, getString(R.string.rules_none));
        for (Bundle r : rules) {
            String title = getString(R.string.rule_when_then, triggerLabel(r.getString("trigger"), r.getInt("minute", -1)),
                    actionLabel(r.getString("action"), modes));
            item(cat, (r.getBoolean("enabled", true) ? "" : getString(R.string.rule_paused_prefix)) + title, null,
                    R.drawable.ic_p_automation, () -> edit(r));
        }
        item(cat, R.string.rules_add, R.string.rules_add_desc, R.drawable.ic_p_sparkle, () -> pickTrigger(new Bundle(), modes));

        PreferenceCategory undo = section(screen, R.string.rules_undo);
        Bundle q = workQuiet(PlusCommands.Q_GET, null);
        toggle(undo, R.string.rules_undo_switch, R.string.rules_undo_desc, R.drawable.ic_p_undo,
                q == null || q.getBoolean("undo", true), value -> {
                    Bundle res = work(PlusCommands.SET_BOOL, args("key", "plus_undo", "value", value));
                    return res != null && res.getBoolean("ok");
                });
        text(screen, getString(R.string.rules_note));
    }

    private void pickTrigger(Bundle rule, ArrayList<Bundle> modes) {
        String[] labels = new String[TRIGGERS.length];
        for (int i = 0; i < TRIGGERS.length; i++) labels[i] = getString(TRIGGER_LABELS[i]);
        chooseOne(getString(R.string.rules_when), labels, -1, which -> {
            rule.putString("trigger", TRIGGERS[which]);
            if ("time".equals(TRIGGERS[which])) {
                pickTime(getString(R.string.rule_time), 8 * 60, minute -> {
                    rule.putInt("minute", minute);
                    pickAction(rule, modes);
                });
            } else {
                pickAction(rule, modes);
            }
        });
    }

    private void pickAction(Bundle rule, ArrayList<Bundle> modes) {
        ArrayList<String> labels = new ArrayList<>(), values = new ArrayList<>();
        labels.add(getString(R.string.rule_do_freeze_auto));
        values.add("freeze_auto");
        labels.add(getString(R.string.rule_do_freeze_all));
        values.add("freeze_all");
        labels.add(getString(R.string.rule_do_unfreeze_all));
        values.add("unfreeze_all");
        for (Bundle m : modes) {
            labels.add(getString(R.string.rule_do_mode, m.getString("name")));
            values.add("mode:" + m.getString("id"));
        }
        for (int min : new int[]{25, 60}) {
            labels.add(getString(R.string.rule_do_focus, String.valueOf(min)));
            values.add("focus:" + min);
        }
        chooseOne(getString(R.string.rules_then), labels.toArray(new String[0]), -1, which -> {
            rule.putString("action", values.get(which));
            rule.putBoolean("enabled", true);
            work(PlusCommands.R_PUT, rule);
            refresh();
        });
    }

    private void edit(Bundle rule) {
        boolean enabled = rule.getBoolean("enabled", true);
        String[] options = {getString(enabled ? R.string.rule_pause : R.string.rule_resume), getString(R.string.rule_delete)};
        chooseOne(getString(R.string.rules_title), options, -1, which -> {
            if (which == 0) {
                rule.putBoolean("enabled", !enabled);
                work(PlusCommands.R_PUT, rule);
            } else {
                work(PlusCommands.R_DELETE, args("id", rule.getString("id")));
            }
            refresh();
        });
    }
}
