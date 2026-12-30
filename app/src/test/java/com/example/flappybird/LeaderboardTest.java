package com.example.flappybird;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class LeaderboardTest {
    @Test
    public void parsesTopScoresInOrder() {
        String json = "["
                + "{\"name\":\"Ace\",\"score\":42},"
                + "{\"name\":\" Bob \",\"score\":17}"
                + "]";
        List<Leaderboard.Entry> entries = Leaderboard.parseTopScores(json);
        assertNotNull(entries);
        assertEquals(2, entries.size());
        assertEquals("Ace", entries.get(0).name);
        assertEquals(42, entries.get(0).score);
        assertEquals("Bob", entries.get(1).name);
        assertEquals(17, entries.get(1).score);
    }

    @Test
    public void skipsInvalidRowsAndKeepsAllValidEntries() {
        StringBuilder json = new StringBuilder("[");
        json.append("{\"name\":\"\",\"score\":5},");
        json.append("{\"name\":\"TooLow\",\"score\":-1},");
        json.append("{\"name\":\"TooHigh\",\"score\":10001},");
        json.append("{\"score\":10},");
        for (int i = 0; i < 12; i++) {
            if (i > 0) json.append(',');
            json.append("{\"name\":\"P").append(i).append("\",\"score\":").append(i).append('}');
        }
        json.append("]");

        List<Leaderboard.Entry> entries = Leaderboard.parseTopScores(json.toString());
        assertNotNull(entries);
        assertEquals(12, entries.size());
        assertEquals("P0", entries.get(0).name);
        assertEquals(0, entries.get(0).score);
        assertEquals("P11", entries.get(11).name);
    }

    @Test
    public void allowsEmptyLeaderboard() {
        List<Leaderboard.Entry> entries = Leaderboard.parseTopScores("[]");
        assertNotNull(entries);
        assertTrue(entries.isEmpty());
    }

    @Test
    public void rejectsMalformedResponses() {
        assertNull(Leaderboard.parseTopScores(null));
        assertNull(Leaderboard.parseTopScores(""));
        assertNull(Leaderboard.parseTopScores("{not json"));
        assertNull(Leaderboard.parseTopScores("{\"error\":\"nope\"}"));
    }
}
