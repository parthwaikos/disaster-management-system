package com.disastermesh.meshapp;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SendQueueTest {

    private Message message(String id, int urgency, long timestamp) {
        return new Message(
                id,
                "NEED",
                urgency,
                "Test message",
                18.5,
                73.8,
                timestamp,
                "device1",
                "OPEN"
        );
    }

    @Test
    public void higherUrgencyComesFirst() {
        List<Message> messages = Arrays.asList(
                message("low", 1, 1000),
                message("critical", 5, 1000),
                message("medium", 3, 1000)
        );

        List<Message> ordered = SendQueue.ordered(messages);

        assertEquals("critical", ordered.get(0).getId());
        assertEquals("medium", ordered.get(1).getId());
        assertEquals("low", ordered.get(2).getId());
    }

    @Test
    public void newerTimestampWinsWhenUrgencyIsEqual() {
        List<Message> messages = Arrays.asList(
                message("older", 4, 1000),
                message("newer", 4, 2000)
        );

        List<Message> ordered = SendQueue.ordered(messages);

        assertEquals("newer", ordered.get(0).getId());
        assertEquals("older", ordered.get(1).getId());
    }

    @Test
    public void idAscendingBreaksUrgencyAndTimestampTies() {
        List<Message> messages = Arrays.asList(
                message("charlie", 5, 1000),
                message("alpha", 5, 1000),
                message("bravo", 5, 1000)
        );

        List<Message> ordered = SendQueue.ordered(messages);

        assertEquals("alpha", ordered.get(0).getId());
        assertEquals("bravo", ordered.get(1).getId());
        assertEquals("charlie", ordered.get(2).getId());
    }

    @Test
    public void emptyListReturnsEmptyList() {
        assertEquals(
                Collections.emptyList(),
                SendQueue.ordered(Collections.emptyList())
        );
    }

    @Test
    public void nullListReturnsEmptyList() {
        assertTrue(SendQueue.ordered(null).isEmpty());
    }

    @Test
    public void originalListIsNotModified() {
        List<Message> messages = Arrays.asList(
                message("low", 1, 1000),
                message("high", 5, 2000)
        );

        SendQueue.ordered(messages);

        assertEquals("low", messages.get(0).getId());
        assertEquals("high", messages.get(1).getId());
    }
}
