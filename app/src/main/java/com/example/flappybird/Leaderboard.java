package com.example.flappybird;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Global leaderboard backed by Supabase RPC functions.
 * Uses only HttpURLConnection + org.json; callbacks run on a background thread.
 */
final class Leaderboard {
    private Leaderboard() {
    }

    // Replace with the project URL and publishable (anon) key from Supabase Settings > API.
    static final String SUPABASE_URL = "https://hiihjaissfaxtvffurmz.supabase.co";
    static final String PUBLISHABLE_KEY = "sb_publishable_btL8Arp9PJZgAM-nmmDtEw_D2jM3JLr";

    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 8000;
    private static final int MAX_RESPONSE_CHARS = 1024 * 1024;
    private static final String USER_AGENT = "FlappyBird-Android-Leaderboard";

    static final int MAX_NAME_LENGTH = 16;
    static final int MAX_SCORE = 10000;

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);

    interface Callback<T> {
        /** Called on a background thread. */
        void onResult(T result);
    }

    enum NameResult { OK, TAKEN, ERROR }

    static final class Entry {
        final String name;
        final int score;

        Entry(String name, int score) {
            this.name = name;
            this.score = score;
        }
    }

    static void submitScore(
            String playerId,
            String name,
            int mode,
            int score,
            Callback<Boolean> callback) {
        if (playerId == null || name == null || mode < 0 || mode > 2
                || score < 0 || score > MAX_SCORE) {
            deliver(callback, false);
            return;
        }
        final String trimmedName = name.trim();
        if (trimmedName.isEmpty() || trimmedName.length() > MAX_NAME_LENGTH) {
            deliver(callback, false);
            return;
        }

        final JSONObject body = new JSONObject();
        try {
            body.put("p_id", playerId);
            body.put("p_name", trimmedName);
            body.put("p_mode", mode);
            body.put("p_score", score);
        } catch (Exception e) {
            deliver(callback, false);
            return;
        }

        final String url = SUPABASE_URL + "/rest/v1/rpc/submit_score";
        EXECUTOR.execute(() -> {
            boolean ok = post(url, body) != null;
            deliver(callback, ok);
        });
    }

    static void claimName(String playerId, String name, Callback<NameResult> callback) {
        if (playerId == null || name == null) {
            deliver(callback, NameResult.ERROR);
            return;
        }
        final String trimmedName = name.trim();
        if (trimmedName.isEmpty() || trimmedName.length() > MAX_NAME_LENGTH) {
            deliver(callback, NameResult.ERROR);
            return;
        }

        final JSONObject body = new JSONObject();
        try {
            body.put("p_id", playerId);
            body.put("p_name", trimmedName);
        } catch (Exception e) {
            deliver(callback, NameResult.ERROR);
            return;
        }

        final String url = SUPABASE_URL + "/rest/v1/rpc/claim_name";
        EXECUTOR.execute(() -> {
            StringBuilder errorBody = new StringBuilder();
            String response = post(url, body, errorBody);
            NameResult result;
            if (response != null) {
                result = NameResult.OK;
            } else if (errorBody.indexOf("name_taken") >= 0) {
                result = NameResult.TAKEN;
            } else {
                result = NameResult.ERROR;
            }
            deliver(callback, result);
        });
    }

    static void topScores(int mode, Callback<List<Entry>> callback) {
        if (mode < 0 || mode > 2) {
            deliver(callback, null);
            return;
        }
        final JSONObject body = new JSONObject();
        try {
            body.put("p_mode", mode);
        } catch (Exception e) {
            deliver(callback, null);
            return;
        }

        final String url = SUPABASE_URL + "/rest/v1/rpc/top_scores";
        EXECUTOR.execute(() -> {
            String response = post(url, body);
            deliver(callback, response == null ? null : parseTopScores(response));
        });
    }

    private static String post(String url, JSONObject body) {
        return post(url, body, null);
    }

    private static String post(String url, JSONObject body, StringBuilder errorBody) {
        HttpURLConnection connection = null;
        try {
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setDoOutput(true);
            connection.setFixedLengthStreamingMode(payload.length);
            connection.setRequestProperty("apikey", PUBLISHABLE_KEY);
            connection.setRequestProperty("Authorization", "Bearer " + PUBLISHABLE_KEY);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", USER_AGENT);

            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
            }

            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                if (errorBody != null) {
                    InputStream err = connection.getErrorStream();
                    if (err != null) {
                        try (BufferedReader reader = new BufferedReader(
                                new InputStreamReader(err, StandardCharsets.UTF_8))) {
                            char[] buffer = new char[1024];
                            int read, total = 0;
                            while ((read = reader.read(buffer)) != -1 && total < 8192) {
                                errorBody.append(buffer, 0, read);
                                total += read;
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
                return null;
            }

            StringBuilder response = new StringBuilder();
            try (InputStream stream = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(
                         new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                char[] buffer = new char[4096];
                int read;
                while ((read = reader.read(buffer)) != -1) {
                    if (response.length() + read > MAX_RESPONSE_CHARS) return null;
                    response.append(buffer, 0, read);
                }
            }
            return response.toString();
        } catch (Exception e) {
            // Offline, timeout, HTTP error, malformed JSON, etc. — fail silently.
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    static List<Entry> parseTopScores(String json) {
        if (json == null) return null;
        String text = json.trim();
        if (text.isEmpty()) return null;
        try {
            JSONArray root = new JSONArray(text);
            List<Entry> entries = new ArrayList<>();
            for (int i = 0; i < root.length(); i++) {
                JSONObject item = root.optJSONObject(i);
                if (item == null) continue;
                String name = item.optString("name", "").trim();
                if (name.isEmpty()) continue;
                if (name.length() > MAX_NAME_LENGTH) {
                    name = name.substring(0, MAX_NAME_LENGTH);
                }
                int score = item.optInt("score", -1);
                if (score < 0 || score > MAX_SCORE) continue;
                entries.add(new Entry(name, score));
            }
            return entries;
        } catch (Exception e) {
            return null;
        }
    }

    private static <T> void deliver(Callback<T> callback, T result) {
        if (callback != null) callback.onResult(result);
    }
}
