package net.typeblog.shelter.ui;

import android.content.Context;
import android.os.Bundle;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatAuto;
import net.typeblog.shelter.plus.PlusCommands;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;

// "When this happens, do that" without another app (feature 77), and undo (78). Shelter Plus
// 2.1: rules for when a work app opens or closes, for the phone network (country, roaming, SIM),
// with conditions ("only if"), and rules that fire when their conditions become true.
public class RulesPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.rules_title;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_automation;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_automation;
    }

    // A symbol for each trigger, in the same order as TRIGGERS
    private static int triggerIcon(String trigger) {
        switch (trigger) {
            case "charging_on":
            case "charging_off":
                return R.drawable.ic_p_battery;
            case "wifi_on":
            case "wifi_off":
                return R.drawable.ic_p_wifi;
            case "bt_on":
            case "bt_off":
                return R.drawable.ic_p_watch;
            case "headset_on":
            case "headset_off":
                return R.drawable.ic_p_mic;
            case "screen_on":
                return R.drawable.ic_p_visibility;
            case "time":
                return R.drawable.ic_p_schedule;
            case "app_open":
            case "app_close":
                return R.drawable.ic_p_apps;
            case "sim_changed":
                return R.drawable.ic_p_sms;
            case "conditions":
                return R.drawable.ic_p_list;
            default:
                // roaming and countries
                return R.drawable.ic_p_language;
        }
    }

    static final String[] TRIGGERS = {"charging_on", "charging_off", "wifi_on", "wifi_off", "bt_on", "bt_off",
            "headset_on", "headset_off", "screen_on", "time", "app_open", "app_close", "roaming_on", "roaming_off",
            "country_in", "country_out", "country_changed", "sim_changed", "conditions"};
    static final int[] TRIGGER_LABELS = {R.string.rule_charging_on, R.string.rule_charging_off, R.string.rule_wifi_on,
            R.string.rule_wifi_off, R.string.rule_bt_on, R.string.rule_bt_off, R.string.rule_headset_on,
            R.string.rule_headset_off, R.string.rule_screen_on, R.string.rule_time, R.string.auto_rule_app_open,
            R.string.auto_rule_app_close, R.string.auto_rule_roaming_on, R.string.auto_rule_roaming_off,
            R.string.auto_rule_country_in, R.string.auto_rule_country_out, R.string.auto_rule_country_changed,
            R.string.auto_rule_sim_changed, R.string.auto_rule_conditions};

    // ---- describing rules (also used by the Power tools page) ----

    private static String appName(List<App> apps, String pkg) {
        if (apps != null) for (App a : apps) if (a.pkg.equals(pkg)) return a.label;
        return pkg;
    }

    private static String modeName(Context c, ArrayList<Bundle> modes, String id) {
        if (id == null || id.isEmpty()) return c.getString(R.string.modes_none);
        for (Bundle m : modes) if (id.equals(m.getString("id"))) return m.getString("name");
        return "?";
    }

    private static String appNames(Context c, List<App> apps, String list) {
        List<String> names = new ArrayList<>();
        for (String p : list.split(",")) if (!p.trim().isEmpty()) names.add(appName(apps, p.trim()));
        return ShortText.join(c, names);
    }

    static String triggerLabel(Context c, String trigger, String arg, int minute, List<App> apps) {
        if (trigger == null) return "?";
        switch (trigger) {
            case "time":
                return c.getString(R.string.rule_time_at, PlusPage.timeOfDay(c, Math.max(0, minute)));
            case "app_open":
                return c.getString(R.string.auto_rule_app_open_x, appName(apps, arg));
            case "app_close":
                return c.getString(R.string.auto_rule_app_close_x, appName(apps, arg));
            case "country_in":
                return c.getString(R.string.auto_rule_country_in_x, arg.toUpperCase(Locale.ROOT));
            case "country_out":
                return c.getString(R.string.auto_rule_country_out_x, arg.toUpperCase(Locale.ROOT));
            case "conditions":
                return c.getString(R.string.auto_rule_conditions_short);
            default:
                break;
        }
        for (int i = 0; i < TRIGGERS.length; i++) if (TRIGGERS[i].equals(trigger)) return c.getString(TRIGGER_LABELS[i]);
        return trigger;
    }

    static String actionLabel(Context c, String action, ArrayList<Bundle> modes, List<App> apps) {
        if (action == null) return "?";
        if (action.startsWith("mode:")) return c.getString(R.string.rule_do_mode, modeName(c, modes, action.substring(5)));
        if (action.startsWith("focus:")) return c.getString(R.string.rule_do_focus, action.substring(6));
        if (action.startsWith("freeze:")) return c.getString(R.string.auto_rule_do_freeze, appNames(c, apps, action.substring(7)));
        if (action.startsWith("unfreeze:")) return c.getString(R.string.auto_rule_do_unfreeze, appNames(c, apps, action.substring(9)));
        switch (action) {
            case "freeze_auto":
                return c.getString(R.string.rule_do_freeze_auto);
            case "freeze_all":
                return c.getString(R.string.rule_do_freeze_all);
            case "unfreeze_all":
                return c.getString(R.string.rule_do_unfreeze_all);
            default:
                return action;
        }
    }

    static String conditionLabel(Context c, String condition, ArrayList<Bundle> modes, List<App> apps) {
        boolean not = condition.startsWith("!");
        String s = not ? condition.substring(1) : condition;
        switch (s) {
            case "charging":
                return c.getString(not ? R.string.auto_cond_not_charging : R.string.auto_cond_charging);
            case "wifi":
                return c.getString(not ? R.string.auto_cond_not_wifi : R.string.auto_cond_wifi);
            case "headset":
                return c.getString(not ? R.string.auto_cond_not_headset : R.string.auto_cond_headset);
            case "bt_audio":
                return c.getString(not ? R.string.auto_cond_not_bt_audio : R.string.auto_cond_bt_audio);
            case "power_saver":
                return c.getString(not ? R.string.auto_cond_not_power_saver : R.string.auto_cond_power_saver);
            case "roaming":
                return c.getString(not ? R.string.auto_cond_not_roaming : R.string.auto_cond_roaming);
            default:
                break;
        }
        String text;
        try {
            if (s.startsWith("battery_below:")) {
                text = c.getString(R.string.auto_cond_battery_below, Integer.parseInt(s.substring(14)));
            } else if (s.startsWith("between:")) {
                String[] parts = s.substring(8).split("-");
                text = c.getString(R.string.auto_cond_between, PlusPage.timeOfDay(c, Integer.parseInt(parts[0])),
                        PlusPage.timeOfDay(c, Integer.parseInt(parts[1])));
            } else if (s.startsWith("days:")) {
                text = c.getString(R.string.auto_cond_days, days(c, Integer.parseInt(s.substring(5))));
            } else if (s.startsWith("country:")) {
                text = c.getString(R.string.auto_cond_country, s.substring(8).toUpperCase(Locale.ROOT));
            } else if (s.startsWith("mode:")) {
                text = s.length() == 5 ? c.getString(R.string.auto_cond_no_mode)
                        : c.getString(R.string.auto_cond_mode, modeName(c, modes, s.substring(5)));
            } else if (s.startsWith("app:")) {
                text = c.getString(R.string.auto_cond_app, appName(apps, s.substring(4)));
            } else {
                text = s;
            }
        } catch (RuntimeException e) {
            text = s;
        }
        return not ? c.getString(R.string.auto_cond_not, text) : text;
    }

    private static String days(Context c, int mask) {
        String[] names = c.getResources().getStringArray(R.array.weekdays_short);
        List<String> chosen = new ArrayList<>();
        for (int i = 0; i < 7; i++) if ((mask & (1 << i)) != 0) chosen.add(names[i]);
        return ShortText.join(c, chosen);
    }

    static String describe(Context c, Bundle r, ArrayList<Bundle> modes, List<App> apps) {
        String text = c.getString(R.string.rule_when_then,
                triggerLabel(c, r.getString("trigger"), r.getString("arg", ""), r.getInt("minute", -1), apps),
                actionLabel(c, r.getString("action"), modes, apps));
        // Android drops the space at the end of the string resource: add it here
        return (r.getBoolean("enabled", true) ? "" : c.getString(R.string.rule_paused_prefix).trim() + " ") + text;
    }

    // A rule as the Rules page names it (When the phone starts charging: ...), for use outside
    // the page (plus.setupExport's title, in the work profile). modes: {id, name} bundles; label
    // gives an app's name for a package.
    public static String ruleTitle(Context c, Bundle r, ArrayList<Bundle> modes,
                                   java.util.function.Function<String, String> label) {
        String trigger = r.getString("trigger", ""), action = r.getString("action", "");
        java.util.Set<String> pkgs = new HashSet<>();
        if ("app_open".equals(trigger) || "app_close".equals(trigger)) pkgs.add(r.getString("arg", ""));
        if (action.startsWith("freeze:")) pkgs.addAll(Arrays.asList(action.substring(7).split(",")));
        else if (action.startsWith("unfreeze:")) pkgs.addAll(Arrays.asList(action.substring(9).split(",")));
        List<App> apps = new ArrayList<>();
        for (String p : pkgs) {
            p = p.trim();
            if (!p.isEmpty()) apps.add(new App(p, label.apply(p), false, false));
        }
        Bundle shown = new Bundle(r);
        // Whether it is paused here says nothing about the rule itself
        shown.putBoolean("enabled", true);
        return describe(c, shown, modes, apps);
    }

    static String conditionsSummary(Context c, Bundle r, ArrayList<Bundle> modes, List<App> apps) {
        String[] conditions = r.getStringArray("conditions");
        if (conditions == null || conditions.length == 0) return null;
        List<String> parts = new ArrayList<>();
        for (String s : conditions) parts.add(conditionLabel(c, s, modes, apps));
        return c.getString("conditions".equals(r.getString("trigger")) ? R.string.auto_rule_when_all
                : R.string.auto_rule_only_if, String.join(c.getString(R.string.auto_rule_and), parts));
    }

    // ---- the page ----

    private ArrayList<Bundle> mModes = new ArrayList<>();
    private List<App> mApps = new ArrayList<>();

    private ArrayList<Bundle> modes() {
        Bundle r = workQuiet(PlusCommands.MODES_LIST, null);
        return r == null || r.getParcelableArrayList("modes") == null ? new ArrayList<>() : r.getParcelableArrayList("modes");
    }

    @Override
    // Both sections are short: nothing folds (openSections() stays null)
    protected void build(PreferenceScreen screen) {
        HeroPreference hero = hero(screen, R.string.rules_lead, R.string.rules_intro);
        mModes = modes();
        mApps = workApps();
        Bundle list = work(PlusCommands.R_LIST, null);
        ArrayList<Bundle> rules = list == null || list.getParcelableArrayList("rules") == null
                ? new ArrayList<>() : list.getParcelableArrayList("rules");
        hero.status(rules.isEmpty() ? getString(R.string.rules_status_none)
                        : getResources().getQuantityString(R.plurals.rules_status_n, rules.size(), rules.size()),
                HeroPreference.TONE_NORMAL)
                .button(getString(R.string.rules_hero_add), () -> pickTrigger(new Bundle()));

        // No rules: the hero says so already, and its button adds the first one (no section with
        // an "Add a rule" row right under the same button)
        if (!rules.isEmpty()) {
            PreferenceCategory cat = section(screen, R.string.rules_yours);
            Context c = requireContext();
            for (Bundle r : rules) {
                // A paused rule says so in its title, and shows the pause symbol
                item(cat, describe(c, r, mModes, mApps), conditionsSummary(c, r, mModes, mApps),
                        r.getBoolean("enabled", true) ? R.drawable.ic_p_automation : R.drawable.ic_p_pause, () -> edit(r));
            }
            item(cat, R.string.rules_add, R.string.rules_add_desc, R.drawable.ic_p_sparkle, () -> pickTrigger(new Bundle()));
            note(cat, getString(R.string.auto_rules_tap_hint));
        }

        PreferenceCategory undo = section(screen, R.string.rules_undo);
        Bundle q = workQuiet(PlusCommands.Q_GET, null);
        toggle(undo, R.string.rules_undo_switch, R.string.rules_undo_desc, R.string.rules_undo_desc_short, R.drawable.ic_p_undo,
                q == null || q.getBoolean("undo", true), value -> {
                    Bundle res = work(PlusCommands.SET_BOOL, args("key", "plus_undo", "value", value));
                    return res != null && res.getBoolean("ok");
                });
        // Behind the hero's Learn more
        note(screen, getString(R.string.auto_rules_note));
    }

    // ---- making a rule ----

    private void pickTrigger(Bundle rule) {
        String[] labels = new String[TRIGGERS.length];
        int[] icons = new int[TRIGGERS.length];
        for (int i = 0; i < TRIGGERS.length; i++) {
            labels[i] = getString(TRIGGER_LABELS[i]);
            icons[i] = triggerIcon(TRIGGERS[i]);
        }
        actions(getString(R.string.rules_when), labels, icons, -1, which -> {
            String trigger = TRIGGERS[which];
            rule.putString("trigger", trigger);
            switch (trigger) {
                case "time":
                    pickTime(getString(R.string.rule_time), 8 * 60, minute -> {
                        rule.putInt("minute", minute);
                        pickAction(rule);
                    });
                    break;
                case "app_open":
                case "app_close":
                    pickOneWorkApp(labels[which], pkg -> {
                        rule.putString("arg", pkg);
                        pickAction(rule);
                    });
                    break;
                case "country_in":
                case "country_out":
                    pickCountry(getString(TRIGGER_LABELS[which]), iso -> {
                        rule.putString("arg", iso);
                        pickAction(rule);
                    });
                    break;
                case "conditions":
                    addCondition(rule, () -> moreConditions(rule, () -> pickAction(rule)));
                    break;
                default:
                    pickAction(rule);
                    break;
            }
        });
    }

    // "Add another condition, or go on?"
    private void moreConditions(Bundle rule, Runnable then) {
        String[] options = {getString(R.string.auto_cond_add_another), getString(R.string.auto_cond_continue)};
        chooseOne(getString(R.string.auto_cond_more), options, -1, which -> {
            if (which == 0) addCondition(rule, () -> moreConditions(rule, then));
            else then.run();
        });
    }

    private void pickCountry(String title, StringAction done) {
        Bundle st = workQuiet(FeatAuto.STATUS, null);
        String now = st == null ? "" : st.getString("country", "");
        input(title, getString(R.string.auto_country_hint), now.toUpperCase(Locale.ROOT), false, t -> {
            String iso = t.trim().toLowerCase(Locale.ROOT);
            if (!iso.matches("[a-z]{2}")) {
                message(title, getString(R.string.auto_country_bad));
                return;
            }
            done.done(iso);
        });
    }

    private void pickAction(Bundle rule) {
        ArrayList<String> labels = new ArrayList<>(), values = new ArrayList<>();
        labels.add(getString(R.string.rule_do_freeze_auto));
        values.add("freeze_auto");
        labels.add(getString(R.string.rule_do_freeze_all));
        values.add("freeze_all");
        labels.add(getString(R.string.rule_do_unfreeze_all));
        values.add("unfreeze_all");
        labels.add(getString(R.string.auto_rule_do_freeze_some));
        values.add("freeze:");
        labels.add(getString(R.string.auto_rule_do_unfreeze_some));
        values.add("unfreeze:");
        for (Bundle m : mModes) {
            labels.add(getString(R.string.rule_do_mode, m.getString("name")));
            values.add("mode:" + m.getString("id"));
        }
        for (int min : new int[]{25, 60}) {
            labels.add(getString(R.string.rule_do_focus, String.valueOf(min)));
            values.add("focus:" + min);
        }
        chooseOne(getString(R.string.rules_then), labels.toArray(new String[0]), -1, which -> {
            String action = values.get(which);
            if (action.equals("freeze:") || action.equals("unfreeze:")) {
                pickWorkApps(labels.get(which), new HashSet<>(), chosen -> {
                    if (chosen.isEmpty()) return;
                    rule.putString("action", action + String.join(",", chosen));
                    save(rule);
                });
            } else {
                rule.putString("action", action);
                save(rule);
            }
        });
    }

    private void save(Bundle rule) {
        if (!rule.containsKey("enabled")) rule.putBoolean("enabled", true);
        // While a kids mode is on, only the owner may add or change rules (asOwner asks)
        asOwner(PlusCommands.R_PUT, rule, r -> {
            refresh();
            if (r == null || !r.getBoolean("ok")) return;
            String trigger = rule.getString("trigger", "");
            // Rules about apps read the work profile's usage log
            if (trigger.startsWith("app_")) {
                Bundle st = workQuiet(FeatAuto.STATUS, null);
                if (st != null && !st.getBoolean("usageAccess")) {
                    requestWorkAccess("usage", R.string.auto_rule_usage_needed, this::refresh);
                }
            }
        });
    }

    // ---- conditions ----

    private void addCondition(Bundle rule, Runnable then) {
        String[] choices = getResources().getStringArray(R.array.auto_condition_choices);
        chooseOne(getString(R.string.auto_cond_add), choices, -1, which -> {
            StringAction add = cond -> {
                ArrayList<String> list = new ArrayList<>();
                String[] now = rule.getStringArray("conditions");
                if (now != null) list.addAll(Arrays.asList(now));
                if (!list.contains(cond)) list.add(cond);
                rule.putStringArray("conditions", list.toArray(new String[0]));
                then.run();
            };
            switch (which) {
                case 0: add.done("charging"); break;
                case 1: add.done("!charging"); break;
                case 2: add.done("wifi"); break;
                case 3: add.done("!wifi"); break;
                case 4: add.done("headset"); break;
                case 5: add.done("bt_audio"); break;
                case 6: add.done("power_saver"); break;
                case 7: add.done("!power_saver"); break;
                case 8:
                    input(choices[which], getString(R.string.auto_cond_percent_hint), "20", true, t -> {
                        try {
                            int p = Integer.parseInt(t.trim());
                            if (p > 0 && p <= 100) add.done("battery_below:" + p);
                        } catch (NumberFormatException e) {
                            // Nothing added
                        }
                    });
                    break;
                case 9:
                    pickTime(getString(R.string.auto_cond_from), 18 * 60, from ->
                            pickTime(getString(R.string.auto_cond_to), 23 * 60, to -> {
                                if (from != to) add.done("between:" + from + "-" + to);
                            }));
                    break;
                case 10: {
                    String[] dayNames = getResources().getStringArray(R.array.weekdays);
                    boolean[] checked = new boolean[7];
                    for (int i = 0; i < 5; i++) checked[i] = true;
                    new AlertDialog.Builder(requireContext())
                            .setTitle(choices[which])
                            .setMultiChoiceItems(dayNames, checked, (d, i, c) -> checked[i] = c)
                            .setPositiveButton(android.R.string.ok, (d, w) -> {
                                int mask = 0;
                                for (int i = 0; i < 7; i++) if (checked[i]) mask |= 1 << i;
                                if (mask != 0) add.done("days:" + mask);
                            })
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                    break;
                }
                case 11: add.done("roaming"); break;
                case 12: add.done("!roaming"); break;
                case 13:
                case 14:
                    pickCountry(choices[which], iso -> add.done((which == 14 ? "!" : "") + "country:" + iso));
                    break;
                case 15:
                case 16: {
                    String[] names = new String[mModes.size() + 1];
                    names[0] = getString(R.string.modes_none);
                    for (int i = 0; i < mModes.size(); i++) names[i + 1] = mModes.get(i).getString("name");
                    chooseOne(choices[which], names, -1, m -> add.done((which == 16 ? "!" : "") + "mode:"
                            + (m == 0 ? "" : mModes.get(m - 1).getString("id"))));
                    break;
                }
                case 17:
                    pickOneWorkApp(choices[which], pkg -> add.done("app:" + pkg));
                    break;
                default:
                    break;
            }
        });
    }

    // The "only if" list of a saved rule: untick to remove, or add more
    private void editConditions(Bundle rule) {
        String[] now = rule.getStringArray("conditions");
        List<String> list = new ArrayList<>(now == null ? new ArrayList<>() : Arrays.asList(now));
        String[] labels = new String[list.size()];
        boolean[] checked = new boolean[list.size()];
        Context c = requireContext();
        for (int i = 0; i < list.size(); i++) {
            labels[i] = conditionLabel(c, list.get(i), mModes, mApps);
            checked[i] = true;
        }
        Runnable keepChecked = () -> {
            List<String> kept = new ArrayList<>();
            for (int i = 0; i < list.size(); i++) if (checked[i]) kept.add(list.get(i));
            rule.putStringArray("conditions", kept.toArray(new String[0]));
        };
        AlertDialog.Builder b = new AlertDialog.Builder(c)
                .setTitle("conditions".equals(rule.getString("trigger")) ? R.string.auto_rule_conditions_title
                        : R.string.auto_rule_only_if_title)
                .setPositiveButton(R.string.auto_cond_save, (d, w) -> {
                    keepChecked.run();
                    save(rule);
                })
                .setNeutralButton(R.string.auto_cond_add, (d, w) -> {
                    keepChecked.run();
                    addCondition(rule, () -> editConditions(rule));
                })
                .setNegativeButton(android.R.string.cancel, null);
        if (list.isEmpty()) b.setMessage(R.string.auto_cond_none);
        else b.setMultiChoiceItems(labels, checked, (d, which, isChecked) -> checked[which] = isChecked);
        b.show();
    }

    private void edit(Bundle rule) {
        boolean enabled = rule.getBoolean("enabled", true);
        String[] options = {getString(enabled ? R.string.rule_pause : R.string.rule_resume),
                getString(R.string.auto_rule_edit_conditions), getString(R.string.auto_share_this),
                getString(R.string.rule_delete)};
        int[] icons = {enabled ? R.drawable.ic_p_pause : R.drawable.ic_p_play, R.drawable.ic_p_list,
                R.drawable.ic_p_sharing, R.drawable.ic_p_delete};
        // Deleting is red and last
        actions(describe(requireContext(), rule, mModes, mApps), options, icons, 3, which -> {
            switch (which) {
                case 0:
                    rule.putBoolean("enabled", !enabled);
                    asOwner(PlusCommands.R_PUT, rule, r -> refresh());
                    break;
                case 1:
                    editConditions(rule);
                    break;
                case 2: {
                    Bundle code = work(FeatAuto.SETUP_EXPORT, args("kind", "rule", "id", rule.getString("id")));
                    if (code != null && code.getBoolean("ok")) {
                        PowerPage.showCode(this, describe(requireContext(), rule, mModes, mApps), code.getString("code"));
                    }
                    break;
                }
                default:
                    confirmDanger(getString(R.string.rule_delete), describe(requireContext(), rule, mModes, mApps),
                            getString(R.string.rule_delete), () -> {
                                // While a kids mode is on, only the owner may delete rules
                                // (asOwner asks)
                                asOwner(PlusCommands.R_DELETE, args("id", rule.getString("id")),
                                        r -> refresh());
                            });
                    break;
            }
        });
    }
}
