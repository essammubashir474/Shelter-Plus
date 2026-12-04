package net.typeblog.shelter.ui;

import android.content.ComponentName;
import android.os.Build;
import android.os.Bundle;

import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatGuide;
import net.typeblog.shelter.plus.GuidePacks;
import net.typeblog.shelter.plus.GuideTile;
import net.typeblog.shelter.util.LocalStorageManager;

// Country and trip packs (ideas 86-89) and the inspection tile (87)
public class GuidePacksPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.guide_packs;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_help;
    }

    @Override
    protected void build(PreferenceScreen screen) {
        text(screen, getString(R.string.guide_packs_intro));
        Bundle list = workQuiet(FeatGuide.PACKS, null);
        if (list == null || !list.getBoolean("ok")) {
            text(screen, getString(R.string.work_profile_unreachable));
            return;
        }
        String[] ids = list.getStringArray("packs");
        int[] found = list.getIntArray("found");
        boolean[] applied = list.getBooleanArray("applied");
        boolean[] trips = list.getBooleanArray("tripActive");
        PreferenceCategory countries = section(screen, R.string.guide_packs_countries);
        PreferenceCategory travel = section(screen, R.string.guide_packs_trips);
        for (int i = 0; ids != null && i < ids.length; i++) {
            GuidePacks.Pack pack = GuidePacks.find(ids[i]);
            if (pack == null) continue;
            StringBuilder state = new StringBuilder(getString(pack.summary)).append('\n');
            if (pack.apps.length > 0) {
                state.append(getString(R.string.guide_pack_found, found[i], pack.apps.length));
            } else {
                state.append(getString(R.string.guide_pack_found_custom, found[i]));
            }
            if (applied[i]) state.append(" · ").append(getString(R.string.guide_pack_applied_short));
            if (trips[i]) state.append(" · ").append(getString(R.string.guide_trip_on_short));
            final String id = pack.id;
            item(pack.trip != null ? travel : countries, getString(pack.title), state.toString(),
                    pack.trip != null ? R.drawable.ic_p_wifi : R.drawable.ic_p_language,
                    () -> ((SettingsActivity) requireActivity()).openPage(GuidePackPage.of(id)));
        }

        // ---- the inspection tile ----
        PreferenceCategory tile = section(screen, R.string.guide_inspect_section);
        text(tile, getString(R.string.guide_inspect_intro));
        String app = list.getString("inspectApp", "");
        String label = app.isEmpty() ? "" : labelOf(workApps(), app);
        // A pack may have chosen the app in the work profile: keep the tile's subtitle in step
        if (!label.equals(LocalStorageManager.getInstance().getString(GuideTile.PREF_LABEL, ""))) {
            LocalStorageManager.getInstance().setString(GuideTile.PREF_LABEL, label);
            refreshTile();
        }
        item(tile, getString(R.string.guide_inspect_app), app.isEmpty() ? getString(R.string.plus_none_chosen) : label,
                R.drawable.ic_p_apps, () -> pickOneWorkApp(getString(R.string.guide_inspect_app), pkg -> {
                    Bundle r = work(FeatGuide.INSPECT_APP, args("package", pkg));
                    if (r == null || !r.getBoolean("ok")) return;
                    LocalStorageManager.getInstance().setString(GuideTile.PREF_LABEL, r.getString("label", ""));
                    refreshTile();
                    refresh();
                }));
        if (!app.isEmpty()) {
            item(tile, R.string.guide_inspect_now, R.string.guide_inspect_now_desc, R.drawable.ic_p_unfreeze, () -> {
                expectReturn();
                FeatGuide.runInWork(requireActivity(), FeatGuide.INSPECT, new Bundle());
            });
            item(tile, R.string.guide_inspect_clear, 0, R.drawable.ic_p_delete, () -> {
                work(FeatGuide.INSPECT_APP, args("package", ""));
                LocalStorageManager.getInstance().setString(GuideTile.PREF_LABEL, "");
                refreshTile();
                refresh();
            });
        }
        if (Build.VERSION.SDK_INT >= 33) {
            item(tile, R.string.guide_inspect_add, R.string.guide_inspect_add_desc, R.drawable.ic_p_widgets, this::addTile);
        } else {
            text(tile, getString(R.string.guide_inspect_add_manual));
        }
    }

    private void refreshTile() {
        try {
            android.service.quicksettings.TileService.requestListeningState(requireContext(),
                    new ComponentName(requireContext(), GuideTile.class));
        } catch (RuntimeException e) {
            // The tile has not been added
        }
    }

    // Android 13: offer the tile in the system's own "add this tile" dialog
    private void addTile() {
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            android.app.StatusBarManager sbm = requireContext().getSystemService(android.app.StatusBarManager.class);
            sbm.requestAddTileService(new ComponentName(requireContext(), GuideTile.class), getString(R.string.guide_tile),
                    android.graphics.drawable.Icon.createWithResource(requireContext(), R.drawable.ic_tile_unfreeze_all),
                    requireContext().getMainExecutor(), result -> {
                        if (result == android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED && isAdded()) {
                            toast(getString(R.string.guide_inspect_added_already));
                        }
                    });
        } catch (RuntimeException e) {
            message(getString(R.string.guide_inspect_add), getString(R.string.guide_inspect_add_manual));
        }
    }
}
