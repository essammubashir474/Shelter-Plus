package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import net.typeblog.shelter.R;

import java.util.ArrayList;
import java.util.List;

// The floating, rounded tab bar at the bottom of the main screen. Plain shapes and colours only
// (no blur), so it costs nothing to draw: a slightly see-through capsule, the chosen tab shown as
// a soft pill behind its icon and label, and small number badges.
public class PillNavBar extends LinearLayout {
    public interface OnSelect {
        void selected(int index);
    }

    private final List<View> mItems = new ArrayList<>();
    private final List<ImageView> mIcons = new ArrayList<>();
    private final List<TextView> mLabels = new ArrayList<>();
    private final List<TextView> mBadges = new ArrayList<>();
    private int mSelected = 0;
    private OnSelect mListener;
    // mAccent fills the pill of the chosen tab; mAccentText colours its symbol and label (a
    // lighter shade in dark mode, so they stand out more than the other tabs)
    private final int mAccent, mAccentText, mIdle, mPill;

    public PillNavBar(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(4);
        setPadding(pad, pad, pad, pad);
        boolean night = HubFragment.night(context);
        int surface = ContextCompat.getColor(context, R.color.colorPrimary);
        mAccent = ContextCompat.getColor(context, R.color.colorAccent);
        mAccentText = ContextCompat.getColor(context, R.color.colorAccentText);
        mIdle = ContextCompat.getColor(context, R.color.colorTextSecondary);
        // The capsule: a touch lighter than the page in dark mode, white in light mode, a little
        // see-through, with a hairline edge so it reads on any background
        int bar = night ? ColorUtils.blendARGB(surface, Color.WHITE, 0.10f) : Color.WHITE;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(30));
        bg.setColor(bar);
        bg.setStroke(Math.max(1, dp(1) / 2), night ? 0x26FFFFFF : 0x22000000);
        setBackground(bg);
        setElevation(dp(night ? 8 : 12));
        // Shown once its tabs are added
        setVisibility(INVISIBLE);
        mPill = night ? ColorUtils.setAlphaComponent(mAccent, 70) : ColorUtils.setAlphaComponent(mAccent, 38);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    public void addItem(int icon, int label) {
        addItem(icon, getContext().getText(label));
    }

    // A tab with a label chosen in code (ShortText.pick() of a new and an old name)
    public void addItem(int icon, CharSequence label) {
        final int index = mItems.size();
        Context c = getContext();
        FrameLayout item = new FrameLayout(c);
        item.setClickable(true);
        item.setFocusable(true);
        item.setContentDescription(label);

        LinearLayout column = new LinearLayout(c);
        column.setOrientation(VERTICAL);
        column.setGravity(Gravity.CENTER);
        column.setPadding(0, dp(5), 0, dp(4));
        ImageView iv = new ImageView(c);
        iv.setImageResource(icon);
        iv.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        column.addView(iv, new LinearLayout.LayoutParams(dp(26), dp(26)));
        TextView tv = new TextView(c);
        tv.setText(label);
        tv.setTextSize(11);
        tv.setGravity(Gravity.CENTER);
        tv.setMaxLines(1);
        tv.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(1);
        column.addView(tv, tlp);
        item.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        TextView badge = new TextView(c);
        badge.setTextSize(10);
        badge.setTextColor(Color.WHITE);
        badge.setGravity(Gravity.CENTER);
        badge.setMinWidth(dp(18));
        badge.setPadding(dp(5), 0, dp(5), 0);
        GradientDrawable bb = new GradientDrawable();
        bb.setCornerRadius(dp(9));
        bb.setColor(ContextCompat.getColor(c, R.color.cat_dual));
        badge.setBackground(bb);
        badge.setVisibility(GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(18),
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        blp.topMargin = dp(2);
        blp.leftMargin = dp(22);
        item.addView(badge, blp);

        item.setOnClickListener(v -> {
            ListStyle.feedback(v);
            select(index, true);
            if (mListener != null) mListener.selected(index);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(2), 0, dp(2), 0);
        addView(item, lp);
        mItems.add(item);
        mIcons.add(iv);
        mLabels.add(tv);
        mBadges.add(badge);
        select(mSelected, false);
        setVisibility(VISIBLE);
    }

    public void setOnSelect(OnSelect listener) {
        mListener = listener;
    }

    public void select(int index, boolean animate) {
        mSelected = index;
        for (int i = 0; i < mItems.size(); i++) {
            boolean on = i == index;
            View item = mItems.get(i);
            if (on) {
                GradientDrawable pill = new GradientDrawable();
                pill.setCornerRadius(dp(24));
                pill.setColor(mPill);
                item.setBackground(pill);
                if (animate) {
                    item.setScaleX(0.94f);
                    item.setScaleY(0.94f);
                    item.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
                }
            } else {
                item.setBackground(null);
            }
            int color = on ? mAccentText : mIdle;
            mIcons.get(i).setImageTintList(ColorStateList.valueOf(color));
            mLabels.get(i).setTextColor(color);
            mLabels.get(i).setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            item.setSelected(on);
        }
    }

    // count < 0 hides the badge
    public void setBadge(int index, int count) {
        if (index < 0 || index >= mBadges.size()) return;
        TextView b = mBadges.get(index);
        if (count < 0) {
            b.setVisibility(GONE);
        } else {
            b.setText(count > 99 ? "99+" : String.valueOf(count));
            b.setVisibility(VISIBLE);
        }
    }
}
