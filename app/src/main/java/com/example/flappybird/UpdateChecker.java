package com.example.flappybird;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Asynchronously checks GitHub Releases for a newer Flappy Bird version and
 * shows the update popup when appropriate.
 */
final class UpdateChecker {
    private UpdateChecker() {
    }

    private static final String PREFS_NAME = "update_checker";
    private static final String KEY_LAST_CHECK = "last_check_time";
    private static final String KEY_LAST_VERSION_CODE = "last_check_version_code";
    private static final String KEY_DISMISSED_VERSION = "dismissed_version";
    private static final String KEY_DISMISSED_AT = "dismissed_at";

    private static final AtomicBoolean CHECKING = new AtomicBoolean(false);
    private static GitHubReleases.Release pendingRelease;
    private static String pendingCurrentVersion;
    private static boolean pendingManual;

    /** Cold-start check: always ask GitHub so a freshly published update is found immediately. */
    static void checkForUpdate(Activity activity, GameView gameView) {
        checkForUpdate(activity, gameView, true, false);
    }

    /** Foreground resume check, throttled by the update-check interval. */
    static void checkForUpdateOnResume(Activity activity, GameView gameView) {
        checkForUpdate(activity, gameView, false, false);
    }

    /** User-triggered check from Settings; reports up-to-date and failures via Toast. */
    static void checkManually(Activity activity, GameView gameView) {
        clearPending();
        checkForUpdate(activity, gameView, true, true);
    }

    private static void checkForUpdate(
            Activity activity,
            GameView gameView,
            boolean force,
            boolean manual) {
        PackageInfo packageInfo = packageInfo(activity);
        if (packageInfo == null) return;

        final String currentVersion = currentVersionName(packageInfo);
        final int currentVersionCode = currentVersionCode(packageInfo);
        final SharedPreferences prefs =
                activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long lastCheck = prefs.getLong(KEY_LAST_CHECK, 0L);
        int lastVersionCode = prefs.getInt(KEY_LAST_VERSION_CODE, -1);

        if (!force && !UpdatePolicy.shouldCheck(
                now, lastCheck, lastVersionCode, currentVersionCode)) {
            return;
        }
        if (!CHECKING.compareAndSet(false, true)) return;

        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            GitHubReleases.Release release = null;
            try {
                release = GitHubReleases.fetchLatest();
            } finally {
                executor.shutdown();
                CHECKING.set(false);
            }
            if (release == null) {
                if (manual) {
                    activity.runOnUiThread(() -> {
                        if (!activity.isFinishing() && !activity.isDestroyed()) {
                            Toast.makeText(activity, R.string.update_check_failed,
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                }
                return;
            }
            // Record only successful checks so transient offline/network failures retry later.
            prefs.edit()
                    .putLong(KEY_LAST_CHECK, System.currentTimeMillis())
                    .putInt(KEY_LAST_VERSION_CODE, currentVersionCode)
                    .apply();
            final GitHubReleases.Release result = release;
            activity.runOnUiThread(
                    () -> handleRelease(activity, gameView, currentVersion, result, manual));
        });
    }

    private static void handleRelease(
            Activity activity,
            GameView gameView,
            String currentVersion,
            GitHubReleases.Release release,
            boolean manual) {
        if (activity.isFinishing() || activity.isDestroyed()) return;

        if (!shouldShow(activity, currentVersion, release.version, manual)) {
            if (manual && !UpdateVersion.isNewer(currentVersion, release.version)) {
                showUpToDateToast(activity, currentVersion);
            }
            clearPending();
            return;
        }
        pendingRelease = release;
        pendingCurrentVersion = currentVersion;
        pendingManual = manual;
        showPendingIfReady(activity, gameView);
    }

    /** Called when the game returns to its READY/menu state. */
    static void onGameReady(Activity activity, GameView gameView) {
        showPendingIfReady(activity, gameView);
    }

    private static void clearPending() {
        pendingRelease = null;
        pendingCurrentVersion = null;
        pendingManual = false;
    }

    private static void showPendingIfReady(Activity activity, GameView gameView) {
        if (pendingRelease == null) return;
        if (gameView == null || !gameView.isReady()) return;
        if (activity.isFinishing() || activity.isDestroyed()) return;

        GitHubReleases.Release release = pendingRelease;
        String currentVersion = pendingCurrentVersion;
        boolean manual = pendingManual;
        clearPending();

        if (!shouldShow(activity, currentVersion, release.version, manual)) {
            if (manual && !UpdateVersion.isNewer(currentVersion, release.version)) {
                showUpToDateToast(activity, currentVersion);
            }
            return;
        }

        UpdateDialog.show(activity, currentVersion, release, new UpdateDialog.Listener() {
            @Override
            public void onLater() {
                rememberDismissal(activity, release.version);
            }

            @Override
            public void onUpdateNow() {
                rememberDismissal(activity, release.version);
                if (UpdateInstaller.isApkUrl(release.downloadUrl)) {
                    UpdateInstaller.downloadAndInstall(activity, release.downloadUrl);
                } else {
                    openDownload(activity, release.downloadUrl);
                }
            }
        });
    }

    private static boolean shouldShow(
            Activity activity,
            String currentVersion,
            String latestVersion,
            boolean manual) {
        if (manual) {
            // Explicit user request should show the update even if it was previously postponed.
            return UpdateVersion.isNewer(currentVersion, latestVersion);
        }
        SharedPreferences prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String dismissedVersion = prefs.getString(KEY_DISMISSED_VERSION, null);
        long dismissedAt = prefs.getLong(KEY_DISMISSED_AT, 0L);
        return UpdatePolicy.shouldShowUpdate(
                currentVersion,
                latestVersion,
                dismissedVersion,
                dismissedAt,
                System.currentTimeMillis());
    }

    private static void showUpToDateToast(Activity activity, String currentVersion) {
        Toast.makeText(
                activity,
                activity.getString(R.string.update_up_to_date, currentVersion),
                Toast.LENGTH_SHORT).show();
    }

    private static void rememberDismissal(Activity activity, String version) {
        activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_DISMISSED_VERSION, version)
                .putLong(KEY_DISMISSED_AT, System.currentTimeMillis())
                .apply();
    }

    private static void openDownload(Activity activity, String url) {
        String target = (url != null && url.startsWith("https://"))
                ? url
                : GitHubReleases.RELEASES_PAGE;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(target));
            activity.startActivity(intent);
            Toast.makeText(activity, R.string.update_download_opened, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(activity, R.string.update_open_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private static PackageInfo packageInfo(Activity activity) {
        try {
            return activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private static String currentVersionName(PackageInfo info) {
        if (info.versionName != null && !info.versionName.trim().isEmpty()) {
            return info.versionName.trim();
        }
        return String.valueOf(currentVersionCode(info));
    }

    private static int currentVersionCode(PackageInfo info) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return (int) info.getLongVersionCode();
        }
        return info.versionCode;
    }
}
