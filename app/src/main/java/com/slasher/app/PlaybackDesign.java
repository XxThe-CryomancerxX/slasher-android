// SPDX-License-Identifier: GPL-3.0-or-later
package com.slasher.app;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.StateSet;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;

/** Shared geometry and feedback for native playback, media and account surfaces. */
final class PlaybackDesign {
    static final PathInterpolator EASE = new PathInterpolator(.2f, .8f, .18f, 1f);
    private PlaybackDesign() {}

    static int dp(Context context, int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }

    static int alpha(int color, int opacity) {
        return (color & 0xffffff) | (opacity << 24);
    }

    static GradientDrawable shape(Context context, int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radius));
        return drawable;
    }

    static RippleDrawable ripple(Context context, int fill, int ink, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(alpha(ink, 32)),
                shape(context, fill, radius), shape(context, Color.WHITE, radius));
    }

    static void heading(TextView title) {
        title.setTypeface(Appearance.displayTypeface(title.getContext()));
        title.setLetterSpacing(-.02f);
    }

    static void slider(SeekBar bar, int accent, int ink) {
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(alpha(ink, 52)));
        bar.setSecondaryProgressTintList(ColorStateList.valueOf(alpha(ink, 102)));
        int size = dp(bar.getContext(), 12);
        GradientDrawable thumb = shape(bar.getContext(), accent, 6);
        thumb.setSize(size, size);
        bar.setThumb(thumb);
        bar.setThumbOffset(size / 2);
        bar.setSplitTrack(false);
    }

    private static ObjectAnimator scale(View target, float factor, int duration) {
        ObjectAnimator animation = ObjectAnimator.ofPropertyValuesHolder(target,
                PropertyValuesHolder.ofFloat(View.SCALE_X, factor),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, factor));
        animation.setDuration(duration);
        animation.setInterpolator(EASE);
        return animation;
    }

    static void press(View view) {
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled}, scale(view, .94f, 90));
        states.addState(StateSet.WILD_CARD, scale(view, 1, 185));
        view.setStateListAnimator(states);
    }

    static void reveal(View view) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        MotionFrame.animation(view);
        view.animate().cancel();
        view.setTranslationY(dp(view.getContext(), 12));
        view.setAlpha(.7f);
        view.animate().translationY(0).alpha(1).setInterpolator(EASE).setDuration(240).start();
    }

    /** Keep native alert semantics, choice lists and keyboard behavior in every player menu. */
    static void show(Activity activity, AlertDialog dialog, Appearance palette) {
        dialog.show();
        Window window = dialog.getWindow();
        if (window == null) return;
        int fill = palette.reducedTransparency ? palette.surface : alpha(palette.surface, 247);
        window.setBackgroundDrawable(shape(activity, fill, 24));
        window.setDimAmount(.40f);
        window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        int width = Math.min(dp(activity, 540), activity.getResources().getDisplayMetrics().widthPixels - dp(activity, 24));
        window.setLayout(Math.max(1,width), android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        android.view.WindowManager.LayoutParams layout = window.getAttributes();
        layout.y = dp(activity, 12);
        window.setAttributes(layout);
        ListView menu = dialog.getListView();
        if (menu != null) {
            menu.setDivider(null);
            menu.setVerticalScrollBarEnabled(false);
            menu.setSelector(ripple(activity, Color.TRANSPARENT, palette.text, 12));
        }
        for (int id : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            Button button = dialog.getButton(id);
            if (button == null) continue;
            button.setAllCaps(false);
            button.setTypeface(Appearance.interfaceTypeface(activity));
            button.setTextColor(id == AlertDialog.BUTTON_POSITIVE ? palette.accent : palette.text);
            press(button);
        }
        reveal(window.getDecorView());
    }
}
