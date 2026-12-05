package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatGuide;
import net.typeblog.shelter.plus.GuidePacks;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

// One country or trip pack: its apps and where they are, applying and undoing it, its checks
public class GuidePackPage extends PlusPage {
    static GuidePackPage of(String id) {
        GuidePackPage page = new GuidePackPage();
        Bundle a = new Bundle();
        a.putString("pack", id);
        page.setArguments(a);
        return page;
    }

    private GuidePacks.Pack pack() {
        return GuidePacks.find(getArguments() == null ? null : getArguments().getString("pack"));
    }

    @Override
    protected int getTitle() {
        GuidePacks.Pack p = pack();
        return p == null ? R.string.guide_packs : p.title;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_guide;
    }

    @Override
    protected int pageIcon() {
        GuidePacks.Pack p = pack();
        return p != null && p.trip != null ? R.drawable.ic_p_flight : R.drawable.ic_p_language;
    }

    // An active trip is never folded away
    private boolean mTripActive = false;

    @Override
    protected int[] openSections() {
        return mTripActive ? new int[]{R.string.guide_pack_apps, R.string.guide_pack_setup, R.string.guide_trip_section}
                : new int[]{R.string.guide_pack_apps, R.string.guide_pack_setup};
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.guide_trip_section) {
            return getString(mTripActive ? R.string.guide_trip_now : R.string.plus_off);
        }
        if (section == R.string.guide_pack_vpn || section == R.string.guide_pack_id_check) {
            // The checks' rows are titled with their result: "NFC is on · The camera can be used"
            List<CharSequence> titles = new ArrayList<>();
            for (int i = 0; i < category.getPreferenceCount(); i++) {
                Preference p = category.getPreference(i);
                if (p.isVisible() && !TextUtils.isEmpty(p.getTitle())) titles.add(p.getTitle());
            }
            return titles.isEmpty() ? null : TextUtils.join(" · ", titles);
        }
        return null;
    }

    private static String roleText(PlusPage page, int role) {
        switch (role) {
            case GuidePacks.MESSENGER:
                return page.getString(R.string.guide_role_messenger);
            case GuidePacks.SERVICE:
                return page.getString(R.string.guide_role_service);
            case GuidePacks.STORE:
                return page.getString(R.string.guide_role_store);
            case GuidePacks.ID:
                return page.getString(R.string.guide_role_id);
            case GuidePacks.INERT:
                return page.getString(R.string.guide_role_inert);
            default:
                return page.getString(R.string.guide_role_travel);
        }
    }

    // Read off the main thread: the pack's state in the work profile, and for each app that is not
    // there, its package in the personal profile (looking by name reads every app's name)
    private Bundle mStatus;
    private String[] mPersonal;
    private boolean mLoading;

    private void load(GuidePacks.Pack pack) {
        if (mLoading) return;
        mLoading = true;
        Context context = requireContext().getApplicationContext();
        new Thread(() -> {
            Bundle s = workQuiet(FeatGuide.PACK, args("pack", pack.id));
            String[] personal = new String[pack.apps.length];
            String[] pkgs = s == null ? null : s.getStringArray("packages");
            if (s != null && s.getBoolean("ok")) {
                GuidePacks.Lookup lookup = GuidePacks.Lookup.personal(context);
                for (int i = 0; i < pack.apps.length; i++) {
                    if (pkgs != null && i < pkgs.length && !pkgs[i].isEmpty()) continue;
                    personal[i] = GuidePacks.resolve(context, pack.apps[i], lookup);
                }
            }
            new Handler(Looper.getMainLooper()).post(() -> {
                mLoading = false;
                // An empty answer shows "not reachable"
                mStatus = s == null ? new Bundle() : s;
                mPersonal = personal;
                // Rebuilds the rows and arranges the page again (states of folded sections)
                refresh();
            });
        }).start();
    }

    @Override
    protected void build(PreferenceScreen screen) {
        GuidePacks.Pack pack = pack();
        if (pack == null) return;
        // The pack in one line; its full text behind Learn more
        HeroPreference hero = hero(screen, getText(pack.summary), getText(pack.text));
        Bundle s = mStatus;
        if (s == null) {
            text(screen, getString(R.string.guide_loading));
            load(pack);
            return;
        }
        // The next rebuild (after a change) reads again
        mStatus = null;
        String[] personal = mPersonal;
        if (!s.getBoolean("ok")) {
            text(screen, getString(R.string.work_profile_unreachable));
            return;
        }
        mTripActive = pack.trip != null && s.getBoolean("tripActive");

        // ---- the apps, and where they are ----
        PreferenceCategory apps = section(screen, R.string.guide_pack_apps);
        String[] pkgs = s.getStringArray("packages");
        boolean[] frozen = s.getBooleanArray("frozen");
        int[] refused = s.getIntArray("refused");
        int inWork = 0;
        for (int i = 0; i < pack.apps.length; i++) {
            GuidePacks.App app = pack.apps[i];
            // The app's name in this language where it has one ("Anti-fraud app")
            String name = app.displayName(requireContext());
            String pkg = pkgs != null && i < pkgs.length ? pkgs[i] : "";
            if (!pkg.isEmpty()) {
                inWork++;
                StringBuilder state = new StringBuilder(getString(R.string.guide_pack_in_work));
                if (frozen[i]) state.append(" · ").append(getString(R.string.guide_pack_frozen));
                if (refused[i] > 0) state.append(" · ").append(getResources().getQuantityString(R.plurals.guide_pack_refused, refused[i], refused[i]));
                state.append('\n').append(roleText(this, app.role));
                mark(item(apps, name, state.toString(), R.drawable.ic_p_work, null), MARK_OK);
                continue;
            }
            // Not in the work profile: in the personal one? Then it can be cloned.
            String mine = personal != null && i < personal.length ? personal[i] : null;
            if (mine != null) {
                item(apps, name, getString(R.string.guide_pack_clone), R.drawable.ic_p_dual,
                        () -> CloneHelper.cloneWithChecks(this, Arrays.asList(mine), (ok, failed) -> CloneHelper.report(this, ok, failed)));
            } else if (app.firstPackage() != null) {
                String store = app.firstPackage();
                item(apps, name, getString(R.string.guide_pack_get), R.drawable.ic_p_download,
                        () -> GuideUi.openWorkStore(this, store));
            } else {
                item(apps, name, getString(R.string.guide_pack_get_manual), R.drawable.ic_p_download, null);
            }
        }
        String[] extras = s.getStringArray("extras");
        ArrayList<String> extraLabels = s.getStringArrayList("extraLabels");
        for (int i = 0; extras != null && i < extras.length; i++) {
            String pkg = extras[i];
            String label = extraLabels != null && i < extraLabels.size() ? extraLabels.get(i) : pkg;
            mark(item(apps, label, getString(R.string.guide_pack_extra, roleText(this, pack.extraRole)),
                    R.drawable.ic_p_work, () -> confirm(label, getString(R.string.guide_pack_extra_remove), getString(R.string.guide_pack_extra_remove_yes), () -> {
                        work(FeatGuide.PACK_ADD, args("pack", pack.id, "package", pkg, "on", false));
                        refresh();
                    })), MARK_OK);
        }
        // The state on top: how many of its apps are there, set up or not, trip on or not
        if (pack.apps.length > 0) {
            CharSequence state = getResources().getQuantityString(R.plurals.guide_pack_found, pack.apps.length,
                    inWork, pack.apps.length);
            if (s.getBoolean("applied")) state = TextUtils.concat(state, " · ", getString(R.string.guide_pack_applied_short));
            if (mTripActive) state = TextUtils.concat(state, " · ", getString(R.string.guide_trip_on_short));
            hero.status(state, mTripActive ? HeroPreference.TONE_WARN : HeroPreference.TONE_NORMAL);
        } else if (mTripActive) {
            hero.status(getString(R.string.guide_trip_now), HeroPreference.TONE_WARN);
        }
        item(apps, R.string.guide_pack_add, R.string.guide_pack_add_desc, R.drawable.ic_p_apps,
                () -> pickOneWorkApp(getString(R.string.guide_pack_add), pkg -> {
                    work(FeatGuide.PACK_ADD, args("pack", pack.id, "package", pkg, "on", true));
                    refresh();
                }));

        // ---- applying it ----
        PreferenceCategory setup = section(screen, R.string.guide_pack_setup);
        boolean applied = s.getBoolean("applied");
        item(setup, getString(applied ? R.string.guide_pack_apply_again : R.string.guide_pack_apply),
                applied ? getString(R.string.guide_pack_applied_at, GuideUi.time(requireContext(), s.getLong("appliedAt")))
                        : getString(R.string.guide_pack_apply_desc), R.drawable.ic_p_quarantine, () -> apply(pack));
        if (applied) {
            item(setup, R.string.guide_pack_undo, R.string.guide_pack_undo_desc, R.drawable.ic_p_undo, () ->
                    confirm(getString(R.string.guide_pack_undo), getString(R.string.guide_pack_undo_confirm),
                            getString(R.string.guide_pack_undo_yes), () -> {
                                Bundle r = work(FeatGuide.PACK_UNDO, args("pack", pack.id));
                                if (r != null && r.getBoolean("ok")) {
                                    int count = r.getInt("count");
                                    toast(count == 0 ? getString(R.string.guide_pack_undone_none)
                                            : getResources().getQuantityString(R.plurals.guide_pack_undone, count, count));
                                }
                                refresh();
                            }));
            if (!s.getBoolean("usageAccess")) {
                item(setup, R.string.guide_pack_usage, R.string.guide_pack_usage_desc, R.string.guide_pack_usage_desc_short,
                        R.drawable.ic_p_stats, () -> requestWorkAccess("usage", R.string.access_usage_close, this::refresh));
            }
        }

        // ---- checks ----
        if (pack.vpnCheck) buildVpnCheck(section(screen, R.string.guide_pack_vpn), s);
        if (pack.nfcCheck) buildIdCheck(section(screen, R.string.guide_pack_id_check), s);
        if (pack.trip != null) buildTrip(section(screen, R.string.guide_trip_section), pack, s);
        if ("cn".equals(pack.id)) {
            // Straight to the tile's own settings on the packs page
            PreferenceCategory tile = section(screen, R.string.guide_inspect_section);
            tile.getExtras().putInt(EXTRA_ICON, R.drawable.ic_p_widgets);
            item(tile, R.string.guide_inspect_add, R.string.guide_pack_cn_tile, R.drawable.ic_p_widgets,
                    () -> openSection((SettingsActivity) requireActivity(), GuidePacksPage.class, R.string.guide_inspect_section));
        }
    }

    private void apply(GuidePacks.Pack pack) {
        List<String> options = new ArrayList<>(Arrays.asList(getString(R.string.guide_pack_opt_refuse),
                getString(R.string.guide_pack_opt_freeze)));
        if (pack.hasDomains()) options.add(getString(R.string.guide_pack_opt_trackers));
        boolean[] checked = new boolean[options.size()];
        checked[0] = true;
        checked[1] = true;
        new AlertDialog.Builder(requireContext())
                .setCustomTitle(dialogTitle(getString(R.string.guide_pack_apply)))
                .setMultiChoiceItems(options.toArray(new String[0]), checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(R.string.guide_pack_apply_yes, (d, w) -> {
                    Bundle r = work(FeatGuide.PACK_APPLY, args("pack", pack.id, "refuse", checked[0], "freeze", checked[1],
                            "trackers", checked.length > 2 && checked[2]));
                    if (r == null || !r.getBoolean("ok")) return;
                    int count = r.getInt("count");
                    String text = count == 0 ? getString(R.string.guide_pack_applied_none)
                            : getResources().getQuantityString(R.plurals.guide_pack_applied, count, count);
                    if (checked.length > 2 && checked[2]) text += "\n\n" + getString(R.string.guide_pack_trackers_note);
                    if (checked[1] && !r.getBoolean("usageAccess") && count > 0) {
                        text += "\n\n" + getString(R.string.guide_pack_usage_desc);
                    }
                    message(getString(pack.title), text);
                    refresh();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void buildVpnCheck(PreferenceCategory cat, Bundle s) {
        boolean any = false;
        String alwaysOn = s.getString("alwaysOnVpn", "");
        // Each row is titled with its result; the mark says good or worth a look
        if (!alwaysOn.isEmpty()) {
            any = true;
            mark(item(cat, getString(R.string.guide_vpn_always_on, s.getString("alwaysOnVpnLabel", alwaysOn)),
                    getString(R.string.guide_vpn_always_on_desc), R.drawable.ic_p_network,
                    () -> ((SettingsActivity) requireActivity()).openPage(new WorkSettingsFragments.NetworkFragment())), MARK_WARN);
        }
        if (s.getBoolean("filterOn")) {
            any = true;
            mark(item(cat, getString(R.string.guide_vpn_filter), getString(R.string.guide_vpn_filter_desc),
                    R.drawable.ic_p_dns, () -> ((SettingsActivity) requireActivity()).openPage(new WorkSettingsFragments.NetworkFragment())),
                    MARK_WARN);
        } else if (s.getBoolean("vpnActive") && alwaysOn.isEmpty()) {
            any = true;
            mark(item(cat, getString(R.string.guide_vpn_active), getString(R.string.guide_vpn_active_desc),
                    R.drawable.ic_p_network, () -> GuideUi.openWorkScreen(this, "home", null)), MARK_WARN);
        }
        if (!any) {
            mark(item(cat, getString(R.string.guide_vpn_none), getString(R.string.guide_vpn_none_desc),
                    R.drawable.ic_p_network, null), MARK_OK);
        }
    }

    private void buildIdCheck(PreferenceCategory cat, Bundle s) {
        if (!s.getBoolean("hasNfc")) {
            mark(item(cat, getString(R.string.guide_nfc_none), getString(R.string.guide_nfc_none_desc),
                    R.drawable.ic_p_android, null), MARK_WARN);
        } else if (!s.getBoolean("nfcOn")) {
            mark(item(cat, getString(R.string.guide_nfc_off), getString(R.string.guide_nfc_off_desc), R.drawable.ic_p_android, () -> {
                expectReturn();
                try {
                    startActivity(new Intent(Settings.ACTION_NFC_SETTINGS));
                } catch (RuntimeException e) {
                    startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS));
                }
            }), MARK_WARN);
        } else {
            mark(item(cat, getString(R.string.guide_nfc_ok), getString(R.string.guide_nfc_ok_desc),
                    R.drawable.ic_p_android, null), MARK_OK);
        }
        if (s.getBoolean("cameraBlocked")) {
            mark(item(cat, getString(R.string.guide_camera_blocked), getString(R.string.guide_camera_blocked_desc),
                    R.drawable.ic_p_privacy, () -> ((SettingsActivity) requireActivity()).openPage(new WorkSettingsFragments.PrivacyFragment())),
                    MARK_WARN);
        } else if (s.getBoolean("cameraRefused")) {
            mark(item(cat, getString(R.string.guide_camera_refused), getString(R.string.guide_camera_refused_desc),
                    R.drawable.ic_p_privacy, () -> ((SettingsActivity) requireActivity()).openPage(new PermissionsPage())),
                    MARK_WARN);
        } else {
            mark(item(cat, getString(R.string.guide_camera_ok), null, R.drawable.ic_p_privacy, null), MARK_OK);
        }
    }

    private void buildTrip(PreferenceCategory cat, GuidePacks.Pack pack, Bundle s) {
        boolean active = s.getBoolean("tripActive");
        boolean auto = s.getBoolean("tripAuto");
        String country = s.getString("tripCountry", "");
        String home = s.getString("homeCountry", "");
        String here = s.getString("networkCountry", "");
        note(cat, getString(R.string.guide_trip_intro));
        toggle(cat, R.string.guide_trip_now, R.string.guide_trip_now_desc, R.drawable.ic_p_unfreeze, active, value -> {
            Bundle r = work(value ? FeatGuide.TRIP_START : FeatGuide.TRIP_END, args("pack", pack.id));
            return r != null && r.getBoolean("ok");
        });
        toggle(cat, getString(R.string.guide_trip_auto), getString(R.string.guide_trip_auto_desc,
                        country.isEmpty() ? "?" : country(country), home.isEmpty() ? "?" : country(home)),
                R.drawable.ic_p_automation, auto, value -> {
                    if (value && country.isEmpty()) {
                        message(getString(R.string.guide_trip_auto), getString(R.string.guide_trip_country_first));
                        return false;
                    }
                    Bundle r = work(FeatGuide.TRIP_AUTO, args("pack", pack.id, "on", value));
                    if (r == null || !r.getBoolean("ok")) return false;
                    getListView().post(this::refresh);
                    return true;
                });
        item(cat, getString(R.string.guide_trip_country), country.isEmpty() ? getString(R.string.plus_none_chosen) : country(country),
                R.drawable.ic_p_language, () -> input(getString(R.string.guide_trip_country), getString(R.string.guide_trip_code_hint),
                        country, false, text -> {
                            work(FeatGuide.TRIP_AUTO, args("pack", pack.id, "on", auto, "country", text));
                            refresh();
                        }));
        item(cat, getString(R.string.guide_trip_home), getString(R.string.guide_trip_home_desc,
                        home.isEmpty() ? getString(R.string.plus_none_chosen) : country(home),
                        here.isEmpty() ? getString(R.string.guide_unknown) : country(here)),
                R.drawable.ic_p_home, () -> input(getString(R.string.guide_trip_home), getString(R.string.guide_trip_code_hint),
                        home.isEmpty() ? here : home, false, text -> {
                            work(FeatGuide.TRIP_AUTO, args("pack", pack.id, "on", auto, "home", text));
                            refresh();
                        }));
    }

    // "China (CN)"
    private static String country(String code) {
        String name = new Locale("", code.toUpperCase(Locale.ROOT)).getDisplayCountry();
        return name.isEmpty() || name.equalsIgnoreCase(code) ? code.toUpperCase(Locale.ROOT)
                : name + " (" + code.toUpperCase(Locale.ROOT) + ")";
    }
}
