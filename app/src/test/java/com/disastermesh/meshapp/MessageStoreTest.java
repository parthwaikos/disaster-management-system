
package com.disastermesh.meshapp;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class MessageStoreTest {

    private Message msg(String id, long timestamp, String status) {
        return new Message(
                id,
                "NEED",
                5,
                "test",
                18.5,
                73.8,
                timestamp,
                "dev1",
                status
        );
    }

    private Message msg(long timestamp, String status) {
        return msg("id1", timestamp, status);
    }

    private Message msg(long timestamp) {
        return msg("id1", timestamp, "OPEN");
    }

    @Test
    public void mergingSameMessageTwiceDoesNotDuplicate() {
        MessageStore store = new MessageStore();
        Message message = msg(1000L);

        store.mergeIncomingList(Collections.singletonList(message));
        store.mergeIncomingList(Collections.singletonList(message));

        assertEquals(1, store.getAll().size());
    }

    @Test
    public void newerTimestampWins() {
        MessageStore store = new MessageStore();

        store.mergeIncomingList(
                Collections.singletonList(msg(1000L, "OPEN"))
        );

        store.mergeIncomingList(
                Collections.singletonList(msg(2000L, "RESOLVED"))
        );

        assertEquals("RESOLVED", store.getById("id1").getStatus());
        assertEquals(2000L, store.getById("id1").getTimestamp());
    }

    @Test
    public void mergeOrderDoesNotChangeResult() {
        Message older = new Message(
                "id1", "NEED", 5, "old",
                18.5, 73.8, 1000L, "dev1", "OPEN"
        );

        Message newer = new Message(
                "id1", "NEED", 5, "new",
                18.5, 73.8, 2000L, "dev1", "OPEN"
        );

        MessageStore storeAB = new MessageStore();
        storeAB.mergeIncomingList(Arrays.asList(older, newer));

        MessageStore storeBA = new MessageStore();
        storeBA.mergeIncomingList(Arrays.asList(newer, older));

        assertEquals(
                storeAB.getById("id1"),
                storeBA.getById("id1")
        );
    }

    @Test
    public void olderOpenDoesNotOverrideNewerResolved() {
        MessageStore store = new MessageStore();

        store.mergeIncomingList(
                Collections.singletonList(msg(2000L, "RESOLVED"))
        );

        store.mergeIncomingList(
                Collections.singletonList(msg(1000L, "OPEN"))
        );

        assertEquals("RESOLVED", store.getById("id1").getStatus());
        assertEquals(2000L, store.getById("id1").getTimestamp());
    }
}
