package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.RemoteException;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.AppGroups;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// What the entries of the main screen's menu do, kept out of MainActivity
class MainMenuActions {
    private static Bundle callWork(MainActivity activity, String method, Bundle args) {
        IShelterService work = activity.getWorkService();
        try {
            Bundle result = work.call(method, args);
            if (result != null && !result.getBoolean("ok", false)) {
                Toast.makeText(activity, activity.getString(R.string.command_failed, result.getString("error")),
                        Toast.LENGTH_LONG).show();
            }
            return result;
        } catch (RemoteException | RuntimeException e) {
            DebugLog.e("Could not run " + method + " in the work profile", e);
            Toast.makeText(activity, R.string.work_profile_unreachable, Toast.LENGTH_LONG).show();
            return null;
        }
    }

    private static boolean succeeded(Bundle result) {
        return result != null && result.getBoolean("ok", false);
    }

    private static void refreshLists(Context context) {
        LocalBroadcastManager.getInstance(context)
                .sendBroadcast(new Intent(AppListFragment.BROADCAST_REFRESH));
    }

    // ---- Unfreeze all ----
    static void unfreezeAll(MainActivity activity) {
        Bundle result = callWork(activity, ServiceCommands.UNFREEZE_ALL, null);
        if (!succeeded(result)) return;
        int count = result.getInt("count");
        Toast.makeText(activity, activity.getResources().getQuantityString(R.plurals.batch_unfrozen, count, count),
                Toast.LENGTH_SHORT).show();
        refreshLists(activity);
    }

    // ---- Groups ----
    static void showGroups(MainActivity activity) {
        final String[] names = AppGroups.names();
        if (names.length == 0) {
            new AlertDialog.Builder(activity)
                    .setTitle(R.string.groups)
                    .setMessage(R.string.groups_empty)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        final String[] items = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            int size = AppGroups.members(names[i]).length;
            items[i] = activity.getResources().getQuantityString(R.plurals.group_entry, size, names[i], size);
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.groups)
                .setItems(items, (dialog, which) -> showGroup(activity, names[which]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void showGroup(MainActivity activity, String name) {
        final String[] actions = new String[]{
                activity.getString(R.string.group_freeze),
                activity.getString(R.string.group_unfreeze),
                activity.getString(R.string.group_members),
                activity.getString(R.string.group_delete),
        };
        new AlertDialog.Builder(activity)
                .setTitle(name)
                .setItems(actions, (dialog, which) -> {
                    switch (which) {
                        case 0:
                        case 1:
                            setGroupFrozen(activity, name, which == 0);
                            break;
                        case 2:
                            showGroupMembers(activity, name);
                            break;
                        case 3:
                            AppGroups.delete(name);
                            Toast.makeText(activity, activity.getString(R.string.group_deleted, name),
                                    Toast.LENGTH_SHORT).show();
                            break;
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    static void setGroupFrozen(MainActivity activity, String name, boolean frozen) {
        String[] members = AppGroups.members(name);
        if (members.length == 0) return;
        Bundle args = ServiceCommands.packages(members);
        args.putBoolean("frozen", frozen);
        Bundle result = callWork(activity, ServiceCommands.SET_FROZEN, args);
        if (!succeeded(result)) return;
        String[] failed = result.getStringArray("failed");
        int done = members.length - (failed == null ? 0 : failed.length);
        Toast.makeText(activity, activity.getResources().getQuantityString(
                frozen ? R.plurals.batch_frozen : R.plurals.batch_unfrozen, done, done), Toast.LENGTH_SHORT).show();
        refreshLists(activity);
    }

    // Tick boxes for the members; unticking one removes it from the group
    private static void showGroupMembers(MainActivity activity, String name) {
        final String[] members = AppGroups.members(name);
        final boolean[] keep = new boolean[members.length];
        Arrays.fill(keep, true);
        final String[] labels = new String[members.length];
        PackageManager pm = activity.getPackageManager();
        for (int i = 0; i < members.length; i++) {
            labels[i] = members[i];
            try {
                // The same app usually exists in this profile too, which gives us its name
                labels[i] = pm.getApplicationLabel(pm.getApplicationInfo(members[i], 0)) + "\n" + members[i];
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                // Only in the work profile; the package name has to do
            }
        }
        new AlertDialog.Builder(activity)
                .setTitle(name)
                .setMultiChoiceItems(labels, keep, (dialog, which, isChecked) -> keep[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    for (int i = 0; i < members.length; i++) {
                        if (!keep[i]) AppGroups.removeMember(name, members[i]);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- Sort and filter ----
    static void showSortAndFilter(MainActivity activity) {
        final LocalStorageManager storage = LocalStorageManager.getInstance();
        int padding = (int) (20 * activity.getResources().getDisplayMetrics().density);
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(padding, padding / 2, padding, 0);

        final Spinner sort = addSpinner(activity, layout, R.string.sort_title, R.array.sort_modes,
                storage.getInt(AppListFragment.PREF_SORT, AppListAdapter.SORT_FROZEN_LAST));
        final Spinner filter = addSpinner(activity, layout, R.string.filter_title, R.array.filter_modes,
                storage.getInt(AppListFragment.PREF_FILTER, AppListAdapter.FILTER_ALL));

        new AlertDialog.Builder(activity)
                .setTitle(R.string.sort_filter)
                .setView(layout)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    storage.setInt(AppListFragment.PREF_SORT, sort.getSelectedItemPosition());
                    storage.setInt(AppListFragment.PREF_FILTER, filter.getSelectedItemPosition());
                    refreshLists(activity);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static Spinner addSpinner(Context context, LinearLayout layout, int title, int entries, int selected) {
        TextView label = new TextView(context);
        label.setText(title);
        layout.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Spinner spinner = new Spinner(context);
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(
                context, entries, android.R.layout.simple_spinner_item);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        if (selected >= 0 && selected < adapter.getCount()) spinner.setSelection(selected);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = (int) (12 * context.getResources().getDisplayMetrics().density);
        layout.addView(spinner, params);
        return spinner;
    }

    // ---- System apps people miss in a new work profile ----
    // Android creates the profile with most system apps switched off. These are the kinds of
    // app that are usually wanted; which packages they are differs from phone to phone, so they
    // are looked up by what they can do.
    static void showEssentials(MainActivity activity) {
        PackageManager pm = activity.getPackageManager();
        Map<String, String> candidates = new LinkedHashMap<>(); // package -> "Kind: Label"

        addCandidates(activity, pm, candidates, R.string.essential_files,
                new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"));
        addCandidates(activity, pm, candidates, R.string.essential_camera,
                new Intent(MediaStore.ACTION_IMAGE_CAPTURE));
        addCandidates(activity, pm, candidates, R.string.essential_gallery,
                new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse("content://media/external/images/media/1"), "image/*"));
        addCandidates(activity, pm, candidates, R.string.essential_contacts,
                new Intent(Intent.ACTION_VIEW).setType("vnd.android.cursor.dir/contact"));
        addCandidates(activity, pm, candidates, R.string.essential_browser,
                new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE));
        addCandidates(activity, pm, candidates, R.string.essential_calendar,
                new Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/0")));
        addCandidates(activity, pm, candidates, R.string.essential_clock,
                new Intent(AlarmClock.ACTION_SHOW_ALARMS));
        addCandidates(activity, pm, candidates, R.string.essential_phone,
                new Intent(Intent.ACTION_DIAL));
        addCandidates(activity, pm, candidates, R.string.essential_settings,
                new Intent(android.provider.Settings.ACTION_SETTINGS));
        try {
            for (ResolveInfo info : pm.queryIntentServices(new Intent("android.view.InputMethod"),
                    PackageManager.MATCH_SYSTEM_ONLY)) {
                addCandidate(activity, pm, candidates, R.string.essential_keyboard, info.serviceInfo.applicationInfo);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Could not list the keyboards", e);
        }

        if (candidates.isEmpty()) {
            Toast.makeText(activity, R.string.essentials_none, Toast.LENGTH_LONG).show();
            return;
        }

        // Which of them are missing from the work profile?
        final String[] packages = candidates.keySet().toArray(new String[0]);
        Bundle result = callWork(activity, ServiceCommands.GET_INSTALL_STATES, ServiceCommands.packages(packages));
        if (!succeeded(result)) return;
        int[] states = result.getIntArray("states");
        final List<String> missing = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (int i = 0; i < packages.length; i++) {
            if (states != null && i < states.length && states[i] == ServiceCommands.STATE_NOT_INSTALLED) {
                missing.add(packages[i]);
                labels.add(candidates.get(packages[i]));
            }
        }

        if (missing.isEmpty()) {
            new AlertDialog.Builder(activity)
                    .setTitle(R.string.essentials)
                    .setMessage(R.string.essentials_all_on)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }

        final boolean[] checked = new boolean[missing.size()];
        new AlertDialog.Builder(activity)
                .setTitle(R.string.essentials_title)
                .setMultiChoiceItems(labels.toArray(new String[0]), checked,
                        (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(R.string.essentials_turn_on, (dialog, which) -> {
                    List<String> chosen = new ArrayList<>();
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i]) chosen.add(missing.get(i));
                    }
                    if (chosen.isEmpty()) return;
                    Bundle enabled = callWork(activity, ServiceCommands.ENABLE_SYSTEM_APPS,
                            ServiceCommands.packages(chosen.toArray(new String[0])));
                    if (!succeeded(enabled)) return;
                    String[] failed = enabled.getStringArray("failed");
                    int done = chosen.size() - (failed == null ? 0 : failed.length);
                    Toast.makeText(activity, activity.getResources().getQuantityString(
                            R.plurals.essentials_done, done, done), Toast.LENGTH_SHORT).show();
                    refreshLists(activity);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void addCandidates(Context context, PackageManager pm, Map<String, String> out, int kind, Intent intent) {
        try {
            for (ResolveInfo info : pm.queryIntentActivities(intent, PackageManager.MATCH_SYSTEM_ONLY)) {
                addCandidate(context, pm, out, kind, info.activityInfo.applicationInfo);
            }
        } catch (RuntimeException e) {
            DebugLog.e("Could not look up the apps for " + intent, e);
        }
    }

    private static void addCandidate(Context context, PackageManager pm, Map<String, String> out, int kind, ApplicationInfo info) {
        if (info == null || (info.flags & ApplicationInfo.FLAG_SYSTEM) == 0) return;
        if (info.packageName.equals("android") || info.packageName.equals(context.getPackageName())) return;
        if (out.containsKey(info.packageName)) return;
        out.put(info.packageName, context.getString(kind) + ": " + pm.getApplicationLabel(info));
    }

    // ---- What freezing means ----
    static void showFreezeHelp(MainActivity activity) {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.freeze_help)
                .setMessage(R.string.freeze_help_text)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }
}
