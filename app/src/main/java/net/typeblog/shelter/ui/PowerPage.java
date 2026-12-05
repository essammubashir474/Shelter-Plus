package net.typeblog.shelter.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.AutoFolders;
import net.typeblog.shelter.plus.AutoPhone;
import net.typeblog.shelter.plus.AutoShare;
import net.typeblog.shelter.plus.FeatAuto;
import net.typeblog.shelter.plus.Features;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.plus.QrCode;
import net.typeblog.shelter.services.ILoadIconCallback;
import net.typeblog.shelter.util.ApplicationInfoWrapper;
import net.typeblog.shelter.util.WidgetData;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

// Automation, home screen and power users (FeatAuto): more rules, work folders, shortcuts with
// their own name and colour, modes that change the phone, app settings, powers for other apps,
// and sharing a set-up. Everything here is also a command for automation apps
// (docs/automation/auto.md).
public class PowerPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_power;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_power;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_tune;
    }

    @Override
    protected int[] openSections() {
        return new int[]{R.string.auto_folders, R.string.auto_shortcuts};
    }

    // Folded "Modes that change the phone": allowed only when both accesses are given
    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.auto_phone) {
            Context c = requireContext();
            return getString(AutoPhone.hasDndAccess(c) && AutoPhone.canWriteSettings(c)
                    ? R.string.auto_access_given : R.string.auto_phone_status_partly);
        }
        return null;
    }

    // "Automate this page": the command name that used to be in a summary
    @Override
    protected Cmd[] commands() {
        return new Cmd[]{new Cmd(FeatAuto.M_MODE_PHONE, R.string.auto_phone)};
    }

    // Back from a system screen (an access switch): show the new state
    private boolean mRefreshOnResume = false;

    @Override
    public void onResume() {
        super.onResume();
        if (mRefreshOnResume) {
            mRefreshOnResume = false;
            refresh();
        }
    }

    // A command of the personal side (the same ones automation apps use)
    private Bundle main(String method, Bundle args) {
        Bundle r = Features.handleMain(requireContext(), method, args == null ? new Bundle() : args);
        if (r != null && !r.getBoolean("ok") && r.getString("error") != null) {
            toast(getString(R.string.command_failed, r.getString("error")));
        }
        return r;
    }

    // Slow work-profile commands, away from the screen's thread
    interface Done {
        void done(Bundle result);
    }

    void inBackground(String method, Bundle args, Done done) {
        final Handler ui = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Bundle r = workQuiet(method, args);
            ui.post(() -> {
                if (!isAdded()) return;
                if (r == null || !r.getBoolean("ok")) {
                    toast(r == null ? getString(R.string.work_profile_unreachable)
                            : getString(R.string.command_failed, r.getString("error")));
                    return;
                }
                done.done(r);
            });
        }).start();
    }

    @Override
    protected void build(PreferenceScreen screen) {
        hero(screen, R.string.auto_lead, R.string.auto_intro);

        // ---- work folders ----
        PreferenceCategory folders = section(screen, R.string.auto_folders);
        note(folders, getString(R.string.auto_folders_desc));
        Bundle fl = Features.handleMain(requireContext(), FeatAuto.M_FOLDERS, new Bundle());
        ArrayList<Bundle> list = fl == null || fl.getParcelableArrayList("folders") == null
                ? new ArrayList<>() : fl.getParcelableArrayList("folders");
        for (Bundle f : list) {
            String[] pkgs = f.getStringArray("packages");
            int count = pkgs == null ? 0 : pkgs.length;
            boolean all = AutoFolders.ALL.equals(f.getString("id"));
            String summary = all ? getResources().getQuantityString(R.plurals.auto_folder_all_desc_n, count, count)
                    : getResources().getQuantityString(R.plurals.auto_folder_count, count, count);
            item(folders, f.getString("name"), summary, R.drawable.ic_p_grid, () -> folderMenu(f));
        }
        item(folders, R.string.auto_folder_new, R.string.auto_folder_new_desc, R.drawable.ic_p_sparkle, this::newFolder);

        // ---- shortcuts ----
        PreferenceCategory shortcuts = section(screen, R.string.auto_shortcuts);
        item(shortcuts, R.string.auto_shortcut_make, R.string.auto_shortcut_make_desc, R.string.auto_shortcut_make_desc_short,
                R.drawable.ic_p_home, this::makeShortcut);

        // ---- NFC tags for work apps (not on a phone without NFC) ----
        if (requireContext().getPackageManager().hasSystemFeature(PackageManager.FEATURE_NFC)) {
            PreferenceCategory nfc = section(screen, R.string.auto_nfc);
            nfc.getExtras().putInt(EXTRA_ICON, R.drawable.ic_p_contactless);
            note(nfc, getString(R.string.auto_nfc_desc));
            Bundle n = workQuiet(FeatAuto.NFC, null);
            toggle(nfc, R.string.auto_nfc_switch, R.string.auto_nfc_switch_desc, R.drawable.ic_p_contactless,
                    n != null && n.getBoolean("on"), on -> succeeded(work(FeatAuto.NFC, args("on", on))));
        }

        // ---- modes that change the phone ----
        PreferenceCategory phone = section(screen, R.string.auto_phone);
        note(phone, getString(R.string.auto_phone_desc));
        Context c = requireContext();
        item(phone, getString(R.string.auto_phone_dnd), getString(AutoPhone.hasDndAccess(c)
                ? R.string.auto_access_given : R.string.auto_phone_dnd_needed), R.drawable.ic_p_notifications,
                () -> openDndAccess(this));
        item(phone, getString(R.string.auto_phone_write), getString(AutoPhone.canWriteSettings(c)
                ? R.string.auto_access_given : R.string.auto_phone_write_needed), R.drawable.ic_p_theme,
                () -> openWriteSettings(this));
        item(phone, R.string.auto_phone_modes, R.string.auto_phone_modes_desc, R.drawable.ic_p_modes,
                () -> ((SettingsActivity) requireActivity()).openPage(new ModesPage()));

        // ---- app settings ----
        PreferenceCategory cfg = section(screen, R.string.auto_cfg);
        note(cfg, getString(R.string.auto_cfg_desc));
        item(cfg, R.string.auto_cfg_choose, R.string.auto_cfg_choose_desc, R.drawable.ic_p_tune,
                () -> chooseConfigApp(this, null, null));

        // ---- powers for other apps ----
        PreferenceCategory powers = section(screen, R.string.auto_powers);
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            text(powers, getString(R.string.auto_powers_old));
        } else {
            note(powers, getString(R.string.auto_powers_desc));
            Bundle d = workQuiet(FeatAuto.DELEGATIONS, null);
            Bundle given = d == null ? null : d.getBundle("delegations");
            List<App> apps = workApps();
            if (given != null) {
                for (String pkg : given.keySet()) {
                    String[] scopes = given.getStringArray(pkg);
                    item(powers, labelOf(apps, pkg), scopeSummary(scopes), R.drawable.ic_p_lock,
                            () -> editPowers(pkg, labelOf(apps, pkg), scopes));
                }
            }
            item(powers, R.string.auto_powers_give, R.string.auto_powers_give_desc, R.drawable.ic_p_sparkle,
                    () -> pickOneWorkApp(getString(R.string.auto_powers_give), pkg ->
                            editPowers(pkg, labelOf(apps, pkg), given == null ? null : given.getStringArray(pkg))));
        }

        // ---- sharing a set-up ----
        PreferenceCategory share = section(screen, R.string.auto_share);
        note(share, getString(R.string.auto_share_desc));
        item(share, R.string.auto_share_mode, 0, R.drawable.ic_p_sharing, this::shareMode);
        item(share, R.string.auto_share_rule, 0, R.drawable.ic_p_sharing, this::shareRule);
        item(share, R.string.auto_share_folder, 0, R.drawable.ic_p_sharing, this::shareFolder);
        item(share, R.string.auto_share_import, R.string.auto_share_import_desc, R.drawable.ic_p_download,
                this::importSetup);

        // ---- rules, last (one row: the list of folded sections opens the Rules page directly) ----
        PreferenceCategory rules = section(screen, R.string.auto_rules);
        item(rules, R.string.auto_rules_open, R.string.auto_rules_open_desc, R.drawable.ic_p_automation,
                () -> ((SettingsActivity) requireActivity()).openPage(new RulesPage()));

        // ---- what is not here: behind the hero's Learn more (it was the section auto_not_here) ----
        note(screen, getString(R.string.auto_not_here_desc));
    }

    // ---- access for the phone settings ----

    static void openDndAccess(PlusPage page) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        if (page instanceof PowerPage) ((PowerPage) page).mRefreshOnResume = true;
        page.expectReturn();
        try {
            page.startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        } catch (RuntimeException e) {
            page.toast(page.getString(R.string.auto_settings_missing));
        }
    }

    static void openWriteSettings(PlusPage page) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        if (page instanceof PowerPage) ((PowerPage) page).mRefreshOnResume = true;
        page.expectReturn();
        try {
            page.startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    Uri.parse("package:" + page.requireContext().getPackageName())));
        } catch (RuntimeException e) {
            page.toast(page.getString(R.string.auto_settings_missing));
        }
    }

    // ---- work folders ----

    // The icons of work apps, saved on this side so that folders and shortcuts can show them
    // without the work profile
    private void cacheIcons(Collection<String> pkgs, Runnable then) {
        Context app = requireContext().getApplicationContext();
        List<String> missing = new ArrayList<>();
        for (String p : pkgs) if (!WidgetData.hasIcon(app, p)) missing.add(p);
        AtomicBoolean ran = new AtomicBoolean(false);
        Handler ui = new Handler(Looper.getMainLooper());
        Runnable finish = () -> ui.post(() -> {
            if (!ran.getAndSet(true) && isAdded()) then.run();
        });
        if (missing.isEmpty() || mWork == null) {
            finish.run();
            return;
        }
        final int[] waiting = {missing.size()};
        for (String pkg : missing) {
            ApplicationInfo info = new ApplicationInfo();
            info.packageName = pkg;
            try {
                mWork.loadIcon(new ApplicationInfoWrapper(info), new ILoadIconCallback.Stub() {
                    @Override
                    public void callback(Bitmap icon) {
                        WidgetData.saveIcon(app, pkg, icon);
                        synchronized (waiting) {
                            if (--waiting[0] == 0) finish.run();
                        }
                    }
                });
            } catch (Exception e) {
                synchronized (waiting) {
                    if (--waiting[0] == 0) finish.run();
                }
            }
        }
        // An icon that cannot be loaded never answers: do not wait for ever
        ui.postDelayed(finish, 4000);
    }

    private void newFolder() {
        input(getString(R.string.auto_folder_new), getString(R.string.auto_folder_name_hint), "", false, name -> {
            if (name.isEmpty()) return;
            chooseFolderApps(null, name, new HashSet<>());
        });
    }

    private void chooseFolderApps(String id, String name, Set<String> current) {
        List<App> apps = workApps();
        pickWorkApps(getString(R.string.auto_folder_apps, name), current, chosen -> {
            if (chosen.isEmpty()) return;
            Bundle labels = new Bundle();
            for (App a : apps) if (chosen.contains(a.pkg)) labels.putString(a.pkg, a.label);
            Bundle r = main(FeatAuto.M_FOLDER_PUT, args("id", id == null ? "" : id, "name", name,
                    "packages", chosen.toArray(new String[0]), "labels", labels));
            if (r == null || !r.getBoolean("ok")) return;
            String newId = r.getString("id");
            refresh();
            cacheIcons(chosen, () -> {
                if (id == null) {
                    confirm(name, getString(R.string.auto_folder_pin_ask), getString(R.string.auto_folder_pin),
                            () -> main(FeatAuto.M_FOLDER_PIN, args("id", newId)));
                }
            });
        });
    }

    private void folderMenu(Bundle f) {
        String id = f.getString("id");
        String name = f.getString("name");
        boolean all = AutoFolders.ALL.equals(id);
        List<String> labels = new ArrayList<>();
        List<Integer> icons = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        int danger = -1;
        labels.add(getString(R.string.auto_folder_open));
        icons.add(R.drawable.ic_p_grid);
        actions.add(() -> main(FeatAuto.M_FOLDER_OPEN, args("id", id)));
        labels.add(getString(R.string.auto_folder_pin));
        icons.add(R.drawable.ic_p_home);
        actions.add(() -> {
            String[] pkgs = f.getStringArray("packages");
            cacheIcons(pkgs == null ? new ArrayList<>() : Arrays.asList(pkgs),
                    () -> main(FeatAuto.M_FOLDER_PIN, args("id", id)));
        });
        if (!all) {
            labels.add(getString(R.string.auto_folder_change_apps));
            icons.add(R.drawable.ic_p_apps);
            actions.add(() -> {
                String[] pkgs = f.getStringArray("packages");
                chooseFolderApps(id, name, new HashSet<>(pkgs == null ? new ArrayList<>() : Arrays.asList(pkgs)));
            });
            labels.add(getString(R.string.auto_folder_rename));
            icons.add(R.drawable.ic_p_tune);
            actions.add(() -> input(getString(R.string.auto_folder_rename), getString(R.string.auto_folder_name_hint),
                    name, false, newName -> {
                        if (newName.isEmpty()) return;
                        main(FeatAuto.M_FOLDER_PUT, args("id", id, "name", newName, "packages", f.getStringArray("packages")));
                        refresh();
                    }));
            labels.add(getString(R.string.auto_share_this));
            icons.add(R.drawable.ic_p_sharing);
            actions.add(() -> {
                Bundle r = main(FeatAuto.M_SETUP_EXPORT, args("id", id));
                if (r != null && r.getBoolean("ok")) showCode(this, name, r.getString("code"));
            });
            // Deleting: red, last, and confirmed in red
            danger = labels.size();
            labels.add(getString(R.string.auto_folder_delete));
            icons.add(R.drawable.ic_p_delete);
            actions.add(() -> confirmDanger(getString(R.string.auto_folder_delete), getString(R.string.auto_folder_delete_desc, name),
                    getString(R.string.auto_folder_delete), () -> {
                        main(FeatAuto.M_FOLDER_DELETE, args("id", id));
                        refresh();
                    }));
        } else {
            labels.add(getString(R.string.auto_folder_all_refresh));
            icons.add(R.drawable.ic_p_about);
            actions.add(() -> message(name, getString(R.string.auto_folder_all_refresh_desc)));
        }
        int[] iconArray = new int[icons.size()];
        for (int i = 0; i < iconArray.length; i++) iconArray[i] = icons.get(i);
        actions(name, labels.toArray(new String[0]), iconArray, danger, which -> actions.get(which).run());
    }

    // ---- shortcuts with their own name and colour ----

    private void makeShortcut() {
        List<App> apps = workApps();
        pickOneWorkApp(getString(R.string.auto_shortcut_make), pkg -> input(getString(R.string.auto_shortcut_name),
                getString(R.string.auto_shortcut_name_hint), labelOf(apps, pkg), false, label -> {
                    String name = label.isEmpty() ? labelOf(apps, pkg) : label;
                    String[] colours = getResources().getStringArray(R.array.auto_colors);
                    chooseOne(getString(R.string.auto_shortcut_color), colours, -1, which -> {
                        String colour = which == 0 ? "none" : AutoFolders.COLOR_NAMES[which - 1];
                        cacheIcons(java.util.Collections.singletonList(pkg), () ->
                                main(FeatAuto.M_SHORTCUT, args("package", pkg, "label", name, "color", colour)));
                    });
                }));
    }

    // ---- app settings ----

    // Pick a work app that has settings, then open its settings (for a mode: the settings the
    // mode changes)
    static void chooseConfigApp(PlusPage page, String modeId, String modeName) {
        PowerPage helper = page instanceof PowerPage ? (PowerPage) page : null;
        Done show = r -> {
            String[] pkgs = r.getStringArray("packages"), labels = r.getStringArray("labels");
            boolean[] set = r.getBooleanArray("configured");
            if (pkgs == null || pkgs.length == 0) {
                page.message(page.getString(R.string.auto_cfg), page.getString(R.string.auto_cfg_none));
                return;
            }
            // Apps with settings set already show a check mark instead of a typed dot, and say
            // so in words under their name (the mark alone is not read out)
            Context c = page.requireContext();
            int[] icons = new int[pkgs.length];
            CharSequence[] shown = new CharSequence[pkgs.length];
            int secondary = androidx.core.content.ContextCompat.getColor(c, R.color.colorTextSecondary);
            for (int i = 0; i < pkgs.length; i++) {
                boolean configured = modeId == null && set != null && i < set.length && set[i];
                icons[i] = configured ? R.drawable.ic_p_check : R.drawable.ic_p_tune;
                if (!configured) {
                    shown[i] = labels[i];
                    continue;
                }
                android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder(labels[i]).append("\n");
                int start = b.length();
                b.append(c.getText(R.string.auto_cfg_some_set));
                b.setSpan(new android.text.style.RelativeSizeSpan(0.87f), start, b.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                b.setSpan(new android.text.style.ForegroundColorSpan(secondary), start, b.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                shown[i] = b;
            }
            PlusDialogs.actions(c, page.pageIcon(), page.pageColor(),
                    modeId == null ? page.getString(R.string.auto_cfg_choose)
                            : page.getString(R.string.auto_cfg_mode_choose, modeName),
                    shown, icons, -1, which -> ((SettingsActivity) page.requireActivity()).openPage(
                            AutoConfigPage.of(pkgs[which], labels[which], modeId, modeName)));
        };
        if (helper != null) {
            helper.inBackground(FeatAuto.CFG_APPS, null, show);
        } else {
            Bundle r = page.work(FeatAuto.CFG_APPS, null);
            if (r != null && r.getBoolean("ok")) show.done(r);
        }
    }

    // ---- powers ----

    static int scopeLabel(String scope) {
        switch (scope) {
            case "delegation-package-access":
                return R.string.auto_scope_package_access;
            case "delegation-permission-grant":
                return R.string.auto_scope_permission_grant;
            case "delegation-app-restrictions":
                return R.string.auto_scope_app_restrictions;
            case "delegation-cert-install":
                return R.string.auto_scope_cert_install;
            case "delegation-block-uninstall":
                return R.string.auto_scope_block_uninstall;
            case "delegation-enable-system-app":
                return R.string.auto_scope_enable_system_app;
            case "delegation-install-existing-package":
                return R.string.auto_scope_install_existing;
            case "delegation-keep-uninstalled-packages":
                return R.string.auto_scope_keep_uninstalled;
            case "delegation-cert-selection":
                return R.string.auto_scope_cert_selection;
            default:
                return 0;
        }
    }

    private String scopeSummary(String[] scopes) {
        if (scopes == null || scopes.length == 0) return getString(R.string.plus_none_chosen);
        List<String> names = new ArrayList<>();
        for (String s : scopes) names.add(scopeLabel(s) == 0 ? s : getString(scopeLabel(s)));
        return String.join("\n", names);
    }

    private void editPowers(String pkg, String label, String[] current) {
        List<String> scopes = FeatAuto.availableScopes();
        Set<String> had = new HashSet<>(current == null ? new ArrayList<>() : Arrays.asList(current));
        String[] names = new String[scopes.size()];
        boolean[] checked = new boolean[scopes.size()];
        for (int i = 0; i < scopes.size(); i++) {
            names[i] = getString(scopeLabel(scopes.get(i)));
            checked[i] = had.contains(scopes.get(i));
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(getString(R.string.auto_powers_for, label))
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    List<String> chosen = new ArrayList<>(), added = new ArrayList<>();
                    for (int i = 0; i < scopes.size(); i++) {
                        if (!checked[i]) continue;
                        chosen.add(scopes.get(i));
                        if (!had.contains(scopes.get(i))) added.add(getString(scopeLabel(scopes.get(i))));
                    }
                    Runnable apply = () -> {
                        work(FeatAuto.DELEGATE, args("package", pkg, "scopes", chosen.toArray(new String[0])));
                        refresh();
                    };
                    // Handing out a power needs a clear yes; taking powers back does not
                    if (added.isEmpty()) apply.run();
                    else confirm(getString(R.string.auto_powers_confirm_title, label),
                            getString(R.string.auto_powers_confirm, label, String.join("\n", added)),
                            getString(R.string.auto_powers_confirm_yes), apply);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- sharing ----

    private void shareMode() {
        Bundle r = work(PlusCommands.MODES_LIST, null);
        ArrayList<Bundle> modes = r == null || r.getParcelableArrayList("modes") == null
                ? new ArrayList<>() : r.getParcelableArrayList("modes");
        if (modes.isEmpty()) {
            message(getString(R.string.auto_share_mode), getString(R.string.modes_none_yet));
            return;
        }
        String[] names = new String[modes.size()];
        for (int i = 0; i < names.length; i++) names[i] = modes.get(i).getString("name");
        chooseOne(getString(R.string.auto_share_mode), names, -1, which -> shareModeCode(this, modes.get(which)));
    }

    // A mode's code. When the mode changes app settings, asks first whether they go in the code:
    // they can hold accounts or server addresses.
    static void shareModeCode(PlusPage page, Bundle mode) {
        String[] filtered = mode.getStringArray("filterPackages");
        if (filtered == null || filtered.length == 0) {
            exportMode(page, mode, false);
            return;
        }
        new AlertDialog.Builder(page.requireContext())
                .setTitle(mode.getString("name"))
                .setMessage(page.getResources().getQuantityString(R.plurals.auto_share_filters_ask,
                        filtered.length, filtered.length))
                .setPositiveButton(R.string.auto_share_filters_leave_out, (d, w) -> exportMode(page, mode, false))
                .setNeutralButton(R.string.auto_share_filters_include, (d, w) -> exportMode(page, mode, true))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void exportMode(PlusPage page, Bundle mode, boolean withFilters) {
        Bundle code = page.work(FeatAuto.SETUP_EXPORT, args("kind", "mode", "id", mode.getString("id"),
                "withFilters", withFilters, "fromUi", true));
        if (code != null && code.getBoolean("ok")) showCode(page, mode.getString("name"), code.getString("code"));
    }

    private void shareRule() {
        Bundle r = work(PlusCommands.R_LIST, null);
        ArrayList<Bundle> rules = r == null || r.getParcelableArrayList("rules") == null
                ? new ArrayList<>() : r.getParcelableArrayList("rules");
        if (rules.isEmpty()) {
            message(getString(R.string.auto_share_rule), getString(R.string.rules_none));
            return;
        }
        Bundle m = workQuiet(PlusCommands.MODES_LIST, null);
        ArrayList<Bundle> modes = m == null || m.getParcelableArrayList("modes") == null
                ? new ArrayList<>() : m.getParcelableArrayList("modes");
        List<App> apps = workApps();
        String[] names = new String[rules.size()];
        for (int i = 0; i < names.length; i++) names[i] = RulesPage.describe(requireContext(), rules.get(i), modes, apps);
        chooseOne(getString(R.string.auto_share_rule), names, -1, which -> {
            Bundle code = work(FeatAuto.SETUP_EXPORT, args("kind", "rule", "id", rules.get(which).getString("id")));
            if (code != null && code.getBoolean("ok")) showCode(this, names[which], code.getString("code"));
        });
    }

    private void shareFolder() {
        Bundle fl = main(FeatAuto.M_FOLDERS, null);
        ArrayList<Bundle> list = new ArrayList<>();
        if (fl != null && fl.getParcelableArrayList("folders") != null) {
            for (Bundle f : fl.<Bundle>getParcelableArrayList("folders")) {
                if (!AutoFolders.ALL.equals(f.getString("id"))) list.add(f);
            }
        }
        if (list.isEmpty()) {
            message(getString(R.string.auto_share_folder), getString(R.string.auto_folder_none));
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = list.get(i).getString("name");
        chooseOne(getString(R.string.auto_share_folder), names, -1, which -> {
            Bundle code = main(FeatAuto.M_SETUP_EXPORT, args("id", list.get(which).getString("id")));
            if (code != null && code.getBoolean("ok")) showCode(this, names[which], code.getString("code"));
        });
    }

    // The code as a QR code for a friend's camera, with buttons to copy or send the text
    static void showCode(PlusPage page, String title, String code) {
        Context c = page.requireContext();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ListStyle.dp(c, 20);
        box.setPadding(pad, pad / 2, pad, 0);
        boolean[][] modules = QrCode.encode(code);
        if (modules != null) {
            ImageView image = new ImageView(c);
            image.setImageBitmap(QrCode.bitmap(modules, ListStyle.dp(c, 260)));
            image.setAdjustViewBounds(true);
            image.setContentDescription(page.getString(R.string.auto_share_qr));
            box.addView(image, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        TextView text = new TextView(c);
        text.setText(modules != null ? page.getString(R.string.auto_share_code_desc)
                : page.getString(R.string.auto_share_code_long));
        text.setPadding(0, pad / 2, 0, 0);
        box.addView(text);
        new AlertDialog.Builder(c)
                .setTitle(title)
                .setView(box)
                .setPositiveButton(R.string.auto_share_send, (d, w) -> {
                    Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, code);
                    page.expectReturn();
                    page.startActivity(Intent.createChooser(send, title));
                })
                .setNeutralButton(R.string.auto_share_copy, (d, w) -> {
                    ClipboardManager clipboard = c.getSystemService(ClipboardManager.class);
                    clipboard.setPrimaryClip(ClipData.newPlainText("Shelter", code));
                    page.toast(page.getString(R.string.auto_share_copied));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void importSetup() {
        String clip = "";
        try {
            ClipboardManager clipboard = requireContext().getSystemService(ClipboardManager.class);
            ClipData data = clipboard.getPrimaryClip();
            if (data != null && data.getItemCount() > 0 && data.getItemAt(0).getText() != null) {
                String t = data.getItemAt(0).getText().toString();
                if (AutoShare.decode(t) != null) clip = t.trim();
            }
        } catch (RuntimeException e) {
            // Nothing to paste
        }
        input(getString(R.string.auto_share_import), getString(R.string.auto_share_import_hint), clip, false, code -> {
            JSONObject o = AutoShare.decode(code);
            if (o == null) {
                message(getString(R.string.auto_share_import), getString(R.string.auto_share_not_code));
                return;
            }
            String kind = o.optString("kind");
            JSONObject d = o.optJSONObject("data");
            String what;
            switch (kind) {
                case "mode":
                    importMode(code, d);
                    return;
                case "folder":
                    int folderApps = d.optJSONArray("apps") == null ? 0 : d.optJSONArray("apps").length();
                    what = getResources().getQuantityString(R.plurals.auto_share_is_folder_n, folderApps,
                            d.optString("name"), folderApps);
                    break;
                case "rule":
                    what = getString(R.string.auto_share_is_rule);
                    break;
                default:
                    message(getString(R.string.auto_share_import), getString(R.string.auto_share_not_code));
                    return;
            }
            confirm(getString(R.string.auto_share_import), what, getString(R.string.auto_share_import_yes), () -> {
                if ("folder".equals(kind)) {
                    importDone(main(FeatAuto.M_SETUP_IMPORT, args("code", code)), R.string.auto_share_done_folder);
                    return;
                }
                // While a kids mode is on, only the owner may add a rule (asOwner asks)
                asOwner(FeatAuto.SETUP_IMPORT, args("code", code),
                        r -> importDone(r, R.string.auto_share_done_rule));
            });
        });
    }

    // An import went through: say so and show it
    private void importDone(Bundle r, int doneText) {
        if (r == null || !r.getBoolean("ok") || !isAdded()) return;
        message(getString(R.string.auto_share_import), getString(doneText));
        refresh();
    }

    // A mode's code may bring more than its apps: a schedule, kids mode, phone settings and app
    // settings. Each is shown here and only added if ticked. The schedule, kids mode and app
    // settings start unticked, the way imported rules start paused: nothing from someone else's
    // code switches on by itself.
    private void importMode(String code, JSONObject d) {
        Context c = requireContext();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ListStyle.dp(c, 20);
        box.setPadding(pad, pad / 2, pad, 0);
        JSONArray apps = d.optJSONArray("apps");
        TextView intro = new TextView(c);
        int modeApps = apps == null ? 0 : apps.length();
        intro.setText(getResources().getQuantityString(R.plurals.auto_share_is_mode_n, modeApps, d.optString("name"), modeApps));
        box.addView(intro);

        int minute = d.optInt("minute", -1), days = d.optInt("days", 0x7f);
        boolean hasSchedule = minute >= 0 && minute < 24 * 60 && days != 0;
        boolean hasKids = d.optBoolean("kids", false);
        String phone = ModesPage.phoneSummary(this, d.optString("phone", ""));
        String filters = describeFilters(d.optString("filters", ""));
        if (hasSchedule || hasKids || phone != null || filters != null) {
            TextView more = new TextView(c);
            more.setText(R.string.auto_share_mode_extras);
            more.setPadding(0, pad / 2, 0, 0);
            box.addView(more);
        }
        CheckBox scheduleBox = !hasSchedule ? null : check(box, getString(R.string.auto_share_with_schedule,
                getString(R.string.modes_scheduled_at, timeOfDay(minute), ModesPage.days(this, days))), false);
        CheckBox kidsBox = !hasKids ? null : check(box, getString(R.string.auto_share_with_kids), false);
        CheckBox phoneBox = phone == null ? null : check(box, getString(R.string.auto_share_with_phone, phone), true);
        CheckBox filterBox = filters == null ? null : check(box, getString(R.string.auto_share_with_filters, filters), false);
        if (filterBox != null) {
            TextView warn = new TextView(c);
            warn.setText(R.string.auto_share_filters_warning);
            warn.setPadding(0, pad / 4, 0, 0);
            box.addView(warn);
        }
        ScrollView scroll = new ScrollView(c);
        scroll.addView(box);
        new AlertDialog.Builder(c)
                .setTitle(R.string.auto_share_import)
                .setView(scroll)
                .setPositiveButton(R.string.auto_share_import_yes, (dialog, w) ->
                        // While a kids mode is on, only the owner may add a mode (asOwner asks)
                        asOwner(FeatAuto.SETUP_IMPORT, args("code", code,
                                "withSchedule", scheduleBox != null && scheduleBox.isChecked(),
                                "withKids", kidsBox != null && kidsBox.isChecked(),
                                "withPhone", phoneBox != null && phoneBox.isChecked(),
                                "withFilters", filterBox != null && filterBox.isChecked()), r -> {
                            if (r == null || !r.getBoolean("ok") || !isAdded()) return;
                            String done = getResources().getQuantityString(R.plurals.auto_share_done_mode_n,
                                    r.getInt("appsInCode"), r.getString("name"), r.getInt("apps"), r.getInt("appsInCode"));
                            String[] leftOut = r.getStringArray("leftOut");
                            if (leftOut != null && leftOut.length > 0) {
                                List<String> parts = new ArrayList<>();
                                for (String s : leftOut) parts.add(partName(s));
                                done += "\n\n" + getString(R.string.auto_share_left_out, ShortText.join(requireContext(), parts));
                            }
                            message(getString(R.string.auto_share_import), done);
                            refresh();
                        }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static CheckBox check(LinearLayout box, String text, boolean checked) {
        CheckBox cb = new CheckBox(box.getContext());
        cb.setText(text);
        cb.setChecked(checked);
        box.addView(cb);
        return cb;
    }

    // The app settings in a mode's code, an app a line with every value written out, so that the
    // user sees exactly what would be set ("Chrome: ProxyMode = fixed_servers; ..."). null: none.
    private String describeFilters(String json) {
        JSONObject all;
        try {
            all = json == null || json.isEmpty() ? null : new JSONObject(json);
        } catch (JSONException e) {
            all = null;
        }
        if (all == null || all.length() == 0) return null;
        List<App> apps = workApps();
        List<String> lines = new ArrayList<>();
        Iterator<String> pkgs = all.keys();
        while (pkgs.hasNext()) {
            String pkg = pkgs.next();
            JSONObject f = all.optJSONObject(pkg);
            List<String> values = new ArrayList<>();
            if (f != null) {
                Iterator<String> keys = f.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    String v = String.valueOf(f.opt(k));
                    if (v.length() > 80) v = v.substring(0, 77) + "...";
                    values.add(k + " = " + v);
                }
            }
            lines.add("• " + labelOf(apps, pkg) + ": " + String.join("; ", values));
        }
        return String.join("\n", lines);
    }

    private String partName(String key) {
        switch (key) {
            case "schedule":
                return getString(R.string.auto_share_part_schedule);
            case "kids":
                return getString(R.string.auto_share_part_kids);
            case "phone":
                return getString(R.string.auto_share_part_phone);
            case "filters":
                return getString(R.string.auto_share_part_filters);
            default:
                return key;
        }
    }
}
