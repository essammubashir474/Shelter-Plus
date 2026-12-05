package net.typeblog.shelter.util;

import android.app.LocaleManager;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.LocaleList;
import android.os.RemoteException;

import androidx.annotation.RequiresApi;

import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.ServiceCommands;

// The two copies of Shelter speak the same language. Since Android 13 each app may have a
// language of its own (Settings, Apps, Language), and the copy in the work profile keeps its own
// choice. Text the work copy makes (app and permission labels, the away answer it sends to
// contacts, its blocked-action messages) then came in another language than the screen around it.
// The personal copy passes its choice on whenever it connects (ServiceCommands.SET_APP_LOCALES);
// the work copy takes it when it differs. Before Android 13 there are no per-app languages.
public final class AppLocales {
    private AppLocales() {
    }

    // Personal side: send this copy's own language choice (empty: the phone's language) to the
    // work copy, in the background
    public static void pushToWork(Context context, IShelterService work) {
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
        if (wanted.equals(current(context))) return false;
        context.getSystemService(LocaleManager.class).setApplicationLocales(wanted);
        return true;
    }

    @RequiresApi(33)
    private static LocaleList current(Context context) {
        return context.getSystemService(LocaleManager.class).getApplicationLocales();
    }
}
