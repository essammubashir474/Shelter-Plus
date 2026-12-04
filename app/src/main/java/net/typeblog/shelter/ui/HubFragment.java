package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.util.DebugLog;

import java.util.ArrayList;
import java.util.List;

// The "Plus" tab: a colourful map of everything Shelter Plus can do, grouped by what the user
// wants to achieve, with a status card and quick actions on top.
public class HubFragment extends Fragment {
    // One card: icon, colour, title, one-line description, the page it opens
    static class Card {
        final int icon, color, title, desc;
        final String page;
        final Runnable action;

        Card(int icon, int color, int title, int desc, String page) {
            this(icon, color, title, desc, page, null);
        }

        Card(int icon, int color, int title, int desc, String page, Runnable action) {
            this.icon = icon;
            this.color = color;
            this.title = title;
            this.desc = desc;
            this.page = page;
            this.action = action;
        }
    }

    private static final int TYPE_HEADER = 0, TYPE_SECTION = 1, TYPE_CARD = 2;

    // Rows: Integer = section title, Card = card, null = header
    private final List<Object> mRows = new ArrayList<>();
    private RecyclerView mList;
    private Bundle mSummary = null;

    private static final String P = "net.typeblog.shelter.ui.";

    private void buildRows() {
        mRows.clear();
        mRows.add(null);
        mRows.add(R.string.hub_section_everyday);
        mRows.add(new Card(R.drawable.ic_p_modes, R.color.cat_modes, R.string.hub_modes, R.string.hub_modes_desc, P + "ModesPage"));
        mRows.add(new Card(R.drawable.ic_p_focus, R.color.cat_focus, R.string.hub_focus, R.string.hub_focus_desc, P + "FocusPage"));
        mRows.add(new Card(R.drawable.ic_p_dual, R.color.cat_dual, R.string.hub_dual, R.string.hub_dual_desc, P + "DualPage"));
        mRows.add(new Card(R.drawable.ic_p_notifications, R.color.cat_notifications, R.string.hub_notifications, R.string.hub_notifications_desc, P + "NotificationsPage"));
        mRows.add(new Card(R.drawable.ic_p_contacts, R.color.cat_dual, R.string.hub_life, R.string.hub_life_desc, P + "LifePage"));
        mRows.add(R.string.hub_section_protect);
        mRows.add(new Card(R.drawable.ic_p_quarantine, R.color.cat_quarantine, R.string.hub_quarantine, R.string.hub_quarantine_desc, P + "QuarantinePage"));
        mRows.add(new Card(R.drawable.ic_p_privacy, R.color.cat_work, R.string.hub_work_settings, R.string.hub_work_settings_desc, P + "WorkHubPage"));
        mRows.add(new Card(R.drawable.ic_p_network, R.color.cat_network, R.string.hub_network, R.string.hub_network_desc, P + "WorkSettingsFragments$NetworkFragment"));
        mRows.add(new Card(R.drawable.ic_p_lock, R.color.cat_quarantine, R.string.hub_lockplus, R.string.hub_lockplus_desc, P + "LockPlusPage"));
        mRows.add(new Card(R.drawable.ic_p_privacy, R.color.cat_quarantine, R.string.hub_safety, R.string.hub_safety_desc, P + "SafetyPage"));
        mRows.add(new Card(R.drawable.ic_p_hidden, R.color.cat_work, R.string.hub_exposure, R.string.hub_exposure_desc, P + "ExposurePage"));
        mRows.add(R.string.hub_section_apps_files);
        mRows.add(new Card(R.drawable.ic_p_apps, R.color.cat_apps, R.string.hub_apps, R.string.hub_apps_desc, P + "AppsPage"));
        mRows.add(new Card(R.drawable.ic_p_files, R.color.cat_files, R.string.hub_files, R.string.hub_files_desc, P + "FilesPage"));
        mRows.add(new Card(R.drawable.ic_p_automation, R.color.cat_automation, R.string.hub_automation, R.string.hub_automation_desc, P + "AutomationFragment"));
        mRows.add(new Card(R.drawable.ic_p_tune, R.color.cat_automation, R.string.hub_power, R.string.hub_power_desc, P + "PowerPage"));
        mRows.add(R.string.hub_section_you);
        mRows.add(new Card(R.drawable.ic_p_trophy, R.color.cat_stats, R.string.hub_stats, R.string.hub_stats_desc, P + "StatsPage"));
        mRows.add(new Card(R.drawable.ic_p_theme, R.color.cat_look, R.string.hub_look, R.string.hub_look_desc, P + "LookPage"));
        mRows.add(R.string.hub_section_help);
        mRows.add(new Card(R.drawable.ic_p_health, R.color.cat_health, R.string.hub_health, R.string.hub_health_desc, P + "HealthPage"));
        mRows.add(new Card(R.drawable.ic_p_help, R.color.cat_help, R.string.hub_help, R.string.hub_help_desc, P + "HelpPage"));
        mRows.add(new Card(R.drawable.ic_p_language, R.color.cat_help, R.string.hub_guide, R.string.hub_guide_desc, P + "GuidePage"));
        mRows.add(new Card(R.drawable.ic_p_update, R.color.cat_update, R.string.hub_update, R.string.hub_update_desc, P + "UpdatesPage"));
        mRows.add(new Card(R.drawable.ic_p_settings, R.color.cat_help, R.string.hub_settings, R.string.hub_settings_desc, P + "SettingsFragment"));
        if (ListStyle.simple()) simplify();
    }

    // Simple view (feature 87): the everyday cards only, and a way back to everything
    private static final java.util.Set<String> ADVANCED = new java.util.HashSet<>(java.util.Arrays.asList(
            P + "WorkSettingsFragments$NetworkFragment", P + "FilesPage", P + "AutomationFragment",
            P + "HealthPage", P + "StatsPage", P + "NotificationsPage", P + "LockPlusPage",
            P + "SafetyPage", P + "ExposurePage", P + "PowerPage", P + "GuidePage"));

    private void simplify() {
        List<Object> rows = new ArrayList<>();
        for (Object row : mRows) {
            if (row instanceof Card && ADVANCED.contains(((Card) row).page)) continue;
            rows.add(row);
        }
        // Drop section titles left without cards
        mRows.clear();
        for (int i = 0; i < rows.size(); i++) {
            Object row = rows.get(i);
            boolean next = i + 1 < rows.size() && rows.get(i + 1) instanceof Card;
            if (row instanceof Integer && !next) continue;
            mRows.add(row);
        }
        mRows.add(new Card(R.drawable.ic_p_apps, R.color.cat_look, R.string.hub_show_all, R.string.hub_show_all_desc, null, () -> {
            ListStyle.setSimple(false);
            buildRows();
            if (mList != null && mList.getAdapter() != null) mList.getAdapter().notifyDataSetChanged();
        }));
    }

    @Override
    public void onStart() {
        super.onStart();
        // Simple view may have been switched in Look and feel
        if (mList != null && mList.getAdapter() != null && ListStyle.simple() != mSimple) {
            buildRows();
            mList.getAdapter().notifyDataSetChanged();
        }
        mSimple = ListStyle.simple();
    }

    private boolean mSimple = ListStyle.simple();

    // The colourful illustration of a card (design/assets/04-hub-cards), by the page it opens;
    // 0 keeps the symbol in a coloured circle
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
        int columns = getResources().getConfiguration().screenWidthDp >= 600 ? 3 : 2;
        GridLayoutManager layout = new GridLayoutManager(requireContext(), columns);
        layout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return mRows.get(position) instanceof Card ? 1 : columns;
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
                if (mList != null && mList.getAdapter() != null) mList.getAdapter().notifyItemChanged(0);
            });
        });
    }

    private void open(Card card) {
        if (card.action != null) {
            card.action.run();
            return;
        }
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).openPage(card.page, null);
        }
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

    private void bindHeader(View view) {
        Context context = view.getContext();
        int accent = ContextCompat.getColor(context, R.color.colorAccent);
        view.setBackgroundTintList(ColorStateList.valueOf(tint(context, accent, 0.16f)));
        TextView title = view.findViewById(R.id.hub_header_title);
        TextView status = view.findViewById(R.id.hub_header_status);
        title.setText(PlusCommands.headerTitle(context, mSummary));
        status.setText(PlusCommands.headerStatus(context, mSummary));
        TextView tip = view.findViewById(R.id.hub_header_tip);
        String t = HelpPage.tipOfTheDay(context);
        tip.setVisibility(t == null ? View.GONE : View.VISIBLE);
        if (t != null) tip.setText(context.getString(R.string.hub_tip, t));
        LinearLayout actions = view.findViewById(R.id.hub_header_actions);
        actions.removeAllViews();
        addChip(actions, R.drawable.ic_p_freeze, R.string.hub_action_freeze_all, R.color.cat_files,
                () -> QuickActions.freezeAll(this));
        addChip(actions, R.drawable.ic_p_unfreeze, R.string.hub_action_unfreeze_all, R.color.cat_focus,
                () -> QuickActions.unfreezeAll(this));
        addChip(actions, R.drawable.ic_p_focus, R.string.hub_action_focus, R.color.cat_quarantine,
                () -> QuickActions.focus(this));
        addChip(actions, R.drawable.ic_p_modes, R.string.hub_action_mode, R.color.cat_modes,
                () -> QuickActions.chooseMode(this));
    }

    // Quick buttons in rows of two, so all of them are visible on a phone
    private void addChip(LinearLayout grid, int icon, int label, int colorRes, Runnable action) {
        Context context = grid.getContext();
        LinearLayout parent;
        if (grid.getChildCount() == 0 || ((LinearLayout) grid.getChildAt(grid.getChildCount() - 1)).getChildCount() >= 2) {
            parent = new LinearLayout(context);
            parent.setOrientation(LinearLayout.HORIZONTAL);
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
        chip.setTextSize(14);
        chip.setTextColor(ContextCompat.getColor(context, R.color.colorTextPrimary));
        chip.setBackgroundResource(R.drawable.hub_chip_bg);
        chip.setBackgroundTintList(ColorStateList.valueOf(tint(context, color, 0.30f)));
        int pad = (int) (12 * context.getResources().getDisplayMetrics().density);
        chip.setPadding(pad, pad * 2 / 3, pad + pad / 3, pad * 2 / 3);
        chip.setMinHeight((int) (44 * context.getResources().getDisplayMetrics().density));
        chip.setGravity(android.view.Gravity.CENTER_VERTICAL);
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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (parent.getChildCount() == 0) lp.setMarginEnd(pad * 2 / 3);
        parent.addView(chip, lp);
    }

    private class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override
        public int getItemViewType(int position) {
            Object row = mRows.get(position);
            if (row == null) return TYPE_HEADER;
            return row instanceof Card ? TYPE_CARD : TYPE_SECTION;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            int layout = viewType == TYPE_HEADER ? R.layout.item_hub_header
                    : viewType == TYPE_SECTION ? R.layout.item_hub_section : R.layout.item_hub_card;
            View view = LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
            return new RecyclerView.ViewHolder(view) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object row = mRows.get(position);
            View view = holder.itemView;
            if (row == null) {
                bindHeader(view);
            } else if (row instanceof Integer) {
                ((TextView) view).setText((Integer) row);
            } else {
                Card card = (Card) row;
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
                ((TextView) view.findViewById(R.id.hub_card_title)).setText(card.title);
                ((TextView) view.findViewById(R.id.hub_card_desc)).setText(card.desc);
                view.setContentDescription(context.getString(card.title) + ". " + context.getString(card.desc));
                view.setOnClickListener(v -> open(card));
            }
        }

        @Override
        public int getItemCount() {
            return mRows.size();
        }
    }
}
