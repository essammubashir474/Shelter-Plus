package net.typeblog.shelter.ui;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.ShizukuHelper;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Apps and installing (features 40-45, 47)
public class AppsPage extends PlusPage {
    public static final String PREF_ASK_NEW = "plus_ask_new_apps";
    public static final String PREF_KNOWN = "plus_known_personal_apps";

    @Override
    protected int getTitle() {
        return R.string.hub_apps;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_apps;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_apps;
    }

    // The same text as the Apps card on the Plus tab
    @Override
    protected CharSequence titleText() {
        return ShortText.pick(requireContext(), R.string.hub_apps_short, R.string.hub_apps);
    }

    // The everyday sections; the others are listed under "More on this page"
    @Override
    protected int[] openSections() {
        return new int[]{R.string.appcare_title, R.string.apps_new, R.string.apps_install};
    }

    // App stores already in the work profile (the state of their section)
    private int mStoresThere = 0;

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.apps_stores) {
            return mStoresThere == 0 ? getString(R.string.apps_stores_status_none)
                    : getResources().getQuantityString(R.plurals.apps_stores_status_n, mStoresThere, mStoresThere);
        }
        // What these sections are for, not their first row's text
        if (section == R.string.apps_defaults) return getString(R.string.apps_defaults_status);
        if (section == R.string.apps_rebuild) return getString(R.string.apps_rebuild_status);
        return null;
    }

    private ActivityResultLauncher<String[]> mPickList;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        mPickList = registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onListPicked);
        super.onCreate(savedInstanceState);
    }

    static final String[][] STORES = {
            {"F-Droid", "org.fdroid.fdroid", "https://f-droid.org/"},
            {"Droid-ify", "com.looker.droidify", "https://github.com/Droid-ify/client/releases"},
            {"Aurora Store", "com.aurora.store", "https://auroraoss.com/"},
            {"Obtainium", "dev.imranr.obtainium", "https://github.com/ImranR98/Obtainium/releases"},
    };

    private Set<String> workPackages() {
        Set<String> set = new HashSet<>();
        for (App a : workApps()) set.add(a.pkg);
        return set;
    }

    private boolean installedHere(String pkg) {
        try {
            requireContext().getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    // Personal apps the user installed (not part of the system)
    static Set<String> personalUserApps(android.content.Context context) {
        Set<String> set = new HashSet<>();
        for (ApplicationInfo info : context.getPackageManager().getInstalledApplications(0)) {
            if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && (info.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) continue;
            if (info.packageName.equals(context.getPackageName())) continue;
            set.add(info.packageName);
        }
        return set;
    }

    // Personal apps that appeared since Shelter last looked
    static List<String> newPersonalApps(android.content.Context context) {
        LocalStorageManager s = LocalStorageManager.getInstance();
        Set<String> now = personalUserApps(context);
        String[] known = s.getStringList(PREF_KNOWN);
        List<String> fresh = new ArrayList<>();
        if (known.length > 0) {
            Set<String> k = new HashSet<>(java.util.Arrays.asList(known));
            for (String p : now) if (!k.contains(p)) fresh.add(p);
        }
        return fresh;
    }

    static void rememberPersonalApps(android.content.Context context) {
        LocalStorageManager.getInstance().setStringList(PREF_KNOWN, personalUserApps(context).toArray(new String[0]));
    }

    @Override
    protected void build(PreferenceScreen screen) {
        // The lead is the page's old one-line intro; there is no more to explain
        HeroPreference hero = hero(screen, R.string.apps_intro, 0);
        Set<String> inWork = workPackages();

        // ---- app care: updates, clean-up, battery, template, fix-ups ----
        PreferenceCategory care = section(screen, R.string.appcare_title);
        item(care, R.string.appcare_entry, R.string.appcare_entry_desc, R.string.appcare_entry_desc_short, R.drawable.ic_p_tune,
                () -> ((SettingsActivity) requireActivity()).openPage(new AppCarePage()));

        // ---- new apps ----
        PreferenceCategory fresh = section(screen, R.string.apps_new);
        List<String> newApps = newPersonalApps(requireContext());
        List<String> notInWork = new ArrayList<>();
        for (String p : newApps) if (!inWork.contains(p)) notInWork.add(p);
        if (!notInWork.isEmpty()) {
            retitle(item(fresh, getResources().getQuantityString(R.plurals.apps_new_found_n, notInWork.size(), notInWork.size()),
                    names(notInWork), R.drawable.ic_p_sparkle,
                    () -> chooseAndClone(getString(R.string.apps_new), notInWork, true)), R.string.apps_new_found_short);
            hero.status(getResources().getQuantityString(R.plurals.apps_status_new, notInWork.size(), notInWork.size()),
                    HeroPreference.TONE_NORMAL);
            hero.button(getString(R.string.apps_hero_new), () -> chooseAndClone(getString(R.string.apps_new), notInWork, true));
        } else {
            // Counted as on the Plus tab: the apps you put there, not the Play Store that came
            // with the work profile
            int added = countAdded(inWork);
            if (added == 0) {
                hero.status(getString(R.string.apps_status_none), HeroPreference.TONE_NORMAL);
            } else {
                hero.status(getResources().getQuantityString(R.plurals.apps_status_count, added, added),
                        HeroPreference.TONE_NORMAL);
            }
        }
        toggle(fresh, R.string.apps_ask_new, R.string.apps_ask_new_desc, R.string.apps_ask_new_desc_short,
                R.drawable.ic_p_notifications, LocalStorageManager.getInstance().getBoolean(PREF_ASK_NEW, false), value -> {
                    LocalStorageManager.getInstance().setBoolean(PREF_ASK_NEW, value);
                    if (value) rememberPersonalApps(requireContext());
                    return true;
                });

        // ---- rebuild ----
        PreferenceCategory rebuild = section(screen, R.string.apps_rebuild);
        item(rebuild, R.string.apps_rebuild_file, R.string.apps_rebuild_file_desc, R.string.apps_rebuild_file_desc_short,
                R.drawable.ic_p_history, () -> {
            expectReturn();
            mPickList.launch(new String[]{"text/plain", "application/json", "*/*"});
        });

        // ---- defaults ----
        PreferenceCategory defaults = section(screen, R.string.apps_defaults);
        addDefault(defaults, "browser", R.string.apps_default_browser, R.drawable.ic_p_network);
        addDefault(defaults, "mail", R.string.apps_default_mail, R.drawable.ic_p_mail);
        addDefault(defaults, "maps", R.string.apps_default_maps, R.drawable.ic_p_map);

        // ---- stores ----
        PreferenceCategory stores = section(screen, R.string.apps_stores);
        mStoresThere = 0;
        for (String[] s : STORES) {
            boolean here = installedHere(s[1]), there = inWork.contains(s[1]);
            if (there) mStoresThere++;
            String summary = there ? getString(R.string.apps_store_there)
                    : here ? getString(R.string.apps_store_clone) : getString(R.string.apps_store_get);
            item(stores, s[0], summary, R.drawable.ic_p_download, there ? null : () -> {
                if (here) {
                    List<String> one = new ArrayList<>();
                    one.add(s[1]);
                    CloneHelper.cloneWithChecks(this, one, (ok, failed) -> CloneHelper.report(this, ok, failed));
                } else {
                    openInWorkBrowser(s[2]);
                }
            });
        }

        // ---- installing ----
        PreferenceCategory install = section(screen, R.string.apps_install);
        item(install, R.string.apps_from_link, R.string.apps_from_link_desc, R.string.apps_from_link_desc_short,
                R.drawable.ic_p_link, () ->
                input(getString(R.string.apps_from_link), "https://", "https://", false, url -> {
                    if (url.startsWith("http://") || url.startsWith("https://")) openInWorkBrowser(url);
                }));
        item(install, R.string.apps_updates_downloads, R.string.apps_updates_downloads_desc,
                R.string.apps_updates_downloads_desc_short, R.drawable.ic_p_update, this::findUpdatesInDownloads);
    }

    private void addDefault(PreferenceCategory parent, String kind, int title, int icon) {
        Bundle h = workQuiet(PlusCommands.D_HANDLERS, args("kind", kind));
        if (h == null || !h.getBoolean("ok")) return;
        ArrayList<String> pkgs = h.getStringArrayList("packages");
        ArrayList<String> labels = h.getStringArrayList("labels");
        ArrayList<String> activities = h.getStringArrayList("activities");
        String current = h.getString("current", "");
        String currentLabel = getString(R.string.apps_default_ask);
        if (pkgs != null) for (int i = 0; i < pkgs.size(); i++) if (pkgs.get(i).equals(current)) currentLabel = labels.get(i);
        item(parent, getString(title), currentLabel, icon, () -> {
            if (pkgs == null || pkgs.isEmpty()) {
                message(getString(title), getString(R.string.apps_default_none));
                return;
            }
            String[] options = new String[pkgs.size() + 1];
            options[0] = getString(R.string.apps_default_ask);
            for (int i = 0; i < pkgs.size(); i++) options[i + 1] = labels.get(i);
            chooseOne(getString(title), options, -1, which -> {
                work(PlusCommands.D_SET, args("kind", kind, "package", which == 0 ? "" : pkgs.get(which - 1),
                        "activity", which == 0 ? "" : activities.get(which - 1)));
                refresh();
            });
        });
    }

    private String names(List<String> pkgs) {
        List<String> n = new ArrayList<>();
        for (String p : pkgs) n.add(CloneHelper.label(requireContext(), p));
        return ShortText.join(requireContext(), n);
    }

    private void chooseAndClone(String title, List<String> pkgs, boolean remember) {
        String[] labels = new String[pkgs.size()];
        boolean[] checked = new boolean[pkgs.size()];
        for (int i = 0; i < pkgs.size(); i++) {
            labels[i] = CloneHelper.label(requireContext(), pkgs.get(i));
            checked[i] = true;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setMultiChoiceItems(labels, checked, (d, i, c) -> checked[i] = c)
                .setPositiveButton(R.string.dual_clone_chosen, (d, w) -> {
                    List<String> chosen = new ArrayList<>();
                    for (int i = 0; i < pkgs.size(); i++) if (checked[i]) chosen.add(pkgs.get(i));
                    if (remember) rememberPersonalApps(requireContext());
                    CloneHelper.cloneWithChecks(this, chosen, (ok, failed) -> CloneHelper.report(this, ok, failed));
                })
                .setNeutralButton(R.string.apps_new_not_now, (d, w) -> {
                    if (remember) rememberPersonalApps(requireContext());
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void openInWorkBrowser(String url) {
        // The same route as "Open in work profile": the work profile's browser opens it, and a
        // download lands in the work profile
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).setClass(requireContext(), OpenInProfileActivity.class));
    }

    // A list of apps: package names anywhere in a text file (Shelter's export, the switcher's
    // list, or one name per line)
    private void onListPicked(Uri uri) {
        if (uri == null) return;
        Set<String> found = new LinkedHashSet<>();
        Pattern pkg = Pattern.compile("\\b([a-zA-Z][a-zA-Z0-9_]*(?:\\.[a-zA-Z0-9_]+){1,})\\b");
        try (InputStream in = requireContext().getContentResolver().openInputStream(uri);
             BufferedReader r = new BufferedReader(new InputStreamReader(in))) {
            String line;
            int lines = 0;
            while ((line = r.readLine()) != null && lines++ < 5000) {
                Matcher m = pkg.matcher(line);
                while (m.find()) {
                    String p = m.group(1);
                    if (p.contains(".") && !p.endsWith(".apk") && !p.startsWith("http")) found.add(p);
                }
            }
        } catch (Exception e) {
            message(getString(R.string.apps_rebuild), e.toString());
            return;
        }
        Set<String> inWork = workPackages();
        // System apps (Contacts, Files...) are in the work profile too, without being in its list
        Bundle installed = workQuiet(PlusCommands.INSTALLED, args("packages", found.toArray(new String[0])));
        if (installed != null && installed.getStringArray("packages") != null) {
            inWork.addAll(java.util.Arrays.asList(installed.getStringArray("packages")));
        }
        List<String> canClone = new ArrayList<>(), missing = new ArrayList<>();
        for (String p : found) {
            if (inWork.contains(p) || p.equals(requireContext().getPackageName())) continue;
            if (installedHere(p)) canClone.add(p);
            else if (p.split("\\.").length >= 2 && !p.startsWith("android.") && !p.startsWith("com.android.")) missing.add(p);
        }
        if (canClone.isEmpty() && missing.isEmpty()) {
            message(getString(R.string.apps_rebuild), getString(R.string.apps_rebuild_nothing));
            return;
        }
        if (!missing.isEmpty()) {
            StringBuilder b = new StringBuilder(getString(R.string.apps_rebuild_missing)).append("\n\n");
            for (String p : missing) b.append(p).append('\n');
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.apps_rebuild)
                    .setMessage(b.toString())
                    .setPositiveButton(canClone.isEmpty() ? android.R.string.ok : R.string.apps_rebuild_continue, (d, w) -> {
                        if (!canClone.isEmpty()) chooseAndClone(getString(R.string.apps_rebuild), canClone, false);
                    })
                    .show();
        } else {
            chooseAndClone(getString(R.string.apps_rebuild), canClone, false);
        }
    }

    // APK files in Download that are newer versions of apps living only in the work profile
    private void findUpdatesInDownloads() {
        if (!ShizukuHelper.isAvailable()) {
            message(getString(R.string.apps_updates_downloads), getString(R.string.apps_updates_needs_shizuku));
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            message(getString(R.string.apps_updates_downloads), getString(R.string.apps_updates_needs_files));
            return;
        }
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File[] files = dir.listFiles((d, name) -> name.toLowerCase().endsWith(".apk"));
        Set<String> inWork = workPackages();
        PackageManager pm = requireContext().getPackageManager();
        List<File> updates = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        if (files != null) {
            for (File f : files) {
                PackageInfo info = pm.getPackageArchiveInfo(f.getAbsolutePath(), 0);
                if (info == null || !inWork.contains(info.packageName) || installedHere(info.packageName)) continue;
                Bundle details = workQuiet(net.typeblog.shelter.services.ServiceCommands.GET_APP_DETAILS,
                        args("package", info.packageName));
                long installed = details == null ? -1 : details.getLong("versionCode", -1);
                long offered = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P ? info.getLongVersionCode() : info.versionCode;
                if (installed >= 0 && offered <= installed) continue;
                updates.add(f);
                labels.add(f.getName() + " (" + info.versionName + ")");
            }
        }
        if (updates.isEmpty()) {
            message(getString(R.string.apps_updates_downloads), getString(R.string.apps_updates_none));
            return;
        }
        chooseOne(getString(R.string.apps_updates_found), labels.toArray(new String[0]), -1, which -> {
            if (getActivity() == null) return;
            int user;
            try {
                Bundle status = mWork.call(net.typeblog.shelter.services.ServiceCommands.GET_STATUS, new Bundle());
                user = status.getInt("userId", -1);
            } catch (Exception e) {
                user = -1;
            }
            if (user < 0) return;
            final boolean[] begun = {false};
            net.typeblog.shelter.util.ApkInstaller.install(getActivity(), Uri.fromFile(updates.get(which)), user, () -> {
                begun[0] = true;
                try {
                    net.typeblog.shelter.util.ShellDoor.begin(mWork, true);
                } catch (Exception e) {
                    // The install reports it
                }
            }, (success, msg) -> {
                if (begun[0]) net.typeblog.shelter.util.ShellDoor.end(mWork);
                if (!isAdded()) return;
                message(getString(R.string.apps_updates_downloads),
                        success ? getString(R.string.install_app_to_profile_success) : msg);
            });
        });
    }
}
