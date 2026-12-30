package com.example.flappybird;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;

/** Platform dialog for choosing or editing the leaderboard nickname. */
final class NicknameDialog {
    interface Listener {
        void onNicknameSaved(String name);
    }

    private NicknameDialog() {
    }

    static void show(Activity activity, String currentName, boolean firstUse, Listener listener) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(Leaderboard.MAX_NAME_LENGTH)
        });
        input.setHint("1-16 characters");
        if (currentName != null && !currentName.isEmpty()) {
            input.setText(currentName);
            input.setSelection(input.getText().length());
        }

        float density = activity.getResources().getDisplayMetrics().density;
        int pad = Math.round(20f * density);
        FrameLayout container = new FrameLayout(activity);
        container.setPadding(pad, pad / 2, pad, 0);
        container.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(firstUse ? "Choose a nickname" : "Edit nickname")
                .setView(container)
                .setPositiveButton("Save", null);
        if (!firstUse) {
            builder.setNegativeButton("Cancel", null);
        }
        AlertDialog dialog = builder.create();
        dialog.setCancelable(!firstUse);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty() || name.length() > Leaderboard.MAX_NAME_LENGTH) {
                        input.setError("Enter 1-16 characters");
                        return;
                    }
                    listener.onNicknameSaved(name);
                    dialog.dismiss();
                }));
        dialog.show();

        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
    }
}
