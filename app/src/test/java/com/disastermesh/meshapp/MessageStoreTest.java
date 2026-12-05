package com.disastermesh.meshapp;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class MessageStoreTest {

    private Message msg(String id, long timestamp, String status, String description) {
        return new Message(
                id,
                "NEED",
                5,
                description,
                18.5,
                73.8,
                timestamp,
                "dev1",
                status
        );
    }

    private Message msg(String id, long timestamp, String status) {
        return msg(id, timestamp, status, "test");
    }

    @Test
    public void emptyDatabaseAcceptsIncoming() {
        Message incoming = msg("id1", 1000L, "OPEN");
        assertSame(incoming, MessageStore.merge(null, incoming));
    }

    @Test
    public void newerTimestampWins() {
        Message older = msg("id1", 1000L, "OPEN");
        Message newer = msg("id1", 2000L, "RESOLVED");

        assertEquals(newer, MessageStore.merge(older, newer));
        assertEquals(newer, MessageStore.merge(newer, older));
    }

    @Test
    public void olderOpenDoesNotOverrideNewerResolved() {
        Message resolved = msg("id1", 2000L, "RESOLVED");
        Message olderOpen = msg("id1", 1000L, "OPEN");

        assertEquals(resolved, MessageStore.merge(resolved, olderOpen));
    }

    @Test
    public void newerOpenMayReopenResolvedReport() {
        Message resolved = msg("id1", 1000L, "RESOLVED");
        Message newerOpen = msg("id1", 2000L, "OPEN");

        // RESOLVED is not terminal: a genuinely newer transition wins, exactly as
        // the backend's merge.js decides.
        assertEquals(newerOpen, MessageStore.merge(resolved, newerOpen));
    }

    @Test
    public void equalTimestampResolvedBeatsOpen() {
        Message open = msg("id1", 1000L, "OPEN");
        Message resolved = msg("id1", 1000L, "RESOLVED");

        assertEquals(resolved, MessageStore.merge(open, resolved));
        assertEquals(resolved, MessageStore.merge(resolved, open));
    }

    @Test
    public void mergeIsOrderIndependent() {
        Message a = msg("id1", 2000L, "OPEN", "bravo");
        Message b = msg("id1", 2000L, "OPEN", "alpha");

        assertEquals(MessageStore.merge(a, b), MessageStore.merge(b, a));
    }

    @Test
    public void equalTimestampAndStatusUsesDeterministicTieBreak() {
        Message first = new Message("id1", "NEED", 5, "test",
                18.5, 73.8, 1000L, "devA", "OPEN");
        Message second = new Message("id1", "NEED", 5, "test",
                19.5, 73.8, 1000L, "devB", "OPEN");

        Message winner = MessageStore.merge(first, second);

        assertEquals(MessageStore.merge(second, first), winner);
    }

    @Test
    public void identicalVersionsKeepExistingInstance() {
        Message existing = msg("id1", 1000L, "OPEN");
        Message same = msg("id1", 1000L, "OPEN");

        assertSame(existing, MessageStore.merge(existing, same));
    }

    @Test
    public void nullIncomingKeepsExisting() {
        Message existing = msg("id1", 1000L, "OPEN");
        assertSame(existing, MessageStore.merge(existing, null));
        assertNull(MessageStore.merge(null, null));
    }
}
