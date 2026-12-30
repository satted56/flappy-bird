package com.example.flappybird;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Switch;

/** Small settings dialog for sound and vibration toggles. */
final class SettingsDialog {
    private SettingsDialog() {
    }

    static void show(Activity activity, GameView gameView) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_settings);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(true);

        Switch soundSwitch = dialog.findViewById(R.id.switch_sound);
        Switch vibrationSwitch = dialog.findViewById(R.id.switch_vibration);
        View doneButton = dialog.findViewById(R.id.button_done);
        View card = dialog.findViewById(R.id.settings_card);

        soundSwitch.setChecked(gameView.isSoundEnabled());
        vibrationSwitch.setChecked(gameView.isVibrationEnabled());
        soundSwitch.setOnCheckedChangeListener(
                (buttonView, isChecked) -> gameView.setSoundEnabled(isChecked));
        vibrationSwitch.setOnCheckedChangeListener(
                (buttonView, isChecked) -> gameView.setVibrationEnabled(isChecked));
        doneButton.setOnClickListener(v -> dialog.dismiss());
        dialog.setOnDismissListener(d -> gameView.onSettingsClosed());

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.55f);
        }

        dialog.setOnShowListener(d -> {
            Window shownWindow = dialog.getWindow();
            if (shownWindow != null) {
                DisplayMetrics dm = activity.getResources().getDisplayMetrics();
                int width = Math.min((int) (dm.widthPixels * 0.92f), dp(activity, 430));
                shownWindow.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            card.setAlpha(0f);
            card.setScaleX(0.94f);
            card.setScaleY(0.94f);
            card.setTranslationY(dp(activity, 18));
            card.animate()
                    .alpha(1f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .translationY(0f)
                    .setDuration(220L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        });
        dialog.show();
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
