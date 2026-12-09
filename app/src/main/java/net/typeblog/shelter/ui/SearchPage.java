package net.typeblog.shelter.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.typeblog.shelter.R;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

// Search across all settings and Shelter Plus pages (feature 86). The index is generated from
// the pages' code by tools/gen_settings_index.py; a result opens its page and points at the row.
// A row in a folded section opens that section first.
public class SearchPage extends Fragment {
    public static final String ARG_QUERY = "query";
    static final String ARG_HIGHLIGHT = "highlight";
    // int, a section's title id (0: none): pointed at when the row itself is not on the page
    static final String ARG_HIGHLIGHT_SECTION = "highlight_section";

    private static final class Hit {
        final SettingsIndex.Entry entry;
        final String title, summary, page;
        final String haystack;

        Hit(Context c, SettingsIndex.Entry e) {
            entry = e;
            title = c.getString(e.title);
            // The links row's shelterplus://… stays left to right in Arabic and Urdu
            summary = e.summary == R.string.links_desc ? AutomationFragment.linksDesc(c).toString()
                    : e.summary != 0 ? c.getString(e.summary) : "";
            String section = e.section != 0 ? c.getString(e.section) : "";
            // The page of all settings is named as its own title says ("All settings")
            String pageTitle = e.pageTitle == R.string.settings ? SettingsFragment.title(c).toString()
                    : e.pageTitle != 0 ? HubFragment.cardTitle(c, e.pageTitle).toString() : "";
            page = section.isEmpty() || pageTitle.isEmpty() ? pageTitle + section
                    : c.getString(R.string.search_crumb, pageTitle, section);
            // The long name of a card ("Apps and installing") still finds its page
            String longTitle = e.pageTitle != 0 && e.pageTitle != R.string.settings ? c.getString(e.pageTitle) : "";
            haystack = fold(title + " " + summary + " " + pageTitle + " " + longTitle + " " + section);
        }
    }

    private final List<Hit> mAll = new ArrayList<>();
    private final List<Hit> mShown = new ArrayList<>();
    private RecyclerView mList;
    private TextView mEmpty;
    private EditText mInput;
    // Kept while the page waits in the back stack, so Back from a result shows the same search
    private String mQuery = null;

    static String fold(String s) {
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return n.replaceAll("\\p{M}+", "");
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        Context c = requireContext();
        requireActivity().setTitle(R.string.search_settings_title);
        mAll.clear();
        // Samsung Keyboard's switch is only there where that keyboard's port is installed
        net.typeblog.shelter.plus.FeatKeyboard.State keyboard = net.typeblog.shelter.plus.FeatKeyboard.read(c);
        boolean keyboardHere = keyboard.offered();
        for (SettingsIndex.Entry e : SettingsIndex.ENTRIES) {
            // The Android 17 check is only there on Android 17
            if (android.os.Build.VERSION.SDK_INT < 37
                    && (e.title == R.string.guide_a17 || e.title == R.string.guide_a17_section)) continue;
            if (e.title == R.string.kbclip && !keyboardHere) continue;
            mAll.add(new Hit(c, e));
        }

        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);

        mInput = new EditText(c);
        mInput.setHint(R.string.search_settings_hint);
        mInput.setSingleLine(true);
        mInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        mInput.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_p_search, 0, 0, 0);
        mInput.setCompoundDrawablePadding(ListStyle.dp(c, 12));
        mInput.setCompoundDrawableTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(c, R.color.colorTextSecondary)));
        int pad = ListStyle.dp(c, 14);
        mInput.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ListStyle.dp(c, 28));
        bg.setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(
                ContextCompat.getColor(c, R.color.colorAccent), HubFragment.night(c) ? 48 : 24));
        mInput.setBackground(bg);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        int m = ListStyle.dp(c, 16);
        ilp.setMargins(m, ListStyle.dp(c, 12), m, ListStyle.dp(c, 4));
        root.addView(mInput, ilp);

        mEmpty = new TextView(c);
        mEmpty.setGravity(Gravity.CENTER);
        mEmpty.setPadding(m, m * 2, m, m);
        mEmpty.setTextColor(ContextCompat.getColor(c, R.color.colorTextSecondary));
        root.addView(mEmpty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        mList = new RecyclerView(c);
        mList.setLayoutManager(new LinearLayoutManager(c));
        mList.setAdapter(new Adapter());
        mList.setClipToPadding(false);
        root.addView(mList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        ViewCompat.setOnApplyWindowInsetsListener(mList, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(0, 0, 0, bars.bottom + ListStyle.dp(c, 16));
            return insets;
        });

        mInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                filter(s.toString());
            }
        });
        mInput.setOnEditorActionListener((v, actionId, event) -> {
            hideKeyboard();
            return true;
        });
        String query = mQuery != null ? mQuery : getArguments() != null ? getArguments().getString(ARG_QUERY, "") : "";
        mInput.setText(query);
        mInput.setSelection(query.length());
        filter(query);
        return root;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mInput.requestFocus();
        mInput.postDelayed(() -> {
            if (!isAdded()) return;
            InputMethodManager imm = requireContext().getSystemService(InputMethodManager.class);
            if (imm != null) imm.showSoftInput(mInput, InputMethodManager.SHOW_IMPLICIT);
        }, 200);
    }

    @Override
    public void onResume() {
        super.onResume();
        requireActivity().setTitle(R.string.search_settings_title);
    }

    private void hideKeyboard() {
        InputMethodManager imm = requireContext().getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(mInput.getWindowToken(), 0);
    }

    private void filter(String query) {
        mQuery = query;
        mShown.clear();
        String q = fold(query.trim());
        if (q.isEmpty()) {
            mEmpty.setText(R.string.search_settings_empty);
            mEmpty.setVisibility(View.VISIBLE);
            mList.getAdapter().notifyDataSetChanged();
            return;
        }
        String[] words = q.split("\\s+");
        List<int[]> ranked = new ArrayList<>();
        for (int i = 0; i < mAll.size(); i++) {
            Hit h = mAll.get(i);
            boolean all = true;
            for (String w : words) {
                if (!h.haystack.contains(w)) {
                    all = false;
                    break;
                }
            }
            if (!all) continue;
            String t = fold(h.title);
            int score = t.startsWith(q) ? 0 : t.contains(q) ? 1 : t.contains(words[0]) ? 2 : 3;
            ranked.add(new int[]{score, i});
        }
        Collections.sort(ranked, (a, b) -> a[0] != b[0] ? a[0] - b[0] : a[1] - b[1]);
        for (int k = 0; k < ranked.size() && k < 80; k++) mShown.add(mAll.get(ranked.get(k)[1]));
        if (mShown.isEmpty()) {
            mEmpty.setText(getString(R.string.search_settings_none, query.trim()));
            mEmpty.setVisibility(View.VISIBLE);
        } else {
            mEmpty.setVisibility(View.GONE);
        }
        mList.getAdapter().notifyDataSetChanged();
    }

    private void open(Hit h) {
        hideKeyboard();
        Fragment page = getParentFragmentManager().getFragmentFactory()
                .instantiate(requireContext().getClassLoader(), "net.typeblog.shelter.ui." + h.entry.page);
        Bundle args = new Bundle();
        args.putInt(ARG_HIGHLIGHT, h.entry.title);
        // Where to point when the page does not show that row right now
        args.putInt(ARG_HIGHLIGHT_SECTION, h.entry.section);
        page.setArguments(args);
        if (getActivity() instanceof SettingsActivity) ((SettingsActivity) getActivity()).openPage(page);
    }

    private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            Context c = parent.getContext();
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.VERTICAL);
            int h = ListStyle.dp(c, 20), v = ListStyle.dp(c, 12);
            row.setPadding(h, v, h, v);
            TypedValue ripple = new TypedValue();
            c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
            row.setBackgroundResource(ripple.resourceId);
            row.setClickable(true);
            row.setFocusable(true);
            TextView crumb = new TextView(c);
            crumb.setTextSize(12);
            crumb.setTextColor(ContextCompat.getColor(c, R.color.colorAccent));
            TextView title = new TextView(c);
            title.setTextSize(16);
            title.setTextColor(ContextCompat.getColor(c, R.color.colorTextPrimary));
            TextView summary = new TextView(c);
            summary.setTextSize(14);
            summary.setTextColor(ContextCompat.getColor(c, R.color.colorTextSecondary));
            summary.setMaxLines(2);
            summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(crumb);
            row.addView(title);
            row.addView(summary);
            row.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            return new RecyclerView.ViewHolder(row) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Hit hit = mShown.get(position);
            LinearLayout row = (LinearLayout) holder.itemView;
            TextView crumb = (TextView) row.getChildAt(0), title = (TextView) row.getChildAt(1),
                    summary = (TextView) row.getChildAt(2);
            crumb.setText(hit.page);
            crumb.setVisibility(hit.page.isEmpty() || hit.page.equals(hit.title) ? View.GONE : View.VISIBLE);
            title.setText(hit.title);
            summary.setText(hit.summary);
            summary.setVisibility(hit.summary.isEmpty() ? View.GONE : View.VISIBLE);
            row.setOnClickListener(v -> {
                ListStyle.feedback(v);
                open(hit);
            });
        }

        @Override
        public int getItemCount() {
            return mShown.size();
        }
    }

    // ---- pointing at the row on the page that was opened ----

    // Called by settings pages once their view exists: scroll to the row the search pointed at
    // and flash it. Rows that a page adds later (after loading) are found by trying again.
    static void highlight(PreferenceFragmentCompat f) {
        Bundle args = f.getArguments();
        if (args == null || args.getInt(ARG_HIGHLIGHT, 0) == 0) return;
        int id = args.getInt(ARG_HIGHLIGHT);
        int section = args.getInt(ARG_HIGHLIGHT_SECTION, 0);
        args.remove(ARG_HIGHLIGHT);
        args.remove(ARG_HIGHLIGHT_SECTION);
        String title = f.getString(id);
        tryHighlight(f, title, section == 0 ? null : f.getString(section), 0);
    }

    // section: the title of the row's section, or null. A page shows some rows only once
    // something is set up ("Freeze banking apps now" needs banking apps): when the row is still
    // missing on the second look, its section is opened and flashed instead, while the row is
    // looked for a little longer.
    private static void tryHighlight(PreferenceFragmentCompat f, String title, String section, int attempt) {
        if (f.getView() == null || attempt > 4) return;
        f.getView().postDelayed(() -> {
            if (!f.isAdded() || f.getPreferenceScreen() == null) return;
            // A row in a folded section: open that section first (hidden rows have no position
            // in the list), then look again once the list has caught up
            if (f instanceof WorkSettingsFragments.Base
                    && ((WorkSettingsFragments.Base) f).reveal(findAny(f.getPreferenceScreen(), title))) {
                tryHighlight(f, title, section, attempt);
                return;
            }
            Preference p = find(f.getPreferenceScreen(), title);
            if (p == null) {
                boolean pointAtSection = section != null && attempt >= 1 && !section.equals(title);
                if (pointAtSection) tryHighlight(f, section, null, 0);
                tryHighlight(f, title, pointAtSection ? null : section, attempt + 1);
                return;
            }
            RecyclerView list = f.getListView();
            if (list == null) return;
            // Pages refresh their rows right after opening; without change animations a refreshed
            // row keeps its view, and with it the tint
            list.setItemAnimator(null);
            // Put the row near the top, below its section title, rather than at the bottom edge
            int pos = list.getAdapter() instanceof PreferenceGroup.PreferencePositionCallback
                    ? ((PreferenceGroup.PreferencePositionCallback) list.getAdapter()).getPreferenceAdapterPosition(p)
                    : RecyclerView.NO_POSITION;
            if (pos != RecyclerView.NO_POSITION && list.getLayoutManager() instanceof LinearLayoutManager) {
                ((LinearLayoutManager) list.getLayoutManager())
                        .scrollToPositionWithOffset(pos, ListStyle.dp(list.getContext(), 72));
            } else {
                f.scrollToPreference(p);
            }
            final int position = pos;
            list.postDelayed(() -> flash(list, position, title), 300);
        }, 150L + attempt * 300L);
    }

    private static Preference find(PreferenceGroup group, String title) {
        return find(group, title, true);
    }

    // The same, hidden rows included
    private static Preference findAny(PreferenceGroup group, String title) {
        return find(group, title, false);
    }

    // A row is found by its title, or by its long title when it shows a shorter one
    private static boolean titled(Preference p, String title) {
        if (p.getTitle() != null && title.contentEquals(p.getTitle())) return true;
        android.os.Bundle e = p.peekExtras();
        CharSequence long_ = e != null ? e.getCharSequence(WorkSettingsFragments.Base.EXTRA_SEARCH_TITLE) : null;
        return long_ != null && title.contentEquals(long_);
    }

    private static Preference find(PreferenceGroup group, String title, boolean visibleOnly) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference p = group.getPreference(i);
            if (visibleOnly && !p.isVisible()) continue;
            if (titled(p, title)) return p;
            if (p instanceof PreferenceGroup) {
                Preference inner = find((PreferenceGroup) p, title, visibleOnly);
                if (inner != null) return inner;
            }
        }
        return null;
    }

    // A short tint over the row, fading out
    private static void flash(RecyclerView list, int position, String title) {
        View row = null;
        if (position != RecyclerView.NO_POSITION) {
            RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
            if (holder != null) row = holder.itemView;
        }
        for (int i = 0; row == null && i < list.getChildCount(); i++) {
            TextView t = list.getChildAt(i).findViewById(android.R.id.title);
            if (t != null && title.contentEquals(t.getText())) row = list.getChildAt(i);
        }
        if (row == null) {
            net.typeblog.shelter.util.DebugLog.d("Search: row not on screen: " + title);
            return;
        }
        final View target = row;
        android.graphics.drawable.ColorDrawable tint = new android.graphics.drawable.ColorDrawable(
                ContextCompat.getColor(list.getContext(), R.color.colorAccent));
        android.graphics.drawable.Drawable old = target.getForeground();
        target.setForeground(tint);
        // Hold, then fade out in a few steps (plain timed steps: they run even where the system
        // has animations turned down)
        int[] alphas = {70, 70, 70, 70, 56, 42, 28, 14, 0};
        for (int i = 0; i < alphas.length; i++) {
            final int alpha = alphas[i];
            final boolean last = i == alphas.length - 1;
            target.postDelayed(() -> {
                tint.setAlpha(alpha);
                target.invalidate();
                if (last) target.setForeground(old);
            }, i * 180L);
        }
    }
}
