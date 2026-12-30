package com.example.flappybird;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UpdateVersionTest {
    @Test
    public void upToDateScenarios() {
        assertFalse(UpdateVersion.isNewer("1.1.0", "1.1.0"));
        assertFalse(UpdateVersion.isNewer("1.1.0", "v1.1.0"));
        assertFalse(UpdateVersion.isNewer("1.0", "1.0.0"));
        assertFalse(UpdateVersion.isNewer("2.0.0", "1.99.99"));
        assertFalse(UpdateVersion.isNewer("1.1.0", "1.1.0-beta1"));
    }

    @Test
    public void updateAvailableScenarios() {
        assertTrue(UpdateVersion.isNewer("1.1.0", "1.2.0"));
        assertTrue(UpdateVersion.isNewer("1.1.0", "v1.1.1"));
        assertTrue(UpdateVersion.isNewer("1.9.9", "1.10.0"));
        assertTrue(UpdateVersion.isNewer("1.0.0", "2.0.0"));
        assertTrue(UpdateVersion.isNewer("1.1.0-beta.1", "1.1.0"));
        assertTrue(UpdateVersion.isNewer("1.1.0-beta.2", "1.1.0-beta.10"));
        assertFalse(UpdateVersion.isNewer("1.1.0-beta.10", "1.1.0-beta.2"));
        assertFalse(UpdateVersion.isNewer("1.1.0-beta.2", "1.1.0-beta.2"));
    }

    @Test
    public void malformedVersionsAreSafe() {
        assertFalse(UpdateVersion.isNewer("1.1.0", ""));
        assertFalse(UpdateVersion.isNewer("1.1.0", "nightly"));
        assertFalse(UpdateVersion.isNewer("", "1.2.0"));
        assertFalse(UpdateVersion.isNewer(null, "1.2.0"));
        assertFalse(UpdateVersion.isNewer("1.1.0", null));
        assertFalse(UpdateVersion.isValid("not-a-version"));
        assertTrue(UpdateVersion.isValid("v1.2.3"));
    }
}
