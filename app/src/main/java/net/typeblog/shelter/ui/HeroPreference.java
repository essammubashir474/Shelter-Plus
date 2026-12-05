package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import net.typeblog.shelter.R;

import java.util.ArrayList;
import java.util.List;

// The card at the top of a Plus page: one plain sentence about what the page is for, the
// current state, at most one main button, and "Learn more" with the page's full explanation.
// Pages make it with WorkSettingsFragments.Base.hero().
public class HeroPreference extends Preference {
    static final int TONE_NORMAL = 0, TONE_WARN = 1, TONE_ALERT = 2, TONE_GOOD = 3;

    private final int mColor, mIcon;
    private int mArt = 0;
    private CharSequence mLead, mStatus, mButton, mLearnMore, mTitle;
    private int mTone = TONE_NORMAL;
    private int mDone = 0, mTotal = 0;
    private Runnable mAction;
    // Explanations the page put on the screen itself (Base.note(screen, ...)): added to Learn more
    private final List<CharSequence> mNotes = new ArrayList<>();

    // color: a colour resource (the page's), icon: a drawable shown on a tile of that colour
    HeroPreference(Context c, int color, int icon) {
        super(c);
        mColor = color == 0 ? R.color.colorAccent : color;
        mIcon = icon == 0 ? R.drawable.ic_p_settings : icon;
        setLayoutResource(R.layout.pref_hero);
        setPersistent(false);
        setSelectable(false);
        setIconSpaceReserved(false);
        setOrder(-100);
    }

    // A 72dp illustration instead of the icon tile (0: the tile)
    HeroPreference art(int drawable) {
        mArt = drawable;
        notifyChanged();
        return this;
    }

    // What the page is for, in one sentence (always shown whole)
    HeroPreference lead(CharSequence text) {
        mLead = text;
        notifyChanged();
        return this;
    }

    // The current state, in bold: TONE_NORMAL (the page colour), TONE_WARN (amber),
    // TONE_ALERT (red) or TONE_GOOD (green). null hides it.
    HeroPreference status(CharSequence text, int tone) {
        mStatus = text;
        mTone = tone;
        notifyChanged();
        return this;
    }

    // A progress bar (a checklist); hidden when total <= 0
    HeroPreference progress(int done, int total) {
        mDone = done;
        mTotal = total;
        notifyChanged();
        return this;
    }

    // The one thing most people come for; a null label hides the button
    HeroPreference button(CharSequence label, Runnable action) {
        mButton = action == null ? null : label;
        mAction = action;
        notifyChanged();
        return this;
    }

    // The page's full explanation, behind "Learn more"; null hides the link
    HeroPreference learnMore(CharSequence text) {
        mLearnMore = text;
        notifyChanged();
        return this;
    }

    // The title of the Learn more window (the page's title)
    HeroPreference title(CharSequence title) {
        mTitle = title;
        return this;
    }

    // Set by Base.arrange(): the page's own explanations, shown after the Learn more text
    void notes(List<CharSequence> notes) {
        if (mNotes.equals(notes)) return;
        mNotes.clear();
        mNotes.addAll(notes);
        notifyChanged();
    }

    CharSequence leadText() {
        return mLead;
    }

    CharSequence statusText() {
        return mStatus;
    }

    // Learn more: the explanation, then each of the page's notes, as paragraphs
    CharSequence learnMoreText() {
        List<CharSequence> parts = new ArrayList<>();
        if (!TextUtils.isEmpty(mLearnMore)) parts.add(mLearnMore);
        for (CharSequence n : mNotes) if (!TextUtils.isEmpty(n)) parts.add(n);
        if (parts.isEmpty()) return null;
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        for (CharSequence p : parts) {
            if (b.length() > 0) b.append("\n\n");
            b.append(p);
        }
        return b;
    }

    void showLearnMore() {
        CharSequence text = learnMoreText();
        if (TextUtils.isEmpty(text)) return;
        Context c = getContext();
        PlusDialogs.scrollCard(c, mIcon, mColor, mTitle != null ? mTitle : mLead, text)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private int toneColor() {
        switch (mTone) {
            case TONE_WARN:
                return R.color.cat_notifications;
            case TONE_ALERT:
                return R.color.cat_quarantine;
            case TONE_GOOD:
                return R.color.cat_health;
            default:
                return mColor;
        }
    }

    // The state line's colour. Amber is light: in the day it is darkened by half (a dark
    // amber), else it is too faint on the tinted card. At night the usual lighter shade.
    private int statusColor(Context c) {
        if (mTone == TONE_WARN && !HubFragment.night(c)) {
            return ColorUtils.blendARGB(ContextCompat.getColor(c, R.color.cat_notifications), Color.BLACK, 0.5f);
        }
        return PlusDialogs.accentText(c, toneColor());
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        holder.setDividerAllowedAbove(false);
        holder.setDividerAllowedBelow(false);
        Context c = getContext();
        int color = ContextCompat.getColor(c, mColor);
        View card = holder.itemView;
        card.setBackgroundTintList(ColorStateList.valueOf(HubFragment.tint(c, color, 0.13f)));

        ImageView art = (ImageView) holder.findViewById(R.id.hero_art);
        ImageView tile = (ImageView) holder.findViewById(R.id.hero_tile);
        if (mArt != 0) {
            art.setImageResource(mArt);
            art.setVisibility(View.VISIBLE);
            tile.setVisibility(View.GONE);
        } else {
            art.setImageDrawable(null);
            art.setVisibility(View.GONE);
            tile.setImageDrawable(SettingsStyle.tile(c, mIcon, mColor, 44));
            tile.setVisibility(View.VISIBLE);
        }

        TextView lead = (TextView) holder.findViewById(R.id.hero_lead);
        lead.setText(mLead);
        lead.setVisibility(TextUtils.isEmpty(mLead) ? View.GONE : View.VISIBLE);
        TextView status = (TextView) holder.findViewById(R.id.hero_status);
        status.setText(mStatus);
        status.setTextColor(statusColor(c));
        status.setVisibility(TextUtils.isEmpty(mStatus) ? View.GONE : View.VISIBLE);

        ProgressBar progress = (ProgressBar) holder.findViewById(R.id.hero_progress);
        if (mTotal > 0) {
            // bar() picks the side the bar fills from itself. A right-to-left progress bar would
            // also mirror it on its own (and so fill from the wrong side again): keep it plain.
            progress.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            progress.setProgressDrawable(bar(c, color));
            progress.setMax(mTotal);
            progress.setProgress(Math.max(0, Math.min(mDone, mTotal)));
            progress.setContentDescription(c.getString(R.string.plus_step_left, mDone, mTotal));
            progress.setVisibility(View.VISIBLE);
        } else {
            progress.setVisibility(View.GONE);
        }

        TextView button = (TextView) holder.findViewById(R.id.hero_button);
        if (mButton != null && mAction != null) {
            button.setText(mButton);
            button.setBackgroundTintList(ColorStateList.valueOf(HubFragment.tint(c, color, 0.30f)));
            button.setOnClickListener(v -> {
                ListStyle.feedback(v);
                if (mAction != null) mAction.run();
            });
            button.setVisibility(View.VISIBLE);
        } else {
            button.setOnClickListener(null);
            button.setVisibility(View.GONE);
        }

        boolean more = !TextUtils.isEmpty(learnMoreText());
        TextView learn = (TextView) holder.findViewById(R.id.hero_learn_more);
        int linkColor = PlusDialogs.accentText(c, mColor);
        learn.setTextColor(linkColor);
        Drawable info = ContextCompat.getDrawable(c, R.drawable.ic_p_about);
        if (info != null) {
            info = info.mutate();
            int size = ListStyle.dp(c, 20);
            info.setBounds(0, 0, size, size);
            info.setTint(linkColor);
        }
        learn.setCompoundDrawablesRelative(info, null, null, null);
        learn.setOnClickListener(more ? v -> {
            ListStyle.feedback(v);
            showLearnMore();
        } : null);
        learn.setVisibility(more ? View.VISIBLE : View.GONE);
        holder.findViewById(R.id.hero_actions).setVisibility(
                button.getVisibility() == View.VISIBLE || more ? View.VISIBLE : View.GONE);

        // A tap on the card also opens Learn more
        if (more) {
            card.setOnClickListener(v -> {
                ListStyle.feedback(v);
                showLearnMore();
            });
        } else {
            card.setOnClickListener(null);
            card.setClickable(false);
        }
        card.setFocusable(more);
    }

    // A rounded bar in the page colour over a pale track
    private static Drawable bar(Context c, int color) {
        float radius = ListStyle.dp(c, 4);
        GradientDrawable track = new GradientDrawable();
        track.setCornerRadius(radius);
        track.setColor(ColorUtils.setAlphaComponent(color, HubFragment.night(c) ? 90 : 60));
        GradientDrawable fill = new GradientDrawable();
        fill.setCornerRadius(radius);
        fill.setColor(color);
        // The bar fills from where reading starts: the right in Arabic or Hebrew. The side is
        // fixed here (the progress bar is kept left-to-right, see onBindViewHolder): a relative
        // Gravity.START depends on when the bar learns its direction.
        int side = c.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL
                ? Gravity.RIGHT : Gravity.LEFT;
        LayerDrawable layers = new LayerDrawable(new Drawable[]{track,
                new ClipDrawable(fill, side, ClipDrawable.HORIZONTAL)});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        return layers;
    }

    // The button and "Learn more" side by side, or one under the other when they do not fit
    // (long translations, large text)
    public static class WrapRow extends ViewGroup {
        public WrapRow(Context context) {
            this(context, null);
        }

        public WrapRow(Context context, AttributeSet attrs) {
            super(context, attrs);
        }

        private int gap() {
            return ListStyle.dp(getContext(), 12);
        }

        // Children of each line, in order
        private List<List<View>> lines(int available) {
            List<List<View>> lines = new ArrayList<>();
            List<View> line = null;
            int used = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;
                int w = child.getMeasuredWidth();
                if (line == null || used + gap() + w > available) {
                    line = new ArrayList<>();
                    lines.add(line);
                    used = w;
                } else {
                    used += gap() + w;
                }
                line.add(child);
            }
            return lines;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int available = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE / 2
                    : MeasureSpec.getSize(widthMeasureSpec) - getPaddingStart() - getPaddingEnd();
            for (int i = 0; i < getChildCount(); i++) {
                View child = getChildAt(i);
                if (child.getVisibility() != GONE) measureChild(child, widthMeasureSpec, heightMeasureSpec);
            }
            int width = 0, height = 0;
            List<List<View>> lines = lines(available);
            for (int l = 0; l < lines.size(); l++) {
                int w = 0, h = 0;
                for (View v : lines.get(l)) {
                    w += (w > 0 ? gap() : 0) + v.getMeasuredWidth();
                    h = Math.max(h, v.getMeasuredHeight());
                }
                width = Math.max(width, w);
                height += h + (l > 0 ? ListStyle.dp(getContext(), 4) : 0);
            }
            setMeasuredDimension(resolveSize(width + getPaddingStart() + getPaddingEnd(), widthMeasureSpec),
                    resolveSize(height + getPaddingTop() + getPaddingBottom(), heightMeasureSpec));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            int width = r - l;
            int available = width - getPaddingStart() - getPaddingEnd();
            int y = getPaddingTop();
            List<List<View>> lines = lines(available);
            for (int k = 0; k < lines.size(); k++) {
                int h = 0;
                for (View v : lines.get(k)) h = Math.max(h, v.getMeasuredHeight());
                int x = getPaddingStart();
                for (View v : lines.get(k)) {
                    int w = v.getMeasuredWidth(), vh = v.getMeasuredHeight();
                    int top = y + (h - vh) / 2;
                    int left = rtl ? width - x - w : x;
                    v.layout(left, top, left + w, top + vh);
                    x += w + gap();
                }
                y += h + ListStyle.dp(getContext(), 4);
            }
        }
    }
}
