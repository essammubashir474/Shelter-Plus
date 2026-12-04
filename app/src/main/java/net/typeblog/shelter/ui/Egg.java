package net.typeblog.shelter.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import net.typeblog.shelter.R;
import net.typeblog.shelter.plus.Seasons;

// The little egg that pops up when an app is unfrozen (Look and feel, "Hatching egg"): it
// wobbles, cracks, and Pip hatches, wearing the season's accessory on festival days.
final class Egg {
    private Egg() {
    }

    // The egg cracking, frame by frame (design/assets/06-mascot)
    private static final int[] FRAMES = {R.drawable.art_egg_closed, R.drawable.art_egg_crack_1,
            R.drawable.art_egg_crack_2};

    // Festival greeting -> what Pip wears for it (the same days as the greeting on the Plus tab)
    private static final int[][] SEASONS = {
            {R.string.season_ramadan, R.drawable.art_season_ramadan_lantern},
            {R.string.season_eid, R.drawable.art_season_eid_crescent_stars},
            {R.string.season_lunar_new_year, R.drawable.art_season_lunar_new_year_lantern},
            {R.string.season_diwali, R.drawable.art_season_diwali_diya},
            {R.string.season_nowruz, R.drawable.art_season_nowruz_sprout},
            {R.string.season_christmas, R.drawable.art_season_christmas_hat},
            {R.string.season_new_year, R.drawable.art_season_new_year_confetti},
    };

    private static int seasonArt(Context context) {
        String greeting;
        try {
            greeting = Seasons.greeting(context);
        } catch (RuntimeException e) {
            return 0;
        }
        if (greeting == null) return 0;
        for (int[] season : SEASONS) {
            if (greeting.equals(context.getString(season[0]))) return season[1];
        }
        return 0;
    }

    static void hatch(Activity activity) {
        if (activity == null || activity.isFinishing() || !ListStyle.egg()) return;
        // Respect "remove animations"
        if (Settings.Global.getFloat(activity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return;
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return;
        ViewGroup root = (ViewGroup) content;

        FrameLayout egg = new FrameLayout(activity);
        ImageView shell = new ImageView(activity);
        shell.setImageResource(FRAMES[0]);
        egg.addView(shell, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // The accessory is drawn for the hatched pose, on the same canvas
        int season = seasonArt(activity);
        ImageView accessory = null;
        if (season != 0) {
            accessory = new ImageView(activity);
            accessory.setImageResource(season);
            accessory.setAlpha(0f);
            egg.addView(accessory, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }
        int size = ListStyle.dp(activity, 144);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.CENTER);
        // Wobble and squash around the bottom of the shell, where it stands
        egg.setPivotX(size / 2f);
        egg.setPivotY(size * 0.8f);
        egg.setScaleX(0.2f);
        egg.setScaleY(0.2f);
        egg.setAlpha(0f);
        egg.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        root.addView(egg, lp);

        AnimatorSet pop = new AnimatorSet();
        pop.playTogether(ObjectAnimator.ofFloat(egg, View.SCALE_X, 0.2f, 1f),
                ObjectAnimator.ofFloat(egg, View.SCALE_Y, 0.2f, 1f),
                ObjectAnimator.ofFloat(egg, View.ALPHA, 0f, 1f));
        pop.setInterpolator(new OvershootInterpolator(2.2f));
        pop.setDuration(320);

        // Cracks appear while it wobbles
        ObjectAnimator wobble = ObjectAnimator.ofFloat(egg, View.ROTATION, 0f, -14f, 12f, -8f, 5f, 0f);
        wobble.setDuration(600);
        final int[] shown = {0};
        wobble.addUpdateListener(animation -> {
            float f = animation.getAnimatedFraction();
            int frame = f < 0.3f ? 0 : f < 0.65f ? 1 : 2;
            if (frame != shown[0]) {
                shown[0] = frame;
                shell.setImageResource(FRAMES[frame]);
            }
        });

        // Pip hatches: a little squash and stretch
        AnimatorSet out = new AnimatorSet();
        ObjectAnimator stretchX = ObjectAnimator.ofFloat(egg, View.SCALE_X, 1f, 0.92f, 1.06f, 1f);
        ObjectAnimator stretchY = ObjectAnimator.ofFloat(egg, View.SCALE_Y, 1f, 1.1f, 0.96f, 1f);
        if (accessory != null) {
            out.playTogether(stretchX, stretchY, ObjectAnimator.ofFloat(accessory, View.ALPHA, 0f, 1f));
        } else {
            out.playTogether(stretchX, stretchY);
        }
        out.setDuration(300);
        out.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationStart(Animator animation) {
                shell.setImageResource(R.drawable.art_egg_hatched);
            }
        });

        // A moment to say hello
        ValueAnimator hold = ValueAnimator.ofFloat(0f, 1f);
        hold.setDuration(450);

        AnimatorSet away = new AnimatorSet();
        away.playTogether(ObjectAnimator.ofFloat(egg, View.ALPHA, 1f, 0f),
                ObjectAnimator.ofFloat(egg, View.TRANSLATION_Y, 0f, -ListStyle.dp(activity, 60)));
        away.setDuration(380);

        AnimatorSet all = new AnimatorSet();
        all.playSequentially(pop, wobble, out, hold, away);
        all.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                root.removeView(egg);
            }
        });
        all.start();
    }
}
