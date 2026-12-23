package net.typeblog.shelter.ui;

import android.content.Context;
import android.os.Bundle;
import android.os.PowerManager;

import androidx.core.text.BidiFormatter;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.FeatGuide;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Set-up by goal (idea 94): what is the work profile for? Each goal is a short checklist: the
// next step, the steps still to do, optional ones and the ones done, each with one tap to the
// one section it needs. Choosing a goal also switches on what needs no choice of the user's
// ("strict start" for untrusted apps and privacy).
public class GuideGoalPage extends PlusPage {
    static final String[] GOALS = {"second", "untrusted", "kids", "work", "privacy", "explore", "none"};

    // Argument (String, a goal): set this goal on arrival (from the first-run goal tiles)
    static final String ARG_SET_GOAL = "setGoal";
    // Argument (boolean): choosing the goal switched strict start on (kept across a rebuild)
    private static final String ARG_STRICT_APPLIED = "goalStrictApplied";

    private boolean mStrictApplied = false;
    private boolean mAway = false;
    private int mDoneCount = 0;
    private String mGoal = "";

    @Override
    protected int getTitle() {
        return R.string.guide_goal;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_guide;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_sparkle;
    }

    // No goal yet: the goals. With a goal: what is left to do; "Done" and "Your goal" fold.
    @Override
    protected int[] openSections() {
        if (mGoal.isEmpty()) return new int[]{R.string.guide_goal_yours};
        // The glossary row's own section (hub_help) stays in view too
        // Choosing the goal switched something on: the row that says so ("Done") shows at once
        if (mStrictApplied) {
            return new int[]{R.string.guide_goal_next, R.string.guide_goal_steps, R.string.guide_goal_optional,
                    R.string.guide_goal_done, R.string.hub_help};
        }
        return new int[]{R.string.guide_goal_next, R.string.guide_goal_steps, R.string.guide_goal_optional,
                R.string.hub_help};
    }

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.guide_goal_done) {
            return getResources().getQuantityString(R.plurals.guide_goal_n_steps, mDoneCount, mDoneCount);
        }
        if (section == R.string.guide_goal_yours && !mGoal.isEmpty()) return getText(goalTitle(mGoal));
        return null;
    }

    static int goalTitle(String goal) {
        switch (goal) {
            case "second":
                return R.string.guide_goal_second;
            case "untrusted":
                return R.string.guide_goal_untrusted;
            case "kids":
                return R.string.guide_goal_kids;
            case "work":
                return R.string.guide_goal_work;
            case "explore":
                return R.string.guide_goal_explore;
            case "none":
                return R.string.guide_goal_alone;
            default:
                return R.string.guide_goal_privacy;
        }
    }

    private static int goalDesc(String goal) {
        switch (goal) {
            case "second":
                return R.string.guide_goal_second_desc;
            case "untrusted":
                return R.string.guide_goal_untrusted_desc;
            case "kids":
                return R.string.guide_goal_kids_desc;
            case "work":
                return R.string.guide_goal_work_desc;
            case "explore":
                return R.string.guide_goal_explore_desc;
            case "none":
                return R.string.guide_goal_alone_desc;
            default:
                return R.string.guide_goal_privacy_desc;
        }
    }

    // The goal's short name, for tiles and the Plus tab's progress card (at most 14 characters)
    static CharSequence goalTile(Context c, String goal) {
        int tile;
        switch (goal) {
            case "second":
                tile = R.string.guide_goal_second_short;
                break;
            case "untrusted":
                tile = R.string.guide_goal_untrusted_short;
                break;
            case "kids":
                tile = R.string.guide_goal_kids_short;
                break;
            case "work":
                tile = R.string.guide_goal_work_short;
                break;
            case "explore":
                tile = R.string.guide_goal_explore_short;
                break;
            case "none":
                tile = R.string.guide_goal_alone_short;
                break;
            default:
                tile = R.string.guide_goal_privacy_short;
                break;
        }
        return ShortText.pick(c, tile, goalTitle(goal));
    }

    private static int goalIcon(String goal) {
        switch (goal) {
            case "second":
                return R.drawable.ic_p_dual;
            case "untrusted":
                return R.drawable.ic_p_quarantine;
            case "kids":
                return R.drawable.ic_p_kids;
            case "work":
                return R.drawable.ic_p_work;
            case "explore":
                return R.drawable.ic_p_sparkle;
            case "none":
                return R.drawable.ic_p_check;
            default:
                return R.drawable.ic_p_privacy;
        }
    }

    static String[] steps(String goal) {
        switch (goal) {
            case "second":
                return new String[]{"dual", "codes", "keyboard", "passwords", "notify", "battery"};
            case "untrusted":
                return new String[]{"apps", "quarantine", "strict", "usage", "trackers"};
            case "kids":
                return new String[]{"apps", "kids", "limits", "lock"};
            case "work":
                return new String[]{"apps", "lock", "modes", "notify", "keyboard", "passwords"};
            case "privacy":
                return new String[]{"filter", "strict", "permissions", "keyboard", "trackers", "self"};
            case "explore":
                return new String[]{"apps", "freeze", "modes", "help"};
            default:
                return new String[0];
        }
    }

    // Marked as done by hand (or skipped)?
    private static boolean ticked(String step, Bundle s) {
        ArrayList<String> ticked = s.getStringArrayList("ticked");
        return ticked != null && ticked.contains(step);
    }

    // 1 done, 0 to do, -1 nothing to tick (worth a look whenever)
    static int done(Context context, String step, Bundle s) {
        int found = found(context, step, s);
        return found == 0 && ticked(step, s) ? 1 : found;
    }

    // The same, by what Shelter sees on the phone alone
    private static int found(Context context, String step, Bundle s) {
        switch (step) {
            case "dual":
            case "apps":
                return s.getInt("apps") > 0 ? 1 : 0;
            case "freeze":
                return s.getInt("frozen") > 0 ? 1 : 0;
            case "codes":
                // The switch alone copies nothing: Shelter also needs notification access
                return net.typeblog.shelter.plus.CodeRelay.enabled()
                        && net.typeblog.shelter.plus.CodeRelay.hasAccess(context) ? 1 : 0;
            case "keyboard":
                return s.getString("keyboard", "").isEmpty() ? 0 : 1;
            case "passwords":
                return s.getString("passwords", "").isEmpty() ? 0 : 1;
            case "notify": {
                if (!s.getBoolean("relay") && s.getInt("muted") <= 0) return 0;
                // Done only when it can work: the work copy may read notifications, and the
                // relay has its link to the personal side (the Health check names both)
                if (!s.getBoolean("listener", true)) return 0;
                return s.getBoolean("relay") && !s.getBoolean("link", true) ? 0 : 1;
            }
            case "battery": {
                PowerManager pm = context.getSystemService(PowerManager.class);
                return pm == null || pm.isIgnoringBatteryOptimizations(context.getPackageName()) ? 1 : 0;
            }
            case "quarantine":
                return s.getInt("quarantined") > 0 ? 1 : 0;
            case "strict":
                return s.getBoolean("strictStart") ? 1 : 0;
            case "usage":
                return s.getBoolean("usageAccess") ? 1 : 0;
            case "kids":
                return s.getBoolean("kidsMode") ? 1 : 0;
            case "limits":
                return s.getInt("limits") > 0 ? 1 : 0;
            case "lock":
                return s.getInt("separateLock", -1) < 0 ? -1 : s.getInt("separateLock");
            case "modes":
                return s.getInt("modes") > 0 ? 1 : 0;
            case "filter":
                return s.getBoolean("filter") ? 1 : 0;
            case "permissions":
                return s.getInt("deniedGroups") > 0 ? 1 : 0;
            default:
                // trackers, self, help
                return -1;
        }
    }

    // Steps done, steps that can be ticked
    static int[] progress(Context context, String goal, Bundle s) {
        int done = 0, total = 0;
        for (String step : steps(goal)) {
            int d = done(context, step, s);
            if (d < 0) continue;
            total++;
            if (d == 1) done++;
        }
        return new int[]{done, total};
    }

    // The name of a step (also on the Plus tab's progress card, as "Next: ...")
    static int stepTitle(String step) {
        switch (step) {
            case "dual":
                return R.string.guide_step_dual;
            case "apps":
                return R.string.guide_step_apps;
            case "freeze":
                return R.string.guide_step_freeze;
            case "codes":
                return R.string.guide_step_codes;
            case "keyboard":
                return R.string.guide_step_keyboard;
            case "passwords":
                return R.string.guide_step_passwords;
            case "notify":
                return R.string.guide_step_notify;
            case "battery":
                return R.string.guide_step_battery;
            case "quarantine":
                return R.string.guide_step_quarantine;
            case "strict":
                return R.string.guide_step_strict;
            case "usage":
                return R.string.guide_step_usage;
            case "trackers":
                return R.string.guide_step_trackers;
            case "kids":
                return R.string.guide_step_kids;
            case "limits":
                return R.string.guide_step_limits;
            case "lock":
                return R.string.guide_step_lock;
            case "modes":
                return R.string.guide_step_modes;
            case "filter":
                return R.string.guide_step_filter;
            case "permissions":
                return R.string.guide_step_permissions;
            case "help":
                return R.string.guide_step_help;
            default:
                return R.string.guide_step_self;
        }
    }

    private static int stepDesc(String step) {
        switch (step) {
            case "dual":
                return R.string.guide_step_dual_desc;
            case "apps":
                return R.string.guide_step_apps_desc;
            case "freeze":
                return R.string.guide_step_freeze_desc;
            case "codes":
                return R.string.guide_step_codes_desc;
            case "keyboard":
                return R.string.guide_step_keyboard_desc;
            case "passwords":
                return R.string.guide_step_passwords_desc;
            case "notify":
                return R.string.guide_step_notify_desc;
            case "battery":
                return R.string.guide_step_battery_desc;
            case "quarantine":
                return R.string.guide_step_quarantine_desc;
            case "strict":
                return R.string.guide_step_strict_desc;
            case "usage":
                return R.string.guide_step_usage_desc;
            case "trackers":
                return R.string.guide_step_trackers_desc;
            case "kids":
                return R.string.guide_step_kids_desc;
            case "limits":
                return R.string.guide_step_limits_desc;
            case "lock":
                return R.string.guide_step_lock_desc;
            case "modes":
                return R.string.guide_step_modes_desc;
            case "filter":
                return R.string.guide_step_filter_desc;
            case "permissions":
                return R.string.guide_step_permissions_desc;
            case "help":
                return R.string.guide_step_help_desc;
            default:
                return R.string.guide_step_self_desc;
        }
    }

    // A shorter summary for the steps whose description is longer than a row should show
    // (0: the description is short enough)
    private static int stepDescShort(String step) {
        switch (step) {
            case "codes":
                return R.string.guide_step_codes_desc_short;
            case "keyboard":
                return R.string.guide_step_keyboard_desc_short;
            case "passwords":
                return R.string.guide_step_passwords_desc_short;
            case "quarantine":
                return R.string.guide_step_quarantine_desc_short;
            case "modes":
                return R.string.guide_step_modes_desc_short;
            default:
                return 0;
        }
    }

    // A step's row: its title and the short summary where this language has it (the full
    // description stays as the row's details: long press, the section's (i))
    private Preference stepRow(PreferenceCategory section, String step) {
        Preference row = item(section, getString(stepTitle(step)), null, stepIcon(step), () -> run(step));
        summary(row, stepDesc(step), stepDescShort(step));
        return row;
    }

    private static int stepIcon(String step) {
        switch (step) {
            case "dual":
                return R.drawable.ic_p_dual;
            case "apps":
                return R.drawable.ic_p_apps;
            case "freeze":
                return R.drawable.ic_p_freeze;
            case "codes":
                return R.drawable.ic_p_sms;
            case "keyboard":
                return R.drawable.ic_p_tune;
            case "passwords":
                return R.drawable.ic_p_lock;
            case "notify":
                return R.drawable.ic_p_notifications;
            case "battery":
                return R.drawable.ic_p_battery;
            case "quarantine":
            case "strict":
                return R.drawable.ic_p_quarantine;
            case "usage":
                return R.drawable.ic_p_stats;
            case "trackers":
            case "filter":
                return R.drawable.ic_p_dns;
            case "kids":
                return R.drawable.ic_p_kids;
            case "limits":
                return R.drawable.ic_p_focus;
            case "lock":
                return R.drawable.ic_p_lock;
            case "modes":
                return R.drawable.ic_p_modes;
            case "permissions":
                return R.drawable.ic_p_privacy;
            default:
                // self, help
                return R.drawable.ic_p_help;
        }
    }

    private SettingsActivity activity() {
        return (SettingsActivity) requireActivity();
    }

    // How to put an app into the work profile: the Personal tab, or the other ways
    private void showCopyCard() {
        PlusDialogs.card(requireContext(), R.drawable.ic_p_apps, pageColor(),
                        getString(R.string.guide_step_apps), getString(R.string.guide_step_apps_how))
                .setPositiveButton(R.string.guide_step_apps_open,
                        (d, w) -> FirstRun.openTab(requireActivity(), 0))
                // Stacked buttons run positive, negative, neutral: Cancel comes last
                .setNegativeButton(R.string.guide_step_apps_other, (d, w) -> activity().openPage(new AppsPage()))
                .setNeutralButton(android.R.string.cancel, null)
                .show();
    }

    private boolean hasWhatsApp() {
        android.content.pm.PackageManager pm = requireContext().getPackageManager();
        for (String pkg : new String[]{"com.whatsapp", "com.whatsapp.w4b"}) {
            try {
                pm.getApplicationInfo(pkg, 0);
                return true;
            } catch (android.content.pm.PackageManager.NameNotFoundException e) {
                // not this one
            }
        }
        return false;
    }

    // Each step opens exactly the one section it needs
    private void run(String step) {
        switch (step) {
            case "dual":
                // Without WhatsApp that section only says to install it: any app can be the
                // second account, so the step offers the Personal tab like "apps"
                if (hasWhatsApp()) openSection(activity(), DualPage.class, R.string.dual_whatsapp);
                else showCopyCard();
                break;
            case "codes":
                openSection(activity(), DualPage.class, R.string.dual_codes);
                break;
            case "apps":
                showCopyCard();
                break;
            case "freeze":
                PlusDialogs.card(requireContext(), R.drawable.ic_p_freeze, pageColor(),
                                getString(R.string.guide_step_freeze), getString(R.string.guide_step_freeze_how))
                        .setPositiveButton(R.string.guide_step_freeze_open,
                                (d, w) -> FirstRun.openTab(requireActivity(), 1))
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                break;
            case "keyboard":
                GuideUi.openWorkScreen(this, "keyboard", null);
                break;
            case "passwords":
                GuideUi.openWorkScreen(this, "passwords", null);
                break;
            case "notify":
                openSection(activity(), NotificationsPage.class, R.string.notif_watch);
                break;
            case "battery":
                activity().openPage(new BatteryGuidePage());
                break;
            case "quarantine":
                openSection(activity(), QuarantinePage.class, R.string.quarantine_apps);
                break;
            case "strict":
            case "permissions":
                openSection(activity(), QuarantinePage.class, R.string.quarantine_switches);
                break;
            case "usage":
                requestWorkAccess("usage", R.string.access_usage_close, this::refresh);
                break;
            case "trackers":
                activity().openPage(new TrackersPage());
                break;
            case "kids":
            case "modes":
                openSection(activity(), ModesPage.class, R.string.modes_yours);
                break;
            case "limits":
                openSection(activity(), FocusPage.class, R.string.focus_limits);
                break;
            case "lock":
                GuideUi.openWorkScreen(this, "lock", null);
                break;
            case "filter":
                openSection(activity(), WorkSettingsFragments.NetworkFragment.class, R.string.netplus_category);
                break;
            case "help":
                showGlossary();
                break;
            default:
                activity().openPage(new GuideSelfPage());
                break;
        }
    }

    // "Words Shelter uses": the glossary of Help and tips, in a card that scrolls
    private void showGlossary() {
        longMessage(getString(R.string.term_title), HelpPage.glossary(requireContext()));
    }

    // Sets the goal; what it switched on shows in its step, without a pop-up
    private void setGoal(String goal) {
        Bundle r = work(FeatGuide.GOAL_SET, args("goal", goal));
        if (r == null || !r.getBoolean("ok")) return;
        noteApplied(r);
        refresh();
    }

    private void tick(String step, boolean done) {
        Bundle a = args("step", step);
        a.putBoolean("done", done);
        Bundle r = work(FeatGuide.GOAL_STEP, a);
        if (r != null && r.getBoolean("ok")) refresh();
    }

    // A step ticked by hand: open what it is about, or put it back on the list
    private void askTicked(String step) {
        PlusDialogs.card(requireContext(), stepIcon(step), pageColor(), getString(stepTitle(step)),
                        getString(R.string.guide_step_ticked_text))
                .setPositiveButton(R.string.launch, (d, w) -> run(step))
                .setNegativeButton(R.string.guide_step_untick, (d, w) -> tick(step, false))
                .setNeutralButton(android.R.string.cancel, null)
                .show();
    }

    private void noteApplied(Bundle r) {
        ArrayList<String> applied = r.getStringArrayList("applied");
        if (applied == null || !applied.contains("strictStart")) return;
        mStrictApplied = true;
        if (getArguments() != null) getArguments().putBoolean(ARG_STRICT_APPLIED, true);
    }

    private void chooseGoal(String current) {
        pickGoal(requireContext(), getString(R.string.guide_goal_choose), null, current, this::setGoal);
    }

    // The goals as tiles, and "No guide" as the text button next to Cancel: a seventh tile made
    // the window too tall for small screens
    static void pickGoal(Context c, CharSequence title, CharSequence text, String current,
                         java.util.function.Consumer<String> pick) {
        List<String> goals = new ArrayList<>(Arrays.asList(GOALS));
        goals.remove("none");
        CharSequence[] labels = new CharSequence[goals.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = goalTile(c, goals.get(i));
        PlusDialogs.tiles(c, R.drawable.ic_p_sparkle, R.color.cat_guide, title, text, labels, goals.indexOf(current),
                which -> pick.accept(goals.get(which)),
                "none".equals(current) ? null : goalTile(c, "none"), () -> pick.accept("none"));
    }

    // Steps done meanwhile tick off when the page comes back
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
        Bundle arguments = getArguments();
        if (arguments != null) {
            mStrictApplied |= arguments.getBoolean(ARG_STRICT_APPLIED, false);
            // Arriving from the goal tiles: set the goal once
            String chosen = arguments.getString(ARG_SET_GOAL);
            if (chosen != null) {
                arguments.remove(ARG_SET_GOAL);
                Bundle fromIntent = requireActivity().getIntent().getBundleExtra("args");
                if (fromIntent != null) fromIntent.remove(ARG_SET_GOAL);
                Bundle r = work(FeatGuide.GOAL_SET, args("goal", chosen));
                if (r != null && r.getBoolean("ok")) noteApplied(r);
            }
        }

        mGoal = "";
        mDoneCount = 0;
        Bundle s = workQuiet(FeatGuide.GOAL, null);
        if (s == null || !s.getBoolean("ok")) {
            hero(screen, R.string.guide_goal_lead, R.string.guide_goal_intro);
            text(screen, getString(R.string.work_profile_unreachable));
            return;
        }
        String goal = s.getString("goal", "");
        mGoal = goal;
        if (goal.isEmpty()) {
            hero(screen, R.string.guide_goal_lead, R.string.guide_goal_intro).art(0);
            // The goals, one tap each
            PreferenceCategory yours = section(screen, R.string.guide_goal_yours);
            for (String g : GOALS) {
                item(yours, getString(goalTitle(g)), getString(goalDesc(g)), goalIcon(g), () -> setGoal(g));
            }
            return;
        }

        Context c = requireContext();
        int[] p = progress(c, goal, s);
        HeroPreference h = hero(screen, getText(goalDesc(goal)), getText(R.string.guide_goal_intro));
        h.art(0);
        if (p[1] > 0) {
            h.status(getString(R.string.plus_step_left, p[0], p[1]),
                    p[0] >= p[1] ? HeroPreference.TONE_GOOD : HeroPreference.TONE_NORMAL);
            h.progress(p[0], p[1]);
        }
        h.button(getString(R.string.guide_goal_hero_change), () -> chooseGoal(goal));

        List<String> todo = new ArrayList<>(), optional = new ArrayList<>(), finished = new ArrayList<>();
        for (String step : steps(goal)) {
            int d = done(c, step, s);
            if (d == 1) finished.add(step);
            else if (d == 0) todo.add(step);
            else optional.add(step);
        }
        mDoneCount = finished.size();

        // Sections are only made when they have steps: an empty one would show a bare title
        // when the page is not folded
        // The next step, its symbol on a tile in the page's colour
        if (!todo.isEmpty()) {
            PreferenceCategory next = section(screen, R.string.guide_goal_next);
            String first = todo.get(0);
            Preference row = stepRow(next, first);
            row.setIcon(SettingsStyle.tile(c, stepIcon(first), pageColor()));
            // Shelter ticks a step when it sees its setting. A step the user does not want, or
            // did in a way Shelter cannot see, must not hold up the others (GitHub issue 1)
            item(next, R.string.guide_step_tick, R.string.guide_step_tick_desc, R.drawable.ic_p_check,
                    () -> tick(first, true));
        }
        // The other steps still to do (the section "Steps" of old, so links to it still work)
        if (todo.size() > 1) {
            PreferenceCategory rest = section(screen, R.string.guide_goal_steps, R.string.guide_goal_todo);
            for (int i = 1; i < todo.size(); i++) stepRow(rest, todo.get(i));
        }
        // Steps with nothing to tick (the section's title says they are optional)
        if (!optional.isEmpty()) {
            PreferenceCategory opt = section(screen, R.string.guide_goal_optional);
            for (String step : optional) {
                mark(stepRow(opt, step), MARK_INFO);
            }
            note(opt, getText(R.string.guide_goal_optional_note));
        }
        // Done, folded: "3 steps" in the list of the page's other sections
        if (!finished.isEmpty()) {
            PreferenceCategory doneSection = section(screen, R.string.guide_goal_done);
            for (String step : finished) {
                boolean byHand = found(c, step, s) == 0;
                Preference row = item(doneSection, getString(stepTitle(step)),
                        byHand ? getText(R.string.guide_step_ticked) : doneSummary(step, s),
                        stepIcon(step), byHand ? () -> askTicked(step) : () -> run(step));
                if (!byHand && "strict".equals(step) && mStrictApplied) details(row, R.string.guide_goal_strict_on);
                mark(row, MARK_OK);
            }
        }
        // A screen opened for one section only ("Done"): once that section is gone the whole guide
        // shows, and it stays when the section comes back
        if (mOnly != 0 && findSection(screen, mOnly) == null && mOnly != R.string.guide_goal_yours
                && mOnly != R.string.hub_help) {
            mOnly = 0;
            requireActivity().setTitle(getTitle());
        }
        // The goal itself: another one at any time
        PreferenceCategory yours = section(screen, R.string.guide_goal_yours);
        item(yours, getString(R.string.guide_goal_choose), getString(R.string.guide_goal_choose_desc),
                R.drawable.ic_p_sparkle, () -> chooseGoal(goal));
        // Last: the words Shelter uses (the goal "Just looking around" has it as a step). In
        // this section: a row of its own at the end of the page was drawn inside the card of
        // the steps above it, as if it were one more step
        if (!Arrays.asList(steps(goal)).contains("help")) {
            PreferenceCategory words = section(screen, R.string.hub_help);
            item(words, getString(R.string.term_title), getString(R.string.term_title_desc),
                    R.drawable.ic_p_help, this::showGlossary);
        }
    }

    // The summary of a step that is done: says so in words (next to the check mark)
    private CharSequence doneSummary(String step, Bundle s) {
        if ("strict".equals(step) && mStrictApplied) return getText(R.string.guide_goal_strict_on_short);
        if ("keyboard".equals(step)) {
            String label = s.getString("keyboardLabel", "");
            if (!label.isEmpty()) {
                return getString(R.string.plus_done) + " · " + getString(R.string.guide_step_keyboard_now,
                        BidiFormatter.getInstance().unicodeWrap(label));
            }
        }
        return getText(R.string.plus_done);
    }
}
