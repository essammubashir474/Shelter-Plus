package net.typeblog.shelter.ui;

import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;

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

    // A small bar of 8 cells: the filled part in the page's colour, the rest the same colour, faint
    private static final int BAR_CELLS = 8;

    CharSequence bar(long value, long max) {
        int full = max <= 0 ? 0 : (int) Math.round((double) BAR_CELLS * Math.min(value, max) / max);
        int color = ContextCompat.getColor(requireContext(), R.color.cat_stats);
        SpannableStringBuilder b = new SpannableStringBuilder();
        for (int i = 0; i < BAR_CELLS; i++) b.append('█');
        if (full > 0) {
            b.setSpan(new ForegroundColorSpan(color), 0, full, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (full < BAR_CELLS) {
            b.setSpan(new ForegroundColorSpan((color & 0x00FFFFFF) | 0x40000000), full, BAR_CELLS,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return b;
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
            hero.status(getString(R.string.stats_status_none), HeroPreference.TONE_NORMAL);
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
            Preference row = item(ach, getString(a.title), TextUtils.concat(progress, " · ", getString(a.desc)),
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
