package net.typeblog.shelter.ui;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ReplacementSpan;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.text.BidiFormatter;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.PlusCommands;
import net.typeblog.shelter.plus.Stats;
import net.typeblog.shelter.services.ServiceCommands;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;

// Statistics and achievements (features 57-58). Counted on the phone only.
public class StatsPage extends PlusPage {
    @Override
    protected int getTitle() {
        return R.string.hub_stats;
    }

    @Override
    protected int pageColor() {
        return R.color.cat_stats;
    }

    @Override
    protected int pageIcon() {
        return R.drawable.ic_p_trophy;
    }

    // The same name as the card on the Plus tab
    @Override
    protected CharSequence titleText() {
        return ShortText.pick(requireContext(), R.string.hub_stats_short, R.string.hub_stats);
    }

    @Override
    protected int[] openSections() {
        return new int[]{R.string.stats_numbers, R.string.stats_achievements};
    }

    // The folded weeks: the top app and its share, instead of a bar
    private CharSequence mTopTime = null, mTopData = null;

    @Override
    protected CharSequence sectionStatus(int section, PreferenceCategory category) {
        if (section == R.string.stats_week) return mTopTime;
        if (section == R.string.stats_data_week) return mTopData;
        return null;
    }

    // Achievement (by its title) -> its medal, earned and locked (design/assets/08-achievements)
    private static final int[][] MEDALS = {
            {R.string.ach_first_freeze, R.drawable.art_ach_first_freeze, R.drawable.art_ach_first_freeze_locked},
            {R.string.ach_freezer, R.drawable.art_ach_freezer, R.drawable.art_ach_freezer_locked},
            {R.string.ach_ice_age, R.drawable.art_ach_ice_age, R.drawable.art_ach_ice_age_locked},
            {R.string.ach_first_focus, R.drawable.art_ach_first_focus, R.drawable.art_ach_first_focus_locked},
            {R.string.ach_deep_work, R.drawable.art_ach_deep_work, R.drawable.art_ach_deep_work_locked},
            {R.string.ach_shapeshifter, R.drawable.art_ach_shapeshifter, R.drawable.art_ach_shapeshifter_locked},
            {R.string.ach_collector, R.drawable.art_ach_collector, R.drawable.art_ach_collector_locked},
            {R.string.ach_quarantine, R.drawable.art_ach_quarantine, R.drawable.art_ach_quarantine_locked},
            {R.string.ach_limit, R.drawable.art_ach_limit, R.drawable.art_ach_limit_locked},
            {R.string.ach_courier, R.drawable.art_ach_courier, R.drawable.art_ach_courier_locked},
            {R.string.ach_wall, R.drawable.art_ach_wall, R.drawable.art_ach_wall_locked},
            {R.string.ach_shake, R.drawable.art_ach_shake, R.drawable.art_ach_shake_locked},
    };

    static int medal(int title, boolean unlocked) {
        for (int[] m : MEDALS) {
            if (m[0] == title) return unlocked ? m[1] : m[2];
        }
        return 0;
    }

    // A small bar: the filled part in the page's colour, the rest the same colour, faint. It
    // is drawn over one space, so a screen reader passes it by and reads the numbers after it
    // (it was typed as eight block signs, which were read out one by one).
    CharSequence bar(long value, long max) {
        float part = max <= 0 ? 0f : (float) ((double) Math.max(0, Math.min(value, max)) / max);
        boolean rtl = getResources().getConfiguration().getLayoutDirection() == android.view.View.LAYOUT_DIRECTION_RTL;
        // A no-break space: nothing to read out, and not dropped at the start of a line
        SpannableStringBuilder b = new SpannableStringBuilder(String.valueOf((char) 0xA0));
        b.setSpan(new BarSpan(part, ContextCompat.getColor(requireContext(), R.color.cat_stats), rtl),
                0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }

    private static final class BarSpan extends ReplacementSpan {
        // Width and height in text sizes: about as wide as the eight block signs were
        private static final float WIDTH = 5.6f, HEIGHT = 0.5f;
        private final float mPart;
        private final int mColor;
        // Fills from where reading starts
        private final boolean mRtl;

        BarSpan(float part, int color, boolean rtl) {
            mPart = part;
            mColor = color;
            mRtl = rtl;
        }

        @Override
        public int getSize(@NonNull Paint paint, CharSequence text, int start, int end, @Nullable Paint.FontMetricsInt fm) {
            return Math.round(paint.getTextSize() * WIDTH);
        }

        @Override
        public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end, float x, int top, int y,
                         int bottom, @NonNull Paint paint) {
            float width = Math.round(paint.getTextSize() * WIDTH);
            float radius = paint.getTextSize() * HEIGHT / 2f;
            // On the middle of the letters beside it
            float middle = y + (paint.ascent() + paint.descent()) / 2f;
            int color = paint.getColor();
            Paint.Style style = paint.getStyle();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((mColor & 0x00FFFFFF) | 0x40000000);
            canvas.drawRoundRect(x, middle - radius, x + width, middle + radius, radius, radius, paint);
            if (mPart > 0f) {
                // Never thinner than it is high, so a little is still a dot
                float filled = Math.max(2 * radius, width * mPart);
                paint.setColor(mColor);
                if (mRtl) {
                    canvas.drawRoundRect(x + width - filled, middle - radius, x + width, middle + radius, radius, radius, paint);
                } else {
                    canvas.drawRoundRect(x, middle - radius, x + filled, middle + radius, radius, radius, paint);
                }
            }
            paint.setColor(color);
            paint.setStyle(style);
        }
    }

    @Override
    protected void build(PreferenceScreen screen) {
        mTopTime = null;
        mTopData = null;
        Bundle w = workQuiet(PlusCommands.STATS, null);
        Bundle work = w == null ? new Bundle() : w.getBundle("stats");
        Bundle main = Stats.all();
        if (work == null) work = new Bundle();
        long[] totals = new long[Stats.ALL.length];
        for (int i = 0; i < Stats.ALL.length; i++) totals[i] = work.getLong(Stats.ALL[i]) + main.getLong(Stats.ALL[i]);

        // What the page is for, and what Shelter did: how often it froze an app
        HeroPreference hero = hero(screen, R.string.stats_intro, 0);
        long freezes = 0;
        for (int i = 0; i < Stats.ALL.length; i++) if (Stats.FREEZES.equals(Stats.ALL[i])) freezes = totals[i];
        // Where the new texts are not translated yet, the old words of the "Numbers" row
        boolean newTexts = ShortText.translated(requireContext(), R.string.stats_status_none);
        if (freezes > 0) {
            int n = (int) Math.min(Integer.MAX_VALUE, freezes);
            hero.status(newTexts ? getResources().getQuantityString(R.plurals.stats_status_freezes, n, n)
                    : TextUtils.concat(getString(R.string.stats_freezes), " · ", Long.toString(freezes)), HeroPreference.TONE_GOOD);
        } else if (newTexts) {
            // "Nothing counted yet" only when that is true: with other numbers in the list and no
            // freezes there is nothing to say here
            boolean any = false;
            for (long total : totals) if (total != 0) any = true;
            if (!any) hero.status(getString(R.string.stats_status_none), HeroPreference.TONE_NORMAL);
        }
        long since = Math.min(nz(work.getLong(Stats.FIRST_USE)), nz(main.getLong(Stats.FIRST_USE)));
        PreferenceCategory numbers = section(screen, R.string.stats_numbers);
        if (since != Long.MAX_VALUE) {
            text(numbers, getString(R.string.stats_since, DateFormat.getDateInstance().format(new Date(since))));
        }
        int[] labels = {R.string.stats_freezes, R.string.stats_unfreezes, R.string.stats_focus_minutes,
                R.string.stats_focus_sessions, R.string.stats_mode_switches, R.string.stats_clones,
                R.string.stats_limits, R.string.stats_quarantined, R.string.stats_files, R.string.stats_blocked,
                R.string.stats_shakes};
        for (int i = 0; i < Stats.ALL.length; i++) {
            if (totals[i] == 0) continue;
            item(numbers, getString(labels[i]), Long.toString(totals[i]), R.drawable.ic_p_stats, null);
        }
        if (numbers.getPreferenceCount() <= 1) text(numbers, getString(R.string.stats_nothing_yet));

        // Achievements
        PreferenceCategory ach = section(screen, R.string.stats_achievements);
        int unlocked = 0;
        for (Stats.Achievement a : Stats.ACHIEVEMENTS) {
            long value = 0;
            for (int i = 0; i < Stats.ALL.length; i++) if (Stats.ALL[i].equals(a.counter)) value = totals[i];
            boolean done = value >= a.target;
            if (done) unlocked++;
            // The state first, in words: "Unlocked", or how far it is (minutes counted as time)
            boolean time = Stats.FOCUS_MINUTES.equals(a.counter);
            CharSequence progress = done ? getString(R.string.stats_unlocked)
                    : TextUtils.concat(bar(value, a.target), "  ", time
                    ? minutes((int) Math.min(Integer.MAX_VALUE, value)) + " / " + minutes((int) a.target)
                    : value + " / " + a.target);
            int medal = medal(a.title, done);
            // Not earned yet: the bar and how far it is on one line, what to do on the next (it
            // used to wrap under the bar)
            Preference row = item(ach, getString(a.title), TextUtils.concat(progress, done ? " · " : "\n", getString(a.desc)),
                    0, null);
            if (medal != 0) {
                // The medal keeps its own colours (grey and locked until earned)
                row.setIcon(medal);
                row.setIconSpaceReserved(true);
            } else {
                mark(row, done ? MARK_OK : MARK_OFF);
            }
        }
        ach.setTitle(getString(R.string.stats_achievements_count, unlocked, Stats.ACHIEVEMENTS.length));

        // Time in work apps this week
        PreferenceCategory time = section(screen, R.string.stats_week);
        Bundle usage = workQuiet(PlusCommands.F_USAGE, args("days", 7));
        ArrayList<String> names = usage == null ? null : usage.getStringArrayList("labels");
        long[] ms = usage == null ? null : usage.getLongArray("millis");
        BidiFormatter bidi = BidiFormatter.getInstance();
        if (usage != null && usage.getBoolean("noAccess")) {
            // The missing access is a row under the hero; the explanation stays behind the (i)
            // The old, translated texts where this language lacks the new ones
            needs(screen, R.string.plus_needs_usage_title, R.string.focus_access_give,
                    R.string.plus_needs_usage_why, R.string.focus_access_desc,
                    () -> requestWorkAccess("usage", R.string.access_usage_close, this::refresh));
            note(time, getString(R.string.focus_access_desc));
        } else if (names == null || names.isEmpty() || ms == null) {
            // With the section's symbol, which its row under "More on this page" shows
            item(time, getString(R.string.focus_usage_none), null, R.drawable.ic_p_history, null);
            mTopTime = getString(R.string.focus_usage_none);
        } else {
            for (int i = 0; i < Math.min(8, names.size()); i++) {
                item(time, names.get(i), TextUtils.concat(bar(ms[i], ms[0]), "  ", minutes((int) (ms[i] / 60_000L))),
                        R.drawable.ic_p_history, null);
            }
            mTopTime = TextUtils.concat(bidi.unicodeWrap(names.get(0)), " · ", minutes((int) (ms[0] / 60_000L)));
        }
        // Data, same week
        Bundle data = workQuiet(ServiceCommands.GET_DATA_USAGE, args("days", 7));
        ArrayList<String> dataNames = data == null ? null : data.getStringArrayList("labels");
        long[] wifi = data == null ? null : data.getLongArray("wifi");
        long[] mobile = data == null ? null : data.getLongArray("mobile");
        if (dataNames != null && !dataNames.isEmpty() && wifi != null && mobile != null) {
            PreferenceCategory net = section(screen, R.string.stats_data_week);
            long max = wifi[0] + mobile[0];
            for (int i = 0; i < Math.min(6, dataNames.size()); i++) {
                item(net, dataNames.get(i), TextUtils.concat(bar(wifi[i] + mobile[i], max), "  ",
                        android.text.format.Formatter.formatShortFileSize(requireContext(), wifi[i] + mobile[i])),
                        R.drawable.ic_p_network, null);
            }
            mTopData = TextUtils.concat(bidi.unicodeWrap(dataNames.get(0)), " · ",
                    android.text.format.Formatter.formatShortFileSize(requireContext(), wifi[0] + mobile[0]));
        }
    }

    private static long nz(long v) {
        return v == 0 ? Long.MAX_VALUE : v;
    }
}
