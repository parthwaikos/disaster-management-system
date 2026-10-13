package com.disastermesh.meshapp;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class MessageStoreTest {

    // Helper method to create a test message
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

    // Helper method for the common id "id1"
    private Message msg(long timestamp, String status) {
        return msg("id1", timestamp, status);
    }

    // Helper method with OPEN status
    private Message msg(long timestamp) {
        return msg("id1", timestamp, "OPEN");
    }


    // TEST 1
    // Merging the same message twice should not create duplicates
    @Test
    public void mergingSameMessageTwiceDoesNotDuplicate() {

        MessageStore store = new MessageStore();

        Message m = msg(1000L);

        store.mergeIncomingList(Collections.singletonList(m));
        store.mergeIncomingList(Collections.singletonList(m));

        assertEquals(1, store.getAll().size());
    }


    // TEST 2
    // The message with the newer timestamp should win
    @Test
    public void newerTimestampWins() {

        MessageStore store = new MessageStore();

        store.mergeIncomingList(
                Collections.singletonList(msg(1000L, "OPEN"))
        );

        store.mergeIncomingList(
                Collections.singletonList(msg(2000L, "RESOLVED"))
        );

        assertEquals(
                "RESOLVED",
                store.getById("id1").getStatus()
        );
    }


    // TEST 3
    // Merge order should not change the final result
    @Test
    public void mergeOrderDoesNotChangeResult() {

        Message older = new Message(
                "id1",
                "NEED",
                5,
                "old",
                18.5,
                73.8,
                1000L,
                "dev1",
                "OPEN"
        );

        Message newer = new Message(
                "id1",
                "NEED",
                5,
                "new",
                18.5,
                73.8,
                2000L,
                "dev1",
                "OPEN"
        );

        // Merge older -> newer
        MessageStore storeAB = new MessageStore();

        storeAB.mergeIncomingList(
                Arrays.asList(older, newer)
        );

        // Merge newer -> older
        MessageStore storeBA = new MessageStore();

        storeBA.mergeIncomingList(
                Arrays.asList(newer, older)
        );

        assertEquals(
                storeAB.getById("id1"),
                storeBA.getById("id1")
        );
    }


    // TEST 4
    // An older OPEN message must not overwrite a newer RESOLVED message
    @Test
    public void olderOpenDoesNotOverrideNewerResolved() {

        MessageStore store = new MessageStore();

        store.mergeIncomingList(
                Collections.singletonList(msg(2000L, "RESOLVED"))
        );

        store.mergeIncomingList(
                Collections.singletonList(msg(1000L, "OPEN"))
        );

        assertEquals(
                "RESOLVED",
                store.getById("id1").getStatus()
        );
    }
}