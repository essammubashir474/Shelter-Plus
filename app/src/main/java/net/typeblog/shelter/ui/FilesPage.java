package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.pm.ShortcutInfoCompat;
import androidx.core.content.pm.ShortcutManagerCompat;
import androidx.core.graphics.drawable.IconCompat;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.Stats;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.IUriOpener;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

// Files (features 64, 66-69)
public class FilesPage extends PlusPage {
    public static final String PREF_SHARE_TARGETS = "plus_share_targets";
    public static final String SHARE_CATEGORY = "net.typeblog.shelter.category.SEND_TO_WORK_APP";

    @Override
    protected int getTitle() {
        return R.string.hub_files;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_files;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_files;
    }

    // Syncing and the share menu; bigger moves, shortcuts and the rest are listed under "More on this page"
    @Override
    protected int[] openSections() {
        return new int[]{R.string.files_sync, R.string.files_share};
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        // Its only switch (.nomedia) is not what the section is about
        if (section == R.string.files_move) return getString(R.string.files_move_status);
        // Not the first row's text: what the section is for
        if (section == R.string.files_shortcuts) return getString(R.string.files_shortcuts_status);
        return null;
    }

    // A summary that exists only as a new text: shown where this language has it
    private void newSummary(androidx.preference.Preference p, int res) {
        if (ShortText.translated(requireContext(), res)) p.setSummary(res);
    }

    private ActivityResultLauncher<Uri> mPickTree;
    private final LinkedList<Uri> mQueue = new LinkedList<>();
    private boolean mMove = false;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        mPickTree = registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), this::onTreePicked);
        super.onCreate(savedInstanceState);
    }

    @Override
    protected void build(PreferenceScreen screen) {
        // Its intro is one short sentence: the lead, with nothing more to learn
        hero(screen, getText(R.string.files_intro), null);
        SettingsActivity a = (SettingsActivity) requireActivity();

        PreferenceCategory sync = section(screen, R.string.files_sync);
        item(sync, R.string.files_sync_settings, R.string.files_sync_settings_desc, R.drawable.ic_p_folder_shared,
                () -> a.openPage(new WorkSettingsFragments.SharingFragment()));
        item(sync, R.string.files_sync_status, R.string.files_sync_status_desc, R.drawable.ic_p_history, this::showSyncStatus);

        // ---- share menu ----
        PreferenceCategory share = section(screen, R.string.files_share);
        Set<String> targets = new HashSet<>(java.util.Arrays.asList(LocalStorageManager.getInstance().getStringList(PREF_SHARE_TARGETS)));
        List<App> apps = workApps();
        item(share, getString(R.string.files_share_targets), labels(apps, targets, 4), R.drawable.ic_p_sharing, () ->
                pickWorkApps(getString(R.string.files_share_targets), targets, chosen -> {
                    LocalStorageManager.getInstance().setStringList(PREF_SHARE_TARGETS, chosen.toArray(new String[0]));
                    publishShareTargets(requireContext(), chosen, apps);
                    refresh();
                }));
        note(share, getString(R.string.files_share_targets_desc));

        // ---- moving ----
        PreferenceCategory move = section(screen, R.string.files_move);
        retitle(item(move, R.string.files_copy_many, R.string.files_copy_many_desc, R.string.files_copy_many_desc_short,
                R.drawable.ic_p_files, () -> startPicking(false)), R.string.files_copy_many_short);
        retitle(item(move, R.string.files_move_many, R.string.files_move_many_desc, R.string.files_move_many_desc_short,
                R.drawable.ic_p_files, () -> startPicking(true)), R.string.files_move_many_short);
        retitle(toggle(move, R.string.files_nomedia, R.string.files_nomedia_desc, R.string.files_nomedia_desc_short,
                R.drawable.ic_p_hidden, LocalStorageManager.getInstance().getBoolean("plus_nomedia", false), value -> {
                    LocalStorageManager.getInstance().setBoolean("plus_nomedia", value);
                    return true;
                }), R.string.files_nomedia_short);

        // ---- shortcuts ----
        PreferenceCategory sc = section(screen, R.string.files_shortcuts);
        retitle(item(sc, R.string.files_downloads_shortcut, R.string.files_downloads_shortcut_desc, R.drawable.ic_p_download, () -> {
            Context c = requireContext();
            Intent intent = new Intent(c, WorkDownloadsActivity.class).setAction(Intent.ACTION_VIEW)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ShortcutInfoCompat info = new ShortcutInfoCompat.Builder(c, "work_downloads")
                    .setShortLabel(getString(R.string.files_downloads_label))
                    .setIcon(IconCompat.createWithResource(c, R.mipmap.ic_launcher_egg))
                    .setIntent(intent)
                    .build();
            if (!ShortcutManagerCompat.requestPinShortcut(c, info, null)) {
                message(getString(R.string.files_downloads_shortcut), getString(R.string.files_shortcut_unsupported));
            }
        }), R.string.files_downloads_shortcut_short);
        item(sc, R.string.files_open_downloads, R.string.files_open_downloads_desc, R.drawable.ic_p_files,
                () -> Utility.openWorkProfileSettings(requireContext(), "downloads", null));

        // ---- more: the places its paragraph named, as rows (the paragraph is behind the (i)) ----
        PreferenceCategory more = section(screen, R.string.files_more);
        newSummary(link(more, R.string.settings_page_sharing, 0, R.drawable.ic_p_sharing,
                WorkSettingsFragments.SharingFragment.class, 0), R.string.files_link_sharing_desc);
        newSummary(link(more, R.string.files_link_rescue, 0, R.drawable.ic_p_download,
                WorkSettingsFragments.SecurityFragment.class, R.string.category_profile), R.string.files_link_rescue_desc);
        note(more, getString(R.string.files_more_desc));
    }

    // ---- share targets: "WhatsApp (work)" right in the share menu ----

    static void publishShareTargets(Context context, Set<String> pkgs, List<App> apps) {
        try {
            List<ShortcutInfoCompat> list = new ArrayList<>();
            PackageManager pm = context.getPackageManager();
            Set<String> categories = new HashSet<>();
            categories.add(SHARE_CATEGORY);
            for (String pkg : pkgs) {
                String label = pkg;
                for (App a : apps) if (a.pkg.equals(pkg)) label = a.label;
                IconCompat icon;
                try {
                    ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
                    Bitmap bmp = Utility.drawableToBitmap(pm.getApplicationIcon(info));
                    icon = IconCompat.createWithBitmap(Utility.badgeWorkIcon(context, bmp));
                } catch (PackageManager.NameNotFoundException e) {
                    icon = IconCompat.createWithResource(context, R.mipmap.ic_launcher_egg);
                }
                list.add(new ShortcutInfoCompat.Builder(context, "share_" + pkg)
                        .setShortLabel(context.getString(R.string.files_share_label, label))
                        .setIcon(icon)
                        .setCategories(categories)
                        .setLongLived(true)
                        .setIntent(new Intent(Intent.ACTION_DEFAULT).setClassName(context, "net.typeblog.shelter.ui.SendToWork"))
                        .build());
            }
            ShortcutManagerCompat.removeAllDynamicShortcuts(context);
            if (!list.isEmpty()) ShortcutManagerCompat.addDynamicShortcuts(context, list);
        } catch (RuntimeException e) {
            DebugLog.e("Could not publish the share targets", e);
        }
    }

    // ---- several folders, copied or moved ----

    private void startPicking(boolean move) {
        mMove = move;
        mQueue.clear();
        expectReturn();
        mPickTree.launch(null);
    }

    private void onTreePicked(Uri tree) {
        if (tree == null) {
            if (!mQueue.isEmpty()) runQueue();
            return;
        }
        mQueue.add(tree);
        new AlertDialog.Builder(requireContext())
                .setMessage(getResources().getQuantityString(R.plurals.files_folders_chosen, mQueue.size(), mQueue.size()))
                .setPositiveButton(mMove ? R.string.files_move_now : R.string.files_copy_now, (d, w) -> runQueue())
                .setNeutralButton(R.string.files_add_folder, (d, w) -> {
                    expectReturn();
                    mPickTree.launch(null);
                })
                .setNegativeButton(android.R.string.cancel, (d, w) -> mQueue.clear())
                .show();
    }

    private void runQueue() {
        final List<Uri> trees = new ArrayList<>(mQueue);
        mQueue.clear();
        final boolean move = mMove;
        final boolean nomedia = LocalStorageManager.getInstance().getBoolean("plus_nomedia", false);
        final android.app.ProgressDialog progress = new android.app.ProgressDialog(requireContext());
        progress.setMessage(getString(R.string.copy_folder_running));
        progress.setCancelable(false);
        final boolean[] cancelled = {false};
        progress.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, getString(android.R.string.cancel),
                (d, w) -> cancelled[0] = true);
        progress.show();
        final Context context = requireContext().getApplicationContext();
        new Thread(() -> {
            int[] counts = new int[3]; // copied, failed, deleted
            for (Uri tree : trees) {
                if (cancelled[0]) break;
                String id = DocumentsContract.getTreeDocumentId(tree);
                String base = id != null && id.startsWith("primary:") && id.length() > 8 ? id.substring(8)
                        : net.typeblog.shelter.util.FileStore.FALLBACK + (id == null ? "Copied" : id.substring(id.indexOf(':') + 1));
                if (!base.endsWith("/")) base += "/";
                copyTree(context, tree, id, base, counts, cancelled, move, nomedia, 0);
            }
            Stats.count(Stats.FILES_SENT, counts[0]);
            DebugLog.d("Files: " + (move ? "moved " : "copied ") + counts[0] + ", failed " + counts[1]);
            android.app.Activity activity = getActivity();
            if (activity == null) return;
            activity.runOnUiThread(() -> {
                try {
                    progress.dismiss();
                } catch (RuntimeException e) {
                    // Gone
                }
                if (isAdded()) message(getString(move ? R.string.files_move_many : R.string.files_copy_many),
                        getString(move ? R.string.files_moved : R.string.files_copied, counts[0], counts[1]));
                // After the background copy: the states under "More on this page" again
                rearrange();
            });
        }, "PlusFiles").start();
    }

    private void copyTree(Context context, Uri tree, String documentId, String path, int[] counts,
                          boolean[] cancelled, boolean move, boolean nomedia, int depth) {
        if (depth > 24 || cancelled[0]) return;
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId);
        List<String[]> entries = new ArrayList<>();
        try (android.database.Cursor c = context.getContentResolver().query(children, new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
            while (c != null && c.moveToNext()) entries.add(new String[]{c.getString(0), c.getString(1), c.getString(2)});
        } catch (RuntimeException e) {
            DebugLog.e("Files: could not list " + path, e);
            return;
        }
        boolean wroteHere = false;
        for (String[] e : entries) {
            if (cancelled[0]) return;
            if (DocumentsContract.Document.MIME_TYPE_DIR.equals(e[2])) {
                copyTree(context, tree, e[0], path + e[1] + "/", counts, cancelled, move, nomedia, depth + 1);
                continue;
            }
            Uri doc = DocumentsContract.buildDocumentUriUsingTree(tree, e[0]);
            if (store(context, doc, e[1], e[2], path)) {
                counts[0]++;
                wroteHere = true;
                if (move) {
                    try {
                        if (DocumentsContract.deleteDocument(context.getContentResolver(), doc)) counts[2]++;
                    } catch (Exception ex) {
                        DebugLog.e("Files: copied but could not remove " + e[1], ex);
                    }
                }
            } else {
                counts[1]++;
            }
        }
        if (wroteHere && nomedia) storeEmpty(context, ".nomedia", path);
    }

    private boolean store(Context context, Uri doc, String name, String mime, String path) {
        IUriOpener.Stub opener = new IUriOpener.Stub() {
            @Override
            public ParcelFileDescriptor openFile(String mode) {
                try {
                    return context.getContentResolver().openFileDescriptor(doc, "r");
                } catch (Exception ex) {
                    return null;
                }
            }
        };
        Bundle args = new Bundle();
        args.putBinder("opener", opener);
        args.putString("name", name);
        args.putString("mime", mime);
        args.putString("path", path);
        try {
            Bundle r = mWork.call(ServiceCommands.STORE_FILE, args);
            return r != null && r.getBoolean("ok");
        } catch (Exception ex) {
            return false;
        }
    }

    // An empty file (".nomedia") next to what was copied keeps galleries out of that folder
    private void storeEmpty(Context context, String name, String path) {
        try {
            File empty = new File(context.getCacheDir(), "empty");
            if (!empty.exists()) //noinspection ResultOfMethodCallIgnored
                empty.createNewFile();
            IUriOpener.Stub opener = new IUriOpener.Stub() {
                @Override
                public ParcelFileDescriptor openFile(String mode) {
                    try {
                        return ParcelFileDescriptor.open(empty, ParcelFileDescriptor.MODE_READ_ONLY);
                    } catch (Exception ex) {
                        return null;
                    }
                }
            };
            Bundle args = new Bundle();
            args.putBinder("opener", opener);
            args.putString("name", name);
            args.putString("mime", "application/octet-stream");
            args.putString("path", path);
            mWork.call(ServiceCommands.STORE_FILE, args);
        } catch (Exception e) {
            DebugLog.e("Files: could not write .nomedia", e);
        }
    }

    // ---- what the syncs did lately, from Shelter's log ----

    private void showSyncStatus() {
        File log = net.typeblog.shelter.util.DebugLog.getFile();
        List<String> lines = new ArrayList<>();
        if (log != null) {
            try (BufferedReader r = new BufferedReader(new FileReader(log))) {
                String line;
                while ((line = r.readLine()) != null) {
                    String l = line.toLowerCase();
                    if (l.contains("sync") || l.contains("transfer:") || l.contains("copy folder") || l.contains("files: ")
                            || l.contains("rescue")) {
                        lines.add(line.length() > 200 ? line.substring(0, 200) : line);
                    }
                }
            } catch (Exception e) {
                // Nothing to show
            }
        }
        StringBuilder b = new StringBuilder();
        for (int i = lines.size() - 1; i >= 0 && i >= lines.size() - 40; i--) b.append(lines.get(i)).append("\n\n");
        message(getString(R.string.files_sync_status), b.length() == 0 ? getString(R.string.files_sync_none) : b.toString());
    }
}
