package com.example.flappybird;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

public class MainActivity extends Activity {
    private GameView gameView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
        }
        gameView = new GameView(this);
        setContentView(gameView);
        gameView.setGameStateListener(() -> gameView.post(
                () -> UpdateChecker.onGameReady(MainActivity.this, gameView)));
        gameView.setSettingsListener(this::showNicknameDialog);
        UpdateChecker.onGameReady(this, gameView);
        UpdateChecker.checkForUpdate(this, gameView);
        gameView.resubmitSavedBests();
        if (!gameView.hasNickname()) {
            gameView.post(this::showNicknameDialog);
        }
    }

    private void showNicknameDialog() {
        if (isFinishing() || isDestroyed()) return;
        boolean firstUse = !gameView.hasNickname();
        NicknameDialog.show(this, gameView.getNickname(), firstUse,
                (name, callback) -> gameView.claimNickname(name, callback::onResult));
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) return;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        gameView.resume();
        UpdateInstaller.onResume(this);
        UpdateChecker.checkForUpdateOnResume(this, gameView);
    }

    @Override
    protected void onPause() {
        super.onPause();
        gameView.pause();
    }

    @Override
    public void onBackPressed() {
        if (gameView != null && gameView.closeBirdPickerIfOpen()) return;
        if (gameView != null && gameView.closeRanksIfOpen()) return;
        if (gameView != null && gameView.closeSettingsIfOpen()) return;
        super.onBackPressed();
    }
}
