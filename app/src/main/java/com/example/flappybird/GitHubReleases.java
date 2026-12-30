package com.example.flappybird;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Fetches and parses the latest GitHub release for this repository.
 * Uses only HttpURLConnection + org.json (already part of Android).
 */
final class GitHubReleases {
    private GitHubReleases() {
    }

    static final String REPOSITORY = "satted56/flappy-bird";
    static final String LATEST_RELEASE_API = "https://api.github.com/repos/" + REPOSITORY + "/releases/latest";
    static final String RELEASES_PAGE = "https://github.com/" + REPOSITORY + "/releases/latest";

    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 8000;
    private static final int MAX_RESPONSE_CHARS = 1024 * 1024;
    private static final String DEFAULT_NOTES = "Bug fixes and general improvements.";
    private static final String USER_AGENT = "FlappyBird-Android-UpdateChecker";

    static final class Release {
        final String tagName;
        final String version;
        final String notes;
        final String releaseUrl;
        final String downloadUrl;

        Release(String tagName, String version, String notes, String releaseUrl, String downloadUrl) {
            this.tagName = tagName;
            this.version = version;
            this.notes = notes;
            this.releaseUrl = releaseUrl;
            this.downloadUrl = downloadUrl;
        }
    }

    /** Network call; never throws. Returns null on network/HTTP/JSON errors. */
    static Release fetchLatest() {
        return fetch(LATEST_RELEASE_API, CONNECT_TIMEOUT_MS, READ_TIMEOUT_MS);
    }

    static Release fetch(String url, int connectTimeoutMs, int readTimeoutMs) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(connectTimeoutMs);
            connection.setReadTimeout(readTimeoutMs);
            connection.setUseCaches(false);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("User-Agent", USER_AGENT);

            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) return null;

            StringBuilder body = new StringBuilder();
            try (InputStream stream = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(
                         new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                char[] buffer = new char[4096];
                int read;
                while ((read = reader.read(buffer)) != -1) {
                    if (body.length() + read > MAX_RESPONSE_CHARS) return null;
                    body.append(buffer, 0, read);
                }
            }
            return parse(body.toString(), RELEASES_PAGE);
        } catch (Exception e) {
            // Offline, timeout, malformed URL/JSON, etc. — fail silently.
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static Release parse(String json, String fallbackReleaseUrl) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            JSONObject root = new JSONObject(json);
            if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) {
                return null;
            }
            String tag = root.optString("tag_name", "").trim();
            String version = UpdateVersion.normalize(tag);
            if (tag.isEmpty() || !UpdateVersion.isValid(version)) return null;

            String htmlUrl = root.optString("html_url", "").trim();
            String releaseUrl = isHttps(htmlUrl) ? htmlUrl : fallbackReleaseUrl;
            String notes = cleanNotes(root.optString("body", ""));

            String apkUrl = null;
            String fallbackApkUrl = null;
            JSONArray assets = root.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset == null) continue;
                    String name = asset.optString("name", "").trim();
                    String url = asset.optString("browser_download_url", "").trim();
                    if (!name.toLowerCase(Locale.US).endsWith(".apk") || !isHttps(url)) continue;
                    if (name.equalsIgnoreCase("FlappyBird.apk")) {
                        apkUrl = url;
                        break;
                    }
                    if (fallbackApkUrl == null) fallbackApkUrl = url;
                }
            }
            if (apkUrl == null) apkUrl = fallbackApkUrl;
            String downloadUrl = apkUrl != null ? apkUrl : releaseUrl;
            return new Release(tag, version, notes, releaseUrl, downloadUrl);
        } catch (Exception e) {
            return null;
        }
    }

    static String cleanNotes(String raw) {
        if (raw == null) return DEFAULT_NOTES;
        String text = raw.replace("\r\n", "\n").replace('\r', '\n').trim();
        if (text.isEmpty()) return DEFAULT_NOTES;

        StringBuilder out = new StringBuilder();
        int lineCount = 0;
        for (String line : text.split("\n")) {
            String cleaned = line.trim();
            if (cleaned.isEmpty()) continue;
            cleaned = cleaned.replaceFirst("^#{1,6}\\s*", "");
            cleaned = cleaned.replace("**", "").replace("__", "").replace("`", "");
            if (cleaned.startsWith("- ") || cleaned.startsWith("* ")) {
                cleaned = "• " + cleaned.substring(2).trim();
            }
            if (out.length() > 0) out.append('\n');
            out.append(cleaned);
            lineCount++;
            if (lineCount >= 4) break;
        }
        String result = out.toString().trim();
        if (result.isEmpty()) return DEFAULT_NOTES;
        if (result.length() > 320) {
            result = result.substring(0, 317).trim() + "...";
        }
        return result;
    }

    private static boolean isHttps(String url) {
        return url != null && url.startsWith("https://");
    }
}
