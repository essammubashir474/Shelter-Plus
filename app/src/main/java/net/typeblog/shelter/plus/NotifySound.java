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
// profile. Setting one ends "Use personal profile sounds" for the work profile on most Android
// versions; some (Android 16) ignore the new sound until the user switches that off.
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
            out.putString(name, uri == null ? "" : withoutOwnUser(uri));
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

    private static String name(int type) {
        return type == RingtoneManager.TYPE_RINGTONE ? "ringtone"
                : type == RingtoneManager.TYPE_ALARM ? "alarm" : "notification";
    }

    // A sound's address as this profile compares it: without this profile's own user number
    // (Android adds "10@" to addresses of the profile's own files) and without query extras
    private static String plain(Uri uri) {
        if (uri == null) return "";
        String authority = uri.getAuthority();
        String own = android.os.Process.myUserHandle().hashCode() + "@";
        if (authority != null && authority.startsWith(own)) authority = authority.substring(own.length());
        return uri.getScheme() + "://" + authority + uri.getPath();
    }

    // A sound's address with this profile's user number in it ("content://11@media/..."). The
    // phone's own sounds ("internal") have none, and Android then checks them in the personal
    // profile, which the work profile may not open: it quietly keeps the old sound (seen on
    // Android 16). With the number, it checks them here, where they come from.
    private static Uri withOwnUser(Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())) return uri;
        String authority = uri.getEncodedAuthority();
        if (authority == null || authority.contains("@")) return uri;
        return uri.buildUpon().encodedAuthority(android.os.Process.myUserHandle().hashCode() + "@" + authority).build();
    }

    // The same address without this profile's user number, as plus.workSounds lists it
    private static String withoutOwnUser(Uri uri) {
        String own = android.os.Process.myUserHandle().hashCode() + "@";
        String authority = uri.getEncodedAuthority();
        if (authority == null || !authority.startsWith(own)) return uri.toString();
        return uri.buildUpon().encodedAuthority(authority.substring(own.length())).build().toString();
    }

    // Did Android really store this sound? It quietly ignores a sound it cannot open from the
    // work profile (for example a file of the personal profile).
    private static boolean stored(Context context, int type, Uri wanted) {
        try {
            return plain(wanted).equals(plain(RingtoneManager.getActualDefaultRingtoneUri(context, type)));
        } catch (RuntimeException e) {
            return false;
        }
    }

    // Set one sound of the work profile; an empty uri means silent. Use a sound of the work
    // profile's own list (plus.workSounds): an address read in the personal profile points at
    // a different file here, or at none.
    static Bundle set(Context context, int type, String uriString) {
        if (!canWrite(context)) return PlusCommands.error(context.getString(net.typeblog.shelter.R.string.fn_sound_no_permission));
        Uri uri = uriString == null || uriString.isEmpty() ? null : Uri.parse(uriString);
        List<String> notKept = new ArrayList<>();
        try {
            // While the work profile follows the personal sounds, reading gives the personal ones.
            // Setting one sound ends that for all three, so keep the other two as they sound now.
            int[] others = type == RingtoneManager.TYPE_NOTIFICATION
                    ? new int[]{RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_ALARM}
                    : new int[]{RingtoneManager.TYPE_NOTIFICATION, RingtoneManager.TYPE_ALARM};
            Uri[] before = new Uri[others.length];
            for (int i = 0; i < others.length; i++) before[i] = RingtoneManager.getActualDefaultRingtoneUri(context, others[i]);
            // uri is from this profile's own list (see above), so it may carry its user number
            RingtoneManager.setActualDefaultRingtoneUri(context, type, withOwnUser(uri));
            if (!stored(context, type, uri)) {
                DebugLog.d("Work sound: Android did not take " + uri + " as the " + name(type));
                return PlusCommands.error(context.getString(net.typeblog.shelter.R.string.fn_sound_not_taken));
            }
            for (int i = 0; i < others.length; i++) {
                if (before[i] == null || stored(context, others[i], before[i])) continue;
                RingtoneManager.setActualDefaultRingtoneUri(context, others[i], before[i]);
                // A personal file cannot be used here: that sound now is the work profile's own
                if (!stored(context, others[i], before[i])) notKept.add(name(others[i]));
            }
        } catch (RuntimeException e) {
            DebugLog.e("Work sound: could not set it", e);
            return PlusCommands.error(e.toString());
        }
        Bundle out = PlusCommands.ok();
        out.putString("title", uri == null ? "" : title(context, uri));
        out.putStringArray("notKept", Plus.toArray(notKept));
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
