package net.typeblog.shelter.plus;

import android.app.NotificationManager;
import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.provider.Settings;

import net.typeblog.shelter.util.DebugLog;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

// "Modes that change the phone": the ringer, Do Not Disturb, the brightness and the media volume
// that go with a mode. These are settings of the personal side (the phone's own), so this runs
// there. Each part needs a permission the user gives once:
//   - Do Not Disturb, and the silent ringer since Android 7: "Do Not Disturb access"
//   - the brightness: "Modify system settings"
//   - the ringer (normal / vibrate) and the media volume: nothing
// Settings as JSON: {"ringer": "normal|vibrate|silent", "dnd": "off|priority|alarms|none",
// "brightness": 0-100 or -1 for automatic, "media": 0-100}. Missing keys are left alone.
public final class AutoPhone {
    private AutoPhone() {
    }

    // Main profile: mode id and lower-case name -> its phone settings, from the last time the
    // modes were read on Shelter's screens (for main.modePhone)
    static final String PREF_CACHE = "plus_auto_mode_phone";

    public static final String[] RINGER = {"normal", "vibrate", "silent"};
    public static final String[] DND = {"off", "priority", "alarms", "none"};

    public static boolean hasDndAccess(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        return nm != null && nm.isNotificationPolicyAccessGranted();
    }

    public static boolean canWriteSettings(Context context) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(context);
    }

    // Which permissions the settings need that are missing: "dnd", "write_settings"
    public static List<String> missing(Context context, String json) {
        List<String> out = new ArrayList<>();
        JSONObject o = parse(json);
        boolean needDnd = o.has("dnd") || ("silent".equals(o.optString("ringer")) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N);
        if (needDnd && !hasDndAccess(context)) out.add("dnd");
        if (o.has("brightness") && !canWriteSettings(context)) out.add("write_settings");
        return out;
    }

    public static JSONObject parse(String json) {
        if (json == null || json.trim().isEmpty()) return new JSONObject();
        try {
            return new JSONObject(json);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    // Change the phone. Returns what could not be done (empty: everything worked).
    public static List<String> apply(Context context, String json) {
        List<String> failed = new ArrayList<>();
        JSONObject o = parse(json);
        if (o.length() == 0) return failed;
        AudioManager am = context.getSystemService(AudioManager.class);
        NotificationManager nm = context.getSystemService(NotificationManager.class);

        // Turning Do Not Disturb off comes first: leaving it may change the ringer as well.
        // Turning it on comes after the ringer: Android ends Do Not Disturb when the ringer is
        // set to normal or vibrate while it is on, and puts the old ringer back.
        String dnd = o.optString("dnd", "");
        boolean dndOn = !dnd.isEmpty() && !"off".equals(dnd);
        if (!dndOn) setDnd(nm, dnd, failed);
        setRinger(am, o.optString("ringer", ""), failed);
        if (dndOn) setDnd(nm, dnd, failed);

        if (o.has("media") && am != null) {
            int pct = Math.max(0, Math.min(100, o.optInt("media", 50)));
            try {
                int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * pct / 100f), 0);
            } catch (RuntimeException e) {
                DebugLog.e("Mode phone settings: could not set the media volume", e);
                failed.add("media");
            }
        }

        if (o.has("brightness")) {
            int pct = o.optInt("brightness", -1);
            try {
                if (!canWriteSettings(context)) throw new SecurityException("no access");
                if (pct < 0) {
                    Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
                } else {
                    Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                    Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS,
                            Math.max(1, Math.round(Math.min(100, pct) * 255 / 100f)));
                }
            } catch (RuntimeException e) {
                DebugLog.e("Mode phone settings: could not set the brightness", e);
                failed.add("brightness");
            }
        }
        DebugLog.d("Mode phone settings applied" + (failed.isEmpty() ? "" : ", except " + failed));
        return failed;
    }

    private static void setDnd(NotificationManager nm, String dnd, List<String> failed) {
        if (dnd.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        int filter = "priority".equals(dnd) ? NotificationManager.INTERRUPTION_FILTER_PRIORITY
                : "alarms".equals(dnd) ? NotificationManager.INTERRUPTION_FILTER_ALARMS
                : "none".equals(dnd) ? NotificationManager.INTERRUPTION_FILTER_NONE
                : NotificationManager.INTERRUPTION_FILTER_ALL;
        try {
            if (nm == null || !nm.isNotificationPolicyAccessGranted()) throw new SecurityException("no access");
            nm.setInterruptionFilter(filter);
        } catch (RuntimeException e) {
            DebugLog.e("Mode phone settings: could not set Do Not Disturb", e);
            failed.add("dnd");
        }
    }

    private static void setRinger(AudioManager am, String ringer, List<String> failed) {
        if (ringer.isEmpty() || am == null) return;
        int mode = "silent".equals(ringer) ? AudioManager.RINGER_MODE_SILENT
                : "vibrate".equals(ringer) ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL;
        try {
            am.setRingerMode(mode);
        } catch (RuntimeException e) {
            // Silent needs Do Not Disturb access since Android 7
            DebugLog.e("Mode phone settings: could not set the ringer", e);
            failed.add("ringer");
        }
    }

    // ---- the cache of the modes' phone settings (main profile) ----

    // Called with every mode list Shelter's screens read
    public static void cache(java.util.List<android.os.Bundle> modes) {
        JSONObject o = new JSONObject();
        try {
            for (android.os.Bundle m : modes) {
                String phone = m.getString("phone", "");
                if (phone.isEmpty()) continue;
                o.put("id:" + m.getString("id"), phone);
                o.put("name:" + m.getString("name", "").toLowerCase(java.util.Locale.ROOT), phone);
            }
        } catch (JSONException e) {
            // Only a cache
        }
        Plus.store().setString(PREF_CACHE, o.toString());
    }

    static String cached(String id, String name) {
        JSONObject o = Plus.getObject(PREF_CACHE);
        if (id != null && !id.isEmpty() && o.has("id:" + id)) return o.optString("id:" + id);
        if (name != null && o.has("name:" + name.toLowerCase(java.util.Locale.ROOT))) {
            return o.optString("name:" + name.toLowerCase(java.util.Locale.ROOT));
        }
        return null;
    }
}
