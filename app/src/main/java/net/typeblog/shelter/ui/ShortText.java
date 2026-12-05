package net.typeblog.shelter.ui;

import android.content.Context;
import android.content.res.Configuration;

import java.util.Locale;

// Shorter, plainer texts without mixing languages. A translated key never changes its meaning:
// a new, shorter text gets a new key ("x_short", "page_lead"). pick() shows the new text where
// this language has it (or where the old text is not translated either), and the old, longer
// text otherwise, so a row is never half in English.
final class ShortText {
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
            return !c.getString(res).equals(en.getString(res));
        } catch (RuntimeException e) {
            return true;
        }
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
