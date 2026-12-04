package net.typeblog.shelter.ui;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.Base64;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatSafety;
import net.typeblog.shelter.plus.Features;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.plus.SafetyMain;
import net.typeblog.shelter.services.ServiceCommands;
import net.typeblog.shelter.util.DebugLog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// When someone else holds your phone (FeatSafety): border mode, panic, theft triggers, intruder
// alert, duress code, repair-shop mode, hiding, the dial code, travel mode, the dead-man's switch
// and the cover name. Every action here is a command of FeatSafety (also for automation apps).
public class SafetyPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_safety;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_quarantine;
    }

    private ActivityResultLauncher<String> mSaveCopy;
    private ActivityResultLauncher<String[]> mOpenCopy;
    // The packed file waiting to be saved as a copy
    private byte[] mPackToSave = null;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        mSaveCopy = registerForActivityResult(new ActivityResultContracts.CreateDocument("application/octet-stream"),
                this::onSaveCopy);
        mOpenCopy = registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onOpenCopy);
        super.onCreate(savedInstanceState);
    }

    // A command of the personal side
    private Bundle main(String method, Bundle args) {
        Bundle r = Features.handleMain(requireContext(), method, args == null ? new Bundle() : args);
        if (r != null && !r.getBoolean("ok", false)) toast(r.getString("error", ""));
        return r;
    }

    private String when(long t) {
        return FeatSafety.time(requireContext(), t);
    }

    @Override
    protected void build(PreferenceScreen screen) {
        Bundle w = work(FeatSafety.GET, args("fromUi", true));
        if (w == null || !w.getBoolean("ok")) {
            text(screen, getString(R.string.plus_work_unreachable));
            return;
        }
        // The duress code and panic apps need to know whether the work profile has a lock of its
        // own, for the moments the quiet way into it is not open (SafetyMain.respond)
        SafetyMain.noteWorkLock(w.getBoolean("separateLock"));
        Bundle m = main(FeatSafety.M_GET, null);
        if (m == null) m = new Bundle();
        List<App> apps = workApps();
        text(screen, getString(R.string.safety_intro));

        // ---- after an emergency ----
        String[] frozen = w.getStringArray("frozenBySafety");
        if (frozen != null && frozen.length > 0) {
            PreferenceCategory back = section(screen, R.string.safety_hidden_now);
            String reason = w.getString("reaction", "");
            String title = reason.isEmpty() ? getString(R.string.safety_hidden_now_title, frozen.length)
                    : getString(R.string.safety_hidden_by, FeatSafety.reasonText(requireContext(), reason),
                    when(w.getLong("reactionTime")));
            item(back, title, getString(R.string.safety_hidden_back_desc, frozen.length), R.drawable.ic_p_unfreeze, () ->
                    confirm(getString(R.string.safety_hidden_back), getString(R.string.safety_hidden_back_confirm,
                            labels(apps, new HashSet<>(Arrays.asList(frozen)), 6)), getString(R.string.safety_hidden_back), () -> {
                        work(FeatSafety.RESTORE, null);
                        refresh();
                    }));
        }

        // ---- what "hide the apps" means ----
        PreferenceCategory what = section(screen, R.string.safety_apps);
        Set<String> chosen = new HashSet<>(Arrays.asList(nonNull(w.getStringArray("protectedApps"))));
        item(what, getString(R.string.safety_apps_title), w.getBoolean("allApps")
                ? getString(R.string.safety_apps_all) : labels(apps, chosen, 4), R.drawable.ic_p_hidden, () -> chooseApps(chosen));
        text(what, getString(R.string.safety_apps_desc));

        buildBorder(section(screen, R.string.safety_border), w);
        buildPanic(section(screen, R.string.safety_panic), m);
        buildTheft(section(screen, R.string.safety_theft), w);
        buildIntruder(section(screen, R.string.safety_intruder), w, m);
        buildDuress(section(screen, R.string.safety_duress), m);
        buildRepair(section(screen, R.string.safety_repair), w, m);
        buildHideAgain(section(screen, R.string.safety_hide_again), w, m, apps);
        buildDial(section(screen, R.string.safety_dial), m);
        buildTravel(section(screen, R.string.safety_travel), m);
        buildDeadman(section(screen, R.string.safety_deadman), w);
        buildCover(section(screen, R.string.safety_cover), w);
    }

    // After the current click has been handled
    private void later(Runnable r) {
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            if (isAdded()) r.run();
        });
    }

    private static String[] nonNull(String[] a) {
        return a == null ? new String[0] : a;
    }

    private void chooseApps(Set<String> chosen) {
        String[] options = {getString(R.string.safety_apps_all), getString(R.string.safety_apps_choose)};
        chooseOne(getString(R.string.safety_apps_title), options, chosen.isEmpty() ? 0 : 1, which -> {
            if (which == 0) {
                work(FeatSafety.APPS, args("packages", new String[0]));
                refresh();
                return;
            }
            pickWorkApps(getString(R.string.safety_apps_choose), chosen, picked -> {
                work(FeatSafety.APPS, args("packages", picked.toArray(new String[0])));
                refresh();
            });
        });
    }

    // ---- border and protest mode ----
    private void buildBorder(PreferenceCategory s, Bundle w) {
        if (w.getBoolean("border")) {
            item(s, getString(R.string.safety_border_on, when(w.getLong("borderSince"))),
                    getString(R.string.safety_border_end_desc), R.drawable.ic_p_unfreeze, () ->
                            confirm(getString(R.string.safety_border_end), getString(R.string.safety_border_end_confirm),
                                    getString(R.string.safety_border_end), () -> {
                                        Bundle r = work(FeatSafety.BORDER_END, null);
                                        if (succeeded(r)) toast(getString(R.string.safety_back_count, r.getInt("count")));
                                        refresh();
                                    }));
        } else {
            item(s, R.string.safety_border_start, R.string.safety_border_start_desc, R.drawable.ic_p_lock, () ->
                    confirm(getString(R.string.safety_border_start), getString(R.string.safety_border_confirm),
                            getString(R.string.safety_border_go), () -> {
                                Bundle r = work(FeatSafety.BORDER_START, args("freeze", true, "lock", true));
                                if (!succeeded(r)) return;
                                ArrayList<String> failed = r.getStringArrayList("failed");
                                String text = getString(R.string.safety_border_started, r.getInt("count"));
                                if (failed != null && !failed.isEmpty()) {
                                    text += "\n\n" + getString(R.string.safety_border_partly, String.join(", ", failed));
                                }
                                message(getString(R.string.safety_border), text);
                                refresh();
                            }));
        }
        text(s, getString(R.string.safety_border_desc));
    }

    // ---- panic ----
    private void buildPanic(PreferenceCategory s, Bundle m) {
        item(s, R.string.safety_panic_now, R.string.safety_panic_now_desc, R.drawable.ic_p_freeze, () ->
                confirm(getString(R.string.safety_panic_now), getString(R.string.safety_panic_now_confirm),
                        getString(R.string.safety_panic_now_go), () -> {
                            if (succeeded(work(FeatSafety.PANIC, args("level", "freeze")))) refresh();
                        }));
        String app = m.getString("panicApp", "");
        String response = m.getString("panicResponse", "freeze");
        item(s, getString(R.string.safety_panic_apps), app.isEmpty() ? getString(R.string.safety_panic_apps_none)
                : getString(R.string.safety_panic_apps_connected, appLabel(app)), R.drawable.ic_p_link, app.isEmpty() ? null : () ->
                confirm(getString(R.string.safety_panic_disconnect), getString(R.string.safety_panic_disconnect_confirm, appLabel(app)),
                        getString(R.string.safety_panic_disconnect), () -> {
                            main(FeatSafety.M_PANIC_RESPONSE, args("disconnect", true));
                            refresh();
                        }));
        final String[] values = {"lock", "freeze", "wipe"};
        String[] labels = {getString(R.string.safety_panic_response_lock), getString(R.string.safety_panic_response_freeze),
                getString(R.string.safety_panic_response_wipe)};
        int current = Arrays.asList(values).indexOf(response);
        item(s, getString(R.string.safety_panic_response), labels[Math.max(0, current)], R.drawable.ic_p_tune, () ->
                chooseOne(getString(R.string.safety_panic_response), labels, current, which -> {
                    Runnable set = () -> {
                        main(FeatSafety.M_PANIC_RESPONSE, args("response", values[which]));
                        refresh();
                    };
                    if ("wipe".equals(values[which])) {
                        confirm(getString(R.string.safety_wipe_title), getString(R.string.safety_wipe_panic_confirm),
                                getString(R.string.safety_wipe_yes), set);
                    } else {
                        set.run();
                    }
                }));
        text(s, getString(R.string.safety_panic_desc));
    }

    private String appLabel(String pkg) {
        try {
            android.content.pm.PackageManager pm = requireContext().getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    // ---- theft and seizure ----
    private void buildTheft(PreferenceCategory s, Bundle w) {
        text(s, getString(R.string.safety_theft_intro));
        toggle(s, R.string.safety_theft_sim, R.string.safety_theft_sim_desc, R.drawable.ic_p_sms,
                w.getBoolean("theftSim"), v -> theft("sim", v));
        toggle(s, R.string.safety_theft_airplane, R.string.safety_theft_airplane_desc, R.drawable.ic_p_network,
                w.getBoolean("theftAirplane"), v -> theft("airplane", v));
        toggle(s, R.string.safety_theft_usb, R.string.safety_theft_usb_desc, R.drawable.ic_p_android,
                w.getBoolean("theftUsb"), v -> theft("usb", v));
        final int[] values = {0, 3, 5, 10};
        int unlocks = w.getInt("theftUnlocks");
        String[] labels = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            labels[i] = values[i] == 0 ? getString(R.string.safety_off) : getString(R.string.safety_theft_unlocks_n, values[i]);
        }
        int current = -1;
        for (int i = 0; i < values.length; i++) if (values[i] == unlocks) current = i;
        final int checked = current;
        item(s, getString(R.string.safety_theft_unlocks), unlocks == 0 ? getString(R.string.safety_off)
                : getString(R.string.safety_theft_unlocks_n, unlocks), R.drawable.ic_p_lock, () ->
                chooseOne(getString(R.string.safety_theft_unlocks), labels, checked, which -> {
                    work(FeatSafety.THEFT, args("unlocks", values[which]));
                    refresh();
                }));
        text(s, getString(R.string.safety_theft_desc));
    }

    private boolean theft(String key, boolean value) {
        return succeeded(work(FeatSafety.THEFT, args(key, value)));
    }

    // ---- intruder alert ----
    private void buildIntruder(PreferenceCategory s, Bundle w, Bundle m) {
        toggle(s, R.string.safety_intruder_on, R.string.safety_intruder_on_desc, R.drawable.ic_p_privacy,
                w.getBoolean("intruder") || m.getBoolean("intruder"), v -> {
                    if (!succeeded(work(FeatSafety.INTRUDER, args("on", v)))) return false;
                    main(FeatSafety.M_INTRUDER, args("on", v));
                    if (v) ensureNotifications(null);
                    return true;
                });
        List<String[]> entries = intruders(w.getString("intruders", "[]"), m.getString("intruders", "[]"));
        String summary = entries.isEmpty() ? getString(R.string.safety_intruder_none)
                : getString(R.string.safety_intruder_count, entries.size(), entries.get(0)[0]);
        item(s, getString(R.string.safety_intruder_log), summary, R.drawable.ic_p_history, entries.isEmpty() ? null : () -> {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < entries.size() && i < 40; i++) {
                b.append(entries.get(i)[0]).append("\n").append(entries.get(i)[1]).append("\n\n");
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.safety_intruder_log)
                    .setMessage(b.toString().trim())
                    .setPositiveButton(android.R.string.ok, null)
                    .setNeutralButton(R.string.safety_intruder_clear, (d, x) ->
                            confirm(getString(R.string.safety_intruder_clear), getString(R.string.safety_intruder_clear_confirm),
                                    getString(R.string.safety_intruder_clear), () -> {
                                        work(FeatSafety.INTRUDER_CLEAR, null);
                                        main(FeatSafety.M_INTRUDER_CLEAR, null);
                                        refresh();
                                    }))
                    .show();
        });
        text(s, getString(R.string.safety_intruder_desc));
    }

    // Newest first: {time, what}
    private List<String[]> intruders(String workJson, String mainJson) {
        List<Object[]> all = new ArrayList<>();
        for (String json : new String[]{workJson, mainJson}) {
            try {
                JSONArray a = new JSONArray(json);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject e = a.optJSONObject(i);
                    if (e != null) all.add(new Object[]{e.optLong("t"), e.optString("src"), e.optInt("n", 1)});
                }
            } catch (org.json.JSONException e) {
                // Nothing readable
            }
        }
        Collections.sort(all, (a, b) -> Long.compare((Long) b[0], (Long) a[0]));
        List<String[]> out = new ArrayList<>();
        for (Object[] e : all) {
            String src = (String) e[1];
            int what = "lock".equals(src) ? R.string.safety_intruder_src_lock
                    : "calc".equals(src) ? R.string.safety_intruder_src_calc : R.string.safety_intruder_src_unlock;
            String text = getString(what);
            if ((Integer) e[2] > 1) text += " " + getString(R.string.safety_intruder_times, (Integer) e[2]);
            out.add(new String[]{when((Long) e[0]), text});
        }
        return out;
    }

    // ---- duress code ----
    private void buildDuress(PreferenceCategory s, Bundle m) {
        if (!m.getBoolean("calculatorCode")) {
            item(s, R.string.safety_duress_calc_first, R.string.safety_duress_calc_first_desc, R.drawable.ic_p_calculator,
                    () -> ((SettingsActivity) requireActivity()).openPage(new LookPage()));
        } else {
            boolean set = m.getBoolean("duressSet");
            item(s, getString(R.string.safety_duress_code), getString(set ? R.string.safety_duress_code_set
                    : R.string.safety_duress_code_unset), R.drawable.ic_p_calculator, () -> {
                if (!set) {
                    askDuress();
                    return;
                }
                String[] options = {getString(R.string.safety_duress_change), getString(R.string.safety_duress_remove)};
                chooseOne(getString(R.string.safety_duress_code), options, -1, which -> {
                    if (which == 0) {
                        askDuress();
                    } else {
                        main(FeatSafety.M_DURESS, args("code", ""));
                        refresh();
                    }
                });
            });
            boolean wipe = m.getBoolean("duressWipe");
            String[] labels = {getString(R.string.safety_panic_response_freeze), getString(R.string.safety_panic_response_wipe)};
            item(s, getString(R.string.safety_duress_does), labels[wipe ? 1 : 0], R.drawable.ic_p_tune, () ->
                    chooseOne(getString(R.string.safety_duress_does), labels, wipe ? 1 : 0, which -> {
                        if (which == 1) {
                            confirm(getString(R.string.safety_wipe_title), getString(R.string.safety_wipe_duress_confirm),
                                    getString(R.string.safety_wipe_yes), () -> {
                                        main(FeatSafety.M_DURESS, args("wipe", true));
                                        refresh();
                                    });
                        } else {
                            main(FeatSafety.M_DURESS, args("wipe", false));
                            refresh();
                        }
                    }));
        }
        text(s, getString(R.string.safety_duress_desc));
    }

    private void askDuress() {
        input(getString(R.string.safety_duress_code), getString(R.string.safety_duress_hint), "", true, code -> {
            if (code.isEmpty()) return;
            Bundle r = Features.handleMain(requireContext(), FeatSafety.M_DURESS, args("code", code));
            if (r != null && !r.getBoolean("ok")) {
                message(getString(R.string.safety_duress_code), r.getString("error", ""));
                return;
            }
            refresh();
        });
    }

    // ---- repair-shop mode ----
    private void buildRepair(PreferenceCategory s, Bundle w, Bundle m) {
        if (w.getBoolean("repair")) {
            item(s, getString(R.string.safety_repair_on, when(w.getLong("repairSince"))),
                    getString(R.string.safety_repair_end_desc), R.drawable.ic_p_unfreeze, () -> {
                        Bundle r = work(FeatSafety.REPAIR_END, null);
                        if (m.getBoolean("iconHidden")) main(FeatSafety.M_HIDE_ICON, args("on", false));
                        if (succeeded(r)) toast(getString(R.string.safety_back_count, r.getInt("count")));
                        refresh();
                    });
        } else {
            boolean canHide = m.getBoolean("dialCode") && m.getBoolean("dialTested");
            item(s, R.string.safety_repair_start, R.string.safety_repair_start_desc, R.drawable.ic_p_settings, () ->
                    confirm(getString(R.string.safety_repair_start), getString(canHide ? R.string.safety_repair_confirm_icon
                                    : R.string.safety_repair_confirm, m.getString("dialNumber", "")),
                            getString(R.string.safety_repair_go), () -> {
                                Bundle r = work(FeatSafety.REPAIR_START, null);
                                if (!succeeded(r)) return;
                                if (canHide) main(FeatSafety.M_HIDE_ICON, args("on", true));
                                message(getString(R.string.safety_repair), getString(R.string.safety_repair_started,
                                        r.getInt("count")));
                                refresh();
                            }));
        }
        text(s, getString(R.string.safety_repair_desc));
    }

    // ---- hide again when you leave ----
    private void buildHideAgain(PreferenceCategory s, Bundle w, Bundle m, List<App> apps) {
        toggle(s, R.string.safety_recents, R.string.safety_recents_desc, R.drawable.ic_p_hidden, m.getBoolean("recents"),
                v -> succeeded(main(FeatSafety.M_RECENTS, args("on", v))));
        Set<String> again = new HashSet<>(Arrays.asList(nonNull(w.getStringArray("hideAgain"))));
        item(s, getString(R.string.safety_hide_again_apps), again.isEmpty() ? getString(R.string.plus_none_chosen)
                : labels(apps, again, 4), R.drawable.ic_p_freeze, () ->
                pickWorkApps(getString(R.string.safety_hide_again_apps), again, picked -> {
                    Bundle r = work(FeatSafety.HIDE_AGAIN, args("packages", picked.toArray(new String[0])));
                    if (succeeded(r) && !picked.isEmpty() && !r.getBoolean("usageAccess")) {
                        requestWorkAccess("usage", R.string.safety_hide_again_access, this::refresh);
                    }
                    refresh();
                }));
        if (!again.isEmpty() && !w.getBoolean("usageAccess")) {
            item(s, R.string.focus_access_give, R.string.safety_hide_again_access, R.drawable.ic_p_privacy,
                    () -> requestWorkAccess("usage", R.string.safety_hide_again_access, this::refresh));
        }
        text(s, getString(R.string.safety_hide_again_desc));
    }

    // ---- dial code ----
    private void buildDial(PreferenceCategory s, Bundle m) {
        String number = m.getString("dialNumber", "");
        boolean on = m.getBoolean("dialCode");
        toggle(s, getString(R.string.safety_dial_on, number), getString(R.string.safety_dial_on_desc), R.drawable.ic_p_link,
                on, v -> {
                    if (!succeeded(main(FeatSafety.M_DIAL, args("on", v)))) return false;
                    if (v) {
                        ensureNotifications(() -> message(getString(R.string.safety_dial),
                                getString(R.string.safety_dial_try, number)));
                    }
                    // The rows below depend on it
                    later(this::refresh);
                    return true;
                });
        if (on) {
            text(s, getString(m.getBoolean("dialTested") ? R.string.safety_dial_tested : R.string.safety_dial_untested, number));
            boolean tested = m.getBoolean("dialTested");
            toggle(s, getString(R.string.safety_icon_hide), getString(tested ? R.string.safety_icon_hide_desc
                    : R.string.safety_icon_needs_dial), R.drawable.ic_p_hidden, m.getBoolean("iconHidden"), v -> {
                if (!v) return succeeded(main(FeatSafety.M_HIDE_ICON, args("on", false)));
                if (!tested) {
                    message(getString(R.string.safety_icon_hide), getString(R.string.safety_icon_needs_dial));
                    return false;
                }
                confirm(getString(R.string.safety_icon_hide), getString(R.string.safety_icon_hide_confirm, number),
                        getString(R.string.safety_icon_hide_go), () -> {
                            main(FeatSafety.M_HIDE_ICON, args("on", true));
                            refresh();
                        });
                return false;
            });
        }
        text(s, getString(R.string.safety_dial_desc));
    }

    // ---- travel mode ----
    private void buildTravel(PreferenceCategory s, Bundle m) {
        text(s, getString(R.string.safety_travel_intro));
        if (m.getBoolean("travel")) {
            item(s, getString(R.string.safety_travel_packed, when(m.getLong("travelTime"))),
                    getString(R.string.safety_travel_packed_desc, m.getInt("travelApps")), R.drawable.ic_p_files, null);
        }
        boolean packed = m.getBoolean("travel");
        long packedAt = m.getLong("travelTime");
        item(s, R.string.safety_travel_pack, R.string.safety_travel_pack_desc, R.drawable.ic_p_download,
                () -> pack(packed, packedAt));
        item(s, R.string.safety_travel_delete_profile, R.string.safety_travel_delete_profile_desc, R.drawable.ic_p_delete,
                () -> ((SettingsActivity) requireActivity()).openPage(new WorkSettingsFragments.SecurityFragment()));
        if (m.getBoolean("travel")) {
            item(s, R.string.safety_travel_unpack, R.string.safety_travel_unpack_desc, R.drawable.ic_p_history,
                    () -> askPass(false, pass -> unpack(pass, null)));
        }
        item(s, R.string.safety_travel_unpack_copy, R.string.safety_travel_unpack_copy_desc, R.drawable.ic_p_files, () -> {
            expectReturn();
            mOpenCopy.launch(new String[]{"*/*"});
        });
        if (m.getBoolean("travel")) {
            item(s, R.string.safety_travel_forget, R.string.safety_travel_forget_desc, R.drawable.ic_p_delete, () ->
                    confirm(getString(R.string.safety_travel_forget), getString(R.string.safety_travel_forget_confirm),
                            getString(R.string.safety_travel_forget), () -> {
                                main(FeatSafety.M_TRAVEL_DELETE, null);
                                refresh();
                            }));
        }
    }

    // A passphrase, twice when packing
    private void askPass(boolean twice, StringAction done) {
        Context context = requireContext();
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        EditText first = new EditText(context);
        first.setHint(R.string.safety_travel_pass);
        first.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(first);
        EditText second = new EditText(context);
        if (twice) {
            second.setHint(R.string.safety_travel_pass_again);
            second.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
            box.addView(second);
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.safety_travel_pass)
                .setMessage(twice ? R.string.safety_travel_pass_desc : R.string.safety_travel_pass_enter)
                .setView(box)
                .setPositiveButton(android.R.string.ok, (d, x) -> {
                    String pass = first.getText().toString();
                    if (twice && !pass.equals(second.getText().toString())) {
                        message(getString(R.string.safety_travel_pass), getString(R.string.safety_travel_pass_differ));
                        return;
                    }
                    if (twice && pass.length() < 8) {
                        message(getString(R.string.safety_travel_pass), getString(R.string.safety_travel_pass_short));
                        return;
                    }
                    done.done(pass);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // packed: a packed file exists already, which this replaces (said in the question)
    private void pack(boolean packed, long packedAt) {
        String text = getString(R.string.safety_travel_pack_confirm);
        if (packed) text += "\n\n" + getString(R.string.safety_travel_pack_replaces, when(packedAt));
        confirm(getString(R.string.safety_travel_pack), text,
                getString(R.string.safety_travel_pack_go), () -> askPass(true, pass -> {
                    // Read from the work profile now; the slow part (the key) runs in the background
                    List<App> apps = workApps();
                    String[] pkgs = new String[apps.size()], labels = new String[apps.size()];
                    for (int i = 0; i < apps.size(); i++) {
                        pkgs[i] = apps.get(i).pkg;
                        labels[i] = apps.get(i).label;
                    }
                    // fromUi: Shelter's own page gets every Plus setting, the private ones too
                    // (they go into a file only the passphrase opens)
                    Bundle plus = workQuiet(PlusCommands.EXPORT, args("fromUi", true));
                    Bundle policies = workQuiet(ServiceCommands.GET_POLICIES, null);
                    String policiesJson = "";
                    try {
                        if (succeeded(policies)) {
                            policiesJson = net.typeblog.shelter.util.SettingsBackup.bundleToJson(policies.getBundle("policies")).toString();
                        }
                    } catch (org.json.JSONException e) {
                        // Without the policies
                    }
                    Bundle a = args("passphrase", pass, "packages", pkgs, "labels", labels,
                            "plus", succeeded(plus) ? plus.getString("json", "") : "", "policies", policiesJson,
                            "replace", true);
                    runSlow(FeatSafety.M_TRAVEL_PACK, a, r -> {
                        mPackToSave = r.getString("pack") == null ? null : Base64.decode(r.getString("pack"), Base64.NO_WRAP);
                        new AlertDialog.Builder(requireContext())
                                .setTitle(R.string.safety_travel_pack)
                                .setMessage(getString(R.string.safety_travel_packed_done, r.getInt("count")))
                                .setPositiveButton(R.string.safety_travel_save_copy, (d, x) -> {
                                    expectReturn();
                                    mSaveCopy.launch("shelter-travel.pack");
                                })
                                .setNegativeButton(android.R.string.ok, null)
                                .show();
                        refresh();
                    });
                }));
    }

    private void onSaveCopy(Uri uri) {
        byte[] pack = mPackToSave;
        mPackToSave = null;
        if (uri == null || pack == null) return;
        try (OutputStream out = requireContext().getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IllegalStateException("Cannot write the file");
            out.write(pack);
            toast(getString(R.string.safety_travel_saved));
        } catch (Exception e) {
            DebugLog.e("Travel mode: could not save a copy", e);
            toast(getString(R.string.command_failed, e.toString()));
        }
    }

    private void onOpenCopy(Uri uri) {
        if (uri == null) return;
        final String pack;
        try (InputStream in = requireContext().getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("Cannot open the file");
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > -1) {
                bytes.write(buffer, 0, n);
                if (bytes.size() > 4 * 1024 * 1024) throw new IllegalStateException("Too large");
            }
            pack = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            message(getString(R.string.safety_travel), getString(R.string.safety_travel_bad));
            return;
        }
        askPass(false, pass -> unpack(pass, pack));
    }

    private interface BundleAction {
        void done(Bundle result);
    }

    // Commands of the personal side that take a moment (deriving the key): in the background,
    // with a spinner, then back here
    private void runSlow(String method, Bundle a, BundleAction done) {
        final android.app.ProgressDialog progress = new android.app.ProgressDialog(requireContext());
        progress.setMessage(getString(R.string.safety_working));
        progress.setCancelable(false);
        progress.show();
        final Context app = requireContext().getApplicationContext();
        final android.app.Activity activity = requireActivity();
        new Thread(() -> {
            Bundle r;
            try {
                r = Features.handleMain(app, method, a);
            } catch (RuntimeException e) {
                r = PlusCommands.error(e.toString());
            }
            final Bundle result = r;
            activity.runOnUiThread(() -> {
                try {
                    progress.dismiss();
                } catch (RuntimeException e) {
                    // The window is gone
                }
                if (!isAdded()) return;
                if (result == null || !result.getBoolean("ok")) {
                    message(getString(R.string.safety_travel), result == null ? "" : result.getString("error", ""));
                    return;
                }
                done.done(result);
            });
        }).start();
    }

    private void unpack(String pass, String pack) {
        // fromUi: this page gets every setting back, the private ones too (other apps do not)
        Bundle a = pack == null ? args("passphrase", pass, "fromUi", true)
                : args("passphrase", pass, "pack", pack, "fromUi", true);
        runSlow(FeatSafety.M_TRAVEL_OPEN, a, r -> rebuild(r));
    }

    // After the trip: settings back, apps cloned from the personal side, a list of the rest
    private void rebuild(Bundle r) {
        String[] pkgs = nonNull(r.getStringArray("packages"));
        String[] labels = nonNull(r.getStringArray("labels"));
        // What the work profile has already, system apps included
        Set<String> there = new HashSet<>();
        for (App a : workApps()) there.add(a.pkg);
        Bundle installed = workQuiet(PlusCommands.INSTALLED, args("packages", pkgs));
        if (installed != null && installed.getStringArray("packages") != null) {
            there.addAll(Arrays.asList(installed.getStringArray("packages")));
        }
        List<String> clone = new ArrayList<>(), missing = new ArrayList<>(), signIn = new ArrayList<>();
        android.content.pm.PackageManager pm = requireContext().getPackageManager();
        for (int i = 0; i < pkgs.length; i++) {
            String label = i < labels.length ? labels[i] : pkgs[i];
            signIn.add(label);
            if (there.contains(pkgs[i])) continue;
            try {
                pm.getApplicationInfo(pkgs[i], 0);
                clone.add(pkgs[i]);
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                missing.add(label + " (" + pkgs[i] + ")");
            }
        }
        String plus = r.getString("plus", "");
        String policies = r.getString("policies", "");
        StringBuilder b = new StringBuilder(getString(R.string.safety_travel_rebuild_plan, clone.size(), missing.size()));
        if (!missing.isEmpty()) b.append("\n\n").append(getString(R.string.safety_travel_rebuild_missing)).append("\n")
                .append(String.join("\n", missing));
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.safety_travel_rebuild)
                .setMessage(b.toString())
                .setPositiveButton(R.string.safety_travel_rebuild_go, (d, x) -> restoreSettings(plus, policies, settings -> {
                    if (!isAdded()) return;
                    if (clone.isEmpty()) {
                        checklist(settings, new ArrayList<>(), signIn);
                    } else {
                        CloneHelper.cloneWithChecks(this, clone, (ok, failed) -> checklist(settings, failed, signIn));
                    }
                }))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // The last step: what could not be copied, and where to sign in again
    private void checklist(int settings, List<String> failed, List<String> signIn) {
        if (!isAdded()) return;
        StringBuilder b = new StringBuilder();
        if (!failed.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (String p : failed) names.add(CloneHelper.label(requireContext(), p));
            b.append(getString(R.string.safety_travel_not_copied, String.join(", ", names))).append("\n\n");
        }
        b.append(getString(R.string.safety_travel_checklist, settings)).append("\n\n").append(String.join("\n", signIn));
        message(getString(R.string.safety_travel_rebuild), b.toString());
        refresh();
    }

    private interface CountAction {
        void done(int count);
    }

    // The Plus settings first: while a kids mode is on, plus.import needs the owner, so the
    // phone's lock is asked for (asOwner). If it is not answered, the rebuild stops here, before
    // anything was changed. Then the policies, then done with the number restored.
    private void restoreSettings(String plus, String policies, CountAction done) {
        if (plus.isEmpty()) {
            done.done(restorePolicies(policies));
            return;
        }
        asOwner(PlusCommands.IMPORT, args("json", plus), r -> {
            if (!isAdded()) return;
            int count = succeeded(r) ? r.getInt("count") : 0;
            done.done(count + restorePolicies(policies));
        });
    }

    private int restorePolicies(String policies) {
        int count = 0;
        if (policies.isEmpty()) return count;
        try {
            JSONObject p = new JSONObject(policies);
            for (String key : net.typeblog.shelter.util.ProfilePolicies.ALL) {
                if (!p.has(key)) continue;
                if (succeeded(workQuiet(ServiceCommands.SET_POLICY, args("key", key, "value", p.getBoolean(key))))) count++;
            }
        } catch (org.json.JSONException e) {
            DebugLog.e("Travel mode: could not read the policies", e);
        }
        return count;
    }

    // ---- dead-man's switch ----
    private void buildDeadman(PreferenceCategory s, Bundle w) {
        final int[] values = {0, 2, 3, 7, 14, 30};
        int days = w.getInt("deadmanDays");
        boolean wipe = w.getBoolean("deadmanWipe");
        String[] labels = new String[values.length];
        int current = -1;
        for (int i = 0; i < values.length; i++) {
            labels[i] = values[i] == 0 ? getString(R.string.safety_off) : getString(R.string.safety_days, values[i]);
            if (values[i] == days) current = i;
        }
        final int checked = current;
        item(s, getString(R.string.safety_deadman_days), days == 0 ? getString(R.string.safety_off)
                : getString(R.string.safety_days, days), R.drawable.ic_p_schedule, () ->
                chooseOne(getString(R.string.safety_deadman_days), labels, checked, which -> {
                    work(FeatSafety.DEADMAN, args("days", values[which]));
                    refresh();
                }));
        if (days > 0) {
            String[] actions = {getString(R.string.safety_panic_response_freeze), getString(R.string.safety_panic_response_wipe)};
            item(s, getString(R.string.safety_deadman_then), actions[wipe ? 1 : 0], R.drawable.ic_p_tune, () ->
                    chooseOne(getString(R.string.safety_deadman_then), actions, wipe ? 1 : 0, which -> {
                        if (which == 1) {
                            confirm(getString(R.string.safety_wipe_title), getString(R.string.safety_wipe_deadman_confirm, days),
                                    getString(R.string.safety_wipe_yes), () -> {
                                        work(FeatSafety.DEADMAN, args("days", days, "wipe", true));
                                        refresh();
                                    });
                        } else {
                            work(FeatSafety.DEADMAN, args("days", days, "wipe", false));
                            refresh();
                        }
                    }));
        }
        text(s, getString(R.string.safety_deadman_desc));
    }

    // ---- cover name ----
    private void buildCover(PreferenceCategory s, Bundle w) {
        String name = w.getString("coverName", "");
        item(s, getString(R.string.safety_cover_name), name.isEmpty() ? getString(R.string.safety_cover_none) : name,
                R.drawable.ic_p_work, () ->
                        input(getString(R.string.safety_cover_name), getString(R.string.safety_cover_hint), name, false, text -> {
                            Bundle r = work(FeatSafety.COVER_NAME, args("name", text));
                            if (succeeded(r)) refresh();
                        }));
        text(s, getString(R.string.safety_cover_desc));
    }
}
