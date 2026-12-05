package net.typeblog.shelter.plus;

import android.content.Context;
import android.content.pm.PackageManager;

import net.typeblog.shelter.R;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Personal profile: "Do you need a clone?" Several apps now hold more than one account by
// themselves. Before such an app is cloned, Shelter says so, and when a copy in the profile is
// still the better choice.
public final class AppCareAdvice {
    private AppCareAdvice() {
    }

    static final String PREF_ON = "plus_appcare_clone_advice";       // default on

    // App -> how it holds a second account by itself
    private static final Map<String, Integer> HOW = new HashMap<>();

    static {
        HOW.put("com.whatsapp", R.string.appcare_advice_whatsapp);
        HOW.put("org.telegram.messenger", R.string.appcare_advice_telegram);
        HOW.put("org.telegram.messenger.web", R.string.appcare_advice_telegram);
        HOW.put("org.thunderdog.challegram", R.string.appcare_advice_telegram);
        HOW.put("com.instagram.android", R.string.appcare_advice_instagram);
        HOW.put("com.instagram.barcelona", R.string.appcare_advice_threads);
        HOW.put("com.facebook.katana", R.string.appcare_advice_facebook);
        HOW.put("com.facebook.orca", R.string.appcare_advice_messenger);
        HOW.put("com.twitter.android", R.string.appcare_advice_x);
        HOW.put("com.zhiliaoapp.musically", R.string.appcare_advice_tiktok);
        HOW.put("com.ss.android.ugc.trill", R.string.appcare_advice_tiktok);
        HOW.put("com.discord", R.string.appcare_advice_discord);
        HOW.put("com.reddit.frontpage", R.string.appcare_advice_reddit);
        HOW.put("com.google.android.gm", R.string.appcare_advice_gmail);
        HOW.put("com.microsoft.office.outlook", R.string.appcare_advice_outlook);
        HOW.put("com.Slack", R.string.appcare_advice_slack);
        HOW.put("com.microsoft.teams", R.string.appcare_advice_teams);
    }

    public static boolean enabled() {
        return Plus.store().getBoolean(PREF_ON, true);
    }

    public static void setEnabled(boolean on) {
        Plus.store().setBoolean(PREF_ON, on);
    }

    public static boolean holdsTwoAccounts(String pkg) {
        return pkg != null && HOW.containsKey(pkg);
    }

    // How this one app holds a second account, or null
    public static String how(Context context, String pkg) {
        Integer res = pkg == null ? null : HOW.get(pkg);
        return res == null ? null : context.getString(res);
    }

    private static String label(Context context, String pkg) {
        try {
            PackageManager pm = context.getPackageManager();
            return net.typeblog.shelter.util.AppLocales.label(pm, pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    // The text to show before cloning these apps, or null when there is nothing to say. Used by
    // the Plus pages and by the main app list (one app, or several picked at once).
    public static String adviceFor(Context context, List<String> packages) {
        if (!enabled() || packages == null) return null;
        StringBuilder apps = new StringBuilder();
        int count = 0;
        for (String pkg : packages) {
            String how = how(context, pkg);
            if (how == null) continue;
            apps.append("• ").append(label(context, pkg)).append(": ").append(how).append('\n');
            count++;
        }
        if (count == 0) return null;
        return context.getResources().getQuantityString(R.plurals.appcare_advice_text, count,
                apps.toString().trim());
    }
}
