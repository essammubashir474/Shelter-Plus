package net.typeblog.shelter.ui;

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
import androidx.appcompat.app.AlertDialog;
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

    private static final int SUMMARY_LINES = 3;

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
        list.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
            @Override
            public void onChildViewAttachedToWindow(@NonNull View view) {
                TextView summary = view.findViewById(android.R.id.summary);
                TextView title = view.findViewById(android.R.id.title);
                if (summary != null) {
                    // Rows that are only a paragraph of text (no title) are always shown whole
                    boolean paragraph = title == null || title.getVisibility() != View.VISIBLE
                            || TextUtils.isEmpty(title.getText());
                    summary.setMaxLines(paragraph ? Integer.MAX_VALUE : SUMMARY_LINES);
                    summary.setEllipsize(paragraph ? null : TextUtils.TruncateAt.END);
                }
                view.setOnLongClickListener(v -> showDetails(f, list, v));
            }

            @Override
            public void onChildViewDetachedFromWindow(@NonNull View view) {
            }
        });
    }

    // Long press: the whole description of a setting, which the row may show shortened
    private static boolean showDetails(PreferenceFragmentCompat f, RecyclerView list, View row) {
        Preference p = itemAt(list, list.getChildAdapterPosition(row));
        if (p == null || p instanceof PreferenceCategory || !f.isAdded()) return false;
        CharSequence details = p.getExtras().getCharSequence(EXTRA_DETAILS);
        if (details == null) details = p.getSummary();
        if (TextUtils.isEmpty(details)) return false;
        new AlertDialog.Builder(f.requireContext())
                .setTitle(p.getTitle())
                .setMessage(details)
                .setPositiveButton(android.R.string.ok, null)
                .show();
        return true;
    }

    private static Preference itemAt(RecyclerView list, int position) {
        if (position == RecyclerView.NO_POSITION || !(list.getAdapter() instanceof PreferenceGroupAdapter)) return null;
        PreferenceGroupAdapter a = (PreferenceGroupAdapter) list.getAdapter();
        if (position < 0 || position >= a.getItemCount()) return null;
        return a.getItem(position);
    }

    // A coloured rounded tile with the symbol in white, for rows of the main settings page
    static Drawable tile(Context c, int icon, int color) {
        int size = ListStyle.dp(c, 36);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(ListStyle.dp(c, 11));
        bg.setColor(ContextCompat.getColor(c, color));
        bg.setSize(size, size);
        Drawable glyph = ContextCompat.getDrawable(c, icon);
        if (glyph == null) return bg;
        glyph = glyph.mutate();
        glyph.setTint(Color.WHITE);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{bg, glyph});
        int inset = ListStyle.dp(c, 7);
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

        private static boolean isHeader(Preference p) {
            return p instanceof PreferenceCategory;
        }

        private boolean isTop(RecyclerView list, int pos) {
            Preference prev = itemAt(list, pos - 1);
            return prev == null || isHeader(prev);
        }

        private boolean isBottom(RecyclerView list, int pos) {
            Preference next = itemAt(list, pos + 1);
            return next == null || isHeader(next);
        }

        @Override
        public void getItemOffsets(@NonNull Rect out, @NonNull View view, @NonNull RecyclerView list,
                                   @NonNull RecyclerView.State state) {
            int pos = list.getChildAdapterPosition(view);
            Preference p = itemAt(list, pos);
            if (p == null) return;
            if (isHeader(p)) {
                out.set(mMargin, pos == 0 ? mGap / 2 : mGap, mMargin, 0);
            } else {
                out.set(mMargin, pos == 0 ? mGap : 0, mMargin, isBottom(list, pos) ? mGap : 0);
            }
        }

        @Override
        public void onDraw(@NonNull Canvas canvas, @NonNull RecyclerView list, @NonNull RecyclerView.State state) {
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i);
                int pos = list.getChildAdapterPosition(child);
                Preference p = itemAt(list, pos);
                if (p == null || isHeader(p)) continue;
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
