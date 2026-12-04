package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import net.typeblog.shelter.R;

// Pop-up windows with a bit more care than a plain list: a round coloured symbol on top, a
// centred title, one line about what happens, and big tiles to tap
final class PlusDialogs {
    private PlusDialogs() {
    }

    interface Pick {
        void pick(int which);
    }

    // "15 min", "1 h", "1 h 30 min"
    static String duration(Context c, int minutes) {
        if (minutes < 60) return c.getString(R.string.plus_minutes_short, minutes);
        int h = minutes / 60, m = minutes % 60;
        return m == 0 ? c.getString(R.string.plus_hours_short, h)
                : c.getString(R.string.plus_hours_minutes_short, h, m);
    }

    private static int accent(Context c) {
        return ContextCompat.getColor(c, R.color.colorAccent);
    }

    // Accent colour made readable as text on a pale (or, at night, dark) tint of itself
    private static int accentText(Context c) {
        return HubFragment.night(c) ? ColorUtils.blendARGB(accent(c), 0xFFFFFFFF, 0.45f)
                : ColorUtils.blendARGB(accent(c), 0xFF000000, 0.3f);
    }

    private static int tint(Context c, float strength) {
        return ColorUtils.setAlphaComponent(accent(c), (int) (255 * strength * (HubFragment.night(c) ? 1.6f : 1f)));
    }

    // The top of such a window: symbol in a tinted circle, title and a short explanation
    static View header(Context c, int icon, CharSequence title, CharSequence text) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView symbol = new ImageView(c);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(tint(c, 0.16f));
        symbol.setBackground(circle);
        symbol.setImageResource(icon);
        symbol.setImageTintList(ColorStateList.valueOf(accentText(c)));
        int pad = ListStyle.dp(c, 14);
        symbol.setPadding(pad, pad, pad, pad);
        int size = ListStyle.dp(c, 60);
        box.addView(symbol, new LinearLayout.LayoutParams(size, size));

        TextView t = new TextView(c);
        t.setText(title);
        t.setGravity(Gravity.CENTER);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setTextColor(ContextCompat.getColor(c, R.color.colorTextPrimary));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ListStyle.dp(c, 14);
        box.addView(t, lp);

        if (!TextUtils.isEmpty(text)) {
            TextView d = new TextView(c);
            d.setText(text);
            d.setGravity(Gravity.CENTER);
            d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            d.setLineSpacing(0, 1.15f);
            d.setTextColor(ContextCompat.getColor(c, R.color.colorTextSecondary));
            LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dp.topMargin = ListStyle.dp(c, 6);
            box.addView(d, dp);
        }
        return box;
    }

    // A window built from header(): fill in the buttons and show it
    static AlertDialog.Builder card(Context c, int icon, CharSequence title, CharSequence text) {
        View header = header(c, icon, title, text);
        int pad = ListStyle.dp(c, 24);
        header.setPadding(pad, pad + ListStyle.dp(c, 4), pad, ListStyle.dp(c, 8));
        return new AlertDialog.Builder(c).setView(header);
    }

    // A window to pick one of a few short choices (durations, levels) from big tiles
    static AlertDialog tiles(Context c, int icon, CharSequence title, CharSequence text,
                             CharSequence[] labels, Pick pick) {
        return tiles(c, icon, title, text, labels, pick, null, null);
    }

    // The same, with one more text button (like "No limit") next to Cancel
    static AlertDialog tiles(Context c, int icon, CharSequence title, CharSequence text,
                             CharSequence[] labels, Pick pick, CharSequence extra, Runnable extraAction) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = ListStyle.dp(c, 20);
        box.setPadding(pad, ListStyle.dp(c, 28), pad, ListStyle.dp(c, 4));
        box.addView(header(c, icon, title, text));

        GridLayout grid = new GridLayout(c);
        int columns = labels.length == 4 ? 2 : 3;
        grid.setColumnCount(columns);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gp.topMargin = ListStyle.dp(c, 18);
        box.addView(grid, gp);

        AlertDialog.Builder builder = new AlertDialog.Builder(c)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null);
        if (extra != null) builder.setNeutralButton(extra, (d, w) -> extraAction.run());
        AlertDialog dialog = builder.create();
        int gap = ListStyle.dp(c, 4);
        for (int i = 0; i < labels.length; i++) {
            TextView tile = new TextView(c);
            tile.setText(labels[i]);
            tile.setGravity(Gravity.CENTER);
            tile.setMaxLines(2);
            tile.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            tile.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tile.setTextColor(accentText(c));
            int side = ListStyle.dp(c, 6);
            tile.setPadding(side, 0, side, 0);
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(ListStyle.dp(c, 18));
            shape.setColor(tint(c, 0.12f));
            tile.setBackground(new RippleDrawable(ColorStateList.valueOf(tint(c, 0.3f)), shape, null));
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
}
