package com.disastermesh.meshapp;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MessageDeduplicatorTest {

    @Test
    public void pendingSendCannotBeReservedTwice() {
        MessageDeduplicator dedup = new MessageDeduplicator();

        assertTrue(dedup.tryBeginSend("peerB", "msg1"));
        assertFalse(dedup.tryBeginSend("peerB", "msg1"));
    }

    @Test
    public void sentReportIsSuppressed() {
        MessageDeduplicator dedup = new MessageDeduplicator();

        dedup.tryBeginSend("peerB", "msg1");
        dedup.markSent("peerB", "msg1");

        assertTrue(dedup.hasBeenSent("peerB", "msg1"));
        assertFalse(dedup.tryBeginSend("peerB", "msg1"));
    }

    @Test
    public void failedSendCanBeRetried() {
        MessageDeduplicator dedup = new MessageDeduplicator();

        dedup.tryBeginSend("peerB", "msg1");
        dedup.markFailed("peerB", "msg1");

        assertFalse(dedup.hasBeenSent("peerB", "msg1"));
        assertTrue(dedup.tryBeginSend("peerB", "msg1"));
    }

    @Test
    public void sendingToOnePeerDoesNotBlockAnotherPeer() {
        MessageDeduplicator dedup = new MessageDeduplicator();

        assertTrue(dedup.tryBeginSend("peerB", "msg1"));
        assertTrue(dedup.tryBeginSend("peerC", "msg1"));
    }

    @Test
    public void disconnectClearsBothPendingAndSentState() {
        MessageDeduplicator dedup = new MessageDeduplicator();

        dedup.tryBeginSend("peerB", "msg1");
        dedup.markSent("peerB", "msg1");
        dedup.tryBeginSend("peerB", "msg2");

        dedup.clearDevice("peerB");

        assertFalse(dedup.hasBeenSent("peerB", "msg1"));
        assertFalse(dedup.isPending("peerB", "msg2"));
        assertTrue(dedup.tryBeginSend("peerB", "msg1"));
    }
}
