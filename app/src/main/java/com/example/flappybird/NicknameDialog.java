package com.example.flappybird;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;

/** Themed dialog for choosing or editing the leaderboard nickname. */
final class NicknameDialog {
    interface ResultCallback {
        void onResult(Leaderboard.NameResult result);
    }

    interface Listener {
        void onNicknameSaved(String name, ResultCallback callback);
    }

    private NicknameDialog() {
    }

    static void show(Activity activity, String currentName, boolean firstUse, Listener listener) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_nickname);
        dialog.setCancelable(!firstUse);
        dialog.setCanceledOnTouchOutside(false);

        ScrollView scroll = dialog.findViewById(R.id.nickname_scroll);
        View card = dialog.findViewById(R.id.nickname_card);
        TextView title = dialog.findViewById(R.id.nickname_title);
        EditText input = dialog.findViewById(R.id.nickname_input);
        TextView error = dialog.findViewById(R.id.nickname_error);
        Button cancel = dialog.findViewById(R.id.nickname_cancel);
        Button save = dialog.findViewById(R.id.nickname_save);
        ImageView bird = dialog.findViewById(R.id.nickname_bird);

        title.setText(firstUse ? R.string.nickname_title_first : R.string.nickname_title_edit);
        input.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(Leaderboard.MAX_NAME_LENGTH)
        });
        if (currentName != null && !currentName.isEmpty()) {
            input.setText(currentName);
            input.setSelection(input.getText().length());
        }
        if (firstUse) {
            cancel.setVisibility(View.GONE);
            // Keep the single Save button balanced with no stray start margin.
            ViewGroup.MarginLayoutParams saveParams =
                    (ViewGroup.MarginLayoutParams) save.getLayoutParams();
            saveParams.setMarginStart(0);
            saveParams.setMarginEnd(0);
            save.setLayoutParams(saveParams);
        } else {
            cancel.setVisibility(View.VISIBLE);
        }

        try (InputStream stream = activity.getAssets().open("bird1.png")) {
            Bitmap bitmap = BitmapFactory.decodeStream(stream);
            if (bitmap != null) bird.setImageBitmap(bitmap);
        } catch (Exception ignored) {
        }

        // Futura Condensed for the large title, Inter Bold for body/input/buttons:
        // condensed small text is cramped and hard to read in a form dialog.
        Typeface titleFace = loadTypeface(activity, "fonts/FuturaCondensed-Bold.ttf");
        Typeface bodyFace = loadTypeface(activity, "fonts/Inter-Bold.ttf");
        applyTypefaces(card, titleFace, bodyFace);

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                error.setVisibility(View.GONE);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        View.OnClickListener saveClick = v -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty() || name.length() > Leaderboard.MAX_NAME_LENGTH) {
                error.setVisibility(View.VISIBLE);
                input.requestFocus();
                return;
            }
            save.setEnabled(false);
            cancel.setEnabled(false);
            listener.onNicknameSaved(name, result -> save.post(() -> {
                if (!dialog.isShowing()) return;
                save.setEnabled(true);
                cancel.setEnabled(true);
                if (result == Leaderboard.NameResult.OK) {
                    dialog.dismiss();
                } else {
                    error.setText(result == Leaderboard.NameResult.TAKEN
                            ? R.string.nickname_name_taken
                            : R.string.nickname_save_failed);
                    error.setVisibility(View.VISIBLE);
                    input.requestFocus();
                }
            }));
        };
        save.setOnClickListener(saveClick);
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                save.performClick();
                return true;
            }
            return false;
        });
        cancel.setOnClickListener(v -> dialog.dismiss());
        input.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) showKeyboard(input);
            return false;
        });

        int sink = dp(activity, 4);
        installPressSink(cancel, sink);
        installPressSink(save, sink);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.55f);
            window.setGravity(Gravity.CENTER);
            window.setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
                            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }

        final ViewTreeObserver.OnGlobalLayoutListener[] layoutListener =
                new ViewTreeObserver.OnGlobalLayoutListener[1];
        dialog.setOnShowListener(d -> {
            Window shownWindow = dialog.getWindow();
            if (shownWindow != null) {
                DisplayMetrics dm = activity.getResources().getDisplayMetrics();
                int width = Math.min((int) (dm.widthPixels * 0.92f), dp(activity, 430));
                shownWindow.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
                layoutListener[0] = fitToVisibleArea(activity, dialog, scroll, card);
                View decor = shownWindow.getDecorView();
                decor.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener[0]);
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
            showKeyboard(input);
        });
        dialog.setOnDismissListener(d -> {
            Window dismissedWindow = dialog.getWindow();
            if (dismissedWindow == null || layoutListener[0] == null) return;
            View decor = dismissedWindow.getDecorView();
            if (decor != null && decor.getViewTreeObserver().isAlive()) {
                decor.getViewTreeObserver().removeOnGlobalLayoutListener(layoutListener[0]);
            }
        });

        dialog.show();
    }

    /**
     * Keeps the card within the area not covered by the keyboard (and system bars).
     * If the card is taller than the available height, the scroll view is capped so
     * the input and buttons stay reachable by scrolling.
     */
    private static ViewTreeObserver.OnGlobalLayoutListener fitToVisibleArea(
            Activity activity, Dialog dialog, ScrollView scroll, View card) {
        final Rect frame = new Rect();
        final boolean[] clipped = {false};
        return new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                Window window = dialog.getWindow();
                if (window == null || !dialog.isShowing()) return;
                View decor = window.getDecorView();
                int contentHeight = card.getHeight();
                if (contentHeight <= 0) return;
                decor.getWindowVisibleDisplayFrame(frame);
                int margin = dp(activity, 24);
                int available = Math.max(dp(activity, 160), frame.height() - margin * 2);

                ViewGroup.LayoutParams lp = scroll.getLayoutParams();
                int target = contentHeight > available
                        ? available
                        : ViewGroup.LayoutParams.WRAP_CONTENT;
                if (lp.height != target) {
                    lp.height = target;
                    scroll.setLayoutParams(lp);
                }

                boolean nowClipped = contentHeight > available;
                if (nowClipped && !clipped[0]) {
                    // Keyboard just covered part of the card: bring input + buttons into view.
                    scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
                }
                clipped[0] = nowClipped;
            }
        };
    }

    private static void showKeyboard(EditText input) {
        if (input == null) return;
        input.requestFocus();
        input.post(() -> {
            if (!input.isAttachedToWindow()) return;
            InputMethodManager imm = (InputMethodManager) input.getContext()
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        });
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

    private static Typeface loadTypeface(Activity activity, String path) {
        try {
            return Typeface.createFromAsset(activity.getAssets(), path);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void applyTypefaces(View view, Typeface titleFace, Typeface bodyFace) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            boolean title = view.getId() == R.id.nickname_title;
            Typeface face = title ? titleFace : bodyFace;
            if (face != null) text.setTypeface(face);
            text.setTextScaleX(1f);
            text.getPaint().setFakeBoldText(false);
            text.setLetterSpacing(title ? 0.02f : 0f);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyTypefaces(group.getChildAt(i), titleFace, bodyFace);
            }
        }
    }
}
