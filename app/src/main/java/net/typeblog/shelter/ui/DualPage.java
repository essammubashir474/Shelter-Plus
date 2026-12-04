package net.typeblog.shelter.ui;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.CodeRelay;
import net.typeblog.shelter.util.LocalStorageManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// A second account of the same app (features 14-19)
public class DualPage extends PlusPage {
    public static final String PREF_NICK_PREFIX = "plus_nick_";

    @Override
    protected int getTitle() {
        return R.string.hub_dual;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_dual;
    }

    // Ready-made sets: category title, packages. Only what is installed in the personal profile
    // is offered.
    static final Object[][] SETS = {
            {R.string.dual_set_messaging, new String[]{"com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger",
                    "org.thunderdog.challegram", "com.viber.voip", "jp.naver.line.android", "com.tencent.mm",
                    "com.imo.android.imoim", "org.thoughtcrime.securesms", "com.facebook.orca", "com.discord",
                    "com.snapchat.android", "com.kakao.talk", "ru.oneme.app", "com.vkontakte.android"}},
            {R.string.dual_set_social, new String[]{"com.instagram.android", "com.facebook.katana", "com.twitter.android",
                    "com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "com.linkedin.android", "com.reddit.frontpage",
                    "com.pinterest", "com.instagram.barcelona", "com.tinder", "com.bumble.app"}},
            {R.string.dual_set_driver, new String[]{"com.ubercab.driver", "com.careem.adma", "com.bolt.driver",
                    "com.grabtaxi.driver2", "com.deliveroo.driverapp", "com.ubercab.eats", "com.talabat.rider",
                    "in.swiggy.deliveryapp", "com.zomato.delivery", "com.indriver.driver", "com.didiglobal.driver"}},
            {R.string.dual_set_games, new String[]{"com.supercell.clashofclans", "com.supercell.clashroyale",
                    "com.tencent.ig", "com.pubg.imobile", "com.dts.freefireth", "com.dts.freefiremax",
                    "com.activision.callofduty.shooter", "com.mobile.legends", "com.roblox.client",
                    "com.miHoYo.GenshinImpact", "com.king.candycrushsaga"}},
    };

    @Override
    protected void build(PreferenceScreen screen) {
        screen.addPreference(new ArtPreference(requireContext(), R.drawable.art_two_accounts, 120));
        text(screen, getString(R.string.dual_intro));

        // ---- WhatsApp ----
        PreferenceCategory wa = section(screen, R.string.dual_whatsapp);
        List<String> whatsapps = installedOf(new String[]{"com.whatsapp", "com.whatsapp.w4b"});
        List<App> work = workApps();
        Set<String> inWork = new HashSet<>();
        for (App a : work) inWork.add(a.pkg);
        if (whatsapps.isEmpty()) {
            text(wa, getString(R.string.dual_whatsapp_missing));
        } else {
            for (String pkg : whatsapps) {
                String name = CloneHelper.label(requireContext(), pkg);
                boolean there = inWork.contains(pkg);
                item(wa, there ? getString(R.string.dual_step_done, name) : getString(R.string.dual_step_clone, name),
                        there ? getString(R.string.dual_step_done_desc) : getString(R.string.dual_step_clone_desc),
                        R.drawable.ic_p_dual, there ? null : () -> CloneHelper.cloneWithChecks(this,
                                Arrays.asList(pkg), (ok, failed) -> CloneHelper.report(this, ok, failed)));
            }
            item(wa, R.string.dual_step_verify, R.string.dual_step_verify_desc, R.drawable.ic_p_sms, null);
            item(wa, R.string.dual_step_notify, R.string.dual_step_notify_desc, R.drawable.ic_p_notifications, null);
        }

        // ---- code relay ----
        PreferenceCategory code = section(screen, R.string.dual_codes);
        boolean access = CodeRelay.hasAccess(requireContext());
        boolean on = CodeRelay.enabled();
        toggle(code, R.string.dual_code_relay, R.string.dual_code_relay_desc, R.drawable.ic_p_sms, on && access, value -> {
            LocalStorageManager.getInstance().setBoolean(CodeRelay.PREF, value);
            if (value) ensureNotifications(null);
            if (value && !CodeRelay.hasAccess(requireContext())) {
                new AlertDialog.Builder(requireContext())
                        .setTitle(R.string.dual_code_relay)
                        .setMessage(R.string.dual_code_access)
                        .setPositiveButton(R.string.dual_code_open_settings, (d, w) -> {
                            expectReturn();
                            try {
                                startActivity(CodeRelay.accessSettings(requireContext()));
                            } catch (RuntimeException e) {
                                startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                            }
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
            }
            return true;
        });
        if (on && !access) text(code, getString(R.string.dual_code_no_access));
        text(code, getString(R.string.dual_code_privacy));

        // ---- a second number (FeatLife) ----
        PreferenceCategory number = section(screen, R.string.life_number);
        item(number, R.string.life_number_guide, R.string.life_number_guide_desc, R.drawable.ic_p_help,
                () -> message(getString(R.string.life_number_guide), getString(R.string.life_number_text)));

        // ---- bank and UPI apps that check the SIM (FeatLife) ----
        buildSimHelper(section(screen, R.string.life_sim));

        // ---- sets ----
        PreferenceCategory sets = section(screen, R.string.dual_sets);
        for (Object[] set : SETS) {
            List<String> installed = installedOf((String[]) set[1]);
            List<String> missing = new ArrayList<>();
            for (String p : installed) if (!inWork.contains(p)) missing.add(p);
            String summary;
            if (installed.isEmpty()) summary = getString(R.string.dual_set_none);
            else if (missing.isEmpty()) summary = getString(R.string.dual_set_all_there);
            else summary = getString(R.string.dual_set_offer, names(missing));
            item(sets, getString((Integer) set[0]), summary, R.drawable.ic_p_apps,
                    missing.isEmpty() ? null : () -> chooseAndClone(getString((Integer) set[0]), missing));
        }

        // ---- telling the copies apart ----
        PreferenceCategory nick = section(screen, R.string.dual_labels);
        for (App a : work) {
            String n = LocalStorageManager.getInstance().getString(PREF_NICK_PREFIX + a.pkg, "");
            if (!n.isEmpty()) item(nick, a.label, getString(R.string.dual_label_shown, n), R.drawable.ic_p_tune, () -> editNick(a));
        }
        item(nick, R.string.dual_label_add, R.string.dual_label_add_desc, R.drawable.ic_p_sparkle, () ->
                pickOneWorkApp(getString(R.string.dual_label_add), pkg -> {
                    for (App a : work) if (a.pkg.equals(pkg)) editNick(a);
                }));

        // ---- what works ----
        PreferenceCategory compat = section(screen, R.string.dual_compat);
        item(compat, R.string.dual_compat_list, R.string.dual_compat_list_desc, R.drawable.ic_p_help,
                () -> message(getString(R.string.dual_compat_list), getString(R.string.dual_compat_text)));
    }

    // ---- SIM-binding helper ----

    private void buildSimHelper(PreferenceCategory sim) {
        text(sim, getString(R.string.life_sim_intro));
        Bundle s = workQuiet(net.typeblog.shelter.plus.FeatLife.SIM_CHECK, null);
        if (s == null || !s.getBoolean("ok")) {
            text(sim, getString(R.string.plus_work_unreachable));
            return;
        }
        if (s.getBoolean("smsBlocked")) text(sim, getString(R.string.life_sim_blocked));
        // Apps that hand their SMS to the Messages app: the personal one can send it, if text
        // message links may leave the work profile (the same switch as on the Sharing page)
        addPolicy(sim, net.typeblog.shelter.util.ProfilePolicies.LINKS_WORK_TO_PERSONAL_OTHER,
                R.string.life_sim_links, R.string.life_sim_links_desc);
        ArrayList<String> pkgs = s.getStringArrayList("packages");
        ArrayList<String> labels = s.getStringArrayList("labels");
        boolean[] known = s.getBooleanArray("known");
        boolean[] wantsSms = s.getBooleanArray("requestsSms");
        boolean[] smsAllowed = s.getBooleanArray("smsAllowed");
        if (pkgs == null || labels == null || known == null || wantsSms == null || smsAllowed == null || pkgs.isEmpty()) {
            text(sim, getString(R.string.life_sim_none));
        } else {
            for (int i = 0; i < pkgs.size(); i++) {
                String pkg = pkgs.get(i), label = labels.get(i);
                boolean asks = wantsSms[i], allowed = smsAllowed[i];
                String summary = getString(known[i] ? R.string.life_sim_known : R.string.life_sim_asks)
                        + "\n" + getString(!asks ? R.string.life_sim_status_none
                        : allowed ? R.string.life_sim_status_allowed : R.string.life_sim_status_refused);
                item(sim, label, summary, R.drawable.ic_p_sms, () -> simActions(pkg, label, asks && !allowed));
            }
        }
        item(sim, R.string.life_sim_why, R.string.life_sim_why_desc, R.drawable.ic_p_help,
                () -> message(getString(R.string.life_sim_why), getString(R.string.life_sim_why_text)));
    }

    private void simActions(String pkg, String label, boolean canAllow) {
        List<String> options = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (canAllow) {
            options.add(getString(R.string.life_sim_allow));
            actions.add(() -> confirm(getString(R.string.life_sim_allow), getString(R.string.life_sim_allow_confirm, label),
                    getString(R.string.life_sim_allow), () -> {
                        Bundle r = work(net.typeblog.shelter.plus.FeatLife.SIM_ALLOW, args("package", pkg));
                        if (r == null || !r.getBoolean("ok")) return;
                        ArrayList<String> given = r.getStringArrayList("allowed");
                        ArrayList<String> refused = r.getStringArrayList("refused");
                        message(label, getString(R.string.life_sim_allow_result,
                                given == null || given.isEmpty() ? "-" : String.join(", ", given),
                                refused == null || refused.isEmpty() ? "-" : String.join(", ", refused)));
                        refresh();
                    }));
        }
        options.add(getString(R.string.life_sim_keep_personal));
        actions.add(() -> confirm(getString(R.string.life_sim_keep_personal), getString(R.string.life_sim_keep_personal_text, label),
                getString(R.string.life_sim_freeze_copy), () -> {
                    Bundle a = new Bundle();
                    a.putStringArray("packages", new String[]{pkg});
                    a.putBoolean("frozen", true);
                    work(net.typeblog.shelter.services.ServiceCommands.SET_FROZEN, a);
                    refresh();
                }));
        options.add(getString(R.string.life_open_app_settings));
        actions.add(() -> {
            expectReturn();
            net.typeblog.shelter.util.Utility.openWorkProfileSettings(requireContext(), "app_details", pkg);
        });
        new AlertDialog.Builder(requireContext())
                .setTitle(label)
                .setItems(options.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private List<String> installedOf(String[] pkgs) {
        List<String> result = new ArrayList<>();
        PackageManager pm = requireContext().getPackageManager();
        for (String p : pkgs) {
            try {
                pm.getApplicationInfo(p, 0);
                result.add(p);
            } catch (PackageManager.NameNotFoundException e) {
                // Not installed
            }
        }
        return result;
    }

    private String names(List<String> pkgs) {
        List<String> n = new ArrayList<>();
        for (String p : pkgs) n.add(CloneHelper.label(requireContext(), p));
        return String.join(", ", n);
    }

    private void chooseAndClone(String title, List<String> pkgs) {
        String[] labels = new String[pkgs.size()];
        boolean[] checked = new boolean[pkgs.size()];
        for (int i = 0; i < pkgs.size(); i++) labels[i] = CloneHelper.label(requireContext(), pkgs.get(i));
        new AlertDialog.Builder(requireContext())
                .setTitle(title)
                .setMultiChoiceItems(labels, checked, (d, i, c) -> checked[i] = c)
                .setPositiveButton(R.string.dual_clone_chosen, (d, w) -> {
                    List<String> chosen = new ArrayList<>();
                    for (int i = 0; i < pkgs.size(); i++) if (checked[i]) chosen.add(pkgs.get(i));
                    CloneHelper.cloneWithChecks(this, chosen, (ok, failed) -> CloneHelper.report(this, ok, failed));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void editNick(App app) {
        input(getString(R.string.dual_label_for, app.label), getString(R.string.dual_label_hint),
                LocalStorageManager.getInstance().getString(PREF_NICK_PREFIX + app.pkg, ""), false, text -> {
                    if (text.isEmpty()) LocalStorageManager.getInstance().remove(PREF_NICK_PREFIX + app.pkg);
                    else LocalStorageManager.getInstance().setString(PREF_NICK_PREFIX + app.pkg, text);
                    refresh();
                });
    }

    // How a work copy is shown in Shelter's lists
    public static String displayLabel(String pkg, String label) {
        String n = LocalStorageManager.getInstance().getString(PREF_NICK_PREFIX + pkg, "");
        return n.isEmpty() ? label : label + " (" + n + ")";
    }
}
