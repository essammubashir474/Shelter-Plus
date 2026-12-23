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

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_dual;
    }

    // States worked out by build(), for openSections() and "More on this page"
    private boolean mWhatsApp = true, mSetsAny = true;
    private CharSequence mWhatsAppStatus = null, mSimStatus = null, mSetsStatus = null, mLabelsStatus = null;

    // The WhatsApp steps and the codes; without WhatsApp on the phone, the ready-made sets
    // instead (when an app of a set is on the phone)
    @Override
    protected int[] openSections() {
        return mWhatsApp ? new int[]{R.string.dual_whatsapp, R.string.dual_codes}
                : mSetsAny ? new int[]{R.string.dual_codes, R.string.dual_sets}
                : new int[]{R.string.dual_codes};
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.dual_whatsapp) return mWhatsAppStatus;
        if (section == R.string.life_sim) return mSimStatus;
        if (section == R.string.dual_sets) return mSetsStatus;
        if (section == R.string.dual_labels) {
            return mLabelsStatus != null ? mLabelsStatus : getString(R.string.dual_labels_status);
        }
        return null;
    }

    // An app's name inside a sentence, whichever way its letters run
    private static String bidi(String name) {
        return androidx.core.text.BidiFormatter.getInstance().unicodeWrap(name == null ? "" : name);
    }

    // A summary that exists only as a new text: shown where this language has it
    private void newSummary(androidx.preference.Preference p, int res) {
        if (ShortText.translated(requireContext(), res)) p.setSummary(res);
    }

    // Copies one app into the work profile (the hero's button and the first WhatsApp step)
    private void cloneApp(String pkg) {
        CloneHelper.cloneWithChecks(this, Arrays.asList(pkg), (ok, failed) -> CloneHelper.report(this, ok, failed));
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

    // Notification access given (or not) meanwhile: the page shows it when it comes back
    private boolean mAway;

    @Override
    public void onPause() {
        super.onPause();
        mAway = true;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mAway) {
            mAway = false;
            refresh();
        }
    }

    @Override
    protected void build(PreferenceScreen screen) {
        mWhatsApp = true;
        mSetsAny = true;
        mWhatsAppStatus = mSimStatus = mSetsStatus = mLabelsStatus = null;
        // The page's picture now sits in the card at the top
        HeroPreference hero = hero(screen, R.string.dual_lead, R.string.dual_intro).art(R.drawable.art_two_accounts);

        // ---- WhatsApp ----
        PreferenceCategory wa = section(screen, R.string.dual_whatsapp);
        List<String> whatsapps = installedOf(new String[]{"com.whatsapp", "com.whatsapp.w4b"});
        List<App> work = workApps();
        Set<String> inWork = new HashSet<>();
        for (App a : work) inWork.add(a.pkg);
        mWhatsApp = !whatsapps.isEmpty();
        // The card: a second WhatsApp is there, or one tap copies it
        String ready = null, toCopy = null;
        for (String pkg : whatsapps) {
            if (inWork.contains(pkg)) {
                if (ready == null) ready = CloneHelper.label(requireContext(), pkg);
            } else if (toCopy == null) {
                toCopy = pkg;
            }
        }
        // No WhatsApp on the phone: a second copy of another app from the ready-made sets
        // (Telegram, a game: on the personal side and in the work profile) counts too
        if (ready == null && whatsapps.isEmpty()) {
            for (Object[] set : SETS) {
                for (String pkg : installedOf((String[]) set[1])) {
                    if (ready == null && inWork.contains(pkg)) ready = CloneHelper.label(requireContext(), pkg);
                }
            }
        }
        if (ready != null) {
            hero.status(getString(R.string.dual_status_ready, bidi(ready)), HeroPreference.TONE_GOOD);
        } else {
            hero.status(getString(R.string.dual_status_none), HeroPreference.TONE_NORMAL);
            // The one-tap copy only when WhatsApp is there to copy
            if (toCopy != null) {
                final String copy = toCopy;
                hero.button(getString(R.string.dual_hero_copy), () -> cloneApp(copy));
            }
        }
        if (whatsapps.isEmpty()) {
            mWhatsAppStatus = getString(R.string.dual_whatsapp_status_missing);
            item(wa, R.string.dual_whatsapp_status_missing, R.string.dual_whatsapp_missing, R.drawable.ic_p_dual, null);
        } else {
            // Steps without numbers: their order says it, and a done step has a check mark
            for (String pkg : whatsapps) {
                String name = bidi(CloneHelper.label(requireContext(), pkg));
                boolean there = inWork.contains(pkg);
                androidx.preference.Preference step = item(wa,
                        there ? ShortText.pick(requireContext(), R.string.dual_step_done_short, R.string.dual_step_done, name)
                                : ShortText.pick(requireContext(), R.string.dual_step_clone_short, R.string.dual_step_clone, name),
                        null, R.drawable.ic_p_dual, there ? null : () -> cloneApp(pkg));
                if (there) {
                    summary(step, R.string.dual_step_done_desc, 0);
                    mark(step, MARK_OK);
                } else {
                    summary(step, R.string.dual_step_clone_desc, R.string.dual_step_clone_desc_short);
                }
            }
            retitle(item(wa, R.string.dual_step_verify, R.string.dual_step_verify_desc, R.string.dual_step_verify_desc_short,
                    R.drawable.ic_p_sms, null), R.string.dual_step_verify_short);
            retitle(item(wa, R.string.dual_step_notify, R.string.dual_step_notify_desc, R.string.dual_step_notify_desc_short,
                    R.drawable.ic_p_notifications, null), R.string.dual_step_notify_short);
        }

        // ---- code relay ----
        PreferenceCategory code = section(screen, R.string.dual_codes);
        boolean access = CodeRelay.hasAccess(requireContext());
        boolean on = CodeRelay.enabled();
        toggle(code, R.string.dual_code_relay, R.string.dual_code_relay_desc, R.string.dual_code_relay_desc_short,
                R.drawable.ic_p_sms, on && access, value -> {
                    // Without the access it counts only once the user goes on to give it: a switch
                    // that shows off (it does, without the access) could not be switched off again
                    boolean ask = value && !CodeRelay.hasAccess(requireContext());
                    LocalStorageManager.getInstance().setBoolean(CodeRelay.PREF, value && !ask);
                    if (value) ensureNotifications(null);
                    if (ask) {
                        confirm(getString(R.string.dual_code_relay), getString(R.string.dual_code_access),
                                getString(R.string.dual_code_open_settings), () -> {
                                    LocalStorageManager.getInstance().setBoolean(CodeRelay.PREF, true);
                                    expectReturn();
                                    try {
                                        startActivity(CodeRelay.accessSettings(requireContext()));
                                    } catch (RuntimeException e) {
                                        startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                                    }
                                });
                        // Not on yet, and the switch says so
                        if (getView() != null) getView().post(this::refresh);
                    }
                    return true;
                });
        // Switched on, but Shelter may not read notifications: one tap to allow it. With a
        // title in the normal colour (where this language has it): a row with only its pale
        // description looked like a note.
        if (on && !access) {
            String allow = ShortText.translated(requireContext(), R.string.plus_needs_notif_title)
                    ? getString(R.string.plus_needs_notif_title) : null;
            mark(item(code, allow, getString(R.string.dual_code_no_access), R.drawable.ic_p_warning, () -> {
                expectReturn();
                try {
                    startActivity(CodeRelay.accessSettings(requireContext()));
                } catch (RuntimeException e) {
                    startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                }
            }), MARK_WARN);
        }
        note(code, getString(R.string.dual_code_privacy));

        // ---- a second number (FeatLife) ----
        PreferenceCategory number = section(screen, R.string.life_number);
        item(number, R.string.life_number_guide, R.string.life_number_guide_desc, R.string.life_number_guide_desc_short,
                R.drawable.ic_p_help,
                () -> message(getString(R.string.life_number_guide), getString(R.string.life_number_text)));

        // ---- bank and UPI apps that check the SIM (FeatLife) ----
        buildSimHelper(section(screen, R.string.life_sim));

        // ---- sets ----
        PreferenceCategory sets = section(screen, R.string.dual_sets);
        int canAdd = 0;
        boolean anyInstalled = false;
        List<Runnable> setRows = new ArrayList<>();
        for (Object[] set : SETS) {
            List<String> installed = installedOf((String[]) set[1]);
            List<String> missing = new ArrayList<>();
            for (String p : installed) if (!inWork.contains(p)) missing.add(p);
            anyInstalled |= !installed.isEmpty();
            canAdd += missing.size();
            String summary;
            if (installed.isEmpty()) summary = getString(R.string.dual_set_none);
            else if (missing.isEmpty()) summary = getString(R.string.dual_set_all_there);
            else summary = getString(R.string.dual_set_offer, names(missing));
            setRows.add(() -> item(sets, getString((Integer) set[0]), summary, R.drawable.ic_p_apps,
                    missing.isEmpty() ? null : () -> chooseAndClone(getString((Integer) set[0]), missing)));
        }
        // No app of any set on the phone: one line, not four rows that each say so
        mSetsAny = anyInstalled;
        if (anyInstalled) {
            for (Runnable row : setRows) row.run();
        } else {
            text(sets, getString(R.string.dual_set_none_all));
        }
        mSetsStatus = canAdd > 0 ? getResources().getQuantityString(R.plurals.dual_sets_status_n, canAdd, canAdd)
                : getString(anyInstalled ? R.string.dual_set_all_there : R.string.dual_set_none);

        // ---- telling the copies apart ----
        PreferenceCategory nick = section(screen, R.string.dual_labels);
        int named = 0;
        for (App a : work) {
            String n = LocalStorageManager.getInstance().getString(PREF_NICK_PREFIX + a.pkg, "");
            if (!n.isEmpty()) {
                named++;
                item(nick, a.label, getString(R.string.dual_label_shown, n), R.drawable.ic_p_tune, () -> editNick(a));
            }
        }
        if (named > 0) mLabelsStatus = getResources().getQuantityString(R.plurals.dual_labels_status_n, named, named);
        item(nick, R.string.dual_label_add, R.string.dual_label_add_desc, R.drawable.ic_p_sparkle, () ->
                pickOneWorkApp(getString(R.string.dual_label_add), pkg -> {
                    for (App a : work) if (a.pkg.equals(pkg)) editNick(a);
                }));
        // The other places a second copy is set up, one tap away
        newSummary(link(nick, R.string.dual_link_shortcut, 0, R.drawable.ic_p_home,
                PowerPage.class, R.string.auto_shortcuts), R.string.dual_link_shortcut_desc);
        newSummary(link(nick, R.string.dual_link_contacts, 0, R.drawable.ic_p_contacts,
                LifePage.class, R.string.life_contacts), R.string.dual_link_contacts_desc);
        newSummary(link(nick, R.string.dual_link_keep, 0, R.drawable.ic_p_battery,
                AppCarePage.class, R.string.appcare_keep), R.string.dual_link_keep_desc);

        // ---- what works ----
        PreferenceCategory compat = section(screen, R.string.dual_compat);
        item(compat, R.string.dual_compat_list, R.string.dual_compat_list_desc, R.drawable.ic_p_help,
                () -> message(getString(R.string.dual_compat_list), getString(R.string.dual_compat_text)));
    }

    // ---- SIM-binding helper ----

    private void buildSimHelper(PreferenceCategory sim) {
        note(sim, getString(R.string.life_sim_intro));
        Bundle s = workQuiet(net.typeblog.shelter.plus.FeatLife.SIM_CHECK, null);
        if (s == null || !s.getBoolean("ok")) {
            mSimStatus = getString(R.string.plus_work_unreachable_short);
            text(sim, getString(R.string.plus_work_unreachable));
            return;
        }
        if (s.getBoolean("smsBlocked")) text(sim, getString(R.string.life_sim_blocked));
        // Apps that hand their SMS to the Messages app: the personal one can send it, if text
        // message links may leave the work profile (the same switch as on the Sharing page)
        androidx.preference.Preference links = retitle(addPolicy(sim,
                net.typeblog.shelter.util.ProfilePolicies.LINKS_WORK_TO_PERSONAL_OTHER,
                R.string.life_sim_links, R.string.life_sim_links_desc, R.string.life_sim_links_desc_short),
                R.string.life_sim_links_short);
        links.setIcon(icon(R.drawable.ic_p_sms));
        links.setIconSpaceReserved(true);
        links.getExtras().putInt(EXTRA_ICON, R.drawable.ic_p_sms);
        ArrayList<String> pkgs = s.getStringArrayList("packages");
        ArrayList<String> labels = s.getStringArrayList("labels");
        boolean[] known = s.getBooleanArray("known");
        boolean[] wantsSms = s.getBooleanArray("requestsSms");
        boolean[] smsAllowed = s.getBooleanArray("smsAllowed");
        if (pkgs == null || labels == null || known == null || wantsSms == null || smsAllowed == null || pkgs.isEmpty()) {
            mSimStatus = getString(R.string.life_sim_none);
            text(sim, getString(R.string.life_sim_none));
        } else {
            // Under the heading only the bank and payment apps Shelter knows; any other app that
            // may send SMS (an app store, a messenger) is behind one row
            List<Integer> others = new ArrayList<>();
            int banks = 0;
            for (int i = 0; i < pkgs.size(); i++) {
                if (!known[i]) {
                    others.add(i);
                    continue;
                }
                banks++;
                simRow(sim, pkgs.get(i), labels.get(i), true, wantsSms[i], smsAllowed[i]);
            }
            mSimStatus = banks > 0 ? getResources().getQuantityString(R.plurals.dual_sim_status_n, banks, banks)
                    : getString(R.string.life_sim_no_banks);
            if (banks == 0) text(sim, getString(R.string.life_sim_no_banks));
            if (!others.isEmpty()) {
                item(sim, getString(R.string.life_sim_others), ShortText.join(requireContext(), labelsOf(labels, others)),
                        R.drawable.ic_p_list, () -> {
                            CharSequence[] names = labelsOf(labels, others).toArray(new CharSequence[0]);
                            int[] icons = new int[names.length];
                            java.util.Arrays.fill(icons, R.drawable.ic_p_sms);
                            actions(getString(R.string.life_sim_others), names, icons, -1, which -> {
                                int i = others.get(which);
                                boolean asks = wantsSms[i], allowed = smsAllowed[i];
                                simActions(pkgs.get(i), labels.get(i), asks && !allowed);
                            });
                        });
            }
        }
        item(sim, R.string.life_sim_why, R.string.life_sim_why_desc, R.drawable.ic_p_help,
                () -> message(getString(R.string.life_sim_why), getString(R.string.life_sim_why_text)));
    }

    // A bank or payment app: what it is, and whether it may send SMS
    private void simRow(PreferenceCategory sim, String pkg, String label, boolean known, boolean asks, boolean allowed) {
        // Two whole texts, joined with " · "
        String summary = getString(known ? R.string.life_sim_known : R.string.life_sim_asks)
                + " · " + getString(!asks ? R.string.life_sim_status_none
                : allowed ? R.string.life_sim_status_allowed : R.string.life_sim_status_refused);
        item(sim, label, summary, R.drawable.ic_p_sms, () -> simActions(pkg, label, asks && !allowed));
    }

    private static List<String> labelsOf(List<String> labels, List<Integer> which) {
        List<String> names = new ArrayList<>();
        for (int i : which) names.add(labels.get(i));
        return names;
    }

    private void simActions(String pkg, String label, boolean canAllow) {
        List<String> options = new ArrayList<>();
        List<Integer> icons = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        if (canAllow) {
            options.add(getString(R.string.life_sim_allow));
            icons.add(R.drawable.ic_p_sms);
            actions.add(() -> confirm(getString(R.string.life_sim_allow), getString(R.string.life_sim_allow_confirm, label),
                    getString(R.string.life_sim_allow), () -> {
                        Bundle r = work(net.typeblog.shelter.plus.FeatLife.SIM_ALLOW, args("package", pkg));
                        if (r == null || !r.getBoolean("ok")) return;
                        ArrayList<String> given = r.getStringArrayList("allowed");
                        ArrayList<String> refused = r.getStringArrayList("refused");
                        message(label, getString(R.string.life_sim_allow_result,
                                given == null || given.isEmpty() ? "-" : ShortText.join(requireContext(), given),
                                refused == null || refused.isEmpty() ? "-" : ShortText.join(requireContext(), refused)));
                        refresh();
                    }));
        }
        options.add(getString(R.string.life_sim_keep_personal));
        icons.add(R.drawable.ic_p_freeze);
        actions.add(() -> confirm(getString(R.string.life_sim_keep_personal), getString(R.string.life_sim_keep_personal_text, label),
                getString(R.string.life_sim_freeze_copy), () -> {
                    Bundle a = new Bundle();
                    a.putStringArray("packages", new String[]{pkg});
                    a.putBoolean("frozen", true);
                    work(net.typeblog.shelter.services.ServiceCommands.SET_FROZEN, a);
                    refresh();
                }));
        options.add(getString(R.string.life_open_app_settings));
        icons.add(R.drawable.ic_p_settings);
        actions.add(() -> {
            expectReturn();
            net.typeblog.shelter.util.Utility.openWorkProfileSettings(requireContext(), "app_details", pkg);
        });
        int[] iconIds = new int[icons.size()];
        for (int i = 0; i < iconIds.length; i++) iconIds[i] = icons.get(i);
        actions(label, options.toArray(new CharSequence[0]), iconIds, -1, which -> actions.get(which).run());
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
        return ShortText.join(requireContext(), n);
    }

    private void chooseAndClone(String title, List<String> pkgs) {
        String[] labels = new String[pkgs.size()];
        boolean[] checked = new boolean[pkgs.size()];
        for (int i = 0; i < pkgs.size(); i++) labels[i] = CloneHelper.label(requireContext(), pkgs.get(i));
        new AlertDialog.Builder(requireContext())
                .setCustomTitle(dialogTitle(title))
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
