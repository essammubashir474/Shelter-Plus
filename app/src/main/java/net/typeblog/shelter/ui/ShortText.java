package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.text.TextUtils;

import net.typeblog.shelter.R;

import java.util.Locale;

// Shorter, plainer texts without mixing languages. A translated key never changes its meaning:
// a new, shorter text gets a new key ("x_short", "page_lead"). pick() shows the new text where
// this language has it (or where the old text is not translated either), and the old, longer
// text otherwise, so a row is never half in English.
public final class ShortText {
    private ShortText() {
    }

    // English resources, for telling a translated text from the English fallback. Kept for the
    // locale it was made for (an application context, so no screen is held).
    private static Context sEnglish = null;
    private static String sEnglishFor = null;

    // The new text where this language has it, else the old (translated) text
    static CharSequence pick(Context c, int shortRes, int longRes) {
        return c.getText(pickRes(c, shortRes, longRes));
    }

    static String pick(Context c, int shortRes, int longRes, Object... formatArgs) {
        return c.getString(pickRes(c, shortRes, longRes), formatArgs);
    }

    // The id pick() shows: shortRes when the language is English, when shortRes is translated,
    // or when longRes is not translated either; longRes otherwise. A 0 is never picked.
    static int pickRes(Context c, int shortRes, int longRes) {
        if (shortRes == 0) return longRes;
        if (longRes == 0) return shortRes;
        if (english(c) || translated(c, shortRes) || !translated(c, longRes)) return shortRes;
        return longRes;
    }

    // True when the current locale has its own value for res (not the English fallback). In
    // English everything counts as translated.
    static boolean translated(Context c, int res) {
        if (res == 0) return false;
        if (english(c)) return true;
        Context en = englishContext(c);
        if (en == null) return true;
        try {
            if (!c.getString(res).equals(en.getString(res))) return true;
        } catch (RuntimeException e) {
            return true;
        }
        // The same as English: not translated, or translated as a name that stays the same
        int witness = sameAsEnglish(res);
        return witness != 0 && translated(c, witness);
    }

    // Names most languages keep as they are ("Shelter", "Shelter Plus"): such a text counts as
    // translated when the language has translated a text of the same file next to it. Without
    // this, Arabic would get an English "Work" tab beside its own word for "Main", and the
    // English "Ads and trackers" over translated rows. (Ids are not constants here, so no switch.)
    private static int sameAsEnglish(int res) {
        if (res == R.string.fragment_profile_work) return R.string.fragment_profile_main;
        if (res == R.string.netplus_category) return R.string.netplus_filter;
        if (res == R.string.automation_category_plus) return R.string.rules_entry_desc;
        if (res == R.string.hub_status_mode) return R.string.hub_status_paused;
        return 0;
    }

    // A list in this language's way: "Phone, SMS, Photos" in English, with "،" in Arabic,
    // "、" in Chinese (R.string.plus_list_separator). Public for the texts the work side writes
    // (plus/), which are shown as they are.
    public static String join(Context c, Iterable<? extends CharSequence> items) {
        return TextUtils.join(separator(c), items);
    }

    public static String join(Context c, CharSequence[] items) {
        return TextUtils.join(separator(c), items);
    }

    // The language's own R.string.plus_list_separator where it has one. Until then Arabic,
    // Persian and Urdu get "، ", Chinese and Japanese "、", the rest the English ", "
    private static String separator(Context c) {
        String own = c.getString(R.string.plus_list_separator);
        if (translated(c, R.string.plus_list_separator)) return own;
        String lang = locale(c).getLanguage();
        if ("ar".equals(lang) || "fa".equals(lang) || "ur".equals(lang)) return "، ";
        if ("zh".equals(lang) || "ja".equals(lang)) return "、";
        return own;
    }

    private static Locale locale(Context c) {
        Configuration conf = c.getResources().getConfiguration();
        return conf.getLocales().isEmpty() ? Locale.getDefault() : conf.getLocales().get(0);
    }

    // en-XA (the long-text test locale) counts as English, so it shows the new texts
    private static boolean english(Context c) {
        return "en".equals(locale(c).getLanguage());
    }

    private static synchronized Context englishContext(Context c) {
        String tag = locale(c).toLanguageTag();
        if (sEnglish == null || !tag.equals(sEnglishFor)) {
            Configuration conf = new Configuration(c.getResources().getConfiguration());
            conf.setLocale(Locale.ENGLISH);
            Context base = c.getApplicationContext() != null ? c.getApplicationContext() : c;
            sEnglish = base.createConfigurationContext(conf);
            sEnglishFor = tag;
        }
        return sEnglish;
    }
}
