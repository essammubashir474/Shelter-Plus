package net.typeblog.shelter.ui;

import android.app.admin.DevicePolicyManager;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;

import androidx.appcompat.app.AlertDialog;
import androidx.core.text.BidiFormatter;
import androidx.core.text.TextDirectionHeuristicsCompat;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.AppGroups;
import net.typeblog.shelter.util.Utility;

import java.util.ArrayList;
import java.util.List;

// Everything Shelter can do to one app of the work profile, on one page: the app's name and
// version on top, what it is and what can be done with it, its permissions a tap away
public class AppManageFragment extends PlusPage {
    private String mPackage = null;
    private String mLabel = null;
    private int mPermissionCount = 0;

    @Override
    protected int getTitle() {
        return R.string.manage_app;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_apps;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_apps;
    }

    // The app's name: in the title bar and on the card at the top
    @Override
    protected CharSequence titleText() {
        return mLabel != null ? mLabel : getString(getTitle());
    }

    // What the app is and what can be done with it; its permissions are listed under "More on
    // this page"
    @Override
    protected int[] openSections() {
        return new int[]{R.string.manage_about, R.string.manage_state};
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.manage_permissions && mPermissionCount > 0) {
            return getResources().getQuantityString(R.plurals.manage_permissions_status_n, mPermissionCount, mPermissionCount);
        }
        return null;
    }

    private Bundle packageArgs() {
        Bundle args = new Bundle();
        args.putString("package", mPackage);
        return args;
    }

    // A row that shows data (a size, a date): never cut
    private static Preference keep(Preference p) {
        p.getExtras().putBoolean(EXTRA_KEEP, true);
        return p;
    }

    // A date, a size or an app's name put into a sentence keeps its own reading order (a date
    // or an English name inside Arabic text is not scrambled)
    private static String bidi(String s) {
        return BidiFormatter.getInstance().unicodeWrap(s == null ? "" : s);
    }

    @Override
    protected void build(PreferenceScreen screen) {
        mPackage = requireArguments().getString("package");
        mLabel = requireArguments().getString("label", mPackage);
        mPermissionCount = 0;

        Bundle details = call(ServiceCommands.GET_APP_DETAILS, packageArgs(), true);
        if (!succeeded(details)) {
            hero(screen, getString(R.string.manage_unavailable), null);
            return;
        }
        final boolean hidden = details.getBoolean("hidden");

        // On top: the app's name and version (the version reads left to right in every language).
        // The package name is only in the details of "App info", below.
        String version = BidiFormatter.getInstance().unicodeWrap(details.getString("versionName", "?"),
                TextDirectionHeuristicsCompat.LTR);
        hero(screen, getString(R.string.manage_version, bidi(mLabel), version), null);

        // ---- about ----
        PreferenceCategory about = section(screen, R.string.manage_about);
        boolean shared = isInstalledInThisProfile(mPackage);
        keep(item(about, R.string.manage_updates,
                shared ? R.string.manage_updates_shared : R.string.manage_updates_work_only,
                shared ? R.string.manage_updates_shared_short : R.string.manage_updates_work_only_short,
                R.drawable.ic_p_update, null));

        // A built-in app that was never updated: its code is part of the system, not "the app"
        final boolean builtIn = details.getBoolean("system") && !details.getBoolean("updatedSystem");
        if (details.containsKey("storageData")) {
            keep(item(about, getString(R.string.manage_storage), storageLine(builtIn, details.getLong("storageData"),
                    details.getLong("storageCache"), details.getLong("storageApp")), R.drawable.ic_p_files, null));
        } else {
            item(about, getString(R.string.manage_storage), getString(R.string.manage_storage_needs_access),
                    R.drawable.ic_p_files, () -> requestWorkAccess("usage", R.string.access_usage_storage, this::refresh));
        }

        // Shelter Plus: the app's card (feature 47). When the app's own date is older than the
        // day it came into the work profile (a clone, a system app), only the day it came in.
        long first = details.getLong("firstInstall"), last = details.getLong("lastUpdate");
        if (first > 0) {
            java.text.DateFormat df = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM);
            String added = bidi(df.format(new java.util.Date(first)));
            keep(item(about, getString(R.string.manage_dates), last <= first
                    ? getString(R.string.manage_dates_added, added)
                    : getString(R.string.manage_dates_line, added, bidi(df.format(new java.util.Date(last)))),
                    R.drawable.ic_p_history, null));
        }
        final Preference[] trackers = new Preference[1];
        trackers[0] = item(about, R.string.quarantine_trackers, R.string.manage_trackers_tap, R.drawable.ic_p_search,
                () -> scanTrackers(trackers[0]));

        Preference appInfo = item(about, R.string.manage_app_info, R.string.manage_app_info_desc, R.drawable.ic_p_settings, () -> {
            expectReturn();
            Utility.openWorkProfileSettings(requireContext(), "app_details", mPackage);
        });
        // The package name (com.example.app), for those who look for it: a long press on the row
        details(appInfo, getString(R.string.manage_app_info_desc) + "\n\n"
                + BidiFormatter.getInstance().unicodeWrap(mPackage, TextDirectionHeuristicsCompat.LTR));
        item(about, R.string.manage_notifications, R.string.manage_notifications_desc, R.drawable.ic_p_notifications, () -> {
            expectReturn();
            Utility.openWorkProfileSettings(requireContext(), "notifications", mPackage);
        });
        // Set-up and trust: "Report how an app behaves", with this app already chosen
        item(about, R.string.manage_report, R.string.guide_report_desc, R.drawable.ic_p_bug, this::reportApp);

        // A keyboard has to be switched on inside the work profile before it can be used there
        final String imeId = keyboardId(mPackage);
        if (imeId != null) {
            item(about, R.string.manage_keyboard, R.string.manage_keyboard_desc, R.drawable.ic_p_keyboard,
                    () -> useKeyboard(imeId));
        }

        // A password manager has to be chosen inside the work profile separately
        if (isAutofillService(mPackage)) {
            item(about, R.string.manage_autofill, R.string.manage_autofill_desc, R.drawable.ic_p_privacy,
                    () -> openWorkSettings("autofill"));
        }

        // ---- state ----
        PreferenceCategory state = section(screen, R.string.manage_state);
        if (hidden) {
            item(state, R.string.manage_is_frozen, R.string.manage_is_frozen_desc, R.drawable.ic_p_freeze, null);
        } else {
            toggle(state, R.string.manage_suspended, R.string.manage_suspended_desc, R.drawable.ic_p_pause,
                    details.getBoolean("suspended"), value -> {
                        Bundle args = ServiceCommands.packages(mPackage);
                        args.putBoolean("suspended", value);
                        Bundle result = call(ServiceCommands.SET_SUSPENDED, args, true);
                        String[] failed = result == null ? null : result.getStringArray("failed");
                        if (!succeeded(result) || (failed != null && failed.length > 0)) {
                            if (succeeded(result)) toast(getString(R.string.manage_suspend_refused));
                            return false;
                        }
                        return true;
                    });

            item(state, R.string.manage_restart, R.string.manage_restart_desc, R.drawable.ic_p_play, () -> {
                if (succeeded(call(ServiceCommands.RESTART_APP, packageArgs(), true))) {
                    toast(getString(R.string.manage_restart_done, bidi(mLabel)));
                }
            });
        }

        item(state, R.string.manage_reset, R.string.manage_reset_desc, R.drawable.ic_p_delete, () ->
                confirmDanger(getString(R.string.manage_reset), getString(R.string.manage_reset_confirm, bidi(mLabel)),
                        getString(R.string.manage_reset_button), () -> {
                            if (succeeded(call(ServiceCommands.CLEAR_DATA, packageArgs(), true))) {
                                toast(getString(R.string.manage_reset_done, bidi(mLabel)));
                            }
                        }));

        toggle(state, R.string.manage_uninstall_blocked, R.string.manage_uninstall_blocked_desc, R.drawable.ic_p_lock,
                details.getBoolean("uninstallBlocked"), value -> {
                    Bundle args = packageArgs();
                    args.putBoolean("blocked", value);
                    return succeeded(call(ServiceCommands.SET_UNINSTALL_BLOCKED, args, true));
                });

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            toggle(state, R.string.manage_calendar, R.string.manage_calendar_desc, R.drawable.ic_p_schedule,
                    details.getBoolean("calendarAllowed"), value -> {
                        Bundle args = packageArgs();
                        args.putBoolean("allowed", value);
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
        rule[0] = item(state, getString(R.string.manage_rule), ruleLabel(currentRule[0]), R.drawable.ic_p_freeze, () -> {
            String[] choices = new String[ruleValues.length];
            int selected = 0;
            for (int i = 0; i < ruleValues.length; i++) {
                choices[i] = ruleLabel(ruleValues[i]);
                if (ruleValues[i] == currentRule[0]) selected = i;
            }
            chooseOne(getString(R.string.manage_rule), choices, selected, which -> {
                Bundle args = packageArgs();
                args.putInt("rule", ruleValues[which]);
                if (!succeeded(call(ServiceCommands.SET_APP_RULE, args, true))) return;
                currentRule[0] = ruleValues[which];
                rule[0].setSummary(ruleLabel(ruleValues[which]));
                if (ruleValues[which] >= 0 && !usageAccess[0]) {
                    requestWorkAccess("usage", R.string.access_usage_close, () -> usageAccess[0] = true);
                }
            });
        });

        List<String> groups = AppGroups.groupsOf(mPackage);
        if (!groups.isEmpty()) {
            keep(item(state, getString(R.string.groups), ShortText.join(requireContext(), groups), R.drawable.ic_p_list, null));
        }

        // ---- permissions ----
        ArrayList<String> permissions = details.getStringArrayList("permissions");
        ArrayList<String> labels = details.getStringArrayList("permissionLabels");
        ArrayList<Integer> states = details.getIntegerArrayList("permissionStates");
        ArrayList<Integer> granted = details.getIntegerArrayList("permissionGranted");
        if (permissions != null && labels != null && states != null && granted != null && !permissions.isEmpty()) {
            PreferenceCategory category = section(screen, R.string.manage_permissions);
            note(category, getString(R.string.manage_permissions_hint));
            // The names in this side's language (the work side may answer in another one); the
            // code name only where a name is missing or two rows would read the same
            List<String> names = new ArrayList<>();
            for (int i = 0; i < permissions.size(); i++) names.add(permissionLabel(permissions.get(i), labels.get(i)));
            for (int i = 0; i < permissions.size(); i++) {
                String name = names.get(i);
                boolean twice = !name.isEmpty() && java.util.Collections.frequency(names, name) > 1;
                addPermission(category, permissions.get(i), name, twice, states.get(i), granted.get(i) != 0);
            }
            mPermissionCount = permissions.size();
        }
    }

    // "Data 1.6 MB, cache 1.5 MB" for a built-in app (its code is part of the system), with the
    // size of the app itself for the others
    private String storageLine(boolean builtIn, long data, long cache, long app) {
        return builtIn ? getString(R.string.manage_storage_line_system, bidi(size(requireContext(), data)),
                bidi(size(requireContext(), cache)))
                : getString(R.string.manage_storage_line, bidi(size(requireContext(), data)),
                bidi(size(requireContext(), cache)), bidi(size(requireContext(), app)));
    }

    private void scanTrackers(Preference row) {
        row.setSummary(R.string.trackers_scanning);
        new Thread(() -> {
            Bundle r = call(net.typeblog.shelter.plus.PlusCommands.T_SCAN_ONE, packageArgs(), false);
            ArrayList<String> names = r == null ? null : r.getStringArrayList("trackers");
            android.app.Activity a = getActivity();
            if (a == null) return;
            a.runOnUiThread(() -> {
                if (!isAdded()) return;
                row.setSummary(names == null ? getString(R.string.plus_work_unreachable)
                        : names.isEmpty() ? getString(R.string.manage_trackers_none)
                        : ShortText.join(requireContext(), names));
            });
        }).start();
    }

    // The name of a permission as this side's Android says it, with a capital first letter; ""
    // when it has none
    private String permissionLabel(String permission, String workLabel) {
        String label = workLabel;
        PackageManager pm = requireContext().getPackageManager();
        try {
            CharSequence own = pm.getPermissionInfo(permission, 0).loadLabel(pm);
            if (own != null) label = own.toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            // Not known on this side: the work side's name
        }
        if (label == null || label.equals(permission)) return "";
        label = label.trim();
        if (label.isEmpty()) return "";
        int first = label.offsetByCodePoints(0, 1);
        return label.substring(0, first).toUpperCase(getResources().getConfiguration().getLocales().get(0))
                + label.substring(first);
    }

    // ---- "Report how this app behaves" (the guide group's report, FeatGuide.REPORT_URL) ----
    // Nothing is sent from here: the work profile writes the report, the user sees it, then either
    // copies it and opens GitHub's empty form, or opens a form that already holds the text.

    private void reportApp() {
        String[] labels = {getString(R.string.guide_report_works), getString(R.string.guide_report_fails),
                getString(R.string.guide_report_fix)};
        String[] values = {"works", "fails", "fix"};
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.guide_report_how)
                .setSingleChoiceItems(labels, -1, (dialog, which) -> {
                    dialog.dismiss();
                    askReportNote(values[which]);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void askReportNote(final String result) {
        if (!isAdded()) return;
        android.widget.EditText edit = new android.widget.EditText(requireContext());
        edit.setHint(R.string.guide_report_note_hint);
        edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout frame = new android.widget.FrameLayout(requireContext());
        frame.setPadding(pad, pad / 2, pad, 0);
        frame.addView(edit);
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.guide_report_note)
                .setView(frame)
                .setPositiveButton(android.R.string.ok, (dialog, which) ->
                        showReport(result, edit.getText().toString().trim()))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showReport(String result, String note) {
        if (!isAdded()) return;
        Bundle args = packageArgs();
        args.putString("result", result);
        args.putString("note", note);
        Bundle r = call(net.typeblog.shelter.plus.FeatGuide.REPORT_URL, args, true);
        if (!succeeded(r)) return;
        final String url = r.getString("url");
        final String form = r.getString("formUrl");
        final String text = r.getString("text");
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.guide_report_preview)
                .setMessage(getString(R.string.guide_report_preview_desc) + "\n\n"
                        + r.getString("title") + "\n\n" + r.getString("body"))
                // The private way: the text only goes where the user pastes it
                .setPositiveButton(R.string.guide_report_copy_open, (dialog, which) -> {
                    copyReport(text);
                    toast(getString(R.string.guide_report_copied));
                    openReportUrl(form);
                })
                // The quick way: the link itself carries the text to GitHub
                .setNeutralButton(R.string.guide_report_open_filled, (dialog, which) -> openReportUrl(url))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void copyReport(String text) {
        android.content.ClipboardManager clipboard =
                requireContext().getSystemService(android.content.ClipboardManager.class);
        if (clipboard == null || text == null) return;
        try {
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.guide_report), text));
        } catch (RuntimeException e) {
            // Nothing to paste then; the form still opens
        }
    }

    private void openReportUrl(String url) {
        if (url == null || !isAdded()) return;
        expectReturn();
        try {
            startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)));
        } catch (RuntimeException e) {
            // Nothing opened: the user is not leaving
            MainActivity.endOperation();
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.guide_no_browser)
                    .setMessage(url)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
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
                        toast(success ? getString(R.string.manage_keyboard_done, bidi(mLabel))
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

    // label: the permission's name ("" when it has none); twice: another row has the same name.
    // The code name (READ_CONTACTS) is added only then, and kept as the row's details.
    private void addPermission(PreferenceCategory category, final String permission, String label, boolean twice,
                               int state, boolean granted) {
        String shortName = permission.substring(permission.lastIndexOf('.') + 1);
        String title = label.isEmpty() ? shortName : twice ? label + " (" + shortName + ")" : label;
        final int[] values = new int[]{
                DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT,
                DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
                DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED,
        };
        final int[] current = new int[]{state};
        final Preference[] pref = new Preference[1];
        pref[0] = item(category, title, describe(state, granted), 0, () -> {
            String[] choices = new String[]{
                    getString(R.string.permission_state_default),
                    getString(R.string.permission_state_granted),
                    getString(R.string.permission_state_denied),
            };
            int selected = 0;
            for (int i = 0; i < values.length; i++) if (values[i] == current[0]) selected = i;
            chooseOne(title, choices, selected, which -> {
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
                pref[0].setSummary(describe(values[which], nowGranted));
            });
        });
        // In line with the rows that have a symbol
        pref[0].setIconSpaceReserved(true);
        details(pref[0], permission);
    }
}
