package net.typeblog.shelter.ui;

import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.util.DebugLog;

import java.util.ArrayList;

// The buttons on the Plus tab's status card
final class QuickActions {
    private QuickActions() {
    }

    private static MainActivity main(Fragment f) {
        return f.getActivity() instanceof MainActivity ? (MainActivity) f.getActivity() : null;
    }

    static IShelterService workOf(Fragment f) {
        if (f.getActivity() instanceof MainActivity) return ((MainActivity) f.getActivity()).getService(true);
        if (f.getActivity() instanceof SettingsActivity) return ((SettingsActivity) f.getActivity()).getWorkService();
        return null;
    }

    static Bundle call(Fragment f, String method, Bundle args) {
        IShelterService work = workOf(f);
        if (work == null) return null;
        try {
            Bundle result = work.call(method, args == null ? new Bundle() : args);
            if (result != null && !result.getBoolean("ok") && f.getContext() != null) {
                Toast.makeText(f.getContext(), f.getString(R.string.command_failed, result.getString("error")),
                        Toast.LENGTH_LONG).show();
            }
            return result;
        } catch (Exception e) {
            DebugLog.e("Quick action " + method + " failed", e);
            return null;
        }
    }

    private static void refresh(Fragment f) {
        if (f instanceof HubFragment) ((HubFragment) f).refreshSummary();
        if (f instanceof PlusPage) ((PlusPage) f).refresh();
        MainActivity main = main(f);
        if (main != null) main.refreshLists();
    }

    static void freezeAll(Fragment f) {
        if (f.getContext() == null) return;
        Intent intent = new Intent(DummyActivity.PUBLIC_FREEZE_ALL);
        intent.setComponent(new ComponentName(f.requireContext(), DummyActivity.class));
        f.startActivity(intent);
    }

    static void unfreezeAll(Fragment f) {
        MainActivity main = main(f);
        if (main == null) return;
        // Comes back when the work profile has unfrozen the apps: the count read next is the new one
        MainMenuActions.unfreezeAll(main);
        refresh(f);
    }

    static void focus(Fragment f) {
        if (f.getContext() == null) return;
        Bundle state = call(f, PlusCommands.F_GET, null);
        if (state != null && state.getLong("focusUntil") > 0) {
            PlusDialogs.card(f.requireContext(), R.drawable.ic_p_focus, f.getString(R.string.focus_running_title),
                            f.getString(R.string.focus_running_desc,
                                    android.text.format.DateFormat.getTimeFormat(f.requireContext())
                                            .format(new java.util.Date(state.getLong("focusUntil")))))
                    .setPositiveButton(R.string.focus_stop, (d, w) -> {
                        call(f, PlusCommands.F_END, null);
                        refresh(f);
                    })
                    .setNegativeButton(R.string.focus_keep, null)
                    .show();
            return;
        }
        final int[] minutes = {15, 25, 45, 60, 90, 120};
        String[] labels = new String[minutes.length];
        for (int i = 0; i < minutes.length; i++) labels[i] = PlusDialogs.duration(f.requireContext(), minutes[i]);
        PlusDialogs.tiles(f.requireContext(), R.drawable.ic_p_focus, f.getString(R.string.focus_session_start),
                f.getString(R.string.focus_session_start_desc), labels, which -> {
                    Bundle args = new Bundle();
                    args.putInt("minutes", minutes[which]);
                    Bundle result = call(f, PlusCommands.F_START, args);
                    if (result != null && result.getBoolean("ok") && f.getContext() != null) {
                        int frozen = result.getInt("frozen");
                        Toast.makeText(f.getContext(), f.getResources().getQuantityString(R.plurals.focus_started_n,
                                frozen, frozen, labels[which]), Toast.LENGTH_LONG).show();
                    }
                    refresh(f);
                });
    }

    static void chooseMode(Fragment f) {
        if (f.getContext() == null) return;
        Bundle result = call(f, PlusCommands.MODES_LIST, null);
        ArrayList<Bundle> modes = result == null ? null : result.getParcelableArrayList("modes");
        if (modes == null || modes.isEmpty()) {
            new AlertDialog.Builder(f.requireContext())
                    .setTitle(R.string.modes_title)
                    .setMessage(R.string.modes_none_yet)
                    .setPositiveButton(R.string.modes_create, (d, w) -> {
                        MainActivity main = main(f);
                        if (main != null) main.openPage("net.typeblog.shelter.ui.ModesPage", null);
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return;
        }
        String current = result.getString("current", "");
        String[] labels = new String[modes.size() + 1];
        int checked = 0;
        labels[0] = f.getString(R.string.modes_none);
        for (int i = 0; i < modes.size(); i++) {
            labels[i + 1] = modes.get(i).getString("name");
            if (current.equals(modes.get(i).getString("id"))) checked = i + 1;
        }
        new AlertDialog.Builder(f.requireContext())
                .setTitle(R.string.modes_switch_title)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    d.dismiss();
                    String id = which == 0 ? "" : modes.get(which - 1).getString("id");
                    ModesPage.switchTo(f, id);
                    refresh(f);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}
