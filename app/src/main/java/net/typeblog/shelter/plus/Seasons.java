package net.typeblog.shelter.plus;

import android.content.Context;
import android.icu.util.ChineseCalendar;
import android.icu.util.IslamicCalendar;

import net.typeblog.shelter.R;

import java.util.Calendar;

// Festival greetings on the Plus tab (can be switched off under Look and feel)
public final class Seasons {
    private Seasons() {
    }

    public static final String PREF = "plus_seasonal";

    // Diwali follows a lunisolar calendar Android has no class for: the dates, by year
    private static final int[][] DIWALI = {{2026, 11, 8}, {2027, 10, 29}, {2028, 10, 17}, {2029, 11, 5},
            {2030, 10, 26}, {2031, 11, 14}, {2032, 11, 2}};

    public static String greeting(Context context) {
        if (!Plus.store().getBoolean(PREF, true)) return null;
        try {
            Calendar now = Calendar.getInstance();
            int month = now.get(Calendar.MONTH) + 1, day = now.get(Calendar.DAY_OF_MONTH);

            IslamicCalendar hijri = new IslamicCalendar();
            hijri.setCalculationType(IslamicCalendar.CalculationType.ISLAMIC_UMALQURA);
            int hMonth = hijri.get(IslamicCalendar.MONTH), hDay = hijri.get(IslamicCalendar.DAY_OF_MONTH);
            if (hMonth == IslamicCalendar.RAMADAN) return context.getString(R.string.season_ramadan);
            if (hMonth == IslamicCalendar.SHAWWAL && hDay <= 3) return context.getString(R.string.season_eid);
            if (hMonth == IslamicCalendar.DHU_AL_HIJJAH && hDay >= 10 && hDay <= 13) {
                return context.getString(R.string.season_eid);
            }

            ChineseCalendar chinese = new ChineseCalendar();
            if (chinese.get(ChineseCalendar.MONTH) == 0 && chinese.get(ChineseCalendar.IS_LEAP_MONTH) == 0
                    && chinese.get(ChineseCalendar.DAY_OF_MONTH) <= 7) {
                return context.getString(R.string.season_lunar_new_year);
            }

            int year = now.get(Calendar.YEAR);
            for (int[] d : DIWALI) {
                if (d[0] != year) continue;
                Calendar diwali = Calendar.getInstance();
                diwali.set(d[0], d[1] - 1, d[2], 12, 0, 0);
                long diff = Math.abs(now.getTimeInMillis() - diwali.getTimeInMillis());
                if (diff < 2L * 24 * 3600 * 1000) return context.getString(R.string.season_diwali);
            }

            if (month == 3 && (day == 20 || day == 21)) return context.getString(R.string.season_nowruz);
            if (month == 12 && day >= 24 && day <= 26) return context.getString(R.string.season_christmas);
            if ((month == 12 && day == 31) || (month == 1 && day <= 2)) return context.getString(R.string.season_new_year);
        } catch (RuntimeException e) {
            // A calendar that cannot be computed means no greeting
        }
        return null;
    }
}
