package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;

import net.typeblog.shelter.R;

// Pop-up windows with a bit more care than a plain list: a round coloured symbol on top, a
// centred title, one line about what happens, and big tiles or rows to tap. Colours are
// colour resources (R.color.cat_lock); the ones without a colour use the app's accent.
final class PlusDialogs {
    private PlusDialogs() {
    }

    interface Pick {
        void pick(int which);
    }

    // Red, for anything that deletes or wipes
    static final int DANGER = R.color.cat_quarantine;
    // Finds the round symbol of a window again, to colour it red (danger())
    private static final String SYMBOL_TAG = "plus_dialog_symbol";

    // "15 min", "1 h", "1 h 30 min"
    static String duration(Context c, int minutes) {
        if (minutes < 60) return c.getString(R.string.plus_minutes_short, minutes);
        int h = minutes / 60, m = minutes % 60;
        return m == 0 ? c.getString(R.string.plus_hours_short, h)
                : c.getString(R.string.plus_hours_minutes_short, h, m);
    }

    private static int color(Context c, int colorRes) {
        return ContextCompat.getColor(c, colorRes == 0 ? R.color.colorAccent : colorRes);
    }

    // A colour made readable as text on a pale (or, at night, dark) tint of itself
    static int accentText(Context c, int colorRes) {
        int color = color(c, colorRes);
        return HubFragment.night(c) ? ColorUtils.blendARGB(color, 0xFFFFFFFF, 0.45f)
                : ColorUtils.blendARGB(color, 0xFF000000, 0.3f);
    }

    private static int tint(Context c, int colorRes, float strength) {
        return ColorUtils.setAlphaComponent(color(c, colorRes),
                (int) (255 * Math.min(1f, strength * (HubFragment.night(c) ? 1.6f : 1f))));
    }

    private static TextView text(Context c, CharSequence s, float sp, int colorRes) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(ContextCompat.getColor(c, colorRes));
        return t;
    }

    private static LinearLayout.LayoutParams wide() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    // The top of such a window: symbol in a tinted circle, title and a short explanation
    static View header(Context c, int icon, CharSequence title, CharSequence text) {
        return header(c, icon, R.color.colorAccent, title, text);
    }

    static View header(Context c, int icon, int color, CharSequence title, CharSequence text) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView symbol = new ImageView(c);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(tint(c, color, 0.16f));
        symbol.setBackground(circle);
        symbol.setImageResource(icon == 0 ? R.drawable.ic_p_about : icon);
        symbol.setImageTintList(ColorStateList.valueOf(accentText(c, color)));
        symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        symbol.setTag(SYMBOL_TAG);
        int pad = ListStyle.dp(c, 14);
        symbol.setPadding(pad, pad, pad, pad);
        int size = ListStyle.dp(c, 60);
        box.addView(symbol, new LinearLayout.LayoutParams(size, size));

        TextView t = text(c, title, 21, R.color.colorTextPrimary);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        ViewCompat.setAccessibilityHeading(t, true);
        LinearLayout.LayoutParams lp = wide();
        lp.topMargin = ListStyle.dp(c, 14);
        box.addView(t, lp);

        if (!TextUtils.isEmpty(text)) {
            TextView d = text(c, text, 14.5f, R.color.colorTextSecondary);
            d.setGravity(Gravity.CENTER);
            d.setLineSpacing(0, 1.15f);
            LinearLayout.LayoutParams dp = wide();
            dp.topMargin = ListStyle.dp(c, 6);
            box.addView(d, dp);
        }
        return box;
    }

    // A window built from header(): fill in the buttons and show it
    static AlertDialog.Builder card(Context c, int icon, CharSequence title, CharSequence text) {
        return card(c, icon, R.color.colorAccent, title, text);
    }

    static AlertDialog.Builder card(Context c, int icon, int color, CharSequence title, CharSequence text) {
        View header = header(c, icon, color, title, text);
        int pad = ListStyle.dp(c, 24);
        header.setPadding(pad, pad + ListStyle.dp(c, 4), pad, ListStyle.dp(c, 8));
        return new AlertDialog.Builder(c).setView(header);
    }

    // A ScrollView that takes at most part of the screen's height, so the buttons stay visible.
    // When there is more than fits, its edges fade and show a thin line, so it is clear that it
    // scrolls.
    private static ScrollView scroller(Context c, float share) {
        final int max = (int) (c.getResources().getDisplayMetrics().heightPixels * share);
        ScrollView scroll = new ScrollView(c) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int mode = MeasureSpec.getMode(heightMeasureSpec), size = MeasureSpec.getSize(heightMeasureSpec);
                int cap = mode == MeasureSpec.UNSPECIFIED ? max : Math.min(size, max);
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST));
            }
        };
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(ListStyle.dp(c, 32));
        int edges = View.SCROLL_INDICATOR_TOP | View.SCROLL_INDICATOR_BOTTOM;
        scroll.setScrollIndicators(edges, edges);
        return scroll;
    }

    // A long text (an explanation, "Learn more", a section's (i)) under the same header, in a
    // box that scrolls and takes at most 60 % of the screen. Fill in the buttons and show it.
    static AlertDialog.Builder scrollCard(Context c, int icon, int color, CharSequence title, CharSequence body) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ListStyle.dp(c, 24);
        View header = header(c, icon, color, title, null);
        header.setPadding(pad, pad + ListStyle.dp(c, 4), pad, 0);
        box.addView(header, wide());

        ScrollView scroll = scroller(c, 0.6f);
        TextView t = text(c, body, 15, R.color.colorTextPrimary);
        t.setLineSpacing(0, 1.2f);
        t.setGravity(Gravity.START);
        t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        t.setTextIsSelectable(true);
        t.setPadding(pad, ListStyle.dp(c, 14), pad, ListStyle.dp(c, 8));
        scroll.addView(t, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(scroll, wide());
        return new AlertDialog.Builder(c).setView(box);
    }

    // A window to pick one of a few short choices (durations, levels) from big tiles
    static AlertDialog tiles(Context c, int icon, CharSequence title, CharSequence text,
                             CharSequence[] labels, Pick pick) {
        return tiles(c, icon, R.color.colorAccent, title, text, labels, -1, pick, null, null);
    }

    // The same, with one more text button (like "No limit") next to Cancel
    static AlertDialog tiles(Context c, int icon, CharSequence title, CharSequence text,
                             CharSequence[] labels, Pick pick, CharSequence extra, Runnable extraAction) {
        return tiles(c, icon, R.color.colorAccent, title, text, labels, -1, pick, extra, extraAction);
    }

    // checked: the tile of the current choice (-1 for none), marked and read as "Selected"
    static AlertDialog tiles(Context c, int icon, int color, CharSequence title, CharSequence text,
                             CharSequence[] labels, int checked, Pick pick) {
        return tiles(c, icon, color, title, text, labels, checked, pick, null, null);
    }

    static AlertDialog tiles(Context c, int icon, int color, CharSequence title, CharSequence text,
                             CharSequence[] labels, int checked, Pick pick, CharSequence extra, Runnable extraAction) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ListStyle.dp(c, 20);
        box.setPadding(pad, ListStyle.dp(c, 28), pad, ListStyle.dp(c, 4));
        box.addView(header(c, icon, color, title, text));

        GridLayout grid = new GridLayout(c);
        // Two columns for four tiles (a square) and for longer words, three otherwise
        boolean longLabel = false;
        for (CharSequence l : labels) longLabel |= l != null && l.length() > 10;
        int columns = labels.length == 4 || longLabel ? 2 : 3;
        grid.setColumnCount(Math.max(1, Math.min(columns, labels.length)));
        LinearLayout.LayoutParams gp = wide();
        gp.topMargin = ListStyle.dp(c, 18);
        box.addView(grid, gp);

        AlertDialog.Builder builder = new AlertDialog.Builder(c)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null);
        if (extra != null) builder.setNeutralButton(extra, (d, w) -> extraAction.run());
        AlertDialog dialog = builder.create();
        int gap = ListStyle.dp(c, 4);
        for (int i = 0; i < labels.length; i++) {
            boolean on = i == checked;
            TextView tile = new TextView(c);
            tile.setText(labels[i]);
            tile.setGravity(Gravity.CENTER);
            tile.setMaxLines(2);
            tile.setEllipsize(TextUtils.TruncateAt.END);
            tile.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            tile.setTypeface(Typeface.create("sans-serif-medium", on ? Typeface.BOLD : Typeface.NORMAL));
            tile.setTextColor(accentText(c, color));
            int side = ListStyle.dp(c, 6);
            tile.setPadding(side, 0, side, 0);
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(ListStyle.dp(c, 18));
            shape.setColor(tint(c, color, on ? 0.30f : 0.12f));
            if (on) shape.setStroke(ListStyle.dp(c, 2), accentText(c, color));
            tile.setBackground(new RippleDrawable(ColorStateList.valueOf(tint(c, color, 0.3f)), shape, null));
            if (on) ViewCompat.setStateDescription(tile, c.getString(R.string.plus_selected));
            final int which = i;
            tile.setOnClickListener(v -> {
                dialog.dismiss();
                pick.pick(which);
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.height = ListStyle.dp(c, 64);
            lp.setMargins(gap, gap, gap, gap);
            grid.addView(tile, lp);
        }
        dialog.show();
        return dialog;
    }

    // A menu of things to do with something (edit a mode, a rule): one row per action, each with
    // its symbol. The row at dangerIndex (-1 for none) deletes or wipes: it is red and comes last.
    static AlertDialog actions(Context c, int icon, int color, CharSequence title,
                               CharSequence[] labels, int[] icons, int dangerIndex, Pick pick) {
        return actions(c, icon, color, title, null, labels, icons, dangerIndex, pick, null, null);
    }

    // The same with a line of text under the title, and one more button (extra, may be null)
    static AlertDialog actions(Context c, int icon, int color, CharSequence title, CharSequence text,
                               CharSequence[] labels, int[] icons, int dangerIndex, Pick pick,
                               CharSequence extra, Runnable extraAction) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ListStyle.dp(c, 24);
        View header = header(c, icon, color, title, text);
        header.setPadding(pad, pad + ListStyle.dp(c, 4), pad, ListStyle.dp(c, 10));
        box.addView(header, wide());

        // Up to three quarters of the screen: the last actions (Delete) stay in sight
        ScrollView scroll = scroller(c, 0.75f);
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(ListStyle.dp(c, 12), 0, ListStyle.dp(c, 12), ListStyle.dp(c, 4));
        scroll.addView(list, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        box.addView(scroll, wide());

        AlertDialog.Builder builder = new AlertDialog.Builder(c)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null);
        if (extra != null) builder.setNeutralButton(extra, (d, w) -> extraAction.run());
        AlertDialog dialog = builder.create();
        for (int k = 0; k < labels.length; k++) {
            // The dangerous one is moved to the end
            int i = dangerIndex < 0 || dangerIndex >= labels.length ? k
                    : k < dangerIndex ? k : k == labels.length - 1 ? dangerIndex : k + 1;
            boolean danger = i == dangerIndex;
            int rowColor = danger ? DANGER : color;
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(ListStyle.dp(c, 56));
            int side = ListStyle.dp(c, 12);
            row.setPadding(side, ListStyle.dp(c, 6), side, ListStyle.dp(c, 6));
            GradientDrawable mask = new GradientDrawable();
            mask.setCornerRadius(ListStyle.dp(c, 16));
            mask.setColor(0xFFFFFFFF);
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(tint(c, rowColor, 0.25f)), null, mask));
            row.setClickable(true);
            row.setFocusable(true);

            int glyph = icons != null && i < icons.length && icons[i] != 0 ? icons[i] : 0;
            if (glyph != 0) {
                ImageView symbol = new ImageView(c);
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor(tint(c, rowColor, 0.16f));
                symbol.setBackground(circle);
                symbol.setImageResource(glyph);
                symbol.setImageTintList(ColorStateList.valueOf(accentText(c, rowColor)));
                symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                int p = ListStyle.dp(c, 8);
                symbol.setPadding(p, p, p, p);
                int size = ListStyle.dp(c, 40);
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(size, size);
                sp.setMarginEnd(ListStyle.dp(c, 14));
                row.addView(symbol, sp);
            }
            TextView label = text(c, labels[i], 16, R.color.colorTextPrimary);
            if (danger) label.setTextColor(accentText(c, DANGER));
            label.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
            label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final int which = i;
            row.setOnClickListener(v -> {
                dialog.dismiss();
                pick.pick(which);
            });
            list.addView(row, wide());
        }
        dialog.show();
        return dialog;
    }

    // Marks a window that is already shown as dangerous: red symbol and a red confirming button
    // (a red pill with white text; full red in both themes, white on it reads well)
    static void danger(AlertDialog shown) {
        if (shown == null) return;
        Context c = shown.getContext();
        int red = accentText(c, DANGER);
        if (shown.getWindow() != null) {
            View symbol = shown.getWindow().getDecorView().findViewWithTag(SYMBOL_TAG);
            if (symbol instanceof ImageView) {
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor(tint(c, DANGER, 0.16f));
                symbol.setBackground(circle);
                ((ImageView) symbol).setImageTintList(ColorStateList.valueOf(red));
            }
        }
        Button yes = shown.getButton(AlertDialog.BUTTON_POSITIVE);
        if (yes != null) {
            int fill = color(c, DANGER);
            int[][] states = {{-android.R.attr.state_enabled}, {}};
            yes.setBackgroundTintList(new ColorStateList(states,
                    new int[]{ColorUtils.setAlphaComponent(fill, 90), fill}));
            yes.setTextColor(new ColorStateList(states,
                    new int[]{ColorUtils.setAlphaComponent(Color.WHITE, 170), Color.WHITE}));
        }
    }
}
