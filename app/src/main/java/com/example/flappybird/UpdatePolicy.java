package com.example.flappybird;

/** Pure update timing/display rules, kept separate so they are easy to test. */
final class UpdatePolicy {
    private UpdatePolicy() {
    }

    static final long CHECK_INTERVAL_MS = 15L * 60L * 1000L;           // 15 minutes
    static final long DISMISS_INTERVAL_MS = 24L * 60L * 60L * 1000L;  // 24 hours

    static boolean shouldCheck(long now, long lastCheck, int lastVersionCode, int currentVersionCode) {
        if (lastVersionCode != currentVersionCode) return true;
        if (lastCheck <= 0L) return true;
        if (now < lastCheck) return true; // clock moved backwards
        return now - lastCheck >= CHECK_INTERVAL_MS;
    }

    static boolean shouldShowUpdate(
            String currentVersion,
            String latestVersion,
            String dismissedVersion,
            long dismissedAt,
            long now) {
        if (!UpdateVersion.isNewer(currentVersion, latestVersion)) return false;
        if (latestVersion != null
                && latestVersion.equals(dismissedVersion)
                && dismissedAt > 0L
                && now - dismissedAt < DISMISS_INTERVAL_MS) {
            return false;
        }
        return true;
    }
}
