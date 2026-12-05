package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.RemoteException;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.CheckBoxPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.services.BlockVpnService;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.ProfilePolicies;
import net.typeblog.shelter.util.Utility;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;

// The settings pages that act on the work profile. They are built in code instead of XML because
// most of their rows are the same thing: a switch bound to one ProfilePolicies key.
public class WorkSettingsFragments {
    public static abstract class Base extends PreferenceFragmentCompat {
        protected IShelterService mWork = null;
        protected Bundle mPolicies = new Bundle();

        protected abstract int getTitle();

        protected abstract void build(PreferenceScreen screen);

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            mWork = ((SettingsActivity) requireActivity()).getWorkService();
            Bundle result = call(ServiceCommands.GET_POLICIES, null, false);
            if (result != null && result.getBundle("policies") != null) {
                mPolicies = result.getBundle("policies");
            }
            PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(requireContext());
            setPreferenceScreen(screen);
            build(screen);
        }

        @Override
        public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
            super.onViewCreated(view, savedInstanceState);
            ViewCompat.setOnApplyWindowInsetsListener(
                    view.findViewById(androidx.preference.R.id.recycler_view), (v, windowInsets) -> {
                        Insets insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
                        v.setPaddingRelative(0, 0, 0, insets.bottom);
                        return WindowInsetsCompat.CONSUMED;
                    });
            // Shelter Plus: cards, switches, readable descriptions
            SettingsStyle.apply(this);
            // Opened from the settings search: point at the row
            SearchPage.highlight(this);
        }

        @Override
        public void onResume() {
            super.onResume();
            requireActivity().setTitle(getTitle());
            if (mExpectingReturn) {
                mExpectingReturn = false;
                MainActivity.endOperation();
            }
        }

        // Shelter drops its connection to the work profile when the user leaves it. A system
        // screen this page opens itself (a file picker, a permission switch) is not the user
        // leaving: say so before opening one, or whatever follows the return has nobody to talk to.
        private boolean mExpectingReturn = false;

        protected void expectReturn() {
            mExpectingReturn = true;
            MainActivity.beginOperation();
        }

        // Run a command in the work profile. Returns null when it could not even be delivered.
        protected Bundle call(String method, Bundle args, boolean reportErrors) {
            try {
                Bundle result = mWork.call(method, args);
                if (result != null && !result.getBoolean("ok", false) && reportErrors) {
                    toast(getString(R.string.command_failed, result.getString("error")));
                }
                return result;
            } catch (RemoteException | RuntimeException e) {
                DebugLog.e("Could not reach the work profile for " + method, e);
                if (reportErrors) toast(getString(R.string.work_profile_unreachable));
                return null;
            }
        }

        protected boolean succeeded(Bundle result) {
            return result != null && result.getBoolean("ok", false);
        }

        protected void toast(String message) {
            Context context = getContext();
            if (context != null) Toast.makeText(context, message, Toast.LENGTH_LONG).show();
        }

        protected PreferenceCategory addCategory(PreferenceScreen screen, int title) {
            PreferenceCategory category = new PreferenceCategory(requireContext());
            category.setTitle(title);
            category.setIconSpaceReserved(false);
            screen.addPreference(category);
            return category;
        }

        // A switch bound to one policy of the work profile
        protected CheckBoxPreference addPolicy(PreferenceGroup group, String key, int title, int summary) {
            CheckBoxPreference pref = new CheckBoxPreference(requireContext());
            pref.setKey("policy_" + key);
            pref.setPersistent(false);
            pref.setTitle(title);
            if (summary != 0) pref.setSummary(summary);
            pref.setIconSpaceReserved(false);
            pref.setChecked(mPolicies.getBoolean(key, ProfilePolicies.defaultValue(key)));
            pref.setOnPreferenceChangeListener((p, value) -> {
                Bundle args = new Bundle();
                args.putString("key", key);
                args.putBoolean("value", (boolean) value);
                Bundle result = call(ServiceCommands.SET_POLICY, args, true);
                if (succeeded(result)) {
                    mPolicies.putBoolean(key, (boolean) value);
                    return true;
                }
                return false;
            });
            group.addPreference(pref);
            return pref;
        }

        protected Preference addAction(PreferenceGroup group, int title, int summary, Runnable action) {
            Preference pref = new Preference(requireContext());
            pref.setPersistent(false);
            pref.setTitle(title);
            if (summary != 0) pref.setSummary(summary);
            pref.setIconSpaceReserved(false);
            pref.setOnPreferenceClickListener((p) -> {
                action.run();
                return true;
            });
            group.addPreference(pref);
            return pref;
        }

        protected void openWorkSettings(String target) {
            expectReturn();
            Utility.openWorkProfileSettings(requireContext(), target, null);
        }

        // A few features need a special access for the Shelter inside the work profile ("usage",
        // "all_files", "overlay", "write_settings", "notification_listener": the names
        // DummyActivity's settings screens know). With Shizuku Shelter takes it itself and
        // "granted" runs; otherwise the user is shown why and sent to the settings screen where
        // it is switched on.
        protected void requestWorkAccess(final String access, final int explanation, final Runnable granted) {
            boolean shizuku = net.typeblog.shelter.util.SettingsManager.getInstance().getShizukuCloneEnabled()
                    && net.typeblog.shelter.util.ShizukuHelper.isAvailable();
            if (!shizuku) {
                showAccessDialog(access, explanation);
                return;
            }
            net.typeblog.shelter.util.ShizukuHelper.requestPermission((allowed) -> {
                if (!isAdded()) return;
                if (!allowed) {
                    showAccessDialog(access, explanation);
                    return;
                }
                final int userId;
                try {
                    mWork.setShellAccessAllowed(true);
                    userId = mWork.getUserId();
                } catch (RemoteException | RuntimeException e) {
                    toast(getString(R.string.work_profile_unreachable));
                    return;
                }
                net.typeblog.shelter.util.ShizukuHelper.runInShell("grant " + access + " access",
                        (shell) -> shell.grantOwnAccess(access, userId), (success, output) -> {
                            if (!isAdded()) return;
                            if (success) {
                                toast(getString(R.string.access_granted));
                                if (granted != null) granted.run();
                            } else {
                                showAccessDialog(access, explanation);
                            }
                        });
            });
        }

        private void showAccessDialog(final String access, int explanation) {
            new AlertDialog.Builder(requireContext())
                    .setMessage(explanation)
                    .setPositiveButton(R.string.access_open_settings, (dialog, which) -> openWorkSettings(access))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        protected static String size(Context context, long bytes) {
            return android.text.format.Formatter.formatShortFileSize(context, bytes);
        }
    }

    // ------------------------------------------------------------------------------------------
    public static class SharingFragment extends Base {
        private void addSyncSwitch(PreferenceCategory category, final String arg, boolean checked,
                                   int title, int summary, final boolean needsAllFiles) {
            CheckBoxPreference pref = new CheckBoxPreference(requireContext());
            pref.setPersistent(false);
            pref.setTitle(title);
            pref.setSummary(summary);
            pref.setIconSpaceReserved(false);
            pref.setChecked(checked);
            pref.setOnPreferenceChangeListener((p, value) -> {
                Bundle args = new Bundle();
                args.putBoolean(arg, (boolean) value);
                if (!succeeded(call(ServiceCommands.SET_SYNC_OPTIONS, args, true))) return false;
                if ((boolean) value && needsAllFiles) {
                    // Android only lets an app delete other apps' pictures with this access
                    new AlertDialog.Builder(requireContext())
                            .setMessage(R.string.sync_delete_needs_access)
                            .setPositiveButton(R.string.sync_delete_open_settings,
                                    (dialog, which) -> openWorkSettings("all_files"))
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                }
                return true;
            });
            category.addPreference(pref);
        }

        // One switch for both profiles: this side is changed directly, the work side by command
        private void addEntrySwitch(PreferenceCategory category, final String pref, final String arg,
                                    boolean defaultValue, int title, int summary) {
            CheckBoxPreference entry = new CheckBoxPreference(requireContext());
            entry.setPersistent(false);
            entry.setTitle(title);
            entry.setSummary(summary);
            entry.setIconSpaceReserved(false);
            entry.setChecked(net.typeblog.shelter.util.LocalStorageManager.getInstance().getBoolean(pref, defaultValue));
            entry.setOnPreferenceChangeListener((p, value) -> {
                Bundle args = new Bundle();
                args.putBoolean(arg, (boolean) value);
                if (!succeeded(call(ServiceCommands.SET_TRANSFER_ENTRIES, args, true))) return false;
                net.typeblog.shelter.util.LocalStorageManager.getInstance().setBoolean(pref, (boolean) value);
                Utility.applyTransferEntries(requireContext());
                return true;
            });
            category.addPreference(entry);
        }

        @Override
        protected int getTitle() {
            return R.string.settings_page_sharing;
        }

        @Override
        protected void build(PreferenceScreen screen) {
            // ---- what the screenshot sync also carries ----
            Bundle sync = call(ServiceCommands.GET_SYNC_OPTIONS, null, false);
            if (succeeded(sync)) {
                PreferenceCategory syncCategory = addCategory(screen, R.string.category_sync);
                addSyncSwitch(syncCategory, "recordings", sync.getBoolean("recordings"),
                        R.string.sync_recordings, R.string.sync_recordings_desc, false);
                final String[] available = sync.getStringArray("available") == null
                        ? new String[0] : sync.getStringArray("available");
                final java.util.ArrayList<String> chosen = new java.util.ArrayList<>();
                if (sync.getStringArray("folders") != null) {
                    chosen.addAll(java.util.Arrays.asList(sync.getStringArray("folders")));
                }
                final Preference[] folders = new Preference[1];
                folders[0] = addAction(syncCategory, R.string.sync_folders, 0, () -> {
                    // Offer what exists now, plus anything chosen earlier that is empty at the moment
                    final java.util.ArrayList<String> items = new java.util.ArrayList<>(java.util.Arrays.asList(available));
                    for (String folder : chosen) if (!items.contains(folder)) items.add(folder);
                    if (items.isEmpty()) {
                        toast(getString(R.string.sync_folders_none));
                        return;
                    }
                    final boolean[] checked = new boolean[items.size()];
                    for (int i = 0; i < checked.length; i++) checked[i] = chosen.contains(items.get(i));
                    new AlertDialog.Builder(requireContext())
                            .setTitle(R.string.sync_folders)
                            .setMultiChoiceItems(items.toArray(new String[0]), checked,
                                    (dialog, which, isChecked) -> checked[which] = isChecked)
                            .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                                java.util.ArrayList<String> selection = new java.util.ArrayList<>();
                                for (int i = 0; i < checked.length; i++) if (checked[i]) selection.add(items.get(i));
                                Bundle args = new Bundle();
                                args.putStringArray("folders", selection.toArray(new String[0]));
                                if (succeeded(call(ServiceCommands.SET_SYNC_OPTIONS, args, true))) {
                                    chosen.clear();
                                    chosen.addAll(selection);
                                    folders[0].setSummary(chosen.isEmpty() ? getString(R.string.sync_folders_desc)
                                            : String.join(", ", chosen));
                                }
                            })
                            .setNegativeButton(android.R.string.cancel, null)
                            .show();
                });
                folders[0].setSummary(chosen.isEmpty() ? getString(R.string.sync_folders_desc)
                        : String.join(", ", chosen));
                addSyncSwitch(syncCategory, "delete", sync.getBoolean("delete"),
                        R.string.sync_delete, R.string.sync_delete_desc, !sync.getBoolean("allFiles"));

                // ---- the other direction ----
                PreferenceCategory toWork = addCategory(screen, R.string.category_sync_to_work);
                mToWorkPref = addAction(toWork, R.string.sync_to_work_folders, 0, this::chooseFoldersToWork);
                updateToWorkSummary();
                addAction(toWork, R.string.copy_folder, R.string.copy_folder_desc, () -> {
                    try {
                        expectReturn();
                        mPickFolder.launch(null);
                    } catch (RuntimeException e) {
                        toast(getString(R.string.settings_screen_unavailable));
                    }
                });
            }

            // ---- Shelter's own entries in share menus ----
            PreferenceCategory entries = addCategory(screen, R.string.category_transfer);
            addEntrySwitch(entries, Utility.PREF_SHARE_ENTRY, "share", true,
                    R.string.transfer_share_entry, R.string.transfer_share_entry_desc);
            addEntrySwitch(entries, Utility.PREF_LINK_ENTRY, "links", false,
                    R.string.transfer_link_entry, R.string.transfer_link_entry_desc);

            PreferenceCategory clipboard = addCategory(screen, R.string.category_clipboard);
            addPolicy(clipboard, ProfilePolicies.BLOCK_CLIPBOARD_OUT,
                    R.string.policy_block_clipboard_out, R.string.policy_block_clipboard_out_desc);

            PreferenceCategory share = addCategory(screen, R.string.category_share_menu);
            addPolicy(share, ProfilePolicies.SHARE_WORK_TO_PERSONAL,
                    R.string.policy_share_work_to_personal, R.string.policy_share_work_to_personal_desc);
            addPolicy(share, ProfilePolicies.SHARE_PERSONAL_TO_WORK,
                    R.string.policy_share_personal_to_work, R.string.policy_share_personal_to_work_desc);

            addPolicy(share, ProfilePolicies.PICK_WORK_FROM_PERSONAL,
                    R.string.policy_pick_work_from_personal, R.string.policy_pick_work_from_personal_desc);

            PreferenceCategory links = addCategory(screen, R.string.category_links);
            addPolicy(links, ProfilePolicies.LINKS_WORK_TO_PERSONAL_WEB,
                    R.string.policy_links_work_to_personal_web, R.string.policy_links_work_to_personal_web_desc);
            addPolicy(links, ProfilePolicies.LINKS_WORK_TO_PERSONAL_OTHER,
                    R.string.policy_links_work_to_personal_other, R.string.policy_links_other_desc);
            addPolicy(links, ProfilePolicies.LINKS_PERSONAL_TO_WORK_OTHER,
                    R.string.policy_links_personal_to_work_other, R.string.policy_links_other_desc);

            PreferenceCategory other = addCategory(screen, R.string.category_other_sharing);
            addPolicy(other, ProfilePolicies.BLOCK_CALLER_ID,
                    R.string.policy_block_caller_id, R.string.policy_block_caller_id_desc);
            addPolicy(other, ProfilePolicies.ALLOW_BLUETOOTH_SHARING,
                    R.string.policy_allow_bluetooth_sharing, R.string.policy_allow_bluetooth_sharing_desc);
            mListenersPref = addAction(other, R.string.listeners_title, 0, this::chooseListeners);
            updateListenersSummary();
        }

        // ---- personal folders that are copied into the work profile as new files appear ----
        private Preference mToWorkPref = null;
        private final ActivityResultLauncher<String[]> mMediaPermission = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(), (result) -> {
                    if (net.typeblog.shelter.util.PersonalFolderSync.hasPermission(requireContext())) {
                        chooseFoldersToWork();
                    } else {
                        toast(getString(R.string.sync_to_work_permission));
                    }
                });

        private void updateToWorkSummary() {
            String[] chosen = net.typeblog.shelter.util.PersonalFolderSync.folders();
            mToWorkPref.setSummary(chosen.length == 0 ? getString(R.string.sync_to_work_folders_desc)
                    : String.join(", ", chosen));
        }

        private void chooseFoldersToWork() {
            if (!net.typeblog.shelter.util.SettingsManager.getInstance().getScreenshotSyncEnabled()) {
                toast(getString(R.string.sync_to_work_needs_sync));
                return;
            }
            if (!net.typeblog.shelter.util.PersonalFolderSync.hasPermission(requireContext())) {
                expectReturn();
                mMediaPermission.launch(android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU
                        ? new String[]{android.Manifest.permission.READ_MEDIA_IMAGES,
                        android.Manifest.permission.READ_MEDIA_VIDEO}
                        : new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE});
                return;
            }
            final java.util.List<String> chosen = new java.util.ArrayList<>(
                    java.util.Arrays.asList(net.typeblog.shelter.util.PersonalFolderSync.folders()));
            final java.util.ArrayList<String> items = new java.util.ArrayList<>(java.util.Arrays.asList(
                    net.typeblog.shelter.util.PersonalFolderSync.availableFolders(requireContext())));
            for (String folder : chosen) if (!items.contains(folder)) items.add(folder);
            if (items.isEmpty()) {
                toast(getString(R.string.sync_to_work_none));
                return;
            }
            final boolean[] checked = new boolean[items.size()];
            for (int i = 0; i < checked.length; i++) checked[i] = chosen.contains(items.get(i));
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.sync_to_work_folders)
                    .setMultiChoiceItems(items.toArray(new String[0]), checked,
                            (dialog, which, isChecked) -> checked[which] = isChecked)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        java.util.ArrayList<String> selection = new java.util.ArrayList<>();
                        for (int i = 0; i < checked.length; i++) if (checked[i]) selection.add(items.get(i));
                        net.typeblog.shelter.util.PersonalFolderSync.setFolders(requireContext(),
                                selection.toArray(new String[0]));
                        // The line to the work profile, and the service that watches the folders
                        Bundle link = call(ServiceCommands.GET_SYNC_LINK, null, false);
                        if (link != null) {
                            net.typeblog.shelter.services.ScreenshotSinkService.setWorkLink(
                                    requireContext().getApplicationContext(), link.getBinder("link"));
                        }
                        net.typeblog.shelter.services.ScreenshotSinkService.startIfEnabled(requireContext());
                        updateToWorkSummary();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        // ---- copy one personal folder into the work profile, once ----
        private final ActivityResultLauncher<Uri> mPickFolder = registerForActivityResult(
                new ActivityResultContracts.OpenDocumentTree(), this::onFolderPicked);

        private void onFolderPicked(final Uri tree) {
            if (tree == null) return;
            // "primary:Android/media/com.example/Backups" -> the same place in the work profile
            String id = android.provider.DocumentsContract.getTreeDocumentId(tree);
            final String base;
            if (id != null && id.startsWith("primary:") && id.length() > "primary:".length()) {
                base = id.substring("primary:".length());
            } else {
                // Another storage (SD card, USB) or the top of the storage: keep it together
                String name = id == null ? "" : id.substring(id.indexOf(':') + 1);
                base = net.typeblog.shelter.util.FileStore.FALLBACK + (name.isEmpty() ? "Copied" : name);
            }
            Bundle sync = call(ServiceCommands.GET_SYNC_OPTIONS, null, false);
            boolean allFiles = sync != null && sync.getBoolean("allFiles");
            if (!allFiles) {
                // Only with this access can Shelter put files at the same place in the work
                // profile, which is the point for an app's backup folder
                new AlertDialog.Builder(requireContext())
                        .setMessage(getString(R.string.copy_folder_access, base))
                        .setPositiveButton(R.string.copy_folder_give_access, (dialog, which) ->
                                requestWorkAccess("all_files", R.string.access_all_files, () -> copyFolder(tree, base)))
                        .setNeutralButton(R.string.copy_folder_anyway, (dialog, which) -> copyFolder(tree, base))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return;
            }
            copyFolder(tree, base);
        }

        private void copyFolder(final Uri tree, final String base) {
            final android.app.ProgressDialog progress = new android.app.ProgressDialog(requireContext());
            progress.setMessage(getString(R.string.copy_folder_running));
            progress.setCancelable(false);
            final boolean[] cancelled = new boolean[]{false};
            progress.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, getString(android.R.string.cancel),
                    (dialog, which) -> cancelled[0] = true);
            progress.show();
            final Context context = requireContext().getApplicationContext();
            new Thread(() -> {
                final int[] counts = new int[2]; // copied, failed
                try {
                    copyTree(context, tree, android.provider.DocumentsContract.getTreeDocumentId(tree),
                            base.endsWith("/") ? base : base + "/", counts, cancelled, progress, 0);
                } catch (Exception e) {
                    DebugLog.e("Copy folder: stopped", e);
                }
                DebugLog.d("Copy folder: " + counts[0] + " copied, " + counts[1] + " failed, into " + base);
                android.app.Activity activity = getActivity();
                if (activity == null) return;
                activity.runOnUiThread(() -> {
                    try {
                        progress.dismiss();
                    } catch (RuntimeException e) {
                        // The window is gone already
                    }
                    if (!isAdded()) return;
                    new AlertDialog.Builder(requireContext())
                            .setMessage(getString(R.string.copy_folder_done, counts[0], counts[1], base))
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                });
            }, "CopyFolder").start();
        }

        // One folder of the picked tree, and the folders below it
        private void copyTree(final Context context, final Uri tree, String documentId, String path,
                              final int[] counts, boolean[] cancelled, final android.app.ProgressDialog progress,
                              int depth) {
            if (depth > 24) return;
            Uri children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId);
            java.util.ArrayList<String[]> entries = new java.util.ArrayList<>(); // id, name, mime
            try (android.database.Cursor cursor = context.getContentResolver().query(children, new String[]{
                    android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
                while (cursor != null && cursor.moveToNext()) {
                    entries.add(new String[]{cursor.getString(0), cursor.getString(1), cursor.getString(2)});
                }
            } catch (RuntimeException e) {
                DebugLog.e("Copy folder: could not list " + path, e);
                return;
            }
            for (String[] entry : entries) {
                if (cancelled[0]) return;
                if (android.provider.DocumentsContract.Document.MIME_TYPE_DIR.equals(entry[2])) {
                    copyTree(context, tree, entry[0], path + entry[1] + "/", counts, cancelled, progress, depth + 1);
                    continue;
                }
                final Uri document = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, entry[0]);
                net.typeblog.shelter.util.IUriOpener.Stub opener = new net.typeblog.shelter.util.IUriOpener.Stub() {
                    @Override
                    public android.os.ParcelFileDescriptor openFile(String mode) {
                        try {
                            return context.getContentResolver().openFileDescriptor(document, "r");
                        } catch (Exception e) {
                            return null;
                        }
                    }
                };
                Bundle args = new Bundle();
                args.putBinder("opener", opener);
                args.putString("name", entry[1]);
                args.putString("mime", entry[2]);
                args.putString("path", path);
                boolean stored = false;
                try {
                    Bundle result = mWork.call(ServiceCommands.STORE_FILE, args);
                    stored = result != null && result.getBoolean("ok");
                } catch (RemoteException | RuntimeException e) {
                    DebugLog.e("Copy folder: the work profile did not answer for " + entry[1], e);
                }
                counts[stored ? 0 : 1]++;
                final int done = counts[0] + counts[1];
                android.app.Activity activity = getActivity();
                if (activity != null && done % 5 == 0) {
                    activity.runOnUiThread(() -> progress.setMessage(
                            getString(R.string.copy_folder_running) + " " + done));
                }
            }
        }

        // ---- which personal apps may read the notifications of work apps ----
        private Preference mListenersPref = null;

        private void updateListenersSummary() {
            Bundle state = call(ServiceCommands.GET_LISTENERS, null, false);
            if (!succeeded(state)) return;
            String[] packages = state.getStringArray("packages");
            int count = packages == null ? 0 : packages.length;
            if (!state.getBoolean("restricted")) {
                mListenersPref.setSummary(R.string.listeners_all);
            } else if (count == 0) {
                mListenersPref.setSummary(R.string.listeners_none);
            } else {
                mListenersPref.setSummary(getResources().getQuantityString(R.plurals.listeners_some, count, count));
            }
        }

        private void setListeners(boolean restricted, String[] packages) {
            Bundle args = new Bundle();
            args.putBoolean("restricted", restricted);
            args.putStringArray("packages", packages);
            if (succeeded(call(ServiceCommands.SET_LISTENERS, args, true))) {
                mPolicies.putBoolean(ProfilePolicies.BLOCK_NOTIFICATION_LISTENERS, restricted);
                updateListenersSummary();
            }
        }

        private void chooseListeners() {
            Bundle state = call(ServiceCommands.GET_LISTENERS, null, true);
            if (!succeeded(state)) return;
            final java.util.List<String> allowed = new java.util.ArrayList<>();
            if (state.getStringArray("packages") != null) {
                allowed.addAll(java.util.Arrays.asList(state.getStringArray("packages")));
            }
            int selected = !state.getBoolean("restricted") ? 0 : (allowed.isEmpty() ? 1 : 2);
            String[] choices = new String[]{getString(R.string.listeners_all),
                    getString(R.string.listeners_none), getString(R.string.listeners_choose)};
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.listeners_title)
                    .setSingleChoiceItems(choices, selected, (dialog, which) -> {
                        dialog.dismiss();
                        if (which == 0) {
                            setListeners(false, allowed.toArray(new String[0]));
                        } else if (which == 1) {
                            setListeners(true, new String[0]);
                        } else {
                            chooseListenerApps(allowed);
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        // The personal apps that can read notifications at all (watch apps, launchers and so on)
        private void chooseListenerApps(java.util.List<String> allowed) {
            android.content.pm.PackageManager pm = requireContext().getPackageManager();
            final java.util.ArrayList<String> packages = new java.util.ArrayList<>();
            final java.util.ArrayList<String> labels = new java.util.ArrayList<>();
            try {
                for (android.content.pm.ResolveInfo info : pm.queryIntentServices(
                        new Intent("android.service.notification.NotificationListenerService"), 0)) {
                    String pkg = info.serviceInfo.packageName;
                    if (packages.contains(pkg)) continue;
                    // System apps are allowed by Android whatever the list says
                    if ((info.serviceInfo.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                    packages.add(pkg);
                    labels.add(info.serviceInfo.applicationInfo.loadLabel(pm).toString());
                }
            } catch (RuntimeException e) {
                DebugLog.e("Could not list the notification readers", e);
            }
            if (packages.isEmpty()) {
                new AlertDialog.Builder(requireContext())
                        .setMessage(R.string.listeners_no_apps)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                return;
            }
            final boolean[] checked = new boolean[packages.size()];
            for (int i = 0; i < checked.length; i++) checked[i] = allowed.contains(packages.get(i));
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.listeners_choose)
                    .setMultiChoiceItems(labels.toArray(new String[0]), checked,
                            (dialog, which, isChecked) -> checked[which] = isChecked)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        java.util.ArrayList<String> selection = new java.util.ArrayList<>();
                        for (int i = 0; i < checked.length; i++) if (checked[i]) selection.add(packages.get(i));
                        setListeners(true, selection.toArray(new String[0]));
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }
    }

    // ------------------------------------------------------------------------------------------
    public static class PrivacyFragment extends Base {
        @Override
        protected int getTitle() {
            return R.string.settings_page_privacy;
        }

        @Override
        protected void build(PreferenceScreen screen) {
            PreferenceCategory apps = addCategory(screen, R.string.category_work_apps_may);
            addPolicy(apps, ProfilePolicies.BLOCK_SCREENSHOTS,
                    R.string.policy_block_screenshots, R.string.policy_block_screenshots_desc);
            addPolicy(apps, ProfilePolicies.BLOCK_CAMERA,
                    R.string.policy_block_camera, R.string.policy_block_camera_desc);
            addPolicy(apps, ProfilePolicies.BLOCK_LOCATION,
                    R.string.policy_block_location, R.string.policy_block_location_desc);
            addPolicy(apps, ProfilePolicies.BLOCK_PRINTING,
                    R.string.policy_block_printing, 0);
            addPolicy(apps, ProfilePolicies.HIDE_LOCKSCREEN_NOTIFICATIONS,
                    R.string.policy_hide_lockscreen_notifications, R.string.policy_hide_lockscreen_notifications_desc);

            PreferenceCategory lockdown = addCategory(screen, R.string.category_lockdown);
            addPolicy(lockdown, ProfilePolicies.BLOCK_ADD_ACCOUNTS,
                    R.string.policy_block_add_accounts, R.string.policy_block_add_accounts_desc);
            addPolicy(lockdown, ProfilePolicies.BLOCK_INSTALL_APPS,
                    R.string.policy_block_install_apps, R.string.policy_block_install_apps_desc);
            addPolicy(lockdown, ProfilePolicies.BLOCK_UNINSTALL_APPS,
                    R.string.policy_block_uninstall_apps, R.string.policy_block_uninstall_apps_desc);
            addPolicy(lockdown, ProfilePolicies.BLOCK_UNKNOWN_SOURCES,
                    R.string.policy_block_unknown_sources, R.string.policy_block_unknown_sources_desc);

            // What happens when an app asks for a permission, for every app of the profile
            final int[] policyValues = new int[]{
                    android.app.admin.DevicePolicyManager.PERMISSION_POLICY_PROMPT,
                    android.app.admin.DevicePolicyManager.PERMISSION_POLICY_AUTO_DENY,
                    android.app.admin.DevicePolicyManager.PERMISSION_POLICY_AUTO_GRANT,
            };
            final int[] policyLabels = new int[]{
                    R.string.permission_policy_prompt, R.string.permission_policy_deny,
                    R.string.permission_policy_grant,
            };
            Bundle status = call(ServiceCommands.GET_STATUS, null, false);
            final int[] currentPolicy = new int[]{status == null
                    ? policyValues[0] : status.getInt("permissionPolicy", policyValues[0])};
            final Preference[] permissionPolicy = new Preference[1];
            permissionPolicy[0] = addAction(apps, R.string.permission_policy, 0, () -> {
                String[] choices = new String[policyLabels.length];
                int selected = 0;
                for (int i = 0; i < policyLabels.length; i++) {
                    choices[i] = getString(policyLabels[i]);
                    if (policyValues[i] == currentPolicy[0]) selected = i;
                }
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.permission_policy)
                        .setSingleChoiceItems(choices, selected, (dialog, which) -> {
                            dialog.dismiss();
                            Bundle args = new Bundle();
                            args.putInt("policy", policyValues[which]);
                            if (succeeded(call(ServiceCommands.SET_PERMISSION_POLICY, args, true))) {
                                currentPolicy[0] = policyValues[which];
                                permissionPolicy[0].setSummary(policyLabels[which]);
                            }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            });
            for (int i = 0; i < policyValues.length; i++) {
                if (policyValues[i] == currentPolicy[0]) permissionPolicy[0].setSummary(policyLabels[i]);
            }

            PreferenceCategory backup = addCategory(screen, R.string.category_backup);
            addPolicy(backup, ProfilePolicies.BACKUP_SERVICE,
                    R.string.policy_backup_service, R.string.policy_backup_service_desc);
        }
    }

    // ------------------------------------------------------------------------------------------
    public static class SecurityFragment extends Base {
        private static final int[] WIPE_CHOICES = new int[]{0, 5, 10, 15, 30};
        private Preference mWipePref = null;
        private int mMaxFailed = 0;

        @Override
        protected int getTitle() {
            return R.string.settings_page_security;
        }

        @Override
        protected void build(PreferenceScreen screen) {
            Bundle status = call(ServiceCommands.GET_STATUS, null, false);
            if (status != null) mMaxFailed = status.getInt("maxFailedForWipe", 0);

            PreferenceCategory lock = addCategory(screen, R.string.category_work_lock);
            addAction(lock, R.string.security_set_work_lock, R.string.security_set_work_lock_desc,
                    () -> openWorkSettings("lock"));
            addAction(lock, R.string.security_lock_now, R.string.security_lock_now_desc, () -> {
                if (succeeded(call(ServiceCommands.LOCK_NOW, null, true))) {
                    toast(getString(R.string.security_locked));
                }
            });
            mWipePref = addAction(lock, R.string.security_wipe_after_failures, 0, this::chooseWipeThreshold);
            updateWipeSummary();

            PreferenceCategory profile = addCategory(screen, R.string.category_profile);
            addAction(profile, R.string.security_rename_profile, R.string.security_rename_profile_desc,
                    this::renameProfile);
            addAction(profile, R.string.rescue, R.string.rescue_desc, this::rescueFiles);
            addAction(profile, R.string.security_delete_profile, R.string.security_delete_profile_desc,
                    this::deleteProfile);

            // ---- Shelter itself (main profile) ----
            PreferenceCategory self = addCategory(screen, R.string.category_shelter_itself);
            addLockSwitch(self, net.typeblog.shelter.util.AppLock.PREF_LOCK_SHELTER,
                    R.string.app_lock_shelter, R.string.app_lock_shelter_desc);
            addLockSwitch(self, net.typeblog.shelter.util.AppLock.PREF_LOCK_LAUNCH,
                    R.string.app_lock_launch, R.string.app_lock_launch_desc);

            CheckBoxPreference disguise = new CheckBoxPreference(requireContext());
            disguise.setPersistent(false);
            disguise.setTitle(R.string.disguise);
            disguise.setSummary(R.string.disguise_desc);
            disguise.setIconSpaceReserved(false);
            disguise.setChecked(Utility.isDisguised(requireContext()));
            disguise.setOnPreferenceChangeListener((p, value) -> {
                try {
                    Utility.setDisguised(requireContext(), (boolean) value);
                    toast(getString(R.string.disguise_changed));
                    return true;
                } catch (RuntimeException e) {
                    DebugLog.e("Could not change the launcher entry", e);
                    return false;
                }
            });
            self.addPreference(disguise);

            mGuardPref = new CheckBoxPreference(requireContext());
            mGuardPref.setPersistent(false);
            mGuardPref.setTitle(R.string.uninstall_guard);
            mGuardPref.setSummary(R.string.uninstall_guard_desc);
            mGuardPref.setIconSpaceReserved(false);
            mGuardPref.setChecked(isGuardActive());
            mGuardPref.setOnPreferenceChangeListener((p, value) -> {
                android.content.ComponentName guard = guardComponent();
                if ((boolean) value) {
                    // Android asks the user itself; the switch follows what they decide (onResume)
                    Intent intent = new Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
                    intent.putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, guard);
                    intent.putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            getString(R.string.uninstall_guard_explanation));
                    try {
                        expectReturn();
                        startActivity(intent);
                    } catch (RuntimeException e) {
                        toast(getString(R.string.settings_screen_unavailable));
                    }
                    return false;
                } else {
                    requireContext().getSystemService(android.app.admin.DevicePolicyManager.class)
                            .removeActiveAdmin(guard);
                    return true;
                }
            });
            self.addPreference(mGuardPref);
        }

        private CheckBoxPreference mGuardPref = null;

        private android.content.ComponentName guardComponent() {
            return new android.content.ComponentName(requireContext(),
                    net.typeblog.shelter.receivers.UninstallGuardReceiver.class);
        }

        private boolean isGuardActive() {
            return requireContext().getSystemService(android.app.admin.DevicePolicyManager.class)
                    .isAdminActive(guardComponent());
        }

        @Override
        public void onResume() {
            super.onResume();
            if (mGuardPref != null) mGuardPref.setChecked(isGuardActive());
        }

        // A switch that is only changed after the phone's own check has passed, so that someone
        // holding the unlocked phone cannot simply switch the lock off
        private void addLockSwitch(PreferenceCategory category, final String pref, int title, int summary) {
            final CheckBoxPreference lock = new CheckBoxPreference(requireContext());
            lock.setPersistent(false);
            lock.setTitle(title);
            lock.setSummary(summary);
            lock.setIconSpaceReserved(false);
            lock.setChecked(net.typeblog.shelter.util.LocalStorageManager.getInstance().getBoolean(pref, false));
            lock.setOnPreferenceChangeListener((p, value) -> {
                final boolean enabled = (boolean) value;
                if (!net.typeblog.shelter.util.AppLock.isAvailable(requireContext())) {
                    if (!enabled) {
                        // The phone has no screen lock (any more), so there is nothing to check
                        // against; the lock is not in effect and can simply be switched off
                        net.typeblog.shelter.util.LocalStorageManager.getInstance().setBoolean(pref, false);
                        return true;
                    }
                    toast(getString(R.string.app_lock_unavailable));
                    return false;
                }
                net.typeblog.shelter.util.AppLock.authenticate(requireActivity(),
                        getString(R.string.app_lock_title), () -> {
                            net.typeblog.shelter.util.LocalStorageManager.getInstance().setBoolean(pref, enabled);
                            lock.setChecked(enabled);
                        }, () -> {
                        });
                return false;
            });
            category.addPreference(lock);
        }

        private void updateWipeSummary() {
            mWipePref.setSummary(mMaxFailed == 0
                    ? getString(R.string.security_wipe_never)
                    : getString(R.string.security_wipe_after_n, mMaxFailed));
        }

        private void chooseWipeThreshold() {
            String[] labels = new String[WIPE_CHOICES.length];
            int checked = 0;
            for (int i = 0; i < WIPE_CHOICES.length; i++) {
                labels[i] = WIPE_CHOICES[i] == 0 ? getString(R.string.security_wipe_never)
                        : getString(R.string.security_wipe_after_n, WIPE_CHOICES[i]);
                if (WIPE_CHOICES[i] == mMaxFailed) checked = i;
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.security_wipe_after_failures)
                    .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                        Bundle args = new Bundle();
                        args.putInt("count", WIPE_CHOICES[which]);
                        if (succeeded(call(ServiceCommands.SET_MAX_FAILED_FOR_WIPE, args, true))) {
                            mMaxFailed = WIPE_CHOICES[which];
                            updateWipeSummary();
                        }
                        dialog.dismiss();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void renameProfile() {
            final EditText input = new EditText(requireContext());
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            input.setHint(R.string.security_rename_profile_hint);
            int padding = (int) (20 * getResources().getDisplayMetrics().density);
            android.widget.FrameLayout frame = new android.widget.FrameLayout(requireContext());
            frame.setPadding(padding, padding / 2, padding, 0);
            frame.addView(input);
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.security_rename_profile)
                    .setView(frame)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        Bundle args = new Bundle();
                        args.putString("name", input.getText().toString());
                        if (succeeded(call(ServiceCommands.SET_PROFILE_NAME, args, true))) {
                            toast(getString(R.string.security_renamed));
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        // ---- copy everything in the work profile's storage to the personal storage ----
        public static final String RESCUE_FOLDER = "Download/Shelter rescue/";

        private void rescueFiles() {
            Bundle sync = call(ServiceCommands.GET_SYNC_OPTIONS, null, true);
            if (!succeeded(sync)) return;
            if (sync.getBoolean("allFiles")) {
                startRescue();
                return;
            }
            new AlertDialog.Builder(requireContext())
                    .setMessage(R.string.rescue_access)
                    .setPositiveButton(R.string.copy_folder_give_access, (dialog, which) ->
                            requestWorkAccess("all_files", R.string.access_all_files, this::startRescue))
                    .setNeutralButton(R.string.rescue_media_only, (dialog, which) -> startRescue())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void startRescue() {
            final android.app.ProgressDialog progress = new android.app.ProgressDialog(requireContext());
            progress.setMessage(getString(R.string.rescue_running));
            progress.setCancelable(false);
            progress.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL);
            progress.setIndeterminate(true);
            progress.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, getString(android.R.string.cancel),
                    (dialog, which) -> call(ServiceCommands.RESCUE_CANCEL, null, false));
            final Context context = requireContext().getApplicationContext();
            final android.app.Activity activity = requireActivity();
            net.typeblog.shelter.services.IFileReceiver.Stub receiver = new net.typeblog.shelter.services.IFileReceiver.Stub() {
                @Override
                public boolean store(net.typeblog.shelter.util.IUriOpener opener, String name, String mime,
                                     String relativePath) {
                    try {
                        return net.typeblog.shelter.util.FileStore.store(context, opener, name, mime,
                                RESCUE_FOLDER + (relativePath == null ? "" : relativePath), false, true);
                    } catch (Exception e) {
                        DebugLog.e("Rescue: could not store " + name, e);
                        return false;
                    }
                }

                @Override
                public void progress(final int done, final int total) {
                    activity.runOnUiThread(() -> {
                        progress.setIndeterminate(false);
                        progress.setMax(total);
                        progress.setProgress(done);
                    });
                }

                @Override
                public void finished(final int copied, final int failed, final boolean mediaOnly) {
                    activity.runOnUiThread(() -> {
                        try {
                            progress.dismiss();
                        } catch (RuntimeException e) {
                            // The window is gone already
                        }
                        if (!isAdded()) return;
                        new AlertDialog.Builder(requireContext())
                                .setTitle(R.string.rescue)
                                .setMessage(getString(R.string.rescue_done, copied, failed, RESCUE_FOLDER)
                                        + (mediaOnly ? "\n\n" + getString(R.string.rescue_done_media_only) : ""))
                                .setPositiveButton(android.R.string.ok, null)
                                .show();
                    });
                }
            };
            Bundle args = new Bundle();
            args.putBinder("receiver", receiver);
            if (succeeded(call(ServiceCommands.RESCUE_FILES, args, true))) progress.show();
        }

        private void deleteProfile() {
            // Two deliberate steps: this cannot be undone
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.security_delete_profile)
                    .setMessage(R.string.security_delete_profile_warning)
                    .setPositiveButton(R.string.security_delete_profile_continue, (dialog, which) ->
                            new AlertDialog.Builder(requireContext())
                                    .setMessage(R.string.security_delete_profile_confirm)
                                    .setPositiveButton(R.string.security_delete_profile_yes, (d2, w2) -> {
                                        Bundle result = call(ServiceCommands.WIPE_PROFILE, null, false);
                                        // The call usually cannot return: the process on the other
                                        // side is removed together with the profile
                                        if (result != null && !result.getBoolean("ok", false)) {
                                            toast(getString(R.string.command_failed, result.getString("error")));
                                            return;
                                        }
                                        toast(getString(R.string.security_profile_deleted));
                                        net.typeblog.shelter.util.LocalStorageManager.getInstance()
                                                .setBoolean(net.typeblog.shelter.util.LocalStorageManager.PREF_HAS_SETUP, false);
                                        requireActivity().finishAffinity();
                                    })
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .show())
                    .setNeutralButton(R.string.rescue_first, (dialog, which) -> rescueFiles())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }
    }

    // ------------------------------------------------------------------------------------------
    public static class NetworkFragment extends Base {
        private Preference mVpnPref = null;
        private Preference mCertPref = null;

        private final ActivityResultLauncher<String[]> mPickCert =
                registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onCertPicked);

        @Override
        protected int getTitle() {
            return R.string.settings_page_network;
        }

        @Override
        protected void build(PreferenceScreen screen) {
            PreferenceCategory vpn = addCategory(screen, R.string.category_vpn);
            mVpnPref = addAction(vpn, R.string.network_always_on_vpn, 0, this::chooseVpn);
            addAction(vpn, R.string.vpn_helper, R.string.vpn_helper_desc, this::vpnHelper);
            addAction(vpn, R.string.network_vpn_settings, R.string.network_vpn_settings_desc,
                    () -> openWorkSettings("vpn"));
            updateVpnSummary();

            // ---- internet for work apps ----
            PreferenceCategory internet = addCategory(screen, R.string.category_internet);
            Bundle block = call(ServiceCommands.GET_NET_BLOCK, null, false);
            mBlockMode = block == null ? 0 : block.getInt("mode");
            if (block != null && block.getStringArray("packages") != null) {
                mBlocked.addAll(java.util.Arrays.asList(block.getStringArray("packages")));
            }

            Preference status = new Preference(requireContext());
            status.setPersistent(false);
            status.setIconSpaceReserved(false);
            status.setSelectable(false);
            boolean personalVpn = false;
            try {
                android.net.ConnectivityManager cm =
                        requireContext().getSystemService(android.net.ConnectivityManager.class);
                android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
                personalVpn = caps != null && caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN);
            } catch (RuntimeException e) {
                DebugLog.e("Could not tell whether a VPN is active", e);
            }
            // Shelter's own filter or block may hold the work profile's VPN slot: say so, it is not
            // a VPN that carries the work apps' traffic anywhere
            String ownVpn = block == null ? "" : block.getString("shelterVpn", "");
            boolean workVpn = block != null && block.getBoolean("vpnActive") && ownVpn.isEmpty();
            int workState = BlockVpnService.UP_FILTER.equals(ownVpn) ? R.string.net_vpn_shelter_filter
                    : BlockVpnService.UP_BLOCK.equals(ownVpn) ? R.string.net_vpn_shelter_block
                    : workVpn ? R.string.net_vpn_on : R.string.net_vpn_off;
            status.setTitle(R.string.net_vpn_status);
            status.setSummary(getString(R.string.net_vpn_status_desc,
                    getString(personalVpn ? R.string.net_vpn_on : R.string.net_vpn_off),
                    getString(workState))
                    + (personalVpn && !workVpn ? "\n" + getString(R.string.net_vpn_warning) : ""));
            internet.addPreference(status);

            mBlockAllPref = new CheckBoxPreference(requireContext());
            mBlockAllPref.setPersistent(false);
            mBlockAllPref.setTitle(R.string.net_block_all);
            mBlockAllPref.setSummary(R.string.net_block_all_desc);
            mBlockAllPref.setIconSpaceReserved(false);
            mBlockAllPref.setChecked(mBlockMode == 2);
            mBlockAllPref.setOnPreferenceChangeListener((p, value) -> {
                int mode = (boolean) value ? 2 : (mBlocked.isEmpty() ? 0 : 1);
                if (!setBlock(mode, null)) return false;
                updateVpnSummary();
                updateBlockSummary();
                return true;
            });
            internet.addPreference(mBlockAllPref);

            mBlockListPref = addAction(internet, R.string.net_block_apps, 0, this::chooseBlockedApps);
            updateBlockSummary();

            addAction(internet, R.string.net_data_usage, R.string.net_data_usage_desc, this::showDataUsage);

            // Shelter Plus: filter, log, schedule, VPN check
            NetworkPlus.build(this, screen);

            PreferenceCategory certs = addCategory(screen, R.string.category_certificates);
            addAction(certs, R.string.network_install_ca, R.string.network_install_ca_desc,
                    () -> {
                        expectReturn();
                        mPickCert.launch(new String[]{"*/*"});
                    });
            mCertPref = addAction(certs, R.string.network_installed_ca, 0, this::showCerts);
            updateCertSummary();
        }

        private int mBlockMode = 0;
        private final java.util.ArrayList<String> mBlocked = new java.util.ArrayList<>();
        private CheckBoxPreference mBlockAllPref = null;
        private Preference mBlockListPref = null;

        private boolean setBlock(int mode, String[] packages) {
            Bundle args = new Bundle();
            args.putInt("mode", mode);
            if (packages != null) args.putStringArray("packages", packages);
            if (!succeeded(call(ServiceCommands.SET_NET_BLOCK, args, true))) return false;
            mBlockMode = mode;
            if (packages != null) {
                mBlocked.clear();
                mBlocked.addAll(java.util.Arrays.asList(packages));
            }
            return true;
        }

        private void updateBlockSummary() {
            if (mBlockListPref == null) return;
            // The list only counts while it is what is in effect
            mBlockListPref.setSummary(mBlockMode != 1 || mBlocked.isEmpty() ? getString(R.string.net_block_apps_desc)
                    : getResources().getQuantityString(R.plurals.net_block_apps_count, mBlocked.size(), mBlocked.size()));
        }

        // The apps of the work profile, to tick the ones that should have no internet
        private void chooseBlockedApps() {
            try {
                mWork.getApps(new net.typeblog.shelter.services.IGetAppsCallback.Stub() {
                    @Override
                    public void callback(java.util.List<net.typeblog.shelter.util.ApplicationInfoWrapper> apps) {
                        requireActivity().runOnUiThread(() -> showBlockedAppsDialog(apps));
                    }
                }, false);
            } catch (RemoteException | RuntimeException e) {
                toast(getString(R.string.work_profile_unreachable));
            }
        }

        private void showBlockedAppsDialog(java.util.List<net.typeblog.shelter.util.ApplicationInfoWrapper> apps) {
            if (!isAdded()) return;
            final java.util.ArrayList<String> packages = new java.util.ArrayList<>();
            final java.util.ArrayList<String> labels = new java.util.ArrayList<>();
            for (net.typeblog.shelter.util.ApplicationInfoWrapper app : apps) {
                if (!app.isInstalled() && !app.isHidden()) continue;
                packages.add(app.getPackageName());
                labels.add(app.getLabel());
            }
            final boolean[] checked = new boolean[packages.size()];
            for (int i = 0; i < checked.length; i++) checked[i] = mBlocked.contains(packages.get(i));
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.net_block_apps)
                    .setMultiChoiceItems(labels.toArray(new String[0]), checked,
                            (dialog, which, isChecked) -> checked[which] = isChecked)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                        java.util.ArrayList<String> selection = new java.util.ArrayList<>();
                        for (int i = 0; i < checked.length; i++) if (checked[i]) selection.add(packages.get(i));
                        // The whole-profile switch, if on, stays in charge
                        int mode = mBlockMode == 2 ? 2 : (selection.isEmpty() ? 0 : 1);
                        if (setBlock(mode, selection.toArray(new String[0]))) {
                            updateBlockSummary();
                            updateVpnSummary();
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void showDataUsage() {
            Bundle args = new Bundle();
            args.putInt("days", 30);
            Bundle result = call(ServiceCommands.GET_DATA_USAGE, args, true);
            if (!succeeded(result)) return;
            java.util.ArrayList<String> labels = result.getStringArrayList("labels");
            long[] wifi = result.getLongArray("wifi");
            long[] mobile = result.getLongArray("mobile");
            StringBuilder text = new StringBuilder();
            if (labels == null || wifi == null || mobile == null || labels.isEmpty()) {
                text.append(getString(R.string.net_data_usage_none));
            } else {
                for (int i = 0; i < labels.size() && i < wifi.length; i++) {
                    text.append(labels.get(i)).append("\n    ")
                            .append(getString(R.string.net_data_usage_line,
                                    android.text.format.Formatter.formatShortFileSize(requireContext(), wifi[i]),
                                    android.text.format.Formatter.formatShortFileSize(requireContext(), mobile[i])))
                            .append("\n");
                }
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.net_data_usage)
                    .setMessage(text.toString().trim())
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }

        // ---- "Set up my VPN in the work profile": bring the VPN app of the personal side over ----
        private void vpnHelper() {
            final android.content.pm.PackageManager pm = requireContext().getPackageManager();
            Bundle work = call(ServiceCommands.LIST_VPN_APPS, null, true);
            if (!succeeded(work)) return;
            final ArrayList<String> inWork = work.getStringArrayList("packages") == null
                    ? new ArrayList<>() : work.getStringArrayList("packages");

            final ArrayList<android.content.pm.ApplicationInfo> apps = new ArrayList<>();
            final ArrayList<String> labels = new ArrayList<>();
            try {
                for (android.content.pm.ResolveInfo info : pm.queryIntentServices(new Intent("android.net.VpnService"), 0)) {
                    android.content.pm.ApplicationInfo app = info.serviceInfo.applicationInfo;
                    if (app.packageName.equals(requireContext().getPackageName())) continue;
                    boolean known = false;
                    for (android.content.pm.ApplicationInfo other : apps) known |= other.packageName.equals(app.packageName);
                    if (known) continue;
                    apps.add(app);
                    labels.add(app.loadLabel(pm) + (inWork.contains(app.packageName)
                            ? " " + getString(R.string.vpn_helper_already) : ""));
                }
            } catch (RuntimeException e) {
                DebugLog.e("Could not list the VPN apps", e);
            }
            if (apps.isEmpty()) {
                new AlertDialog.Builder(requireContext())
                        .setMessage(R.string.vpn_helper_none)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                return;
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.vpn_helper_pick)
                    .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                        android.content.pm.ApplicationInfo app = apps.get(which);
                        String label = app.loadLabel(pm).toString();
                        if (inWork.contains(app.packageName)) {
                            vpnHelperFinish(app.packageName, label);
                        } else {
                            vpnHelperClone(app, label);
                        }
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void vpnHelperClone(final android.content.pm.ApplicationInfo app, final String label) {
            boolean shizuku = net.typeblog.shelter.util.SettingsManager.getInstance().getShizukuCloneEnabled()
                    && net.typeblog.shelter.util.ShizukuHelper.isAvailable()
                    && (app.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0;
            if (shizuku) {
                net.typeblog.shelter.util.ShizukuHelper.requestPermission((allowed) -> {
                    if (!isAdded()) return;
                    if (!allowed) {
                        vpnHelperCloneWithInstaller(app, label);
                        return;
                    }
                    final int userId;
                    try {
                        mWork.setShellAccessAllowed(true);
                        userId = mWork.getUserId();
                    } catch (RemoteException | RuntimeException e) {
                        toast(getString(R.string.work_profile_unreachable));
                        return;
                    }
                    toast(getString(R.string.shizuku_cloning, label));
                    net.typeblog.shelter.util.ShizukuHelper.installExisting(app.packageName, userId, (success, output) -> {
                        if (!isAdded()) return;
                        if (success) {
                            vpnHelperFinish(app.packageName, label);
                        } else {
                            vpnHelperCloneWithInstaller(app, label);
                        }
                    });
                });
            } else {
                vpnHelperCloneWithInstaller(app, label);
            }
        }

        // The ordinary way of cloning: Android's installer asks for confirmation
        private void vpnHelperCloneWithInstaller(final android.content.pm.ApplicationInfo app, final String label) {
            try {
                net.typeblog.shelter.util.ApplicationInfoWrapper wrapper =
                        new net.typeblog.shelter.util.ApplicationInfoWrapper(app)
                                .loadLabel(requireContext().getPackageManager(), app);
                MainActivity.beginOperation();
                mWork.installApp(wrapper, new net.typeblog.shelter.services.IAppInstallCallback.Stub() {
                    @Override
                    public void callback(int result) {
                        MainActivity.endOperation();
                        android.app.Activity activity = getActivity();
                        if (activity == null) return;
                        activity.runOnUiThread(() -> {
                            if (!isAdded()) return;
                            if (result == android.app.Activity.RESULT_OK) {
                                vpnHelperFinish(app.packageName, label);
                            } else {
                                toast(getString(R.string.vpn_helper_clone_failed, label));
                            }
                        });
                    }
                });
            } catch (RemoteException | RuntimeException e) {
                MainActivity.endOperation();
                DebugLog.e("Could not clone " + app.packageName, e);
                toast(getString(R.string.vpn_helper_clone_failed, label));
            }
        }

        // The app is in the work profile: what is left is signing in there and keeping it on
        private void vpnHelperFinish(final String pkg, String label) {
            new AlertDialog.Builder(requireContext())
                    .setTitle(label)
                    .setMessage(getString(R.string.vpn_helper_next, label))
                    .setPositiveButton(R.string.vpn_helper_open, (dialog, which) -> {
                        Intent launch = new Intent(DummyActivity.PUBLIC_UNFREEZE_AND_LAUNCH);
                        launch.setComponent(new android.content.ComponentName(requireContext(), DummyActivity.class));
                        launch.putExtra("packageName", pkg);
                        try {
                            startActivity(launch);
                        } catch (RuntimeException e) {
                            toast(getString(R.string.work_profile_unreachable));
                        }
                    })
                    .setNeutralButton(R.string.vpn_helper_always_on, (dialog, which) -> {
                        Bundle args = new Bundle();
                        args.putString("package", pkg);
                        args.putBoolean("lockdown", false);
                        // While a kids mode keeps the filter on, only the owner may change the
                        // VPN: asOwner asks for the phone's lock
                        NetworkPlus.asOwner(this, ServiceCommands.SET_ALWAYS_ON_VPN, args, r -> {
                            if (!isAdded()) return;
                            if (succeeded(r)) toast(getString(R.string.vpn_helper_always_on_done, label));
                            updateVpnSummary();
                        });
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        }

        private void updateVpnSummary() {
            Bundle result = call(ServiceCommands.LIST_VPN_APPS, null, false);
            String current = result != null ? result.getString("current") : null;
            if (result != null && result.getBoolean("blockActive")) {
                mVpnPref.setSummary(R.string.network_always_on_vpn_block);
            } else if (current == null) {
                mVpnPref.setSummary(R.string.network_always_on_vpn_off);
            } else {
                // The app's name; the package name only if the work side could not tell it
                mVpnPref.setSummary(getString(result.getBoolean("lockdown")
                        ? R.string.network_always_on_vpn_on_lockdown
                        : R.string.network_always_on_vpn_on, result.getString("currentLabel", current)));
            }
        }

        private void chooseVpn() {
            Bundle result = call(ServiceCommands.LIST_VPN_APPS, null, true);
            if (!succeeded(result)) return;
            ArrayList<String> packages = result.getStringArrayList("packages");
            ArrayList<String> labels = result.getStringArrayList("labels");
            if (packages == null || packages.isEmpty()) {
                new AlertDialog.Builder(requireContext())
                        .setMessage(R.string.network_no_vpn_apps)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                return;
            }

            String[] items = new String[packages.size() + 1];
            items[0] = getString(R.string.network_always_on_vpn_off);
            for (int i = 0; i < packages.size(); i++) items[i + 1] = labels.get(i);
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.network_always_on_vpn)
                    .setItems(items, (dialog, which) -> {
                        if (which == 0) {
                            setVpn(null, false);
                        } else {
                            final String pkg = packages.get(which - 1);
                            new AlertDialog.Builder(requireContext())
                                    .setMessage(R.string.network_vpn_lockdown_question)
                                    .setPositiveButton(R.string.network_vpn_lockdown_yes,
                                            (d2, w2) -> setVpn(pkg, true))
                                    .setNegativeButton(R.string.network_vpn_lockdown_no,
                                            (d2, w2) -> setVpn(pkg, false))
                                    .show();
                        }
                    })
                    .show();
        }

        private void setVpn(String pkg, boolean lockdown) {
            Bundle args = new Bundle();
            args.putString("package", pkg);
            args.putBoolean("lockdown", lockdown);
            // While a kids mode keeps the filter on, only the owner may change the VPN: asOwner
            // asks for the phone's lock
            NetworkPlus.asOwner(this, ServiceCommands.SET_ALWAYS_ON_VPN, args, r -> {
                if (isAdded()) updateVpnSummary();
            });
        }

        private void updateCertSummary() {
            Bundle result = call(ServiceCommands.LIST_CA_CERTS, null, false);
            ArrayList<String> subjects = result != null ? result.getStringArrayList("subjects") : null;
            int count = subjects != null ? subjects.size() : 0;
            mCertPref.setSummary(getResources().getQuantityString(R.plurals.network_ca_count, count, count));
        }

        private void showCerts() {
            Bundle result = call(ServiceCommands.LIST_CA_CERTS, null, true);
            if (!succeeded(result)) return;
            ArrayList<String> subjects = result.getStringArrayList("subjects");
            if (subjects == null || subjects.isEmpty()) {
                toast(getString(R.string.network_no_ca));
                return;
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.network_installed_ca)
                    .setItems(subjects.toArray(new String[0]), null)
                    .setNegativeButton(R.string.network_remove_all_ca, (dialog, which) -> {
                        call(ServiceCommands.REMOVE_CA_CERTS, null, true);
                        updateCertSummary();
                    })
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }

        private void onCertPicked(Uri uri) {
            if (uri == null) return;
            byte[] data;
            try (InputStream in = requireContext().getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IllegalStateException("Cannot open the file");
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int n;
                // A certificate is a few kilobytes; refuse anything that clearly is not one
                while ((n = in.read(buffer)) > -1 && out.size() <= 256 * 1024) out.write(buffer, 0, n);
                data = out.toByteArray();
            } catch (Exception e) {
                toast(getString(R.string.command_failed, e.toString()));
                return;
            }
            if (data.length > 256 * 1024) {
                toast(getString(R.string.network_ca_too_large));
                return;
            }
            Bundle args = new Bundle();
            args.putByteArray("data", data);
            Bundle result = call(ServiceCommands.INSTALL_CA_CERT, args, true);
            if (succeeded(result)) {
                toast(getString(R.string.network_ca_installed, result.getString("subject")));
                updateCertSummary();
            }
        }
    }
}
