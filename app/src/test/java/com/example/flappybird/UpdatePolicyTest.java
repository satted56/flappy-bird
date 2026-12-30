package com.example.flappybird;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UpdatePolicyTest {
    private static final long MINUTE = 60L * 1000L;
    private static final long HOUR = 60L * MINUTE;

    @Test
    public void checkIntervalAndVersionCodeRules() {
        long now = 1_000_000_000L;
        assertTrue(UpdatePolicy.shouldCheck(now, 0L, 2, 2));
        assertFalse(UpdatePolicy.shouldCheck(now, now - 10 * MINUTE, 2, 2));
        assertTrue(UpdatePolicy.shouldCheck(now, now - 15 * MINUTE, 2, 2));
        assertTrue(UpdatePolicy.shouldCheck(now, now - HOUR, 2, 2));
        assertTrue(UpdatePolicy.shouldCheck(now, now - HOUR, 1, 2));
        assertTrue(UpdatePolicy.shouldCheck(now, now + HOUR, 2, 2));
    }

    @Test
    public void updateAvailableAndDismissalRules() {
        long now = 1_000_000_000L;
        assertTrue(UpdatePolicy.shouldShowUpdate("1.1.0", "1.2.0", null, 0L, now));
        assertFalse(UpdatePolicy.shouldShowUpdate("1.1.0", "1.1.0", null, 0L, now));
        assertFalse(UpdatePolicy.shouldShowUpdate("1.1.0", "1.0.0", null, 0L, now));

        // Pressing Later suppresses the same update version for 24 hours.
        assertFalse(UpdatePolicy.shouldShowUpdate("1.1.0", "1.2.0", "1.2.0", now - HOUR, now));
        assertTrue(UpdatePolicy.shouldShowUpdate("1.1.0", "1.2.0", "1.2.0", now - 24 * HOUR, now));

        // A different/newer release can still be offered after dismissal.
        assertTrue(UpdatePolicy.shouldShowUpdate("1.1.0", "1.3.0", "1.2.0", now - HOUR, now));
    }
}
