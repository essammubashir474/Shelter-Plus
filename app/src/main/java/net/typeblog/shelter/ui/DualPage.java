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
