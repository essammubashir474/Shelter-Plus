package net.typeblog.shelter.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.app.Activity;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import net.typeblog.shelter.R;

// The little egg that pops up and wobbles when an app is unfrozen (Look and feel, "Hatching egg")
final class Egg {
    private Egg() {
    }

    static void hatch(Activity activity) {
        if (activity == null || activity.isFinishing() || !ListStyle.egg()) return;
        // Respect "remove animations"
        if (Settings.Global.getFloat(activity.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return;
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return;
        ViewGroup root = (ViewGroup) content;
        ImageView egg = new ImageView(activity);
        egg.setImageResource(R.mipmap.ic_launcher_egg);
        int size = ListStyle.dp(activity, 112);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(size, size, Gravity.CENTER);
        egg.setScaleX(0.2f);
        egg.setScaleY(0.2f);
        egg.setAlpha(0f);
        egg.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(egg, lp);

        AnimatorSet pop = new AnimatorSet();
        pop.playTogether(ObjectAnimator.ofFloat(egg, View.SCALE_X, 0.2f, 1f),
                ObjectAnimator.ofFloat(egg, View.SCALE_Y, 0.2f, 1f),
                ObjectAnimator.ofFloat(egg, View.ALPHA, 0f, 1f));
        pop.setInterpolator(new OvershootInterpolator(2.2f));
        pop.setDuration(320);
        ObjectAnimator wobble = ObjectAnimator.ofFloat(egg, View.ROTATION, 0f, -14f, 12f, -8f, 5f, 0f);
        wobble.setDuration(520);
        AnimatorSet away = new AnimatorSet();
        away.playTogether(ObjectAnimator.ofFloat(egg, View.ALPHA, 1f, 0f),
                ObjectAnimator.ofFloat(egg, View.TRANSLATION_Y, 0f, -ListStyle.dp(activity, 60)));
        away.setDuration(380);
        AnimatorSet all = new AnimatorSet();
        all.playSequentially(pop, wobble, away);
        all.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                root.removeView(egg);
            }
        });
        all.start();
    }
}
