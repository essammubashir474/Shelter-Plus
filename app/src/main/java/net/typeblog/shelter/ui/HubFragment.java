package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.text.BidiFormatter;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.util.DebugLog;
import net.typeblog.shelter.util.LocalStorageManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// The "Plus" tab: a colourful map of everything Shelter Plus can do. On top a header (greeting,
// a plain status line, quick buttons), then at most one card (the set-up steps, the set-up card
// of a new install, or a note about the new look), then six big illustrated cards ("Every day",
// or "For you" once a goal is chosen), then the other features as compact coloured rows in four
// groups that fold. Every feature is at most one tap away.
public class HubFragment extends Fragment {
    // The groups of the features that are not big cards
    static final String GROUP_EVERYDAY = "everyday", GROUP_SAFETY = "safety", GROUP_PROFILE = "profile",
            GROUP_HELP = "help";
    private static final String[] GROUPS = {GROUP_EVERYDAY, GROUP_SAFETY, GROUP_PROFILE, GROUP_HELP};
    // LocalStorageManager boolean, + a group: the group is open. Missing: open unless simple view.
    static final String PREF_OPEN = "plus_hub_open_";
    // LocalStorageManager boolean: "All set" was shown once for the goal's steps
    static final String PREF_DONE_SHOWN = "plus_start_done_shown";
    // LocalStorageManager string: the goal as last read from the work profile, so the big cards
    // do not jump when the tab opens before the work profile has answered
    static final String PREF_GOAL_SEEN = "plus_hub_goal";

    private static final String P = "net.typeblog.shelter.ui.";

    // One feature: icon, colour, title, description (each with a shorter text where this
    // language has it), the page it opens, its group
    static class Card {
        final int icon, color, title, titleShort, desc, descShort;
        final String page, group;

        Card(int icon, int color, int title, int titleShort, int desc, int descShort, String page, String group) {
            this.icon = icon;
            this.color = color;
            this.title = title;
            this.titleShort = titleShort;
            this.desc = desc;
            this.descShort = descShort;
            this.page = page;
            this.group = group;
        }

        String name() {
            return page.substring(P.length());
        }

        // The same title as the page it opens
        CharSequence title(Context c) {
            return ShortText.pick(c, titleShort, title);
        }

        CharSequence desc(Context c) {
            return ShortText.pick(c, descShort, desc);
        }

        // What the feature is doing right now, from the work profile's summary; null: nothing
        // to say (the description is shown)
        CharSequence status(Context c, Bundle s) {
            if (name().equals("UpdatesPage")) {
                net.typeblog.shelter.plus.Updater.Release r = net.typeblog.shelter.plus.Updater.known(c);
                return r == null ? null : c.getString(R.string.update_new, r.tag);
            }
            if (s == null || !s.getBoolean("ok")) return null;
            switch (name()) {
                case "ModesPage": {
                    String mode = s.getString("mode", "");
                    if (mode.isEmpty()) return null;
                    return ShortText.pick(c, R.string.hub_card_mode_now, R.string.hub_status_mode,
                            BidiFormatter.getInstance().unicodeWrap(mode));
                }
                case "FocusPage": {
                    long until = s.getLong("focusUntil");
                    if (until > 0) {
                        String time = android.text.format.DateFormat.getTimeFormat(c).format(new java.util.Date(until));
                        return ShortText.pick(c, R.string.hub_card_focus_until, R.string.hub_status_focus, time);
                    }
                    int limits = s.getInt("limits");
                    if (limits > 0 && newTexts(c)) {
                        return c.getResources().getQuantityString(R.plurals.hub_card_limits, limits, limits);
                    }
                    return null;
                }
                case "QuarantinePage": {
                    int n = s.getInt("quarantined");
                    if (n <= 0) return null;
                    // The page's own count, with plural forms
                    return c.getResources().getQuantityString(R.plurals.quarantine_status_n, n, n);
                }
                case "AutomationFragment": {
                    int n = s.getInt("autoFreeze");
                    // The same rule as the page's top card: apps on the list and a trigger that
                    // is on, there or the classic screen-lock switch this profile keeps
                    boolean any = net.typeblog.shelter.util.FreezeAutomation.freezesByItself(n,
                            s.getBoolean("autoFreezeOn"),
                            net.typeblog.shelter.util.SettingsManager.getInstance().getAutoFreezeServiceEnabled());
                    return any && newTexts(c) ? c.getResources().getQuantityString(R.plurals.hub_card_auto, n, n) : null;
                }
                case "AppsPage":
                    return s.getInt("apps") == 0 && newTexts(c) ? c.getString(R.string.hub_card_apps_empty) : null;
                case "GuidePage": {
                    String goal = s.getString("goal", "");
                    Bundle guide = s.getBundle("guide");
                    if (goal.isEmpty() || guide == null || !ShortText.translated(c, R.string.plus_step_left)) return null;
                    int[] p = GuideGoalPage.progress(c, goal, guide);
                    return p[1] > 0 ? c.getString(R.string.plus_step_left, p[0], p[1]) : null;
                }
                default:
                    return null;
            }
        }
    }

    // A state replaces a translated description only where the new texts are translated too,
    // so a card is never half in English
    static boolean newTexts(Context c) {
        return ShortText.translated(c, R.string.hub_card_apps_empty);
    }

    // Every feature (22 cards, spec 3.3), in the order of its group
    private static final Card[] CARDS = {
            new Card(R.drawable.ic_p_dual, R.color.cat_dual, R.string.hub_dual, 0, R.string.hub_dual_desc, R.string.hub_dual_desc_short, P + "DualPage", GROUP_EVERYDAY),
            new Card(R.drawable.ic_p_focus, R.color.cat_focus, R.string.hub_focus, 0, R.string.hub_focus_desc, R.string.hub_focus_desc_short, P + "FocusPage", GROUP_EVERYDAY),
            new Card(R.drawable.ic_p_notifications, R.color.cat_notifications, R.string.hub_notifications, 0, R.string.hub_notifications_desc, R.string.hub_notifications_desc_short, P + "NotificationsPage", GROUP_EVERYDAY),
            new Card(R.drawable.ic_p_modes, R.color.cat_modes, R.string.hub_modes, 0, R.string.hub_modes_desc, R.string.hub_modes_desc_short, P + "ModesPage", GROUP_EVERYDAY),
            new Card(R.drawable.ic_p_contacts, R.color.cat_life, R.string.hub_life, 0, R.string.hub_life_desc, R.string.hub_life_desc_short, P + "LifePage", GROUP_EVERYDAY),
            new Card(R.drawable.ic_p_files, R.color.cat_files, R.string.hub_files, 0, R.string.hub_files_desc, R.string.hub_files_desc_short, P + "FilesPage", GROUP_EVERYDAY),
            new Card(R.drawable.ic_p_quarantine, R.color.cat_quarantine, R.string.hub_quarantine, R.string.hub_quarantine_short, R.string.hub_quarantine_desc, R.string.hub_quarantine_desc_short, P + "QuarantinePage", GROUP_SAFETY),
            new Card(R.drawable.ic_p_visibility, R.color.cat_exposure, R.string.hub_exposure, 0, R.string.hub_exposure_desc, R.string.hub_exposure_desc_short, P + "ExposurePage", GROUP_SAFETY),
            new Card(R.drawable.ic_p_network, R.color.cat_network, R.string.hub_network, R.string.hub_network_short, R.string.hub_network_desc, R.string.hub_network_desc_short, P + "WorkSettingsFragments$NetworkFragment", GROUP_SAFETY),
            new Card(R.drawable.ic_p_lock, R.color.cat_lock, R.string.hub_lockplus, 0, R.string.hub_lockplus_desc, R.string.hub_lockplus_desc_short, P + "LockPlusPage", GROUP_SAFETY),
            new Card(R.drawable.ic_p_support, R.color.cat_support, R.string.hub_safety, 0, R.string.hub_safety_desc, R.string.hub_safety_desc_short, P + "SafetyPage", GROUP_SAFETY),
            new Card(R.drawable.ic_p_automation, R.color.cat_automation, R.string.hub_automation, R.string.hub_automation_short, R.string.hub_automation_desc, R.string.hub_automation_desc_short, P + "AutomationFragment", GROUP_PROFILE),
            new Card(R.drawable.ic_p_apps, R.color.cat_apps, R.string.hub_apps, R.string.hub_apps_short, R.string.hub_apps_desc, R.string.hub_apps_desc_short, P + "AppsPage", GROUP_PROFILE),
            new Card(R.drawable.ic_p_tune, R.color.cat_power, R.string.hub_power, 0, R.string.hub_power_desc, R.string.hub_power_desc_short, P + "PowerPage", GROUP_PROFILE),
            new Card(R.drawable.ic_p_work, R.color.cat_work, R.string.hub_work_settings, 0, R.string.hub_work_settings_desc, R.string.hub_work_settings_desc_short, P + "WorkHubPage", GROUP_PROFILE),
            new Card(R.drawable.ic_p_sparkle, R.color.cat_guide, R.string.hub_guide, 0, R.string.hub_guide_desc, R.string.hub_guide_desc_short, P + "GuidePage", GROUP_HELP),
            new Card(R.drawable.ic_p_help, R.color.cat_help, R.string.hub_help, 0, R.string.hub_help_desc, R.string.hub_help_desc_short, P + "HelpPage", GROUP_HELP),
            new Card(R.drawable.ic_p_health, R.color.cat_health, R.string.hub_health, 0, R.string.hub_health_desc, R.string.hub_health_desc_short, P + "HealthPage", GROUP_HELP),
            new Card(R.drawable.ic_p_update, R.color.cat_update, R.string.hub_update, 0, R.string.hub_update_desc, R.string.hub_update_desc_short, P + "UpdatesPage", GROUP_HELP),
            new Card(R.drawable.ic_p_theme, R.color.cat_look, R.string.hub_look, 0, R.string.hub_look_desc, R.string.hub_look_desc_short, P + "LookPage", GROUP_HELP),
            new Card(R.drawable.ic_p_trophy, R.color.cat_stats, R.string.hub_stats, R.string.hub_stats_short, R.string.hub_stats_desc, 0, P + "StatsPage", GROUP_HELP),
            new Card(R.drawable.ic_p_settings, R.color.cat_settings, R.string.hub_settings, 0, R.string.hub_settings_desc, R.string.hub_settings_desc_short, P + "SettingsFragment", GROUP_HELP),
    };

    // A card's title as the Plus tab shows it (the short one where there is one), for any
    // place that names the page by the card's long title id, such as the search results
    static CharSequence cardTitle(Context c, int title) {
        for (Card card : CARDS) {
            if (card.title == title) return ShortText.pick(c, card.titleShort, card.title);
        }
        return c.getText(title);
    }

    private static Card card(String name) {
        for (Card c : CARDS) if (c.name().equals(name)) return c;
        throw new IllegalArgumentException(name);
    }

    // The six big cards: the owner's daily jobs, or the set of the goal chosen in the set-up
    // guide (spec 3.4)
    static String[] bigCards(String goal) {
        switch (goal == null ? "" : goal) {
            case "second":
                return new String[]{"DualPage", "NotificationsPage", "AppsPage", "FocusPage", "ModesPage", "AutomationFragment"};
            case "untrusted":
                return new String[]{"QuarantinePage", "ExposurePage", "WorkSettingsFragments$NetworkFragment", "AppsPage",
                        "NotificationsPage", "AutomationFragment"};
            case "kids":
                return new String[]{"ModesPage", "FocusPage", "LockPlusPage", "AppsPage", "LifePage", "NotificationsPage"};
            case "work":
                return new String[]{"ModesPage", "NotificationsPage", "LockPlusPage", "FilesPage", "FocusPage", "AutomationFragment"};
            case "privacy":
                return new String[]{"WorkSettingsFragments$NetworkFragment", "QuarantinePage", "ExposurePage", "LockPlusPage",
                        "SafetyPage", "AppsPage"};
            default:
                // No goal yet, "explore" or "none"
                return new String[]{"DualPage", "FocusPage", "NotificationsPage", "ModesPage", "AutomationFragment", "AppsPage"};
        }
    }

    private static boolean personal(String goal) {
        return goal != null && !goal.isEmpty() && !"explore".equals(goal) && !"none".equals(goal);
    }

    // ---- rows ----

    private static final int TYPE_HEADER = 0, TYPE_SECTION = 1, TYPE_CARD = 2, TYPE_NOTICE = 3, TYPE_GROUP = 4,
            TYPE_ROW = 5;

    private static final Object HEADER = new Object();

    // A group of compact rows; a tap on its title folds or unfolds it
    private static final class Group {
        final String id;
        final List<Card> cards = new ArrayList<>();
        boolean open;

        Group(String id) {
            this.id = id;
        }
    }

    // A compact row (a feature inside a group)
    private static final class Row {
        final Card card;

        Row(Card card) {
            this.card = card;
        }
    }

    // The card under the header
    private static final int NOTICE_NONE = 0, NOTICE_PROGRESS = 1, NOTICE_DONE = 2, NOTICE_START = 3, NOTICE_NEW_LOOK = 4,
            NOTICE_UPDATE = 5;

    private static final class Notice {
        final int kind;

        Notice(int kind) {
            this.kind = kind;
        }
    }

    // HEADER, Notice, Integer (the title of the big cards), Card (big), Group, Row
    private final List<Object> mRows = new ArrayList<>();
    private RecyclerView mList;
    private GridLayoutManager mLayout;

    private static int columns(android.content.res.Configuration config) {
        return config.screenWidthDp >= 600 ? 3 : 2;
    }

    // Turning the phone no longer rebuilds the screen (manifest): the columns follow the width
    @Override
    public void onConfigurationChanged(@NonNull android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (mLayout != null) mLayout.setSpanCount(columns(newConfig));
    }
    private Bundle mSummary = null;
    private boolean mSummaryLoaded = false;
    // What the rows were built for (simple view, goal, the card under the header)
    private String mBuiltFor = null;
    private int mNotice = NOTICE_NONE;
    // "All set" stays while this tab lives, though it is marked as shown
    private boolean mDoneShowing = false;

    private static LocalStorageManager store() {
        return LocalStorageManager.getInstance();
    }

    // The goal from the work profile; before it answered, the one it said last time
    private String goal() {
        if (mSummary != null && mSummary.getBoolean("ok") && mSummary.containsKey("goal")) {
            return mSummary.getString("goal", "");
        }
        return store().getString(PREF_GOAL_SEEN, "");
    }

    // {done, all} of the goal's steps, or null when not known (no goal, no answer yet)
    private int[] progress(Context c) {
        String goal = goal();
        Bundle guide = mSummary != null ? mSummary.getBundle("guide") : null;
        if (goal.isEmpty() || guide == null) return null;
        return GuideGoalPage.progress(c, goal, guide);
    }

    // A new version the user did not wave away yet; null: none known
    private static net.typeblog.shelter.plus.Updater.Release news(Context c) {
        net.typeblog.shelter.plus.Updater.Release r = net.typeblog.shelter.plus.Updater.known(c);
        return r == null || r.tag.equals(store().getString(net.typeblog.shelter.plus.Updater.PREF_CARD_HIDDEN, ""))
                ? null : r;
    }

    // Which card goes under the header (spec 3.8)
    private int noticeKind(Context c) {
        if (news(c) != null) return NOTICE_UPDATE;
        boolean hidden = store().getBoolean(FirstRun.PREF_START_HIDDEN, false);
        String goal = goal();
        if (!goal.isEmpty() && !hidden) {
            int[] p = progress(c);
            if (p != null && p[1] > 0) {
                if (p[0] < p[1]) return NOTICE_PROGRESS;
                if (mDoneShowing || !store().getBoolean(PREF_DONE_SHOWN, false)) return NOTICE_DONE;
            }
        }
        if (store().getBoolean(FirstRun.PREF_FRESH, false) && goal.isEmpty() && !hidden) return NOTICE_START;
        if (!store().getBoolean(FirstRun.PREF_NEW_LOOK_SEEN, false)) return NOTICE_NEW_LOOK;
        return NOTICE_NONE;
    }

    private String signature(Context c) {
        return ListStyle.simple() + "|" + goal() + "|" + noticeKind(c);
    }

    private boolean groupOpen(String id) {
        return store().getBoolean(PREF_OPEN + id, !ListStyle.simple());
    }

    private void buildRows() {
        Context c = requireContext();
        mRows.clear();
        mRows.add(HEADER);
        mNotice = noticeKind(c);
        if (mNotice == NOTICE_DONE && !mDoneShowing) {
            // Shown once: from now on only while this tab lives
            mDoneShowing = true;
            store().setBoolean(PREF_DONE_SHOWN, true);
        }
        if (mNotice != NOTICE_NONE) mRows.add(new Notice(mNotice));

        String goal = goal();
        List<String> big = Arrays.asList(bigCards(goal));
        mRows.add(personal(goal) ? ShortText.pickRes(c, R.string.hub_section_for_you, R.string.hub_section_everyday)
                : R.string.hub_section_everyday);
        for (String name : big) mRows.add(card(name));

        // The other features, each once, in their groups; groups left empty are not shown
        for (String id : GROUPS) {
            Group g = new Group(id);
            for (Card card : CARDS) {
                if (card.group.equals(id) && !big.contains(card.name())) g.cards.add(card);
            }
            if (g.cards.isEmpty()) continue;
            g.open = groupOpen(id);
            mRows.add(g);
            if (g.open) for (Card card : g.cards) mRows.add(new Row(card));
        }
        mBuiltFor = signature(c);
    }

    // Rebuild the rows when what they show changed, else only bind them again (states, header)
    private void update() {
        if (mList == null || mList.getAdapter() == null || getContext() == null) return;
        if (!signature(requireContext()).equals(mBuiltFor)) {
            buildRows();
            mList.getAdapter().notifyDataSetChanged();
        } else {
            mList.getAdapter().notifyItemRangeChanged(0, mRows.size());
        }
    }

    private boolean mSimple = ListStyle.simple();

    @Override
    public void onStart() {
        super.onStart();
        // Simple view may have been switched in Look and feel: the groups start as it says
        if (ListStyle.simple() != mSimple) {
            for (String id : GROUPS) store().remove(PREF_OPEN + id);
        }
        mSimple = ListStyle.simple();
        // The goal or a card under the header may have changed on another screen
        update();
    }

    // The colourful illustration of a card (design/assets/04-hub-cards), by the page it opens;
    // 0 keeps the symbol in a coloured circle. Pages show it on their hero card too.
    static int art(String page) {
        if (page == null || !page.startsWith(P)) return 0;
        switch (page.substring(P.length())) {
            case "ModesPage": return R.drawable.art_card_modes;
            case "FocusPage": return R.drawable.art_card_focus;
            case "DualPage": return R.drawable.art_card_dual;
            case "NotificationsPage": return R.drawable.art_card_notifications;
            case "QuarantinePage": return R.drawable.art_card_quarantine;
            case "WorkHubPage": return R.drawable.art_card_work_settings;
            case "WorkSettingsFragments$NetworkFragment": return R.drawable.art_card_network;
            case "AppsPage": return R.drawable.art_card_apps;
            case "FilesPage": return R.drawable.art_card_files;
            case "AutomationFragment": return R.drawable.art_card_automation;
            // Rules are automation too (they have no card of their own)
            case "RulesPage": return R.drawable.art_card_automation;
            case "StatsPage": return R.drawable.art_card_stats;
            case "LookPage": return R.drawable.art_card_look;
            case "HealthPage": return R.drawable.art_card_health;
            case "HelpPage": return R.drawable.art_card_help;
            case "UpdatesPage": return R.drawable.art_card_update;
            case "SettingsFragment": return R.drawable.art_card_settings;
            default: return 0;
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_hub, container, false);
        mList = view.findViewById(R.id.hub_list);
        buildRows();
        GridLayoutManager layout = new GridLayoutManager(requireContext(), columns(getResources().getConfiguration()));
        mLayout = layout;
        layout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return position < mRows.size() && mRows.get(position) instanceof Card ? 1 : layout.getSpanCount();
            }
        });
        mList.setLayoutManager(layout);
        mList.setAdapter(new Adapter());
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(mList, (v, insets) -> {
            int bottom = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).bottom;
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), bottom + ListStyle.dp(v.getContext(), 104));
            return insets;
        });
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshSummary();
        net.typeblog.shelter.plus.Updater.setListener(mUpdateChecked);
    }

    // A check for a new version is over: its card may have to show
    private final Runnable mUpdateChecked = () -> {
        if (isAdded()) update();
    };

    @Override
    public void onPause() {
        super.onPause();
        net.typeblog.shelter.plus.Updater.clearListener(mUpdateChecked);
    }

    private IShelterService work() {
        if (!(getActivity() instanceof MainActivity)) return null;
        return ((MainActivity) getActivity()).getService(true);
    }

    // The summary asks the work profile about every app: off the main thread, so a profile with
    // many apps cannot make the tab stutter
    private static final java.util.concurrent.ExecutorService SUMMARY =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean mSummaryLoading = false;

    void refreshSummary() {
        IShelterService work = work();
        if (work == null || mSummaryLoading) return;
        mSummaryLoading = true;
        SUMMARY.execute(() -> {
            Bundle summary;
            try {
                summary = work.call(PlusCommands.GET_SUMMARY, new Bundle());
            } catch (Exception e) {
                DebugLog.e("Hub: could not read the summary", e);
                summary = null;
            }
            final Bundle result = summary;
            android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
            main.post(() -> {
                mSummaryLoading = false;
                if (!isAdded()) return;
                mSummary = result;
                mSummaryLoaded = true;
                if (result != null && result.getBoolean("ok") && result.containsKey("goal")) {
                    store().setString(PREF_GOAL_SEEN, result.getString("goal", ""));
                }
                update();
            });
        });
    }

    private MainActivity main() {
        return getActivity() instanceof MainActivity ? (MainActivity) getActivity() : null;
    }

    private void open(Card card) {
        MainActivity main = main();
        if (main != null) main.openPage(card.page, null);
    }

    private void openUpdates() {
        MainActivity main = main();
        if (main != null) main.openPage(P + "UpdatesPage", null);
    }

    private void openGoalPage() {
        MainActivity main = main();
        if (main != null) main.openPage(P + "GuideGoalPage", null);
    }

    static int surface(Context context) {
        return ContextCompat.getColor(context, R.color.colorPrimary);
    }

    static boolean night(Context context) {
        return (context.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    // A soft version of a category colour, used for card backgrounds. In dark mode the cards are
    // lifted a little above the background and coloured a little more, so they stay visible
    // instead of melting into black.
    static int tint(Context context, int color, float amount) {
        if (night(context)) {
            int lifted = ColorUtils.blendARGB(surface(context), 0xFFFFFFFF, 0.07f);
            return ColorUtils.blendARGB(lifted, color, Math.min(0.5f, amount * 1.6f));
        }
        return ColorUtils.blendARGB(surface(context), color, amount);
    }

    // ---- the header ----

    private void bindHeader(View view) {
        Context context = view.getContext();
        int accent = ContextCompat.getColor(context, R.color.colorAccent);
        view.setBackgroundTintList(ColorStateList.valueOf(tint(context, accent, 0.16f)));
        bindLinks(view);
        TextView title = view.findViewById(R.id.hub_header_title);
        TextView status = view.findViewById(R.id.hub_header_status);
        title.setText(PlusCommands.headerTitle(context, mSummary));
        boolean ok = mSummary != null && mSummary.getBoolean("ok");
        // No work apps yet: say how to get one, and offer only that (where it is translated)
        boolean empty = ok && mSummary.getInt("apps") == 0 && ShortText.translated(context, R.string.hub_status_empty);
        if (!mSummaryLoaded) {
            status.setText(ShortText.pick(context, R.string.hub_status_connecting, R.string.hub_status_unknown));
        } else if (empty) {
            status.setText(R.string.hub_status_empty);
        } else {
            status.setText(PlusCommands.headerStatus(context, mSummary));
        }
        // The tip of the day: not in simple view, nor when a card under the header has news
        TextView tip = view.findViewById(R.id.hub_header_tip);
        String t = ListStyle.simple() || mNotice != NOTICE_NONE ? null : HelpPage.tipOfTheDay(context);
        tip.setVisibility(t == null ? View.GONE : View.VISIBLE);
        if (t != null) tip.setText(context.getString(R.string.hub_tip, t));
        LinearLayout actions = view.findViewById(R.id.hub_header_actions);
        actions.removeAllViews();
        if (empty) {
            addChip(actions, R.drawable.ic_p_apps, context.getText(R.string.hub_action_add_apps), null, R.color.cat_apps, () -> {
                MainActivity main = main();
                if (main != null) main.showTab(0);
            });
            return;
        }
        // Freezes the auto-freeze list only, which the old label "Freeze all" did not say
        CharSequence freeze = ShortText.pick(context, R.string.hub_action_freeze_list, R.string.hub_action_freeze_all);
        CharSequence freezeDesc = ShortText.translated(context, R.string.hub_action_freeze_list_desc)
                ? context.getText(R.string.hub_action_freeze_list_desc) : null;
        addChip(actions, R.drawable.ic_p_freeze, freeze, freezeDesc, R.color.cat_files, () -> QuickActions.freezeAll(this));
        addChip(actions, R.drawable.ic_p_unfreeze, context.getText(R.string.hub_action_unfreeze_all), null, R.color.cat_focus,
                () -> QuickActions.unfreezeAll(this));
        addChip(actions, R.drawable.ic_p_focus, context.getText(R.string.hub_action_focus), null, R.color.cat_quarantine,
                () -> QuickActions.focus(this));
        addChip(actions, R.drawable.ic_p_modes, context.getText(R.string.hub_action_mode), null, R.color.cat_modes,
                () -> QuickActions.chooseMode(this));
    }

    // The three round buttons in the card's free corner: who makes Shelter Plus, how to support
    // it, and where to report a problem (the same as in About in the settings)
    private void bindLinks(View view) {
        bindLink(view.findViewById(R.id.hub_link_credits), R.color.cat_stats, R.string.settings_fork,
                () -> AboutLinks.credits(requireActivity()));
        bindLink(view.findViewById(R.id.hub_link_donate), R.color.cat_support, R.string.settings_donate,
                () -> AboutLinks.donate(requireActivity()));
        bindLink(view.findViewById(R.id.hub_link_report), R.color.cat_quarantine, R.string.settings_bug_report,
                () -> AboutLinks.report(requireActivity(), () -> {
                    MainActivity main = main();
                    if (main != null) main.openPage(P + "HealthPage", null);
                }));
    }

    // One quiet circle, a little lighter than the card, with the symbol in its own colour
    private static void bindLink(ImageView button, int colorRes, int label, Runnable action) {
        Context c = button.getContext();
        android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
        circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        circle.setColor(tint(c, ContextCompat.getColor(c, R.color.colorAccent), 0.30f));
        int inset = ListStyle.dp(c, 6);
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(ColorUtils.setAlphaComponent(PlusDialogs.accentText(c, colorRes), 70)),
                new android.graphics.drawable.InsetDrawable(circle, inset), null));
        // The inset background brings a padding of its own, which made the symbol fill the circle
        int pad = ListStyle.dp(c, 14);
        button.setPadding(pad, pad, pad, pad);
        button.setImageTintList(ColorStateList.valueOf(PlusDialogs.accentText(c, colorRes)));
        // A long press says what it is
        androidx.appcompat.widget.TooltipCompat.setTooltipText(button, c.getText(label));
        button.setOnClickListener(v -> {
            ListStyle.feedback(v);
            action.run();
        });
    }

    // Quick buttons in rows of two, so all of them are visible on a phone
    private void addChip(LinearLayout grid, int icon, CharSequence label, CharSequence description, int colorRes,
                         Runnable action) {
        Context context = grid.getContext();
        LinearLayout parent;
        if (grid.getChildCount() == 0 || ((LinearLayout) grid.getChildAt(grid.getChildCount() - 1)).getChildCount() >= 2) {
            parent = new LinearLayout(context);
            parent.setOrientation(LinearLayout.HORIZONTAL);
            // Not lined up by the first line of text: that pushed a chip of two lines down
            // and cut off its bottom
            parent.setBaselineAligned(false);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = grid.getChildCount() == 0 ? 0 : (int) (8 * context.getResources().getDisplayMetrics().density);
            grid.addView(parent, rowLp);
        } else {
            parent = (LinearLayout) grid.getChildAt(grid.getChildCount() - 1);
        }
        int color = ContextCompat.getColor(context, colorRes);
        TextView chip = new TextView(context);
        chip.setText(label);
        if (description != null) chip.setContentDescription(description);
        chip.setTextSize(14);
        chip.setTextColor(ContextCompat.getColor(context, R.color.colorTextPrimary));
        chip.setBackgroundResource(R.drawable.hub_chip_bg);
        chip.setBackgroundTintList(ColorStateList.valueOf(tint(context, color, 0.30f)));
        int pad = (int) (12 * context.getResources().getDisplayMetrics().density);
        // A rounded box that grows with its text (long words, large text): room above and below
        chip.setPadding(pad, pad * 5 / 6, pad + pad / 3, pad * 5 / 6);
        chip.setMinHeight((int) (44 * context.getResources().getDisplayMetrics().density));
        chip.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        chip.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        Drawable d = ContextCompat.getDrawable(context, icon);
        if (d != null) {
            d = d.mutate();
            d.setTint(color);
            int size = (int) (20 * context.getResources().getDisplayMetrics().density);
            d.setBounds(0, 0, size, size);
            chip.setCompoundDrawablesRelative(d, null, null, null);
            chip.setCompoundDrawablePadding(pad / 2);
        }
        chip.setOnClickListener(v -> action.run());
        chip.setClickable(true);
        chip.setFocusable(true);
        // Both chips of a row as tall as the taller one
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        if (parent.getChildCount() == 0) lp.setMarginEnd(pad * 2 / 3);
        parent.addView(chip, lp);
    }

    // ---- the card under the header ----

    // The name of the first step of the goal that is not done (as GuideGoalPage shows it);
    // 0 when none or unknown
    private int nextStep(Context c) {
        String goal = goal();
        Bundle guide = mSummary != null ? mSummary.getBundle("guide") : null;
        if (goal.isEmpty() || guide == null) return 0;
        for (String step : GuideGoalPage.steps(goal)) {
            if (GuideGoalPage.done(c, step, guide) == 0) return GuideGoalPage.stepTitle(step);
        }
        return 0;
    }

    private void bindNotice(View view, Notice notice) {
        Context c = view.getContext();
        int category = notice.kind == NOTICE_UPDATE ? R.color.cat_update : R.color.cat_guide;
        int color = ContextCompat.getColor(c, category);
        view.setBackgroundTintList(ColorStateList.valueOf(tint(c, color, 0.16f)));
        TextView title = view.findViewById(R.id.hub_notice_title);
        TextView text = view.findViewById(R.id.hub_notice_text);
        ProgressBar bar = view.findViewById(R.id.hub_notice_progress);
        TextView primary = view.findViewById(R.id.hub_notice_primary);
        TextView secondary = view.findViewById(R.id.hub_notice_secondary);
        primary.setBackgroundTintList(ColorStateList.valueOf(tint(c, color, 0.30f)));
        secondary.setTextColor(PlusDialogs.accentText(c, category));
        int[] p = progress(c);
        CharSequence primaryLabel = null, secondaryLabel = null;
        Runnable primaryAction = null, secondaryAction = null, tap = null;
        switch (notice.kind) {
            case NOTICE_UPDATE: {
                net.typeblog.shelter.plus.Updater.Release r = news(c);
                if (r == null) break;
                String summary = r.summary();
                title.setText(c.getString(R.string.update_available_title, r.tag));
                text.setText(summary.isEmpty() ? c.getText(R.string.update_available_desc) : summary);
                primaryLabel = ShortText.pick(c, R.string.update_hero_install, R.string.update_install);
                primaryAction = this::openUpdates;
                secondaryLabel = c.getText(R.string.plus_not_now);
                secondaryAction = () -> {
                    store().setString(net.typeblog.shelter.plus.Updater.PREF_CARD_HIDDEN, r.tag);
                    update();
                };
                tap = this::openUpdates;
                break;
            }
            case NOTICE_PROGRESS: {
                // The goal's short name, as on its tile
                title.setText(GuideGoalPage.goalTile(c, goal()));
                int next = nextStep(c);
                text.setText(p == null ? null : next != 0
                        ? c.getString(R.string.hub_progress, p[0], p[1], c.getString(next))
                        : c.getString(R.string.plus_step_left, p[0], p[1]));
                primaryLabel = c.getText(R.string.hub_notice_continue);
                primaryAction = this::openGoalPage;
                secondaryLabel = c.getText(R.string.plus_not_now);
                secondaryAction = () -> {
                    store().setBoolean(FirstRun.PREF_START_HIDDEN, true);
                    update();
                };
                tap = this::openGoalPage;
                break;
            }
            case NOTICE_DONE:
                title.setText(R.string.hub_all_set);
                text.setText(R.string.hub_all_set_text);
                primaryLabel = c.getText(R.string.hub_got_it);
                primaryAction = () -> {
                    mDoneShowing = false;
                    update();
                };
                tap = this::openGoalPage;
                break;
            case NOTICE_START:
                title.setText(R.string.hub_start_title);
                text.setText(R.string.hub_start_text);
                primaryLabel = c.getText(R.string.hub_start_button);
                primaryAction = this::chooseGoal;
                secondaryLabel = c.getText(R.string.plus_not_now);
                secondaryAction = () -> {
                    store().setBoolean(FirstRun.PREF_START_HIDDEN, true);
                    update();
                };
                tap = this::chooseGoal;
                break;
            default:
                title.setText(R.string.hub_new_look_title);
                text.setText(R.string.hub_new_look_text);
                primaryLabel = c.getText(R.string.hub_got_it);
                primaryAction = () -> {
                    store().setBoolean(FirstRun.PREF_NEW_LOOK_SEEN, true);
                    update();
                };
                if (goal().isEmpty()) {
                    secondaryLabel = c.getText(R.string.hub_choose_goal);
                    secondaryAction = () -> {
                        store().setBoolean(FirstRun.PREF_NEW_LOOK_SEEN, true);
                        chooseGoal();
                        update();
                    };
                }
                break;
        }
        boolean showBar = p != null && p[1] > 0 && (notice.kind == NOTICE_PROGRESS || notice.kind == NOTICE_DONE);
        if (showBar) {
            bar.setProgressDrawable(bar(c, color));
            bar.setMax(p[1]);
            bar.setProgress(Math.max(0, Math.min(p[0], p[1])));
            bar.setContentDescription(c.getString(R.string.plus_step_left, p[0], p[1]));
        }
        bar.setVisibility(showBar ? View.VISIBLE : View.GONE);
        bindButton(primary, primaryLabel, primaryAction);
        bindButton(secondary, secondaryLabel, secondaryAction);
        final Runnable onTap = tap;
        if (onTap != null) {
            view.setOnClickListener(v -> onTap.run());
        } else {
            view.setOnClickListener(null);
            view.setClickable(false);
        }
    }

    private static void bindButton(TextView button, CharSequence label, Runnable action) {
        if (label == null || action == null) {
            button.setOnClickListener(null);
            button.setVisibility(View.GONE);
            return;
        }
        button.setText(label);
        button.setOnClickListener(v -> {
            ListStyle.feedback(v);
            action.run();
        });
        button.setVisibility(View.VISIBLE);
    }

    private void chooseGoal() {
        MainActivity main = main();
        if (main != null) FirstRun.chooseGoal(main);
    }

    // A rounded bar in the colour over a pale track
    private static Drawable bar(Context c, int color) {
        float radius = ListStyle.dp(c, 3);
        GradientDrawable track = new GradientDrawable();
        track.setCornerRadius(radius);
        track.setColor(ColorUtils.setAlphaComponent(color, night(c) ? 90 : 60));
        GradientDrawable fill = new GradientDrawable();
        fill.setCornerRadius(radius);
        fill.setColor(color);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{track,
                new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        return layers;
    }

    // ---- cards, groups and rows ----

    private CharSequence groupTitle(Context c, String id) {
        switch (id) {
            // Where this language lacks the new titles: translated ones that still fit what the
            // group holds and differ from the "Every day" over the big cards ("More", "Work profile")
            case GROUP_EVERYDAY:
                return ShortText.pick(c, R.string.hub_section_everyday_more, R.string.files_more);
            case GROUP_SAFETY:
                return ShortText.pick(c, R.string.hub_section_protect_short, R.string.hub_section_protect);
            case GROUP_PROFILE:
                return ShortText.pick(c, R.string.hub_section_apps_files_short, R.string.settings_work_profile);
            default:
                return c.getText(R.string.hub_section_help);
        }
    }

    // The description of a card, or its live state in bold in the card's colour
    private void bindDescription(TextView desc, Card card) {
        Context c = desc.getContext();
        CharSequence status = card.status(c, mSummary);
        if (status != null) {
            desc.setText(status);
            desc.setTypeface(null, Typeface.BOLD);
            desc.setTextColor(PlusDialogs.accentText(c, card.color));
        } else {
            desc.setText(card.desc(c));
            desc.setTypeface(null, Typeface.NORMAL);
            desc.setTextColor(ContextCompat.getColor(c, R.color.colorTextSecondary));
        }
    }

    private void bindCard(View view, Card card) {
        Context context = view.getContext();
        int color = ContextCompat.getColor(context, card.color);
        view.setBackgroundTintList(ColorStateList.valueOf(tint(context, color, 0.13f)));
        View iconBg = view.findViewById(R.id.hub_card_icon_bg);
        iconBg.setBackgroundTintList(ColorStateList.valueOf(color));
        ImageView icon = view.findViewById(R.id.hub_card_icon);
        icon.setImageResource(card.icon);
        icon.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
        // The card's illustration replaces the tinted symbol in a circle, where there is one
        int art = art(card.page);
        ImageView artView = view.findViewById(R.id.hub_card_art);
        artView.setVisibility(art != 0 ? View.VISIBLE : View.GONE);
        iconBg.setVisibility(art != 0 ? View.GONE : View.VISIBLE);
        if (art != 0) artView.setImageResource(art);
        TextView title = view.findViewById(R.id.hub_card_title);
        TextView desc = view.findViewById(R.id.hub_card_desc);
        title.setText(card.title(context));
        bindDescription(desc, card);
        view.setContentDescription(TextUtils.concat(title.getText(), ". ", desc.getText()));
        view.setOnClickListener(v -> open(card));
    }

    private void bindRow(View view, Card card) {
        Context context = view.getContext();
        int color = ContextCompat.getColor(context, card.color);
        view.setBackgroundTintList(ColorStateList.valueOf(tint(context, color, 0.10f)));
        ImageView tile = view.findViewById(R.id.hub_row_tile);
        tile.setImageDrawable(SettingsStyle.tile(context, card.icon, card.color, 40));
        TextView title = view.findViewById(R.id.hub_row_title);
        TextView desc = view.findViewById(R.id.hub_row_desc);
        title.setText(card.title(context));
        bindDescription(desc, card);
        ImageView chevron = view.findViewById(R.id.hub_row_chevron);
        chevron.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(context, R.color.colorTextSecondary)));
        view.setContentDescription(TextUtils.concat(title.getText(), ". ", desc.getText()));
        view.setOnClickListener(v -> open(card));
    }

    private void bindGroup(View view, Group group) {
        Context c = view.getContext();
        TextView title = view.findViewById(R.id.hub_group_title);
        title.setText(c.getString(R.string.hub_group_count, groupTitle(c, group.id), group.cards.size()));
        ImageView chevron = view.findViewById(R.id.hub_group_chevron);
        chevron.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(c, R.color.colorAccentText)));
        // The arrow points down while folded and up while open (the end-pointing arrow is
        // mirrored in right-to-left languages, so it turns the other way there)
        boolean rtl = view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                || c.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        chevron.setRotation(group.open ? (rtl ? 90 : -90) : (rtl ? -90 : 90));
        view.setContentDescription(title.getText());
        ViewCompat.setStateDescription(view, c.getString(group.open ? R.string.hub_expanded : R.string.hub_collapsed));
        view.setOnClickListener(v -> toggle(group));
    }

    // Fold or unfold a group, and remember it
    private void toggle(Group group) {
        int at = mRows.indexOf(group);
        if (at < 0 || mList == null || mList.getAdapter() == null) return;
        group.open = !group.open;
        store().setBoolean(PREF_OPEN + group.id, group.open);
        RecyclerView.Adapter<?> adapter = mList.getAdapter();
        if (group.open) {
            List<Object> rows = new ArrayList<>();
            for (Card card : group.cards) rows.add(new Row(card));
            mRows.addAll(at + 1, rows);
            adapter.notifyItemRangeInserted(at + 1, rows.size());
        } else {
            int n = 0;
            while (at + 1 < mRows.size() && mRows.get(at + 1) instanceof Row) {
                mRows.remove(at + 1);
                n++;
            }
            adapter.notifyItemRangeRemoved(at + 1, n);
        }
        adapter.notifyItemChanged(at);
    }

    private class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override
        public int getItemViewType(int position) {
            Object row = mRows.get(position);
            if (row == HEADER) return TYPE_HEADER;
            if (row instanceof Notice) return TYPE_NOTICE;
            if (row instanceof Card) return TYPE_CARD;
            if (row instanceof Group) return TYPE_GROUP;
            if (row instanceof Row) return TYPE_ROW;
            return TYPE_SECTION;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            int layout;
            switch (viewType) {
                case TYPE_HEADER:
                    layout = R.layout.item_hub_header;
                    break;
                case TYPE_NOTICE:
                    layout = R.layout.item_hub_notice;
                    break;
                case TYPE_CARD:
                    layout = R.layout.item_hub_card;
                    break;
                case TYPE_GROUP:
                    layout = R.layout.item_hub_group;
                    break;
                case TYPE_ROW:
                    layout = R.layout.item_hub_row;
                    break;
                default:
                    layout = R.layout.item_hub_section;
                    break;
            }
            View view = LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
            return new RecyclerView.ViewHolder(view) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object row = mRows.get(position);
            View view = holder.itemView;
            if (row == HEADER) {
                bindHeader(view);
            } else if (row instanceof Notice) {
                bindNotice(view, (Notice) row);
            } else if (row instanceof Card) {
                bindCard(view, (Card) row);
            } else if (row instanceof Group) {
                bindGroup(view, (Group) row);
            } else if (row instanceof Row) {
                bindRow(view, ((Row) row).card);
            } else {
                ((TextView) view).setText((Integer) row);
            }
        }

        @Override
        public int getItemCount() {
            return mRows.size();
        }
    }
}
