package net.typeblog.shelter.ui;

import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.text.format.DateFormat;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.Api;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.LocalStorageManager;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Freezing that happens by itself, and control from other apps
public class AutomationFragment extends WorkSettingsFragments.Base {
    private Bundle mSettings = new Bundle();
    private boolean mUsageAccess = false;

    private String closeLabel(int minutes) {
        if (minutes < 0) return getString(R.string.automation_off);
        if (minutes == 0) return getString(R.string.automation_close_now);
        return getResources().getQuantityString(R.plurals.automation_minutes, minutes, minutes);
    }

    @Override
    protected int getTitle() {
        return R.string.settings_page_automation;
    }

    private boolean push(String key, int value) {
        Bundle args = new Bundle();
        args.putInt(key, value);
        if (!succeeded(call(ServiceCommands.SET_AUTOMATION, args, true))) return false;
        mSettings.putInt(key, value);
        return true;
    }

    private String timeLabel(int minuteOfDay) {
        if (minuteOfDay < 0) return getString(R.string.automation_off);
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60);
        calendar.set(Calendar.MINUTE, minuteOfDay % 60);
        return DateFormat.getTimeFormat(requireContext()).format(calendar.getTime());
    }

    private String scopeLabel(int scope) {
        if (scope == FreezeAutomation.SCOPE_ALL_USER) return getString(R.string.automation_scope_all);
        int count = LocalStorageManager.getInstance()
                .getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE).length;
        return getResources().getQuantityString(R.plurals.automation_scope_list, count, count);
    }

    private String screenOffLabel(int minutes) {
        if (minutes < 0) return getString(R.string.automation_off);
        return getResources().getQuantityString(R.plurals.automation_minutes, minutes, minutes);
    }

    @Override
    protected void build(PreferenceScreen screen) {
        // Make sure the work profile knows the current Auto Freeze list before anything relies on it
        Bundle list = new Bundle();
        list.putStringArray(FreezeAutomation.PREF_LIST, LocalStorageManager.getInstance()
                .getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE));
        call(ServiceCommands.SET_AUTOMATION, list, false);

        Bundle result = call(ServiceCommands.GET_AUTOMATION, null, true);
        if (succeeded(result) && result.getBundle("settings") != null) {
            mSettings = result.getBundle("settings");
        }
        mUsageAccess = result != null && result.getBoolean("usageAccess");

        PreferenceCategory what = addCategory(screen, R.string.automation_category_what);
        final Preference[] scope = new Preference[1];
        scope[0] = addAction(what, R.string.automation_scope, 0, () -> {
            String[] choices = new String[]{
                    scopeLabel(FreezeAutomation.SCOPE_LIST), scopeLabel(FreezeAutomation.SCOPE_ALL_USER)};
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.automation_scope)
                    .setSingleChoiceItems(choices, mSettings.getInt(FreezeAutomation.PREF_SCOPE, 0), (dialog, which) -> {
                        dialog.dismiss();
                        if (push(FreezeAutomation.PREF_SCOPE, which)) scope[0].setSummary(scopeLabel(which));
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        scope[0].setSummary(scopeLabel(mSettings.getInt(FreezeAutomation.PREF_SCOPE, 0)));
        Preference hint = new Preference(requireContext());
        hint.setSummary(R.string.automation_scope_hint);
        hint.setIconSpaceReserved(false);
        hint.setSelectable(false);
        what.addPreference(hint);

        PreferenceCategory when = addCategory(screen, R.string.automation_category_when);

        CheckBoxPreference onBoot = new CheckBoxPreference(requireContext());
        onBoot.setPersistent(false);
        onBoot.setTitle(R.string.automation_on_boot);
        onBoot.setSummary(R.string.automation_on_boot_desc);
        onBoot.setIconSpaceReserved(false);
        onBoot.setChecked(mSettings.getBoolean(FreezeAutomation.PREF_ON_BOOT, false));
        onBoot.setOnPreferenceChangeListener((p, value) -> {
            Bundle args = new Bundle();
            args.putBoolean(FreezeAutomation.PREF_ON_BOOT, (boolean) value);
            return succeeded(call(ServiceCommands.SET_AUTOMATION, args, true));
        });
        when.addPreference(onBoot);

        addTime(when, R.string.automation_schedule_freeze, FreezeAutomation.PREF_SCHEDULE_FREEZE, 23 * 60);
        addTime(when, R.string.automation_schedule_unfreeze, FreezeAutomation.PREF_SCHEDULE_UNFREEZE, 7 * 60);

        final int[] minuteChoices = new int[]{-1, 1, 5, 15, 30, 60, 120};
        final Preference[] screenOff = new Preference[1];
        screenOff[0] = addAction(when, R.string.automation_screen_off, 0, () -> {
            String[] choices = new String[minuteChoices.length];
            int selected = 0;
            int current = mSettings.getInt(FreezeAutomation.PREF_SCREEN_OFF_MINUTES, -1);
            for (int i = 0; i < minuteChoices.length; i++) {
                choices[i] = screenOffLabel(minuteChoices[i]);
                if (minuteChoices[i] == current) selected = i;
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.automation_screen_off)
                    .setSingleChoiceItems(choices, selected, (dialog, which) -> {
                        dialog.dismiss();
                        if (push(FreezeAutomation.PREF_SCREEN_OFF_MINUTES, minuteChoices[which])) {
                            screenOff[0].setSummary(screenOffLabel(minuteChoices[which]));
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        screenOff[0].setSummary(screenOffLabel(mSettings.getInt(FreezeAutomation.PREF_SCREEN_OFF_MINUTES, -1)));

        final int[] closeChoices = new int[]{-1, 0, 1, 5, 15, 30, 60};
        final Preference[] onClose = new Preference[1];
        onClose[0] = addAction(when, R.string.automation_close, 0, () -> {
            String[] choices = new String[closeChoices.length];
            int selected = 0;
            int current = mSettings.getInt(FreezeAutomation.PREF_CLOSE_MINUTES, -1);
            for (int i = 0; i < closeChoices.length; i++) {
                choices[i] = closeLabel(closeChoices[i]);
                if (closeChoices[i] == current) selected = i;
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.automation_close)
                    .setSingleChoiceItems(choices, selected, (dialog, which) -> {
                        dialog.dismiss();
                        if (!push(FreezeAutomation.PREF_CLOSE_MINUTES, closeChoices[which])) return;
                        onClose[0].setSummary(closeLabel(closeChoices[which]));
                        if (closeChoices[which] >= 0 && !mUsageAccess) {
                            requestWorkAccess("usage", R.string.access_usage_close, () -> mUsageAccess = true);
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        onClose[0].setSummary(closeLabel(mSettings.getInt(FreezeAutomation.PREF_CLOSE_MINUTES, -1))
                + (mSettings.getInt(FreezeAutomation.PREF_CLOSE_MINUTES, -1) >= 0 && !mUsageAccess
                ? "\n" + getString(R.string.access_usage_missing) : ""));
        Preference closeHint = new Preference(requireContext());
        closeHint.setSummary(R.string.automation_close_hint);
        closeHint.setIconSpaceReserved(false);
        closeHint.setSelectable(false);
        when.addPreference(closeHint);

        Preference timing = new Preference(requireContext());
        timing.setSummary(R.string.automation_timing_hint);
        timing.setIconSpaceReserved(false);
        timing.setSelectable(false);
        when.addPreference(timing);

        // ---- other apps ----
        PreferenceCategory api = addCategory(screen, R.string.automation_category_api);
        CheckBoxPreference external = new CheckBoxPreference(requireContext());
        external.setPersistent(false);
        external.setTitle(R.string.automation_api);
        external.setSummary(R.string.automation_api_desc);
        external.setIconSpaceReserved(false);
        external.setChecked(LocalStorageManager.getInstance()
                .getBoolean(ActionActivity.PREF_EXTERNAL_CONTROL, false));
        external.setOnPreferenceChangeListener((p, value) -> {
            LocalStorageManager.getInstance().setBoolean(ActionActivity.PREF_EXTERNAL_CONTROL, (boolean) value);
            return true;
        });
        api.addPreference(external);

        // Shelter Plus automation API (docs/AUTOMATION.md)
        CheckBoxPreference events = new CheckBoxPreference(requireContext());
        events.setPersistent(false);
        events.setTitle(R.string.api_events);
        events.setSummary(R.string.api_events_desc_receivers);
        events.setIconSpaceReserved(false);
        events.setChecked(LocalStorageManager.getInstance().getBoolean(net.typeblog.shelter.plus.Api.PREF_EVENTS, true));
        events.setOnPreferenceChangeListener((p, value) -> {
            LocalStorageManager.getInstance().setBoolean(net.typeblog.shelter.plus.Api.PREF_EVENTS, (boolean) value);
            return true;
        });
        api.addPreference(events);

        // Who may receive answers and events: everyone, or only the apps the user chooses
        final Preference[] receivers = new Preference[1];
        receivers[0] = addAction(api, R.string.api_receivers, 0, () -> {
            String[] choices = {getString(R.string.api_receivers_everyone), getString(R.string.api_receivers_only)};
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.api_receivers)
                    .setSingleChoiceItems(choices, Api.receiversRestricted() ? 1 : 0, (dialog, which) -> {
                        dialog.dismiss();
                        if (which == 0) {
                            Api.setReceivers(false, null);
                            receivers[0].setSummary(receiversLabel());
                        } else {
                            chooseReceivers(() -> receivers[0].setSummary(receiversLabel()));
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        receivers[0].setSummary(receiversLabel());

        CheckBoxPreference dangerous = new CheckBoxPreference(requireContext());
        dangerous.setPersistent(false);
        dangerous.setTitle(R.string.api_dangerous);
        dangerous.setSummary(R.string.api_dangerous_desc);
        dangerous.setIconSpaceReserved(false);
        dangerous.setChecked(net.typeblog.shelter.plus.Api.dangerousAllowed());
        dangerous.setOnPreferenceChangeListener((p, value) -> {
            if (!(boolean) value) {
                LocalStorageManager.getInstance().setBoolean(net.typeblog.shelter.plus.Api.PREF_DANGEROUS, false);
                return true;
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.api_dangerous)
                    .setMessage(R.string.api_dangerous_confirm)
                    .setPositiveButton(R.string.api_dangerous_yes, (d, w) -> {
                        LocalStorageManager.getInstance().setBoolean(net.typeblog.shelter.plus.Api.PREF_DANGEROUS, true);
                        dangerous.setChecked(true);
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return false;
        });
        api.addPreference(dangerous);

        addAction(api, R.string.api_docs, R.string.api_docs_desc, () -> {
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(getString(R.string.api_docs_url))));
            } catch (RuntimeException e) {
                toast(getString(R.string.api_docs_url));
            }
        });

        addAction(api, R.string.recipes, R.string.recipes_desc, () ->
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.recipes)
                        .setMessage(R.string.recipes_text)
                        .setPositiveButton(android.R.string.ok, null)
                        .setNeutralButton(R.string.automation_api_copy, (dialog, which) -> {
                            ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
                            clipboard.setPrimaryClip(ClipData.newPlainText("Shelter",
                                    getString(R.string.recipes_text)));
                        })
                        .show());

        addAction(api, R.string.automation_api_help, R.string.automation_api_help_desc, () ->
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.automation_api_help)
                        .setMessage(R.string.automation_api_text)
                        .setPositiveButton(android.R.string.ok, null)
                        .setNeutralButton(R.string.automation_api_copy, (dialog, which) -> {
                            ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
                            clipboard.setPrimaryClip(ClipData.newPlainText("Shelter",
                                    getString(R.string.automation_api_text)));
                        })
                        .show());

        // ---- Shelter Plus ----
        PreferenceCategory plus = addCategory(screen, R.string.automation_category_plus);
        addAction(plus, R.string.rules_title, R.string.rules_entry_desc, () ->
                ((SettingsActivity) requireActivity()).openPage(new RulesPage()));
        addAction(plus, R.string.hub_power, R.string.auto_entry_desc, () ->
                ((SettingsActivity) requireActivity()).openPage(new PowerPage()));
        addAction(plus, R.string.links_title, R.string.links_desc, () ->
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.links_title)
                        .setMessage(R.string.links_text)
                        .setPositiveButton(android.R.string.ok, null)
                        .setNeutralButton(R.string.automation_api_copy, (dialog, which) -> {
                            ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
                            clipboard.setPrimaryClip(ClipData.newPlainText("Shelter", getString(R.string.links_text)));
                        })
                        .show());
        addAction(plus, R.string.nfc_entry, R.string.nfc_entry_desc, this::writeNfcTag);
        addAction(plus, R.string.condition_entry, R.string.condition_entry_desc, () ->
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.condition_entry)
                        .setMessage(R.string.condition_entry_text)
                        .setPositiveButton(android.R.string.ok, null)
                        .show());
    }

    // ---- who may receive answers and events (plus/Api.java) ----

    private String receiversLabel() {
        if (!Api.receiversRestricted()) return getString(R.string.api_receivers_sum_everyone);
        String[] chosen = Api.receivers();
        if (chosen.length == 0) return getString(R.string.api_receivers_sum_none);
        PackageManager pm = requireContext().getPackageManager();
        List<String> names = new ArrayList<>();
        for (String p : chosen) names.add(appLabel(pm, p));
        return getString(R.string.api_receivers_sum_only, String.join(", ", names));
    }

    private static String appLabel(PackageManager pm, String pkg) {
        try {
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (PackageManager.NameNotFoundException e) {
            // Uninstalled since: the package name still tells which app it was
            return pkg;
        }
    }

    // Pick the apps that may receive: personal apps with an icon, the known automation apps
    // first (ticked when nothing was chosen yet), then the apps that say they run Tasker
    // plug-ins (any app can say so, so they are never ticked for the user), and the apps
    // already chosen
    private void chooseReceivers(Runnable saved) {
        Context context = requireContext();
        PackageManager pm = context.getPackageManager();
        List<String> suggested = Api.suggestedReceivers(context);
        List<String> hosts = Api.pluginHosts(context);
        Set<String> chosen = new LinkedHashSet<>(Arrays.asList(Api.receivers()));
        Map<String, String> labels = new HashMap<>();
        List<ResolveInfo> launchable = pm.queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        for (ResolveInfo info : launchable) {
            String p = info.activityInfo.packageName;
            if (!labels.containsKey(p)) {
                labels.put(p, String.valueOf(pm.getApplicationLabel(info.activityInfo.applicationInfo)));
            }
        }
        for (String p : suggested) if (!labels.containsKey(p)) labels.put(p, appLabel(pm, p));
        for (String p : hosts) if (!labels.containsKey(p)) labels.put(p, appLabel(pm, p));
        for (String p : chosen) if (!labels.containsKey(p)) labels.put(p, appLabel(pm, p));
        labels.remove(context.getPackageName());

        List<String> order = new ArrayList<>();
        for (String p : suggested) if (labels.containsKey(p)) order.add(p);
        for (String p : hosts) if (labels.containsKey(p) && !order.contains(p)) order.add(p);
        List<String> others = new ArrayList<>(labels.keySet());
        others.removeAll(order);
        Collator collator = Collator.getInstance();
        others.sort((a, b) -> collator.compare(labels.get(a), labels.get(b)));
        order.addAll(others);

        // Two apps of the same name: show their package names too
        Map<String, Integer> sameName = new HashMap<>();
        for (String p : order) sameName.merge(labels.get(p), 1, Integer::sum);
        String[] items = new String[order.size()];
        final boolean[] checked = new boolean[order.size()];
        for (int i = 0; i < order.size(); i++) {
            String p = order.get(i);
            String name = labels.get(p);
            if (sameName.get(name) > 1) name = name + " (" + p + ")";
            if (suggested.contains(p)) items[i] = getString(R.string.api_receivers_suggested, name);
            else if (hosts.contains(p)) items[i] = getString(R.string.api_receivers_plugin_host, name);
            else items[i] = name;
            // Only the known automation apps are ticked for the user
            checked[i] = chosen.contains(p) || (chosen.isEmpty() && suggested.contains(p));
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.api_receivers_pick)
                .setMultiChoiceItems(items, checked, (d, i, on) -> checked[i] = on)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    List<String> picked = new ArrayList<>();
                    for (int i = 0; i < order.size(); i++) if (checked[i]) picked.add(order.get(i));
                    String error = Api.setReceivers(true, picked.toArray(new String[0]));
                    if (error != null) {
                        toast(error);
                        return;
                    }
                    if (picked.isEmpty()) toast(getString(R.string.api_receivers_saved_none));
                    saved.run();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void writeNfcTag() {
        final String[] uris = {"shelterplus://freeze-all", "shelterplus://unfreeze-all", "shelterplus://lock",
                "shelterplus://focus/25", "shelterplus://focus-end", "shelterplus://mode/"};
        final String[] labels = getResources().getStringArray(R.array.nfc_actions);
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.nfc_entry)
                .setItems(labels, (d, which) -> {
                    if (uris[which].endsWith("mode/")) {
                        final android.widget.EditText edit = new android.widget.EditText(requireContext());
                        edit.setHint(R.string.modes_name);
                        new AlertDialog.Builder(requireContext())
                                .setTitle(R.string.nfc_mode_name)
                                .setView(edit)
                                .setPositiveButton(android.R.string.ok, (d2, w2) -> startNfc(uris[which]
                                        + android.net.Uri.encode(edit.getText().toString().trim()), labels[which]))
                                .setNegativeButton(android.R.string.cancel, null)
                                .show();
                    } else {
                        startNfc(uris[which], labels[which]);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void startNfc(String uri, String label) {
        expectReturn();
        startActivity(new android.content.Intent(requireContext(), NfcWriteActivity.class)
                .putExtra("uri", uri).putExtra("label", label));
    }

    private void addTime(PreferenceCategory category, int title, final String key, final int defaultMinute) {
        final Preference[] pref = new Preference[1];
        pref[0] = addAction(category, title, 0, () -> {
            final int current = mSettings.getInt(key, -1);
            int shown = current < 0 ? defaultMinute : current;
            TimePickerDialog dialog = new TimePickerDialog(requireContext(), (view, hour, minute) -> {
                int value = hour * 60 + minute;
                if (push(key, value)) pref[0].setSummary(timeLabel(value));
            }, shown / 60, shown % 60, DateFormat.is24HourFormat(requireContext()));
            dialog.setButton(TimePickerDialog.BUTTON_NEUTRAL, getString(R.string.automation_switch_off),
                    (d, which) -> {
                        if (push(key, -1)) pref[0].setSummary(timeLabel(-1));
                    });
            dialog.show();
        });
        pref[0].setSummary(timeLabel(mSettings.getInt(key, -1)));
    }
}
