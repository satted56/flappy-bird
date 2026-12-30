package com.example.flappybird;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Small semantic-version helper for comparing the installed app version with
 * a GitHub release tag (for example "v1.2.0").
 */
final class UpdateVersion {
    private UpdateVersion() {
    }

    static String normalize(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        if (value.startsWith("v") || value.startsWith("V")) {
            value = value.substring(1).trim();
        }
        return value;
    }

    static boolean isValid(String raw) {
        return parse(normalize(raw)) != null;
    }

    static boolean isNewer(String currentRaw, String latestRaw) {
        Parsed current = parse(normalize(currentRaw));
        Parsed latest = parse(normalize(latestRaw));
        if (current == null || latest == null) return false;

        int length = Math.max(current.core.size(), latest.core.size());
        for (int i = 0; i < length; i++) {
            int a = i < current.core.size() ? current.core.get(i) : 0;
            int b = i < latest.core.size() ? latest.core.get(i) : 0;
            if (a != b) return b > a;
        }

        boolean currentPre = !current.preRelease.isEmpty();
        boolean latestPre = !latest.preRelease.isEmpty();
        if (currentPre != latestPre) {
            // A stable release is newer than a pre-release of the same core.
            return !latestPre;
        }
        if (currentPre) {
            return comparePreRelease(current.preRelease, latest.preRelease) < 0;
        }
        return false;
    }

    private static Parsed parse(String value) {
        if (value == null) return null;
        String text = value.trim();
        if (text.isEmpty()) return null;

        int buildIndex = text.indexOf('+');
        if (buildIndex >= 0) text = text.substring(0, buildIndex);

        String preRelease = "";
        int dashIndex = text.indexOf('-');
        if (dashIndex >= 0) {
            preRelease = text.substring(dashIndex + 1).trim();
            text = text.substring(0, dashIndex);
            if (preRelease.isEmpty()) return null;
        }
        if (text.isEmpty()) return null;

        String[] parts = text.split("\\.");
        List<Integer> core = new ArrayList<>();
        for (String part : parts) {
            if (part.isEmpty() || !part.matches("\\d+")) return null;
            try {
                core.add(Integer.parseInt(part));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        if (core.isEmpty()) return null;
        return new Parsed(core, preRelease);
    }

    /** Implements SemVer 2.0 pre-release precedence (beta2 < beta10). */
    private static int comparePreRelease(String current, String latest) {
        String[] a = current.split("\\.");
        String[] b = latest.split("\\.");
        int count = Math.max(a.length, b.length);
        for (int i = 0; i < count; i++) {
            if (i >= a.length) return -1;
            if (i >= b.length) return 1;
            String left = a[i];
            String right = b[i];
            boolean leftNum = left.matches("\\d+");
            boolean rightNum = right.matches("\\d+");
            if (leftNum && rightNum) {
                int cmp;
                try {
                    cmp = Long.compare(Long.parseLong(left), Long.parseLong(right));
                } catch (NumberFormatException e) {
                    cmp = left.compareTo(right);
                }
                if (cmp != 0) return cmp;
            } else if (leftNum != rightNum) {
                return leftNum ? -1 : 1;
            } else {
                int cmp = left.toLowerCase(Locale.US).compareTo(right.toLowerCase(Locale.US));
                if (cmp != 0) return cmp;
            }
        }
        return 0;
    }

    private static final class Parsed {
        final List<Integer> core;
        final String preRelease;

        Parsed(List<Integer> core, String preRelease) {
            this.core = core;
            this.preRelease = preRelease;
        }
    }
}
