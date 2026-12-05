package net.typeblog.shelter.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroupAdapter;
import androidx.recyclerview.widget.RecyclerView;

import net.typeblog.shelter.R;

// The look of every settings page: rows grouped on rounded cards over a softly tinted page,
// switches instead of check boxes (see styles.xml), long descriptions cut to a few lines with
// the whole text one long press away, and coloured icon tiles for the main settings page.
final class SettingsStyle {
    private SettingsStyle() {
    }

    // Extra of a Preference: the full explanation shown on a long press, when the summary on
    // the row is a short version of it
    static final String EXTRA_DETAILS = "plus_details";

    // How many lines of a description a row shows before "…": more with larger text, so the
    // same words still fit
    static int summaryLines(Context c) {
        float scale = c.getResources().getConfiguration().fontScale;
        return scale >= 1.3f ? 6 : scale >= 1.15f ? 5 : 3;
    }

    static int pageColor(Context c) {
        int surface = ContextCompat.getColor(c, R.color.colorPrimary);
        int accent = ContextCompat.getColor(c, R.color.colorAccent);
        return HubFragment.night(c) ? surface : ColorUtils.blendARGB(surface, accent, 0.06f);
    }

    static int cardColor(Context c) {
        int surface = ContextCompat.getColor(c, R.color.colorPrimary);
        return HubFragment.night(c) ? ColorUtils.blendARGB(surface, Color.WHITE, 0.07f) : surface;
    }

    static void apply(PreferenceFragmentCompat f) {
        View root = f.getView();
        RecyclerView list = f.getListView();
        if (root == null || list == null) return;
        Context c = f.requireContext();
        root.setBackgroundColor(pageColor(c));
        list.setBackgroundColor(pageColor(c));
        f.setDivider(null);
        list.setClipToPadding(false);
        if (list.getTag(R.id.settings_style_applied) != null) return;
        list.setTag(R.id.settings_style_applied, Boolean.TRUE);
        list.addItemDecoration(new Cards(c));
        final int summaryLines = summaryLines(c);
        list.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
            @Override
            public void onChildViewAttachedToWindow(@NonNull View view) {
                TextView summary = view.findViewById(android.R.id.summary);
                TextView title = view.findViewById(android.R.id.title);
                // A wrapped title starts on the same side as a short one (right-to-left too)
                if (title != null) title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
                if (summary != null) {
                    Preference p = itemAt(list, list.getChildAdapterPosition(view));
                    // Shown whole: rows that are only a paragraph of text (no title), rows that
                    // only show something and have no longer text behind a long press (their
                    // description is all there is), and rows marked to keep their text (data)
                    boolean paragraph = title == null || title.getVisibility() != View.VISIBLE
                            || TextUtils.isEmpty(title.getText());
                    boolean whole = paragraph || p != null && !(p instanceof PreferenceCategory)
                            && (WorkSettingsFragments.Base.flag(p, WorkSettingsFragments.Base.EXTRA_KEEP)
                            || !p.isSelectable() && !hasDetails(p));
                    // The state of a folded section ("More on this page") is one idea
                    boolean index = p != null && WorkSettingsFragments.Base.intExtra(p,
                            WorkSettingsFragments.Base.EXTRA_INDEX) != 0;
                    summary.setMaxLines(index ? 2 : whole ? Integer.MAX_VALUE : summaryLines);
                    summary.setEllipsize(index || !whole ? TextUtils.TruncateAt.END : null);
                }
                view.setOnLongClickListener(v -> showDetails(f, list, v));
            }

            @Override
            public void onChildViewDetachedFromWindow(@NonNull View view) {
            }
        });
    }

    private static boolean hasDetails(Preference p) {
        android.os.Bundle e = p.peekExtras();
        return e != null && !TextUtils.isEmpty(e.getCharSequence(EXTRA_DETAILS));
    }

    // Long press: the whole description of a setting, which the row may show shortened
    private static boolean showDetails(PreferenceFragmentCompat f, RecyclerView list, View row) {
        Preference p = itemAt(list, list.getChildAdapterPosition(row));
        if (p == null || p instanceof PreferenceCategory || p instanceof HeroPreference || !f.isAdded()) return false;
        CharSequence details = p.getExtras().getCharSequence(EXTRA_DETAILS);
        if (details == null) details = p.getSummary();
        if (TextUtils.isEmpty(details)) return false;
        int icon = p.getExtras().getInt(WorkSettingsFragments.Base.EXTRA_ICON, 0);
        int color = R.color.colorAccent;
        if (f instanceof WorkSettingsFragments.Base) {
            WorkSettingsFragments.Base page = (WorkSettingsFragments.Base) f;
            color = page.pageColor();
            if (icon == 0) icon = page.pageIcon();
        }
        CharSequence title = p.getTitle();
        if (TextUtils.isEmpty(title)) title = f.requireActivity().getTitle();
        PlusDialogs.scrollCard(f.requireContext(), icon == 0 ? R.drawable.ic_p_about : icon, color, title, details)
                .setPositiveButton(android.R.string.ok, null)
                .show();
        return true;
    }

    // PreferenceGroupAdapter is marked as the preference library's own, but it is public and is
    // the adapter of every preference list; it is the only way from a row to its Preference. The
    // library's version is fixed in build.gradle, so it cannot change under us.
    @SuppressLint("RestrictedApi")
    private static Preference itemAt(RecyclerView list, int position) {
        if (position == RecyclerView.NO_POSITION || !(list.getAdapter() instanceof PreferenceGroupAdapter)) return null;
        PreferenceGroupAdapter a = (PreferenceGroupAdapter) list.getAdapter();
        if (position < 0 || position >= a.getItemCount()) return null;
        return a.getItem(position);
    }

    // A coloured rounded tile with the symbol in white, for rows of the main settings page
    static Drawable tile(Context c, int icon, int color) {
        return tile(c, icon, color, 36);
    }

    // The same in another size (dp): 44 on the hero card of a page
    static Drawable tile(Context c, int icon, int color, int sizeDp) {
        int size = ListStyle.dp(c, sizeDp);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ListStyle.dp(c, Math.round(sizeDp * 11f / 36f)));
        bg.setColor(ContextCompat.getColor(c, color));
        bg.setSize(size, size);
        Drawable glyph = icon == 0 ? null : ContextCompat.getDrawable(c, icon);
        if (glyph == null) return bg;
        glyph = glyph.mutate();
        glyph.setTint(Color.WHITE);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{bg, glyph});
        int inset = ListStyle.dp(c, Math.round(sizeDp * 7f / 36f));
        layers.setLayerInset(1, inset, inset, inset, inset);
        return layers;
    }

    // Draws the cards: rows between two section titles share one card, rounded at its ends,
    // with hairlines between the rows
    private static final class Cards extends RecyclerView.ItemDecoration {
        private final Paint mCard = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mLine = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mPath = new Path();
        private final RectF mRect = new RectF();
        private final int mMargin, mRadius, mGap, mLineInset;

        Cards(Context c) {
            mCard.setColor(cardColor(c));
            int text = ContextCompat.getColor(c, R.color.colorTextPrimary);
            mLine.setColor(ColorUtils.setAlphaComponent(text, HubFragment.night(c) ? 28 : 18));
            mLine.setStrokeWidth(Math.max(1, ListStyle.dp(c, 1) / 2f));
            mMargin = ListStyle.dp(c, 14);
            mRadius = ListStyle.dp(c, 22);
            mGap = ListStyle.dp(c, 10);
            mLineInset = ListStyle.dp(c, 18);
        }

        // Rows that end a card and draw no card of their own: section titles, the hero card
        // (it has its own background) and pictures
        private static boolean isBreak(Preference p) {
            return p instanceof PreferenceCategory || p instanceof HeroPreference || p instanceof ArtPreference;
        }

        private boolean isTop(RecyclerView list, int pos) {
            Preference prev = itemAt(list, pos - 1);
            return prev == null || isBreak(prev);
        }

        private boolean isBottom(RecyclerView list, int pos) {
            Preference next = itemAt(list, pos + 1);
            return next == null || isBreak(next);
        }

        @Override
        public void getItemOffsets(@NonNull Rect out, @NonNull View view, @NonNull RecyclerView list,
                                   @NonNull RecyclerView.State state) {
            int pos = list.getChildAdapterPosition(view);
            Preference p = itemAt(list, pos);
            if (p == null) return;
            if (p instanceof HeroPreference) {
                out.set(mMargin, mGap, mMargin, mGap / 2);
            } else if (isBreak(p)) {
                out.set(mMargin, pos == 0 ? mGap / 2 : mGap, mMargin, 0);
            } else {
                // A card right under the hero keeps a little space from it
                int top = pos == 0 ? mGap : itemAt(list, pos - 1) instanceof HeroPreference ? mGap / 2 : 0;
                out.set(mMargin, top, mMargin, isBottom(list, pos) ? mGap : 0);
            }
        }

        @Override
        public void onDraw(@NonNull Canvas canvas, @NonNull RecyclerView list, @NonNull RecyclerView.State state) {
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i);
                int pos = list.getChildAdapterPosition(child);
                Preference p = itemAt(list, pos);
                if (p == null || isBreak(p)) continue;
                boolean top = isTop(list, pos), bottom = isBottom(list, pos);
                float dy = child.getTranslationY();
                mRect.set(child.getLeft(), child.getTop() + dy, child.getRight(), child.getBottom() + dy);
                float t = top ? mRadius : 0, b = bottom ? mRadius : 0;
                mPath.reset();
                mPath.addRoundRect(mRect, new float[]{t, t, t, t, b, b, b, b}, Path.Direction.CW);
                canvas.drawPath(mPath, mCard);
                if (!bottom) {
                    canvas.drawLine(mRect.left + mLineInset, mRect.bottom, mRect.right - mLineInset, mRect.bottom, mLine);
                }
            }
        }
    }
}
