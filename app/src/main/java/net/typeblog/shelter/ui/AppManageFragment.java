package net.typeblog.shelter.ui;

import android.app.admin.DevicePolicyManager;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.AppGroups;
import net.typeblog.shelter.util.Utility;

import java.util.ArrayList;
import java.util.List;

// Everything Shelter can do to one app of the work profile, on one page
public class AppManageFragment extends WorkSettingsFragments.Base {
    private String mPackage = null;
    private String mLabel = null;

    @Override
    protected int getTitle() {
        return R.string.manage_app;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mLabel != null) requireActivity().setTitle(mLabel);
    }

    private Bundle packageArgs() {
        Bundle args = new Bundle();
        args.putString("package", mPackage);
        return args;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        mPackage = requireArguments().getString("package");
        mLabel = requireArguments().getString("label", mPackage);

        Bundle details = call(ServiceCommands.GET_APP_DETAILS, packageArgs(), true);
        if (!succeeded(details)) {
            Preference failed = new Preference(requireContext());
            failed.setTitle(R.string.manage_unavailable);
            failed.setIconSpaceReserved(false);
            failed.setSelectable(false);
            screen.addPreference(failed);
            return;
        }
        final boolean hidden = details.getBoolean("hidden");

        // ---- about ----
        PreferenceCategory about = addCategory(screen, R.string.manage_about);
        Preference version = new Preference(requireContext());
        version.setTitle(mLabel);
        version.setSummary(getString(R.string.manage_version, mPackage,
                details.getString("versionName", "?")));
        version.setIconSpaceReserved(false);
        version.setSelectable(false);
        about.addPreference(version);

        Preference updates = new Preference(requireContext());
        updates.setTitle(R.string.manage_updates);
        updates.setSummary(isInstalledInThisProfile(mPackage)
                ? R.string.manage_updates_shared : R.string.manage_updates_work_only);
        updates.setIconSpaceReserved(false);
        updates.setSelectable(false);
        about.addPreference(updates);

        Preference storage = new Preference(requireContext());
        storage.setTitle(R.string.manage_storage);
        storage.setIconSpaceReserved(false);
        if (details.containsKey("storageData")) {
            storage.setSummary(getString(R.string.manage_storage_line,
                    size(requireContext(), details.getLong("storageData")),
                    size(requireContext(), details.getLong("storageCache")),
                    size(requireContext(), details.getLong("storageApp"))));
            storage.setSelectable(false);
        } else {
            storage.setSummary(R.string.manage_storage_needs_access);
            storage.setOnPreferenceClickListener((p) -> {
                requestWorkAccess("usage", R.string.access_usage_storage, () -> {
                    Bundle again = call(ServiceCommands.GET_STORAGE, packageArgs(), true);
                    if (!succeeded(again)) return;
                    storage.setSummary(getString(R.string.manage_storage_line,
                            size(requireContext(), again.getLong("data")),
                            size(requireContext(), again.getLong("cache")),
                            size(requireContext(), again.getLong("app"))));
                });
                return true;
            });
        }
        about.addPreference(storage);

        // Shelter Plus: the app's card (feature 47)
        java.text.DateFormat df = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM);
        if (details.getLong("firstInstall") > 0) {
            Preference dates = new Preference(requireContext());
            dates.setTitle(R.string.manage_dates);
            dates.setSummary(getString(R.string.manage_dates_line, df.format(new java.util.Date(details.getLong("firstInstall"))),
                    df.format(new java.util.Date(details.getLong("lastUpdate")))));
            dates.setIconSpaceReserved(false);
            dates.setSelectable(false);
            about.addPreference(dates);
        }
        final Preference trackers = new Preference(requireContext());
        trackers.setTitle(R.string.quarantine_trackers);
        trackers.setSummary(R.string.manage_trackers_tap);
        trackers.setIconSpaceReserved(false);
        trackers.setOnPreferenceClickListener(p -> {
            trackers.setSummary(R.string.trackers_scanning);
            new Thread(() -> {
                Bundle r = call(net.typeblog.shelter.plus.PlusCommands.T_SCAN_ONE, packageArgs(), false);
                java.util.ArrayList<String> names = r == null ? null : r.getStringArrayList("trackers");
                android.app.Activity a = getActivity();
                if (a == null) return;
                a.runOnUiThread(() -> {
                    if (!isAdded()) return;
                    trackers.setSummary(names == null ? getString(R.string.plus_work_unreachable)
                            : names.isEmpty() ? getString(R.string.manage_trackers_none)
                            : String.join(", ", names));
                });
            }).start();
            return true;
        });
        about.addPreference(trackers);

        addAction(about, R.string.manage_app_info, R.string.manage_app_info_desc,
                () -> {
                    expectReturn();
                    Utility.openWorkProfileSettings(requireContext(), "app_details", mPackage);
                });
        addAction(about, R.string.manage_notifications, R.string.manage_notifications_desc,
                () -> {
                    expectReturn();
                    Utility.openWorkProfileSettings(requireContext(), "notifications", mPackage);
                });

        // A keyboard has to be switched on inside the work profile before it can be used there
        final String imeId = keyboardId(mPackage);
        if (imeId != null) {
            addAction(about, R.string.manage_keyboard, R.string.manage_keyboard_desc, () -> useKeyboard(imeId));
        }

        // A password manager has to be chosen inside the work profile separately
        if (isAutofillService(mPackage)) {
            addAction(about, R.string.manage_autofill, R.string.manage_autofill_desc,
                    () -> openWorkSettings("autofill"));
        }

        // ---- state ----
        PreferenceCategory state = addCategory(screen, R.string.manage_state);
        if (hidden) {
            Preference frozen = new Preference(requireContext());
            frozen.setTitle(R.string.manage_is_frozen);
            frozen.setSummary(R.string.manage_is_frozen_desc);
            frozen.setIconSpaceReserved(false);
            frozen.setSelectable(false);
            state.addPreference(frozen);
        } else {
            CheckBoxPreference suspended = addSwitch(state, R.string.manage_suspended,
                    R.string.manage_suspended_desc, details.getBoolean("suspended"));
            suspended.setOnPreferenceChangeListener((p, value) -> {
                Bundle args = ServiceCommands.packages(mPackage);
                args.putBoolean("suspended", (boolean) value);
                Bundle result = call(ServiceCommands.SET_SUSPENDED, args, true);
                String[] failed = result == null ? null : result.getStringArray("failed");
                if (!succeeded(result) || (failed != null && failed.length > 0)) {
                    if (succeeded(result)) toast(getString(R.string.manage_suspend_refused));
                    return false;
                }
                return true;
            });

            addAction(state, R.string.manage_restart, R.string.manage_restart_desc, () -> {
                if (succeeded(call(ServiceCommands.RESTART_APP, packageArgs(), true))) {
                    toast(getString(R.string.manage_restart_done, mLabel));
                }
            });
        }

        addAction(state, R.string.manage_reset, R.string.manage_reset_desc, () ->
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.manage_reset)
                        .setMessage(getString(R.string.manage_reset_confirm, mLabel))
                        .setPositiveButton(R.string.manage_reset_button, (dialog, which) -> {
                            if (succeeded(call(ServiceCommands.CLEAR_DATA, packageArgs(), true))) {
                                toast(getString(R.string.manage_reset_done, mLabel));
                            }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show());

        CheckBoxPreference uninstallBlocked = addSwitch(state, R.string.manage_uninstall_blocked,
                R.string.manage_uninstall_blocked_desc, details.getBoolean("uninstallBlocked"));
        uninstallBlocked.setOnPreferenceChangeListener((p, value) -> {
            Bundle args = packageArgs();
            args.putBoolean("blocked", (boolean) value);
            return succeeded(call(ServiceCommands.SET_UNINSTALL_BLOCKED, args, true));
        });

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            CheckBoxPreference calendar = addSwitch(state, R.string.manage_calendar,
                    R.string.manage_calendar_desc, details.getBoolean("calendarAllowed"));
            calendar.setOnPreferenceChangeListener((p, value) -> {
                Bundle args = packageArgs();
                args.putBoolean("allowed", (boolean) value);
                return succeeded(call(ServiceCommands.SET_CALENDAR_ALLOWED, args, true));
            });
        }

        // ---- this app's own rule for the freeze automation ----
        final int[] ruleValues = new int[]{net.typeblog.shelter.util.FreezeAutomation.RULE_DEFAULT,
                net.typeblog.shelter.util.FreezeAutomation.RULE_NEVER, 0, 1, 5, 15, 30, 60};
        final int[] currentRule = new int[]{details.getInt("autoRule",
                net.typeblog.shelter.util.FreezeAutomation.RULE_DEFAULT)};
        final boolean[] usageAccess = new boolean[]{details.getBoolean("usageAccess")};
        final Preference[] rule = new Preference[1];
        rule[0] = addAction(state, R.string.manage_rule, 0, () -> {
            String[] choices = new String[ruleValues.length];
            int selected = 0;
            for (int i = 0; i < ruleValues.length; i++) {
                choices[i] = ruleLabel(ruleValues[i]);
                if (ruleValues[i] == currentRule[0]) selected = i;
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.manage_rule)
                    .setSingleChoiceItems(choices, selected, (dialog, which) -> {
                        dialog.dismiss();
                        Bundle args = packageArgs();
                        args.putInt("rule", ruleValues[which]);
                        if (!succeeded(call(ServiceCommands.SET_APP_RULE, args, true))) return;
                        currentRule[0] = ruleValues[which];
                        rule[0].setSummary(ruleLabel(ruleValues[which]));
                        if (ruleValues[which] >= 0 && !usageAccess[0]) {
                            requestWorkAccess("usage", R.string.access_usage_close, () -> usageAccess[0] = true);
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        rule[0].setSummary(ruleLabel(currentRule[0]));

        List<String> groups = AppGroups.groupsOf(mPackage);
        if (!groups.isEmpty()) {
            Preference groupInfo = new Preference(requireContext());
            groupInfo.setTitle(R.string.groups);
            groupInfo.setSummary(String.join(", ", groups));
            groupInfo.setIconSpaceReserved(false);
            groupInfo.setSelectable(false);
            state.addPreference(groupInfo);
        }

        // ---- permissions ----
        ArrayList<String> permissions = details.getStringArrayList("permissions");
        ArrayList<String> labels = details.getStringArrayList("permissionLabels");
        ArrayList<Integer> states = details.getIntegerArrayList("permissionStates");
        ArrayList<Integer> granted = details.getIntegerArrayList("permissionGranted");
        if (permissions != null && labels != null && states != null && granted != null && !permissions.isEmpty()) {
            PreferenceCategory category = addCategory(screen, R.string.manage_permissions);
            Preference hint = new Preference(requireContext());
            hint.setSummary(R.string.manage_permissions_hint);
            hint.setIconSpaceReserved(false);
            hint.setSelectable(false);
            category.addPreference(hint);
            for (int i = 0; i < permissions.size(); i++) {
                addPermission(category, permissions.get(i), labels.get(i), states.get(i), granted.get(i) != 0);
            }
        }
    }

    // "package/service" of the keyboard the app offers, if it is one (looked up in this profile,
    // where the same app usually exists)
    private String keyboardId(String pkg) {
        try {
            for (android.content.pm.ResolveInfo info : requireContext().getPackageManager().queryIntentServices(
                    new android.content.Intent("android.view.InputMethod").setPackage(pkg), 0)) {
                return new android.content.ComponentName(pkg, info.serviceInfo.name).flattenToShortString();
            }
        } catch (RuntimeException e) {
            // Not a keyboard as far as we can tell
        }
        return null;
    }

    private boolean isAutofillService(String pkg) {
        try {
            return !requireContext().getPackageManager().queryIntentServices(
                    new android.content.Intent("android.service.autofill.AutofillService").setPackage(pkg), 0).isEmpty();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void useKeyboard(final String imeId) {
        boolean shizuku = net.typeblog.shelter.util.SettingsManager.getInstance().getShizukuCloneEnabled()
                && net.typeblog.shelter.util.ShizukuHelper.isAvailable();
        if (!shizuku) {
            // The manual way: the work profile's own keyboard list
            toast(getString(R.string.manage_keyboard_manual));
            openWorkSettings("keyboard");
            return;
        }
        net.typeblog.shelter.util.ShizukuHelper.requestPermission((granted) -> {
            if (!isAdded()) return;
            if (!granted) {
                toast(getString(R.string.shizuku_permission_denied));
                return;
            }
            final int userId;
            try {
                mWork.setShellAccessAllowed(true);
                userId = mWork.getUserId();
            } catch (android.os.RemoteException | RuntimeException e) {
                toast(getString(R.string.work_profile_unreachable));
                return;
            }
            net.typeblog.shelter.util.ShizukuHelper.runInShell("enable keyboard " + imeId,
                    (shell) -> shell.enableKeyboard(imeId, userId), (success, output) -> {
                        if (!isAdded()) return;
                        toast(success ? getString(R.string.manage_keyboard_done, mLabel)
                                : getString(R.string.command_failed, output));
                    });
        });
    }

    private String ruleLabel(int rule) {
        if (rule == net.typeblog.shelter.util.FreezeAutomation.RULE_NEVER) return getString(R.string.manage_rule_never);
        if (rule == 0) return getString(R.string.manage_rule_now);
        if (rule > 0) return getResources().getQuantityString(R.plurals.manage_rule_minutes, rule, rule);
        return getString(R.string.manage_rule_default);
    }

    private boolean isInstalledInThisProfile(String pkg) {
        try {
            requireContext().getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    private CheckBoxPreference addSwitch(PreferenceCategory category, int title, int summary, boolean checked) {
        CheckBoxPreference pref = new CheckBoxPreference(requireContext());
        pref.setPersistent(false);
        pref.setTitle(title);
        pref.setSummary(summary);
        pref.setIconSpaceReserved(false);
        pref.setChecked(checked);
        category.addPreference(pref);
        return pref;
    }

    private String describe(int state, boolean granted) {
        String rule;
        if (state == DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED) {
            rule = getString(R.string.permission_state_granted);
        } else if (state == DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED) {
            rule = getString(R.string.permission_state_denied);
        } else {
            rule = getString(R.string.permission_state_default);
        }
        return rule + " · " + getString(granted ? R.string.permission_now_granted : R.string.permission_now_denied);
    }

    private void addPermission(PreferenceCategory category, final String permission, String label,
                               int state, boolean granted) {
        final Preference pref = new Preference(requireContext());
        pref.setPersistent(false);
        // Many permissions share a vague label; the last part of the name tells them apart
        String shortName = permission.substring(permission.lastIndexOf('.') + 1);
        pref.setTitle(label.isEmpty() ? shortName : label + " (" + shortName + ")");
        pref.setSummary(describe(state, granted));
        pref.setIconSpaceReserved(false);
        final int[] values = new int[]{
                DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT,
                DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
                DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED,
        };
        final int[] current = new int[]{state};
        pref.setOnPreferenceClickListener((p) -> {
            String[] choices = new String[]{
                    getString(R.string.permission_state_default),
                    getString(R.string.permission_state_granted),
                    getString(R.string.permission_state_denied),
            };
            int selected = 0;
            for (int i = 0; i < values.length; i++) if (values[i] == current[0]) selected = i;
            new AlertDialog.Builder(requireContext())
                    .setTitle(pref.getTitle())
                    .setSingleChoiceItems(choices, selected, (dialog, which) -> {
                        dialog.dismiss();
                        Bundle args = packageArgs();
                        args.putString("permission", permission);
                        args.putInt("state", values[which]);
                        if (!succeeded(call(ServiceCommands.SET_PERMISSION, args, true))) return;
                        current[0] = values[which];
                        // Ask again what is actually granted now
                        boolean nowGranted = values[which] == DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED;
                        Bundle details = call(ServiceCommands.GET_APP_DETAILS, packageArgs(), false);
                        if (succeeded(details)) {
                            ArrayList<String> names = details.getStringArrayList("permissions");
                            ArrayList<Integer> grants = details.getIntegerArrayList("permissionGranted");
                            int index = names == null ? -1 : names.indexOf(permission);
                            if (index >= 0 && grants != null) nowGranted = grants.get(index) != 0;
                        }
                        pref.setSummary(describe(values[which], nowGranted));
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return true;
        });
        category.addPreference(pref);
    }
}
