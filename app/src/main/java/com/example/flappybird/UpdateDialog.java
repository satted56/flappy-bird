package com.example.flappybird;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.util.DisplayMetrics;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

/** Polished, dependency-free update dialog built on the platform Dialog. */
final class UpdateDialog {
    private UpdateDialog() {
    }

    interface Listener {
        void onLater();

        void onUpdateNow();
    }

    static void show(
            Activity activity,
            String currentVersion,
            GitHubReleases.Release release,
            Listener listener) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_update);
        dialog.setCancelable(true);
        dialog.setCanceledOnTouchOutside(false);

        TextView currentView = dialog.findViewById(R.id.current_version);
        TextView latestView = dialog.findViewById(R.id.latest_version);
        TextView notesView = dialog.findViewById(R.id.release_notes);
        View laterButton = dialog.findViewById(R.id.button_later);
        View updateButton = dialog.findViewById(R.id.button_update_now);
        View card = dialog.findViewById(R.id.update_card);

        Typeface face = null;
        try {
            face = Typeface.createFromAsset(activity.getAssets(), "fonts/FuturaCondensed-Bold.ttf");
        } catch (Exception ignored) {
        }
        if (face != null) applyTypeface(card, face);

        currentView.setText(currentVersion == null || currentVersion.isEmpty() ? "—" : currentVersion);
        latestView.setText(release.version);
        notesView.setText(release.notes);
        notesView.setOnClickListener(v -> {
            // Long release notes are ellipsized; tapping expands/collapses them.
            if (notesView.getMaxLines() == 5) {
                notesView.setMaxLines(12);
            } else {
                notesView.setMaxLines(5);
            }
        });

        laterButton.setOnClickListener(v -> {
            dialog.dismiss();
            listener.onLater();
        });
        updateButton.setOnClickListener(v -> {
            dialog.dismiss();
            listener.onUpdateNow();
        });
        dialog.setOnCancelListener(d -> listener.onLater());

        int sink = dp(activity, 4);
        installPressSink(laterButton, sink);
        installPressSink(updateButton, sink);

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

    private static void installPressSink(View view, int travelPx) {
        view.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (v.isEnabled()) v.setTranslationY(travelPx);
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.setTranslationY(0f);
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    private static void applyTypeface(View view, Typeface face) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            text.setTypeface(face);
            text.setTextScaleX(1f);
            text.getPaint().setFakeBoldText(false);
            if (text.getLetterSpacing() == 0f) text.setLetterSpacing(0.04f);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyTypeface(group.getChildAt(i), face);
            }
        }
    }
}
