package com.example.waterrefillingstationsystem.utils;

import android.animation.ValueAnimator;
import android.content.Context;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.view.animation.PathInterpolator;

public final class DashboardMotion {
    private static final PathInterpolator EASE = new PathInterpolator(0.4f, 0f, 0.2f, 1f);

    private DashboardMotion() { }

    public static boolean isEnabled(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) return ValueAnimator.areAnimatorsEnabled();
        return Settings.Global.getFloat(context.getContentResolver(),
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
    }

    public static void reveal(View view, int distanceDp, long delayMs) {
        reset(view);
        if (!isEnabled(view.getContext())) return;
        view.setAlpha(0.45f);
        view.setTranslationY(distanceDp * view.getResources().getDisplayMetrics().density);
        view.animate().alpha(1f).translationY(0f)
                .setStartDelay(delayMs).setDuration(220).setInterpolator(EASE).start();
    }

    public static void emphasize(View view) {
        reset(view);
        if (!isEnabled(view.getContext())) return;
        view.setScaleX(1.14f);
        view.setScaleY(1.14f);
        view.animate().scaleX(1f).scaleY(1f)
                .setStartDelay(0).setDuration(180).setInterpolator(EASE).start();
    }

    public static void reset(View view) {
        view.animate().cancel();
        view.setAlpha(1f);
        view.setTranslationY(0f);
        view.setScaleX(1f);
        view.setScaleY(1f);
    }
}
