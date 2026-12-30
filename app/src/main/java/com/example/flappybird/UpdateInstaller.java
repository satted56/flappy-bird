package com.example.flappybird;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Downloads an update APK inside the app and hands it straight to the system
 * package installer.
 */
final class UpdateInstaller {
    private UpdateInstaller() {
    }

    private static final String APK_NAME = "FlappyBird-update.apk";
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 20000;

    private static final ExecutorService DOWNLOAD_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile File pendingApk;

    static boolean isApkUrl(String url) {
        if (url == null || !url.startsWith("https://")) return false;
        String path = Uri.parse(url).getPath();
        return path != null && path.toLowerCase(Locale.US).endsWith(".apk");
    }

    static void downloadAndInstall(Activity activity, String url) {
        if (!isApkUrl(url)) {
            Toast.makeText(activity, R.string.update_download_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        if (activity.isFinishing() || activity.isDestroyed()) return;

        ProgressDialog progress = new ProgressDialog(activity);
        progress.setTitle(R.string.update_download_title);
        progress.setMessage(activity.getString(R.string.update_download_starting));
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setIndeterminate(true);
        progress.setCancelable(false);
        progress.show();

        DOWNLOAD_EXECUTOR.execute(() -> {
            File dir = ApkFileProvider.updateDir(activity);
            if (!dir.exists() && !dir.mkdirs()) {
                finishWithError(activity, progress);
                return;
            }
            File temp = new File(dir, APK_NAME + ".part");
            File target = new File(dir, APK_NAME);
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setInstanceFollowRedirects(true);
                connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
                connection.setReadTimeout(READ_TIMEOUT_MS);
                connection.setRequestProperty("Accept", "application/octet-stream");
                connection.setRequestProperty("User-Agent", "FlappyBird-Android-Updater");
                int status = connection.getResponseCode();
                if (status != HttpURLConnection.HTTP_OK) {
                    finishWithError(activity, progress);
                    return;
                }
                long total = Build.VERSION.SDK_INT >= 24
                        ? connection.getContentLengthLong()
                        : connection.getContentLength();
                if (total > 0L) {
                    MAIN.post(() -> {
                        if (!isAlive(activity, progress)) return;
                        progress.setIndeterminate(false);
                        progress.setMax(100);
                        progress.setProgress(0);
                        progress.setMessage(activity.getString(R.string.update_downloading, 0));
                    });
                }
                long downloaded = 0L;
                int lastPercent = -1;
                try (InputStream in = new BufferedInputStream(connection.getInputStream());
                     OutputStream out = new FileOutputStream(temp)) {
                    byte[] buffer = new byte[16 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                        downloaded += read;
                        if (total > 0L) {
                            int percent = (int) Math.min(100L, downloaded * 100L / total);
                            if (percent != lastPercent && (percent % 2 == 0 || percent == 100)) {
                                lastPercent = percent;
                                int shown = percent;
                                MAIN.post(() -> {
                                    if (!isAlive(activity, progress)) return;
                                    progress.setProgress(shown);
                                    progress.setMessage(activity.getString(
                                            R.string.update_downloading, shown));
                                });
                            }
                        }
                    }
                }
                if (downloaded <= 0L) {
                    //noinspection ResultOfMethodCallIgnored
                    temp.delete();
                    finishWithError(activity, progress);
                    return;
                }
                if (target.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    target.delete();
                }
                if (!temp.renameTo(target)) {
                    //noinspection ResultOfMethodCallIgnored
                    temp.delete();
                    finishWithError(activity, progress);
                    return;
                }
                MAIN.post(() -> {
                    dismissQuietly(progress);
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    pendingApk = target;
                    continueInstall(activity);
                });
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
                finishWithError(activity, progress);
            } finally {
                if (connection != null) connection.disconnect();
            }
        });
    }

    /** Call from Activity.onResume so returning from the permission screen continues automatically. */
    static void onResume(Activity activity) {
        if (pendingApk == null) return;
        if (activity.isFinishing() || activity.isDestroyed()) return;
        File file = pendingApk;
        if (!file.exists()) {
            pendingApk = null;
            return;
        }
        if (canInstallPackages(activity)) {
            pendingApk = null;
            launchInstaller(activity, file);
        }
    }

    private static void continueInstall(Activity activity) {
        File file = pendingApk;
        if (file == null || !file.exists()) return;
        if (!canInstallPackages(activity)) {
            showPermissionDialog(activity);
            return;
        }
        pendingApk = null;
        launchInstaller(activity, file);
    }

    private static boolean canInstallPackages(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return activity.getPackageManager().canRequestPackageInstalls();
        }
        return true;
    }

    private static void showPermissionDialog(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.update_install_permission_title)
                .setMessage(R.string.update_install_permission_message)
                .setPositiveButton(R.string.update_open_settings, (dialog, which) -> {
                    Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + activity.getPackageName()));
                    try {
                        activity.startActivity(intent);
                    } catch (Exception e) {
                        try {
                            activity.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
                        } catch (Exception ignored) {
                            Toast.makeText(activity, R.string.update_install_failed,
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton(R.string.update_cancel, null)
                .show();
    }

    private static void launchInstaller(Activity activity, File file) {
        try {
            Uri uri = ApkFileProvider.uriForFile(file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.setClipData(ClipData.newRawUri("update", uri));
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, R.string.update_install_failed, Toast.LENGTH_LONG).show();
        }
    }

    private static boolean isAlive(Activity activity, ProgressDialog progress) {
        return !activity.isFinishing() && !activity.isDestroyed() && progress.isShowing();
    }

    private static void finishWithError(Activity activity, ProgressDialog progress) {
        MAIN.post(() -> {
            dismissQuietly(progress);
            if (!activity.isFinishing() && !activity.isDestroyed()) {
                Toast.makeText(activity, R.string.update_download_failed, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void dismissQuietly(ProgressDialog progress) {
        try {
            if (progress != null && progress.isShowing()) progress.dismiss();
        } catch (Exception ignored) {
        }
    }
}
