package net.typeblog.shelter.ui;

import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.text.TextUtils;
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

    // The same name as the Plus tab card, "Auto-freeze and rules"
    @Override
    protected CharSequence titleText() {
        return ShortText.pick(requireContext(), R.string.hub_automation_short, R.string.settings_page_automation);
    }

    @Override
    protected int pageColor() {
        return R.color.cat_automation;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_automation;
    }

    @Override
    protected int[] openSections() {
        return new int[]{R.string.automation_category_when, R.string.automation_category_what};
    }

    // "Other apps": on or off as its main switch is
    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.automation_category_api) {
            return getString(LocalStorageManager.getInstance().getBoolean(ActionActivity.PREF_EXTERNAL_CONTROL, false)
                    ? R.string.plus_on : R.string.plus_off);
        }
        return null;
    }

    // The coloured header of this page's choice dialogs
    private android.view.View header(int title) {
        android.view.View header = PlusDialogs.header(requireContext(), pageIcon(), pageColor(), getString(title), null);
        int pad = ListStyle.dp(requireContext(), 24);
        header.setPadding(pad, pad, pad, ListStyle.dp(requireContext(), 8));
        return header;
    }

    // A long text with a Copy button, in a box that scrolls
    private void longText(int title, int text) {
        PlusDialogs.scrollCard(requireContext(), pageIcon(), pageColor(), getString(title), getText(text))
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.automation_api_copy, (dialog, which) -> {
                    ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
                    clipboard.setPrimaryClip(ClipData.newPlainText("Shelter", getString(text)));
                })
                .show();
    }

    // Build the page again (after usage access was given, or coming back from the settings)
    private void rebuild() {
        if (!isAdded() || getPreferenceScreen() == null) return;
        mRebuilds++;
        rebuildInPlace();
    }

    // How often the page was rebuilt (so a return that rebuilt it already does not do it twice)
    private int mRebuilds = 0;

    // Back from a section on its own screen ("Other apps", "More automation"): what changed
    // there shows here too, on the hero ("MacroDroid: on") and under "More on this page". This
    // runs before this page's own onResume(), which may rebuild it already.
    @Override
    protected void onBackFromSection() {
        final int before = mRebuilds;
        android.view.View view = getView();
        if (view == null) return;
        view.post(() -> {
            if (isAdded() && mRebuilds == before) rebuild();
        });
    }

    private boolean mAway = false;
    private boolean mNeedsUsage = false;

    @Override
    public void onPause() {
        super.onPause();
        mAway = true;
    }

    @Override
    public void onResume() {
        super.onResume();
        // The usage access row goes away once it was given in the settings
        if (mAway && mNeedsUsage) rebuild();
        mAway = false;
    }

    private boolean push(String key, int value) {
        Bundle args = new Bundle();
        args.putInt(key, value);
        if (!succeeded(call(ServiceCommands.SET_AUTOMATION, args, true))) return false;
        mSettings.putInt(key, value);
        // The count on top follows
        if (getView() != null) getListView().post(this::rebuild);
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

        // ---- the card on top: how many apps freeze by themselves ----
        // The lead where this language has it, else the card's translated description; the
        // page's whole description behind Learn more
        HeroPreference hero = hero(screen,
                ShortText.pick(requireContext(), R.string.automation_lead, R.string.hub_automation_desc),
                getText(R.string.settings_page_automation_desc));
        // The same rule as the Plus tab card (FreezeAutomation.freezesByItself): a trigger of this
        // page or the classic "Auto Freeze when the screen locks" switch, and apps on the list
        boolean anyTrigger = FreezeAutomation.anyTrigger(mSettings);
        boolean screenLock = net.typeblog.shelter.util.SettingsManager.getInstance().getAutoFreezeServiceEnabled();
        CharSequence state;
        if (anyTrigger || screenLock) {
            // The goal status counts the apps that freeze by themselves (and changes nothing)
            Bundle status = call(net.typeblog.shelter.plus.FeatGuide.GOAL, new Bundle(), false);
            int count = succeeded(status) ? status.getInt("autoFreeze", -1) : -1;
            state = count < 0 ? null : FreezeAutomation.freezesByItself(count, anyTrigger, screenLock)
                    ? getResources().getQuantityString(R.plurals.automation_status_n, count, count)
                    : getString(R.string.automation_status_off);
        } else {
            state = getString(R.string.automation_status_off);
        }
        if (LocalStorageManager.getInstance().getBoolean(ActionActivity.PREF_EXTERNAL_CONTROL, false)) {
            state = state == null ? getString(R.string.automation_status_api_on)
                    : TextUtils.concat(state, " · ", getString(R.string.automation_status_api_on));
        }
        hero.status(state, HeroPreference.TONE_NORMAL);

        // Freezing after leaving an app needs usage access in the work profile
        mNeedsUsage = mSettings.getInt(FreezeAutomation.PREF_CLOSE_MINUTES, -1) >= 0 && !mUsageAccess;
        if (mNeedsUsage) {
            // The old, translated title and line where this language lacks the new ones
            details(needs(screen, R.string.plus_needs_usage_title, R.string.focus_access_give,
                    R.string.plus_needs_usage_why, R.string.access_usage_missing,
                    () -> requestWorkAccess("usage", R.string.access_usage_close, this::rebuild)),
                    R.string.access_usage_missing);
        }

        // "When" comes first: it is what people change
        PreferenceCategory when = addCategory(screen, R.string.automation_category_when);

        CheckBoxPreference onBoot = new CheckBoxPreference(requireContext());
        onBoot.setPersistent(false);
        onBoot.setTitle(R.string.automation_on_boot);
        onBoot.setSummary(R.string.automation_on_boot_desc);
        withIcon(onBoot, R.drawable.ic_p_update);
        onBoot.setChecked(mSettings.getBoolean(FreezeAutomation.PREF_ON_BOOT, false));
        onBoot.setOnPreferenceChangeListener((p, value) -> {
            Bundle args = new Bundle();
            args.putBoolean(FreezeAutomation.PREF_ON_BOOT, (boolean) value);
            if (!succeeded(call(ServiceCommands.SET_AUTOMATION, args, true))) return false;
            // The count on top follows
            getListView().post(this::rebuild);
            return true;
        });
        when.addPreference(onBoot);

        addTime(when, R.string.automation_schedule_freeze, FreezeAutomation.PREF_SCHEDULE_FREEZE, 23 * 60,
                R.drawable.ic_p_freeze);
        addTime(when, R.string.automation_schedule_unfreeze, FreezeAutomation.PREF_SCHEDULE_UNFREEZE, 7 * 60,
                R.drawable.ic_p_unfreeze);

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
                    .setCustomTitle(header(R.string.automation_screen_off))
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
        retitle(withIcon(screenOff[0], R.drawable.ic_p_visibility), R.string.automation_screen_off_short);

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
                    .setCustomTitle(header(R.string.automation_close))
                    .setSingleChoiceItems(choices, selected, (dialog, which) -> {
                        dialog.dismiss();
                        if (!push(FreezeAutomation.PREF_CLOSE_MINUTES, closeChoices[which])) return;
                        onClose[0].setSummary(closeLabel(closeChoices[which]));
                        if (closeChoices[which] >= 0 && !mUsageAccess) {
                            requestWorkAccess("usage", R.string.access_usage_close, () -> {
                                mUsageAccess = true;
                                rebuild();
                            });
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        // Missing usage access: the row on top says so (spelled out in its details)
        onClose[0].setSummary(closeLabel(mSettings.getInt(FreezeAutomation.PREF_CLOSE_MINUTES, -1)));
        withIcon(onClose[0], R.drawable.ic_p_timer);
        // Explanations behind the (i) of "When"
        note(when, getText(R.string.automation_close_hint));
        note(when, getText(R.string.automation_timing_hint));

        // ---- what gets frozen ----
        PreferenceCategory what = addCategory(screen, R.string.automation_category_what);
        final Preference[] scope = new Preference[1];
        scope[0] = addAction(what, R.string.automation_scope, 0, () -> {
            String[] choices = new String[]{
                    scopeLabel(FreezeAutomation.SCOPE_LIST), scopeLabel(FreezeAutomation.SCOPE_ALL_USER)};
            new AlertDialog.Builder(requireContext())
                    .setCustomTitle(header(R.string.automation_scope))
                    .setSingleChoiceItems(choices, mSettings.getInt(FreezeAutomation.PREF_SCOPE, 0), (dialog, which) -> {
                        dialog.dismiss();
                        if (push(FreezeAutomation.PREF_SCOPE, which)) scope[0].setSummary(scopeLabel(which));
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        scope[0].setSummary(scopeLabel(mSettings.getInt(FreezeAutomation.PREF_SCOPE, 0)));
        withIcon(scope[0], R.drawable.ic_p_apps);
        note(what, getText(R.string.automation_scope_hint));

        // ---- other apps ----
        PreferenceCategory api = addCategory(screen, R.string.automation_category_api);
        sectionIcon(api, R.drawable.ic_p_link);
        CheckBoxPreference external = new CheckBoxPreference(requireContext());
        external.setPersistent(false);
        external.setTitle(R.string.automation_api);
        summary(external, R.string.automation_api_desc, R.string.automation_api_desc_short);
        withIcon(external, R.drawable.ic_p_automation);
        external.setChecked(LocalStorageManager.getInstance()
                .getBoolean(ActionActivity.PREF_EXTERNAL_CONTROL, false));
        external.setOnPreferenceChangeListener((p, value) -> {
            LocalStorageManager.getInstance().setBoolean(ActionActivity.PREF_EXTERNAL_CONTROL, (boolean) value);
            // "MacroDroid: on" on top follows
            getListView().post(this::rebuild);
            return true;
        });
        api.addPreference(external);

        // Shelter Plus automation API (docs/AUTOMATION.md)
        CheckBoxPreference events = new CheckBoxPreference(requireContext());
        events.setPersistent(false);
        events.setTitle(R.string.api_events);
        events.getExtras().putInt(EXTRA_TITLE_RES, R.string.api_events);
        retitle(events, R.string.api_events_short);
        summary(events, R.string.api_events_desc_receivers, R.string.api_events_desc_receivers_short);
        withIcon(events, R.drawable.ic_p_notifications);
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
                    .setCustomTitle(header(R.string.api_receivers))
                    .setSingleChoiceItems(choices, Api.receiversRestricted() ? 1 : 0, (dialog, which) -> {
                        dialog.dismiss();
                        if (which == 0) {
                            Api.setReceivers(false, null);
                            showReceivers(receivers[0]);
                        } else {
                            chooseReceivers(() -> showReceivers(receivers[0]));
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        showReceivers(receivers[0]);
        retitle(withIcon(receivers[0], R.drawable.ic_p_privacy), R.string.api_receivers_short);
        // Its safety note is never put away by itself
        receivers[0].getExtras().putBoolean(EXTRA_KEEP, true);

        CheckBoxPreference dangerous = new CheckBoxPreference(requireContext());
        dangerous.setPersistent(false);
        dangerous.setTitle(R.string.api_dangerous);
        dangerous.getExtras().putInt(EXTRA_TITLE_RES, R.string.api_dangerous);
        retitle(dangerous, R.string.api_dangerous_short);
        summary(dangerous, R.string.api_dangerous_desc, R.string.api_dangerous_desc_short);
        withIcon(dangerous, R.drawable.ic_p_warning);
        dangerous.setChecked(net.typeblog.shelter.plus.Api.dangerousAllowed());
        dangerous.setOnPreferenceChangeListener((p, value) -> {
            if (!(boolean) value) {
                LocalStorageManager.getInstance().setBoolean(net.typeblog.shelter.plus.Api.PREF_DANGEROUS, false);
                return true;
            }
            // Red: it lets other apps delete and expose data
            AlertDialog shown = PlusDialogs.card(requireContext(), R.drawable.ic_p_warning, PlusDialogs.DANGER,
                            ShortText.pick(requireContext(), R.string.api_dangerous_confirm_title, R.string.api_dangerous),
                            getText(R.string.api_dangerous_confirm))
                    .setPositiveButton(R.string.api_dangerous_yes, (d, w) -> {
                        LocalStorageManager.getInstance().setBoolean(net.typeblog.shelter.plus.Api.PREF_DANGEROUS, true);
                        dangerous.setChecked(true);
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            PlusDialogs.danger(shown);
            return false;
        });
        api.addPreference(dangerous);

        retitle(withIcon(addAction(api, R.string.api_docs, R.string.api_docs_desc, () -> {
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(getString(R.string.api_docs_url))));
            } catch (RuntimeException e) {
                toast(getString(R.string.api_docs_url));
            }
        }), R.drawable.ic_p_code), R.string.api_docs_short);

        withIcon(addAction(api, R.string.recipes, R.string.recipes_desc,
                () -> longText(R.string.recipes, R.string.recipes_text)), R.drawable.ic_p_list);

        retitle(withIcon(addAction(api, R.string.automation_api_help, R.string.automation_api_help_desc, () ->
                        longText(R.string.automation_api_help, R.string.automation_api_text)), R.drawable.ic_p_help),
                R.string.automation_api_help_short);

        // ---- Shelter Plus ----
        PreferenceCategory plus = addCategory(screen, R.string.automation_category_plus,
                R.string.automation_category_plus_short);
        sectionIcon(plus, R.drawable.ic_p_code);
        withIcon(addAction(plus, R.string.rules_title, R.string.rules_entry_desc, () ->
                ((SettingsActivity) requireActivity()).openPage(new RulesPage())), R.drawable.ic_p_automation);
        withIcon(addAction(plus, R.string.hub_power, R.string.auto_entry_desc, R.string.auto_entry_desc_short, () ->
                ((SettingsActivity) requireActivity()).openPage(new PowerPage())), R.drawable.ic_p_tune);
        Preference links = withIcon(addAction(plus, R.string.links_title, R.string.links_desc,
                () -> longText(R.string.links_title, R.string.links_text)), R.drawable.ic_p_link);
        links.setSummary(linksDesc(requireContext()));
        withIcon(addAction(plus, R.string.nfc_entry, R.string.nfc_entry_desc, this::writeNfcTag), R.drawable.ic_p_contactless);
        retitle(withIcon(addAction(plus, R.string.condition_entry, R.string.condition_entry_desc, () ->
                PlusDialogs.scrollCard(requireContext(), pageIcon(), pageColor(), getString(R.string.condition_entry),
                                getText(R.string.condition_entry_text))
                        .setPositiveButton(android.R.string.ok, null)
                        .show()), R.drawable.ic_p_check), R.string.condition_entry_short);
    }

    // ---- who may receive answers and events (plus/Api.java) ----

    // "Everyone": a short summary, the whole safety note as the row's details
    private void showReceivers(Preference row) {
        if (!Api.receiversRestricted()) {
            summary(row, R.string.api_receivers_sum_everyone, R.string.api_receivers_sum_everyone_short);
        } else {
            row.setSummary(receiversLabel());
            details(row, (CharSequence) null);
        }
    }

    private String receiversLabel() {
        if (!Api.receiversRestricted()) return getString(R.string.api_receivers_sum_everyone);
        String[] chosen = Api.receivers();
        if (chosen.length == 0) return getString(R.string.api_receivers_sum_none);
        PackageManager pm = requireContext().getPackageManager();
        List<String> names = new ArrayList<>();
        for (String p : chosen) names.add(appLabel(pm, p));
        return getString(R.string.api_receivers_sum_only, ShortText.join(requireContext(), names));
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
                .setCustomTitle(header(R.string.nfc_entry))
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

    // A row's symbol in this page's colour (also shown in its long-press card)
    private <T extends Preference> T withIcon(T p, int icon) {
        p.setIcon(icon(icon));
        p.setIconSpaceReserved(true);
        p.getExtras().putInt(EXTRA_ICON, icon);
        return p;
    }

    // A section's own symbol under "More on this page" (not its first row's)
    private static void sectionIcon(PreferenceCategory section, int icon) {
        section.getExtras().putInt(EXTRA_ICON, icon);
    }

    // shelterplus://… kept left to right inside a right-to-left sentence (Arabic, Urdu): a
    // left-to-right isolate around it
    static CharSequence linksDesc(Context c) {
        String s = c.getString(R.string.links_desc);
        String link = "shelterplus://…";
        // (U+2066 and U+2069, written as numbers: the marks themselves are invisible in the source)
        return s.replace(link, String.valueOf((char) 0x2066) + link + (char) 0x2069);
    }

    private void addTime(PreferenceCategory category, int title, final String key, final int defaultMinute, int icon) {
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
        withIcon(pref[0], icon);
    }
}
