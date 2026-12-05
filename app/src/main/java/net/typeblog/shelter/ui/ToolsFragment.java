package net.typeblog.shelter.ui;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.RemoteException;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.IGetAppsCallback;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.ApplicationInfoWrapper;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.FreezeAutomation;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.ProfilePolicies;
import net.typeblog.shelter.util.SettingsBackup;
import net.typeblog.shelter.util.SettingsManager;
import net.typeblog.shelter.util.Utility;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

// Overview, backup of Shelter's settings, and help for the things that usually go wrong
public class ToolsFragment extends PlusPage {
    private final ActivityResultLauncher<String> mExportSettings = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/json"), this::onExportTarget);
    private final ActivityResultLauncher<String[]> mImportSettings = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::onImportSource);
    private final ActivityResultLauncher<String> mExportApps = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("text/plain"), this::onAppListTarget);

    @Override
    protected int getTitle() {
        return R.string.settings_page_tools;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_help;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_backup;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        hero(screen, R.string.tools_lead, 0);

        PreferenceCategory overview = section(screen, R.string.tools_category_overview);
        item(overview, R.string.tools_dashboard, R.string.tools_dashboard_desc, R.drawable.ic_p_work, this::showDashboard);
        item(overview, R.string.tools_storage, R.string.tools_storage_desc, R.drawable.ic_p_files, this::showStorage);
        item(overview, R.string.tools_whats_new, R.string.tools_whats_new_desc, R.drawable.ic_p_sparkle,
                () -> showText(R.string.tools_whats_new, R.string.whats_new_text));
        item(overview, R.string.tools_shortcuts, R.string.tools_shortcuts_desc, R.drawable.ic_p_home, this::checkShortcuts);

        PreferenceCategory backup = section(screen, R.string.tools_category_backup);
        item(backup, R.string.tools_export, R.string.tools_export_desc, R.drawable.ic_p_backup,
                () -> {
                    expectReturn();
                    mExportSettings.launch("shelter-settings.json");
                });
        item(backup, R.string.tools_import, R.string.tools_import_desc, R.drawable.ic_p_download,
                () -> {
                    expectReturn();
                    mImportSettings.launch(new String[]{
                            "application/json", "application/octet-stream", "text/plain"});
                });
        item(backup, R.string.tools_export_apps, R.string.tools_export_apps_desc, R.drawable.ic_p_list,
                () -> {
                    expectReturn();
                    mExportApps.launch("shelter-work-apps.txt");
                });

        PreferenceCategory help = section(screen, R.string.tools_category_help);
        item(help, R.string.tools_notifications, R.string.tools_notifications_desc, R.drawable.ic_p_notifications,
                this::showNotificationHelp);
        item(help, R.string.tools_watch, R.string.tools_watch_desc, R.drawable.ic_p_watch,
                () -> showText(R.string.tools_watch, R.string.tools_watch_text));
        item(help, R.string.tools_quiet, R.string.tools_quiet_desc, R.drawable.ic_p_notifications,
                () -> openWorkSettings("notifications"));
        // What the log holds is a promise: never cut
        item(help, R.string.tools_share_log, R.string.tools_share_log_desc, R.drawable.ic_p_bug, this::shareLog)
                .getExtras().putBoolean(EXTRA_KEEP, true);
    }

    private void showText(int title, int text) {
        longMessage(getString(title), getText(text));
    }

    // ---- overview ----
    private void showDashboard() {
        Bundle status = call(ServiceCommands.GET_STATUS, null, true);
        if (!succeeded(status)) return;
        Bundle policies = status.getBundle("policies");
        int active = 0;
        if (policies != null) {
            for (String key : ProfilePolicies.ALL) {
                // Count what differs from a fresh profile
                if (policies.getBoolean(key, ProfilePolicies.defaultValue(key))
                        != ProfilePolicies.defaultValue(key)) active++;
            }
        }
        Bundle automation = call(ServiceCommands.GET_AUTOMATION, null, false);
        Bundle settings = automation == null ? null : automation.getBundle("settings");
        int rules = 0;
        if (settings != null) {
            if (settings.getBoolean(FreezeAutomation.PREF_ON_BOOT)) rules++;
            if (settings.getInt(FreezeAutomation.PREF_SCHEDULE_FREEZE, -1) >= 0) rules++;
            if (settings.getInt(FreezeAutomation.PREF_SCHEDULE_UNFREEZE, -1) >= 0) rules++;
            if (settings.getInt(FreezeAutomation.PREF_SCREEN_OFF_MINUTES, -1) >= 0) rules++;
        }
        Bundle block = call(ServiceCommands.GET_NET_BLOCK, null, false);
        int blockMode = block == null ? 0 : block.getInt("mode");
        String vpn = status.getString("alwaysOnVpn");
        boolean ownVpn = requireContext().getPackageName().equals(vpn);

        StringBuilder text = new StringBuilder();
        text.append(getString(R.string.dashboard_apps, status.getInt("installed"),
                status.getInt("frozen"), status.getInt("suspended"))).append("\n\n");
        int autoFreeze = LocalStorageManager.getInstance()
                .getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE).length;
        text.append(getResources().getQuantityString(R.plurals.dashboard_auto_freeze_n, autoFreeze, autoFreeze,
                net.typeblog.shelter.util.AppGroups.names().length)).append("\n\n");
        text.append(getString(status.getBoolean("unifiedLock", true)
                ? R.string.dashboard_lock_unified : R.string.dashboard_lock_separate)).append("\n\n");
        text.append(getString(R.string.dashboard_policies, active, rules)).append("\n\n");
        if (blockMode == 2) {
            text.append(getString(R.string.dashboard_net_all));
        } else if (blockMode == 1) {
            text.append(getString(R.string.dashboard_net_some));
        } else if (vpn != null && !ownVpn) {
            text.append(getString(R.string.dashboard_vpn, vpn));
        } else {
            text.append(getString(R.string.dashboard_net_normal));
        }
        text.append("\n\n").append(getString(SettingsManager.getInstance().getScreenshotSyncEnabled()
                ? R.string.dashboard_sync_on : R.string.dashboard_sync_off));

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.tools_dashboard)
                .setMessage(text.toString())
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    // ---- home screen shortcuts that have gone missing ----
    @Override
    public void onResume() {
        super.onResume();
        net.typeblog.shelter.util.ShortcutKeeper.onResume(requireContext());
    }

    @Override
    public void onPause() {
        super.onPause();
        net.typeblog.shelter.util.ShortcutKeeper.onPause();
    }

    private void checkShortcuts() {
        if (!net.typeblog.shelter.util.ShortcutKeeper.isSupported(requireContext())) {
            toast(getString(R.string.unsupported_launcher));
            return;
        }
        int total = net.typeblog.shelter.util.ShortcutKeeper.all().size();
        final List<net.typeblog.shelter.util.ShortcutKeeper.Record> missing =
                net.typeblog.shelter.util.ShortcutKeeper.missing(requireContext());
        if (total == 0) {
            showText(R.string.tools_shortcuts, R.string.tools_shortcuts_none);
            return;
        }
        if (missing.isEmpty()) {
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.tools_shortcuts)
                    .setMessage(getResources().getQuantityString(R.plurals.tools_shortcuts_all_there, total, total))
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        StringBuilder names = new StringBuilder();
        for (net.typeblog.shelter.util.ShortcutKeeper.Record record : missing) {
            names.append(System.lineSeparator()).append("- ").append(record.label);
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.tools_shortcuts)
                .setMessage(getResources().getQuantityString(R.plurals.tools_shortcuts_missing_n, missing.size(), missing.size())
                        + System.lineSeparator() + names)
                .setPositiveButton(R.string.tools_shortcuts_restore, (dialog, which) ->
                        net.typeblog.shelter.util.ShortcutKeeper.recreate(requireContext(), missing))
                .setNeutralButton(R.string.tools_shortcuts_forget, (dialog, which) ->
                        net.typeblog.shelter.util.ShortcutKeeper.forget(missing))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showStorage() {
        Bundle result = call(ServiceCommands.GET_STORAGE, null, false);
        if (result != null && result.getBoolean("needsUsageAccess")) {
            requestWorkAccess("usage", R.string.access_usage_storage, this::showStorage);
            return;
        }
        if (!succeeded(result)) {
            toast(result == null ? getString(R.string.work_profile_unreachable)
                    : getString(R.string.command_failed, result.getString("error")));
            return;
        }
        java.util.ArrayList<String> labels = result.getStringArrayList("labels");
        long[] data = result.getLongArray("data");
        long[] cache = result.getLongArray("cache");
        StringBuilder text = new StringBuilder();
        text.append(getString(R.string.tools_storage_total, size(requireContext(), result.getLong("total"))));
        if (result.containsKey("files")) {
            text.append("\n").append(getString(R.string.tools_storage_files,
                    size(requireContext(), result.getLong("files"))));
        }
        text.append("\n");
        for (int i = 0; labels != null && data != null && cache != null && i < labels.size() && i < 40; i++) {
            if (data[i] + cache[i] < 100 * 1024) break;
            text.append("\n").append(labels.get(i)).append("\n    ")
                    .append(getString(R.string.tools_storage_line,
                            size(requireContext(), data[i]), size(requireContext(), cache[i])));
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.tools_storage)
                .setMessage(text.toString())
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    // ---- export / import of settings ----
    private void onExportTarget(Uri uri) {
        if (uri == null) return;
        try {
            JSONObject root = new JSONObject();
            root.put("format", SettingsBackup.FORMAT);
            root.put("app", "Shelter");
            root.put("main", SettingsBackup.exportMain());

            JSONObject work = new JSONObject();
            Bundle policies = call(ServiceCommands.GET_POLICIES, null, false);
            if (succeeded(policies)) {
                work.put("policies", SettingsBackup.bundleToJson(policies.getBundle("policies")));
            }
            Bundle automation = call(ServiceCommands.GET_AUTOMATION, null, false);
            if (succeeded(automation)) {
                work.put("automation", SettingsBackup.bundleToJson(automation.getBundle("settings")));
            }
            Bundle sync = call(ServiceCommands.GET_SYNC_OPTIONS, null, false);
            if (succeeded(sync)) {
                JSONObject syncJson = new JSONObject();
                syncJson.put("recordings", sync.getBoolean("recordings"));
                syncJson.put("delete", sync.getBoolean("delete"));
                String[] folders = sync.getStringArray("folders");
                syncJson.put("folders", new org.json.JSONArray(java.util.Arrays.asList(
                        folders == null ? new String[0] : folders)));
                work.put("sync", syncJson);
            }
            // Shelter Plus: modes, limits, quarantine, rules and the rest kept in the work profile
            // Everything, private settings included: this is the user's own backup file
            Bundle exportArgs = new Bundle();
            exportArgs.putBoolean("fromUi", true);
            Bundle plus = call(net.typeblog.shelter.plus.PlusCommands.EXPORT, exportArgs, false);
            if (succeeded(plus)) work.put("plus", new JSONObject(plus.getString("json", "{}")));
            root.put("work", work);

            try (OutputStream out = requireContext().getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("Cannot write the file");
                out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            toast(getString(R.string.tools_export_done));
        } catch (Exception e) {
            DebugLog.e("Could not export the settings", e);
            toast(getString(R.string.command_failed, e.toString()));
        }
    }

    private void onImportSource(Uri uri) {
        if (uri == null) return;
        final JSONObject root;
        try (InputStream in = requireContext().getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("Cannot open the file");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > -1) {
                bytes.write(buffer, 0, n);
                if (bytes.size() > 2 * 1024 * 1024) throw new IllegalStateException("Too large");
            }
            root = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            if (!"Shelter".equals(root.optString("app")) || root.optInt("format") != SettingsBackup.FORMAT) {
                throw new IllegalStateException("Not a Shelter settings file");
            }
        } catch (Exception e) {
            DebugLog.e("Could not read the settings file", e);
            toast(getString(R.string.tools_import_invalid));
            return;
        }

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.tools_import)
                .setMessage(R.string.tools_import_confirm)
                .setPositiveButton(R.string.tools_import_button, (dialog, which) -> importAsOwner(root))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // Bringing back the Plus settings while a kids mode is on needs the owner (the work side
    // refuses it otherwise): ask for the phone's lock first, as for leaving a kids mode. Without
    // a screen lock, Shelter's own screens act for the owner.
    private void importAsOwner(JSONObject root) {
        boolean lock = net.typeblog.shelter.util.AppLock.isAvailable(requireContext());
        if (lock && net.typeblog.shelter.plus.PlusConditionsMain.kidsMode()) {
            net.typeblog.shelter.util.AppLock.authenticate(requireActivity(),
                    getString(R.string.modes_kids_owner_title), () -> applyImport(root, true), () -> { });
        } else {
            applyImport(root, !lock);
        }
    }

    private void applyImport(JSONObject root, boolean owner) {
        try {
            int count = SettingsBackup.importMain(root.optJSONObject("main"));
            JSONObject work = root.optJSONObject("work");
            if (work != null && work.optJSONObject("plus") != null) {
                Bundle args = new Bundle();
                args.putString("json", work.optJSONObject("plus").toString());
                args.putBoolean("owner", owner);
                Bundle r = call(net.typeblog.shelter.plus.PlusCommands.IMPORT, args, false);
                if (succeeded(r)) count += r.getInt("count");
                // A kids mode is on, which this side did not know: say why the Plus part was left out
                else if (r != null && r.getBoolean("kidsLocked")) toast(r.getString("error"));
            }
            if (work != null) {
                JSONObject policies = work.optJSONObject("policies");
                if (policies != null) {
                    for (String key : ProfilePolicies.ALL) {
                        if (!policies.has(key)) continue;
                        Bundle args = new Bundle();
                        args.putString("key", key);
                        args.putBoolean("value", policies.getBoolean(key));
                        if (succeeded(call(ServiceCommands.SET_POLICY, args, false))) count++;
                    }
                }
                JSONObject automation = work.optJSONObject("automation");
                if (automation != null) {
                    Bundle args = new Bundle();
                    if (automation.has(FreezeAutomation.PREF_SCOPE)) {
                        args.putInt(FreezeAutomation.PREF_SCOPE, automation.getInt(FreezeAutomation.PREF_SCOPE));
                    }
                    if (automation.has(FreezeAutomation.PREF_ON_BOOT)) {
                        args.putBoolean(FreezeAutomation.PREF_ON_BOOT,
                                automation.getBoolean(FreezeAutomation.PREF_ON_BOOT));
                    }
                    for (String key : new String[]{FreezeAutomation.PREF_SCHEDULE_FREEZE,
                            FreezeAutomation.PREF_SCHEDULE_UNFREEZE, FreezeAutomation.PREF_SCREEN_OFF_MINUTES}) {
                        if (automation.has(key)) args.putInt(key, automation.getInt(key));
                    }
                    // The Auto Freeze list itself came with the main profile's settings
                    args.putStringArray(FreezeAutomation.PREF_LIST, LocalStorageManager.getInstance()
                            .getStringList(LocalStorageManager.PREF_AUTO_FREEZE_LIST_WORK_PROFILE));
                    if (succeeded(call(ServiceCommands.SET_AUTOMATION, args, false))) count++;
                }
                JSONObject sync = work.optJSONObject("sync");
                if (sync != null) {
                    Bundle args = new Bundle();
                    args.putBoolean("recordings", sync.optBoolean("recordings"));
                    args.putBoolean("delete", sync.optBoolean("delete"));
                    args.putStringArray("folders", SettingsBackup.toStringArray(sync.optJSONArray("folders")));
                    if (succeeded(call(ServiceCommands.SET_SYNC_OPTIONS, args, false))) count++;
                }
            }
            // Bring everything that depends on the main profile's settings in line
            SettingsManager.getInstance().applyAll();
            Utility.applyTransferEntries(requireContext());
            Bundle entries = new Bundle();
            entries.putBoolean("share",
                    LocalStorageManager.getInstance().getBoolean(Utility.PREF_SHARE_ENTRY, true));
            entries.putBoolean("links",
                    LocalStorageManager.getInstance().getBoolean(Utility.PREF_LINK_ENTRY, false));
            call(ServiceCommands.SET_TRANSFER_ENTRIES, entries, false);
            toast(getResources().getQuantityString(R.plurals.tools_import_done_n, count, count));
        } catch (Exception e) {
            DebugLog.e("Could not import the settings", e);
            toast(getString(R.string.command_failed, e.toString()));
        }
    }

    // ---- the list of work apps as text ----
    private void onAppListTarget(final Uri uri) {
        if (uri == null) return;
        try {
            mWork.getApps(new IGetAppsCallback.Stub() {
                @Override
                public void callback(List<ApplicationInfoWrapper> apps) {
                    StringBuilder text = new StringBuilder();
                    text.append("Apps in the work profile (Shelter)\n");
                    text.append("name\tpackage\tversion\tstate\n");
                    PackageManager pm = requireContext().getPackageManager();
                    for (ApplicationInfoWrapper app : apps) {
                        if (app.isSystem()) continue;
                        boolean alsoPersonal = true;
                        try {
                            pm.getApplicationInfo(app.getPackageName(), 0);
                        } catch (PackageManager.NameNotFoundException e) {
                            alsoPersonal = false;
                        }
                        text.append(app.getLabel()).append('\t')
                                .append(app.getPackageName()).append('\t')
                                .append(app.getVersionName() == null ? "" : app.getVersionName()).append('\t')
                                .append(app.isHidden() ? "frozen" : app.isSuspended() ? "paused" : "active")
                                .append(alsoPersonal ? "" : ", only in the work profile")
                                .append('\n');
                    }
                    try (OutputStream out = requireContext().getContentResolver().openOutputStream(uri)) {
                        if (out == null) throw new IllegalStateException("Cannot write the file");
                        out.write(text.toString().getBytes(StandardCharsets.UTF_8));
                        requireActivity().runOnUiThread(() -> toast(getString(R.string.tools_export_done)));
                    } catch (Exception e) {
                        DebugLog.e("Could not write the app list", e);
                        requireActivity().runOnUiThread(
                                () -> toast(getString(R.string.command_failed, e.toString())));
                    }
                }
            }, false);
        } catch (RemoteException | RuntimeException e) {
            toast(getString(R.string.work_profile_unreachable));
        }
    }

    // ---- help ----
    private void showNotificationHelp() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.tools_notifications)
                .setMessage(R.string.tools_notifications_text)
                .setPositiveButton(R.string.tools_notifications_battery,
                        (dialog, which) -> openWorkSettings("battery"))
                .setNeutralButton(R.string.tools_notifications_settings,
                        (dialog, which) -> openWorkSettings("settings"))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void shareLog() {
        try {
            File log = DebugLog.getFile();
            if (log == null || !log.exists()) {
                toast(getString(R.string.tools_share_log_empty));
                return;
            }
            // Share a copy from a place the file provider serves
            File dir = new File(requireContext().getCacheDir(), "share");
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            File copy = new File(dir, "shelter-debug.txt");
            try (InputStream in = new FileInputStream(log); OutputStream out = new FileOutputStream(copy)) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) > -1) out.write(buffer, 0, n);
            }
            Uri uri = FileProvider.getUriForFile(requireContext(), "net.typeblog.shelter.files", copy);
            Intent send = new Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, getString(R.string.tools_share_log)));
        } catch (Exception e) {
            DebugLog.e("Could not share the log", e);
            toast(getString(R.string.command_failed, e.toString()));
        }
    }
}
