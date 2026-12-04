package net.typeblog.shelter.ui;

import android.content.Context;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.view.HapticFeedbackConstants;
import android.view.SoundEffectConstants;
import android.view.View;

import net.typeblog.shelter.util.LocalStorageManager;

// How the app lists look and feel (Look and feel page). Stored in the main profile.
final class ListStyle {
    private ListStyle() {
    }

    static final String PREF_GRID = "plus_list_grid";
    static final String PREF_COMPACT = "plus_list_compact";
    static final String PREF_SWIPE = "plus_list_swipe";
    static final String PREF_GREY = "plus_list_grey";
    static final String PREF_HAPTICS = "plus_haptics";
    static final String PREF_SOUNDS = "plus_sounds";
    static final String PREF_EGG = "plus_egg";
    static final String PREF_BANNER_MAIN = "plus_banner_main_seen";
    static final String PREF_BANNER_WORK = "plus_banner_work_seen";

    private static boolean get(String key, boolean def) {
        return LocalStorageManager.getInstance().getBoolean(key, def);
    }

    static boolean grid() {
        return get(PREF_GRID, false);
    }

    // Simple view: fewer cards on the Plus tab
    static final String PREF_SIMPLE = "plus_simple_view";

    static boolean simple() {
        return get(PREF_SIMPLE, false);
    }

    static void setSimple(boolean on) {
        net.typeblog.shelter.util.LocalStorageManager.getInstance().setBoolean(PREF_SIMPLE, on);
    }

    static boolean compact() {
        return get(PREF_COMPACT, false);
    }

    static boolean swipe() {
        return get(PREF_SWIPE, true);
    }

    static boolean grey() {
        return get(PREF_GREY, true);
    }

    static boolean egg() {
        return get(PREF_EGG, true);
    }

    private static final ColorMatrixColorFilter GREY;

    static {
        ColorMatrix m = new ColorMatrix();
        m.setSaturation(0f);
        GREY = new ColorMatrixColorFilter(m);
    }

    static ColorMatrixColorFilter greyFilter() {
        return GREY;
    }

    // A small physical answer to an action, if wanted
    static void feedback(View v) {
        if (v == null) return;
        if (get(PREF_HAPTICS, true)) {
            // CONFIRM is new in Android 11; older versions ignore it and would stay silent
            v.performHapticFeedback(android.os.Build.VERSION.SDK_INT >= 30
                    ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.VIRTUAL_KEY);
        }
        if (get(PREF_SOUNDS, false)) {
            v.setSoundEffectsEnabled(true);
            v.playSoundEffect(SoundEffectConstants.CLICK);
        }
    }

    static int dp(Context context, int dp) {
        return (int) (dp * context.getResources().getDisplayMetrics().density);
    }
}
