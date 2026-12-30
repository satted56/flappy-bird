package com.example.flappybird;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class GitHubReleasesTest {
    private static final String VALID_JSON = "{"
            + "\"tag_name\":\"v1.2.0\","
            + "\"html_url\":\"https://github.com/satted56/flappy-bird/releases/tag/v1.2.0\","
            + "\"body\":\"## What's new\\n- Smoother gameplay\\n- **Bug fixes**\","
            + "\"draft\":false,"
            + "\"prerelease\":false,"
            + "\"assets\":["
            + "{\"name\":\"notes.txt\",\"browser_download_url\":\"https://example.com/notes.txt\"},"
            + "{\"name\":\"FlappyBird.apk\",\"browser_download_url\":\"https://github.com/satted56/flappy-bird/releases/download/v1.2.0/FlappyBird.apk\"}"
            + "]}";

    @Test
    public void parsesLatestReleaseAndApkAsset() {
        GitHubReleases.Release release = GitHubReleases.parse(VALID_JSON, GitHubReleases.RELEASES_PAGE);
        assertNotNull(release);
        assertEquals("v1.2.0", release.tagName);
        assertEquals("1.2.0", release.version);
        assertEquals("https://github.com/satted56/flappy-bird/releases/download/v1.2.0/FlappyBird.apk",
                release.downloadUrl);
        assertEquals("https://github.com/satted56/flappy-bird/releases/tag/v1.2.0", release.releaseUrl);
        assertTrue(release.notes.contains("Smoother gameplay"));
        assertTrue(release.notes.contains("• Bug fixes"));
        assertFalse(release.notes.contains("##"));
        assertFalse(release.notes.contains("**"));
    }

    @Test
    public void fallsBackToReleasePageWhenNoApkAsset() {
        String json = "{\"tag_name\":\"v1.2.0\",\"html_url\":\"https://github.com/satted56/flappy-bird/releases/tag/v1.2.0\",\"assets\":[]}";
        GitHubReleases.Release release = GitHubReleases.parse(json, GitHubReleases.RELEASES_PAGE);
        assertNotNull(release);
        assertEquals("https://github.com/satted56/flappy-bird/releases/tag/v1.2.0", release.downloadUrl);
        assertEquals("Bug fixes and general improvements.", release.notes);
    }

    @Test
    public void ignoresMalformedOrNonStableReleases() {
        assertNull(GitHubReleases.parse(null, GitHubReleases.RELEASES_PAGE));
        assertNull(GitHubReleases.parse("{not json", GitHubReleases.RELEASES_PAGE));
        assertNull(GitHubReleases.parse("{\"tag_name\":\"\"}", GitHubReleases.RELEASES_PAGE));
        assertNull(GitHubReleases.parse("{\"tag_name\":\"nightly\"}", GitHubReleases.RELEASES_PAGE));
        assertNull(GitHubReleases.parse("{\"tag_name\":\"v1.2.0\",\"draft\":true}", GitHubReleases.RELEASES_PAGE));
        assertNull(GitHubReleases.parse("{\"tag_name\":\"v1.2.0\",\"prerelease\":true}", GitHubReleases.RELEASES_PAGE));
    }

    @Test
    public void fetchHandlesSuccessErrorsAndOffline() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))) {
            int port = server.getLocalPort();
            Thread worker = new Thread(() -> {
                for (int i = 0; i < 3; i++) {
                    try (Socket socket = server.accept()) {
                        BufferedReader reader = new BufferedReader(new InputStreamReader(
                                socket.getInputStream(), StandardCharsets.UTF_8));
                        String requestLine = reader.readLine();
                        String line;
                        while ((line = reader.readLine()) != null && !line.isEmpty()) {
                            // Skip request headers.
                        }
                        String path = requestLine == null ? "" : requestLine.split(" ")[1];
                        int status;
                        String body;
                        if ("/latest".equals(path)) {
                            status = 200;
                            body = VALID_JSON;
                        } else if ("/broken".equals(path)) {
                            status = 200;
                            body = "{broken";
                        } else {
                            status = 404;
                            body = "";
                        }
                        byte[] payload = body.getBytes(StandardCharsets.UTF_8);
                        String headers = "HTTP/1.1 " + status + " "
                                + (status == 200 ? "OK" : "Not Found")
                                + "\r\nContent-Type: application/json\r\nContent-Length: "
                                + payload.length + "\r\nConnection: close\r\n\r\n";
                        OutputStream out = socket.getOutputStream();
                        out.write(headers.getBytes(StandardCharsets.UTF_8));
                        out.write(payload);
                        out.flush();
                    } catch (Exception e) {
                        break;
                    }
                }
            });
            worker.start();
            try {
                GitHubReleases.Release ok = GitHubReleases.fetch(
                        "http://127.0.0.1:" + port + "/latest", 2000, 2000);
                assertNotNull(ok);
                assertEquals("1.2.0", ok.version);
                assertNull(GitHubReleases.fetch("http://127.0.0.1:" + port + "/missing", 2000, 2000));
                assertNull(GitHubReleases.fetch("http://127.0.0.1:" + port + "/broken", 2000, 2000));
                // Offline / connection refused scenario.
                assertNull(GitHubReleases.fetch("http://127.0.0.1:1/unreachable", 300, 300));
            } finally {
                server.close();
                worker.join(1000);
            }
        }
    }
}
