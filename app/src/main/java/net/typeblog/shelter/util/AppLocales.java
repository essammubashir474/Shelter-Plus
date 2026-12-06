package net.typeblog.shelter.util;

import android.app.LocaleManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.os.Bundle;
import android.os.LocaleList;
import android.os.RemoteException;
import android.util.LruCache;

import androidx.annotation.RequiresApi;

import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.ServiceCommands;

// The two copies of Shelter speak the same language. Since Android 13 each app may have a
// language of its own (Settings, Apps, Language), and the copy in the work profile keeps its own
// choice. Text the work copy makes (app and permission labels, the away answer it sends to
// contacts, its blocked-action messages) then came in another language than the screen around it.
// The personal copy passes its choice on whenever it connects (ServiceCommands.SET_APP_LOCALES);
// the work copy takes it when it differs. Before Android 13 there are no per-app languages.
//
// Android applies an app's own language to its screens. A process without a screen (the work
// copy answering the personal one, a service posting a notification) falls back to the phone's
// language the moment its last screen closes, although the choice is still stored. So text made
// there asks for the stored language itself: resources() for Shelter's own texts, label() for
// the names of apps. Both do nothing while the process already speaks the app's language, and
// nothing at all when the app has no language of its own.
public final class AppLocales {
    private AppLocales() {
    }

    // This copy's own language, or null when it has none (it follows the phone) or it is not
    // read yet. Read when the process starts, when its configuration changes and when the
    // personal side connects; never on the way to a text.
    private static volatile LocaleList sOwn = null;
    // Shelter's resources in that language, made once per language
    private static Resources sLocalized = null;
    private static LocaleList sLocalizedFor = null;
    // App names read in that language: package, label id, APK path (new after an update) and
    // language -> name
    private static final LruCache<String, String> sLabels = new LruCache<>(800);

    // Personal side: send this copy's own language choice (empty: the phone's language) to the
    // work copy, in the background
    public static void pushToWork(Context context, IShelterService work) {
        pushToWork(context, work, null);
    }

    // The same; changed (may be null) runs, on another thread, when the work copy took a new
    // language: what it listed a moment ago is still in the old one
    public static void pushToWork(Context context, IShelterService work, Runnable changed) {
        if (Build.VERSION.SDK_INT < 33 || work == null) return;
        final String tags;
        try {
            tags = current(context).toLanguageTags();
        } catch (RuntimeException e) {
            DebugLog.e("Could not read the app language", e);
            return;
        }
        new Thread(() -> {
            Bundle args = new Bundle();
            args.putString("tags", tags);
            try {
                Bundle result = work.call(ServiceCommands.SET_APP_LOCALES, args);
                if (result != null && result.getBoolean("changed", false)) {
                    DebugLog.d("The work profile now uses the app language \"" + tags + "\"");
                    if (changed != null) changed.run();
                }
            } catch (RemoteException | RuntimeException e) {
                DebugLog.e("Could not pass the app language to the work profile", e);
            }
        }, "AppLocales").start();
    }

    // Work side: take the personal copy's language (language tags, empty for the phone's) when
    // it is not the one in use. True when it changed.
    public static boolean apply(Context context, String tags) {
        if (Build.VERSION.SDK_INT < 33) return false;
        LocaleList wanted = LocaleList.forLanguageTags(tags == null ? "" : tags);
        boolean changed = !wanted.equals(current(context));
        if (changed) context.getSystemService(LocaleManager.class).setApplicationLocales(wanted);
        remember(wanted);
        return changed;
    }

    @RequiresApi(33)
    private static LocaleList current(Context context) {
        return context.getSystemService(LocaleManager.class).getApplicationLocales();
    }

    // ---- text made without a screen ----

    // Reads this copy's own language again. Cheap (one question to Android), but not for the
    // way to every text: called when the process starts, when its configuration changes and
    // when the other side connects.
    public static void refresh(Context context) {
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            remember(current(context));
        } catch (RuntimeException e) {
            DebugLog.e("Could not read the app language", e);
        }
    }

    private static void remember(LocaleList own) {
        sOwn = own == null || own.isEmpty() ? null : own;
    }

    // The app's own language when the process does not speak it right now, else null
    private static LocaleList missing(Resources normal) {
        LocaleList own = sOwn;
        if (own == null || normal == null) return null;
        LocaleList now = normal.getConfiguration().getLocales();
        return !now.isEmpty() && now.get(0).equals(own.get(0)) ? null : own;
    }

    // For a broadcast receiver named in the manifest. Android hands its onReceive() a bare
    // context, not the application, so a text read from it comes in the phone's language while
    // no screen is open. The application reads the same text in Shelter's own language
    // (ShelterApplication.getResources()), so such a receiver works with the application.
    public static Context appContext(Context context) {
        Context app = context == null ? null : context.getApplicationContext();
        return app != null ? app : context;
    }

    // The resources Shelter's texts are read from: "normal" (the caller's own) while they speak
    // the app's language or the app has none, else the same resources in the app's language.
    // For getResources() of the application and of every service that makes a text (its
    // notification, what it answers the other side): a service is a context of its own.
    public static Resources resources(Context context, Resources normal) {
        try {
            LocaleList own = missing(normal);
            if (own == null) return normal;
            synchronized (AppLocales.class) {
                if (sLocalized == null || !own.equals(sLocalizedFor)) {
                    // Only the language is set: everything else (dark mode, text size) keeps
                    // following the phone
                    Configuration c = new Configuration();
                    c.setLocales(own);
                    sLocalized = context.createConfigurationContext(c).getResources();
                    sLocalizedFor = own;
                }
                return sLocalized;
            }
        } catch (RuntimeException e) {
            return normal;
        }
    }

    // An app's name in the app's language: what pm.getApplicationLabel() gives while the
    // process speaks that language
    public static CharSequence label(PackageManager pm, ApplicationInfo info) {
        if (Build.VERSION.SDK_INT >= 33 && info.labelRes != 0 && info.nonLocalizedLabel == null) {
            try {
                LocaleList own = missing(Resources.getSystem());
                if (own != null) {
                    String key = info.packageName + '/' + info.labelRes + '/' + info.sourceDir + '/' + own.toLanguageTags();
                    String name = sLabels.get(key);
                    if (name == null) {
                        Configuration c = new Configuration();
                        c.setLocales(own);
                        CharSequence text = pm.getResourcesForApplication(info, c).getText(info.labelRes);
                        name = text == null ? "" : text.toString().trim();
                        // Android cuts an app's name at 1000 characters; read from the app's own
                        // resources it comes whole, and a huge name would make the work app list
                        // too big to hand over
                        if (name.length() > 1000) name = name.substring(0, 1000);
                        if (!name.isEmpty()) sLabels.put(key, name);
                    }
                    if (!name.isEmpty()) return name;
                }
            } catch (PackageManager.NameNotFoundException | RuntimeException e) {
                // The usual way below
            }
        }
        return pm.getApplicationLabel(info);
    }
}
