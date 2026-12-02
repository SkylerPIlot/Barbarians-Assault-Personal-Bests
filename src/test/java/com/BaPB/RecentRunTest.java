package com.BaPB;

import com.google.gson.Gson;
import org.junit.Test;

import static org.junit.Assert.*;

public class RecentRunTest
{
    private final Gson gson = new Gson();

    @Test
    public void preservesTimeAndRoleThroughJson()
    {
        String[] roles = {
            "Attacker", "Defender", "Collector", "Healer", "Main Attacker",
            "Leech Attacker", "Leech Defender", "Leech Collector", "Leech Healer",
            "DH Attacker", "DH 2nd Healer", "DH Main Healer", "DH Collector", "DH Defender"
        };
        for (String role : roles)
        {
            RecentRun restored = gson.fromJson(gson.toJson(new RecentRun(359.4, role)), RecentRun.class);
            assertTrue(restored.isValid());
            assertEquals(359.4, restored.getTime(), 0.0);
            assertEquals(role, restored.getRole());
        }
    }

    @Test
    public void readsStructuredChatPayload()
    {
        RecentRun run = gson.fromJson("{\"time\":312.6,\"role\":\"Defender\"}", RecentRun.class);
        assertTrue(run.isValid());
        assertEquals(312.6, run.getTime(), 0.0);
        assertEquals("Defender", run.getRole());
    }

    @Test
    public void rejectsIncompleteOrInvalidRuns()
    {
        assertFalse(gson.fromJson("{}", RecentRun.class).isValid());
        assertFalse(gson.fromJson("{\"value\":312.62}", RecentRun.class).isValid());
        assertFalse(gson.fromJson("{\"time\":312.6}", RecentRun.class).isValid());
        assertFalse(new RecentRun(0, "Defender").isValid());
        assertFalse(new RecentRun(-1, "Defender").isValid());
        assertFalse(new RecentRun(Double.NaN, "Defender").isValid());
        assertFalse(new RecentRun(Double.POSITIVE_INFINITY, "Defender").isValid());
        assertFalse(new RecentRun(312.6, " ").isValid());
    }
}
