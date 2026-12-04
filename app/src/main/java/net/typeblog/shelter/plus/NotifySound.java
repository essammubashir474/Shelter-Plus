package net.typeblog.shelter.plus;

import android.content.Context;
import android.database.Cursor;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import net.typeblog.shelter.util.DebugLog;

import java.util.ArrayList;
import java.util.List;

// Work profile: a notification sound and ringtone of its own, so you hear which side a message
// came from. Android keeps separate sounds for the work profile ("Work profile sounds" in the
// sound settings of Pixels and other phones close to Android); many phones hide that screen.
// Shelter sets them directly, which needs "Modify system settings" for the Shelter of the work
// profile. Setting one ends "Use personal profile sounds" for the work profile.
public final class NotifySound {
    private NotifySound() {
    }

    static int type(String name) {
        if ("notification".equals(name)) return RingtoneManager.TYPE_NOTIFICATION;
        if ("ringtone".equals(name)) return RingtoneManager.TYPE_RINGTONE;
        return -1;
    }

    static boolean canWrite(Context context) {
        return Settings.System.canWrite(context);
    }

    private static String title(Context context, Uri uri) {
        if (uri == null) return "";
        try {
            Ringtone r = RingtoneManager.getRingtone(context, uri);
            return r == null ? uri.toString() : r.getTitle(context);
        } catch (RuntimeException e) {
            return uri.toString();
        }
    }

    // The sounds the work profile uses now, and whether Shelter may change them
    static Bundle get(Context context) {
        Bundle out = PlusCommands.ok();
        out.putBoolean("canWrite", canWrite(context));
        for (String name : new String[]{"notification", "ringtone"}) {
            Uri uri = null;
            try {
                uri = RingtoneManager.getActualDefaultRingtoneUri(context, type(name));
            } catch (RuntimeException e) {
                // Unreadable on this phone
            }
            out.putString(name, uri == null ? "" : uri.toString());
            out.putString(name + "Title", title(context, uri));
        }
        try {
            // Hidden setting; some Android versions do not let apps read it
            out.putBoolean("followsPersonal", Settings.Secure.getInt(context.getContentResolver(), "sync_parent_sounds", 0) == 1);
        } catch (RuntimeException e) {
            // Unknown
        }
        return out;
    }

    // The sounds on offer (the phone's own ones and those the user added)
    static Bundle list(Context context, int type) {
        List<String> titles = new ArrayList<>(), uris = new ArrayList<>();
        Cursor c = null;
        try {
            RingtoneManager rm = new RingtoneManager(context);
            rm.setType(type);
            c = rm.getCursor();
            while (c != null && c.moveToNext() && titles.size() < 400) {
                Uri uri = rm.getRingtoneUri(c.getPosition());
                if (uri == null) continue;
                titles.add(c.getString(RingtoneManager.TITLE_COLUMN_INDEX));
                uris.add(uri.toString());
            }
        } catch (RuntimeException e) {
            DebugLog.e("Work sound: could not list the sounds", e);
        } finally {
            if (c != null) {
                try {
                    c.close();
                } catch (RuntimeException e) {
                    // Closed already
                }
            }
        }
        Bundle out = PlusCommands.ok();
        out.putStringArray("titles", Plus.toArray(titles));
        out.putStringArray("uris", Plus.toArray(uris));
        return out;
    }

    // Set one sound of the work profile; an empty uri means silent
    static Bundle set(Context context, int type, String uriString) {
        if (!canWrite(context)) return PlusCommands.error(context.getString(net.typeblog.shelter.R.string.fn_sound_no_permission));
        Uri uri = uriString == null || uriString.isEmpty() ? null : Uri.parse(uriString);
        try {
            // While the work profile follows the personal sounds, reading gives the personal ones.
            // Setting one sound ends that for all three, so keep the other two as they sound now.
            int[] others = type == RingtoneManager.TYPE_NOTIFICATION
                    ? new int[]{RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_ALARM}
                    : new int[]{RingtoneManager.TYPE_NOTIFICATION, RingtoneManager.TYPE_ALARM};
            Uri[] before = new Uri[others.length];
            for (int i = 0; i < others.length; i++) before[i] = RingtoneManager.getActualDefaultRingtoneUri(context, others[i]);
            RingtoneManager.setActualDefaultRingtoneUri(context, type, uri);
            for (int i = 0; i < others.length; i++) {
                if (before[i] != null && !before[i].equals(RingtoneManager.getActualDefaultRingtoneUri(context, others[i]))) {
                    RingtoneManager.setActualDefaultRingtoneUri(context, others[i], before[i]);
                }
            }
        } catch (RuntimeException e) {
            DebugLog.e("Work sound: could not set it", e);
            return PlusCommands.error(e.toString());
        }
        Bundle out = PlusCommands.ok();
        out.putString("title", uri == null ? "" : title(context, uri));
        return out;
    }

    private static Ringtone sPlaying;

    // A few seconds of a sound, to hear it before or after choosing
    static Bundle play(Context context, String uriString, int type) {
        Uri uri = uriString != null && !uriString.isEmpty() ? Uri.parse(uriString)
                : RingtoneManager.getActualDefaultRingtoneUri(context, type < 0 ? RingtoneManager.TYPE_NOTIFICATION : type);
        if (uri == null) return PlusCommands.error("No sound");
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        main.post(() -> {
            try {
                if (sPlaying != null) sPlaying.stop();
                sPlaying = RingtoneManager.getRingtone(app, uri);
                if (sPlaying == null) return;
                sPlaying.play();
                final Ringtone r = sPlaying;
                main.postDelayed(() -> {
                    try {
                        r.stop();
                    } catch (RuntimeException e) {
                        // Ended by itself
                    }
                }, 4000);
            } catch (RuntimeException e) {
                DebugLog.e("Work sound: could not play it", e);
            }
        });
        return PlusCommands.ok();
    }
}
