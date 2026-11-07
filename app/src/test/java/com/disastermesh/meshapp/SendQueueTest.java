package com.disastermesh.meshapp;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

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

    private void expectException(
            Class<? extends Exception> expected,
            Runnable action
    ) {
        try {
            action.run();
            org.junit.Assert.fail(
                    "Expected exception: " + expected.getSimpleName()
            );
        } catch (Exception e) {
            org.junit.Assert.assertTrue(
                    "Unexpected exception: " + e,
                    expected.isInstance(e)
            );
        }
    }

    // 1. Higher urgency messages should come first.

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

    // 2. Newer timestamps should come first when urgency is equal.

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

    // 3. An empty input list should return an empty result.

    @Test
    public void emptyListReturnsEmptyList() {
        assertEquals(
                Collections.emptyList(),
                SendQueue.ordered(Collections.emptyList())
        );
    }

    // 4. The original input list should not be modified.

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

    // 5. Message IDs should provide deterministic ordering
    // when urgency and timestamp are equal.

    @Test
    public void messageIdBreaksPriorityTies() {
        List<Message> messages = Arrays.asList(
                message("messageC", 3, 1000),
                message("messageA", 3, 1000),
                message("messageB", 3, 1000)
        );

        List<Message> ordered = SendQueue.ordered(messages);

        assertEquals("messageA", ordered.get(0).getId());
        assertEquals("messageB", ordered.get(1).getId());
        assertEquals("messageC", ordered.get(2).getId());
    }

    // 6. A null input list should be rejected.

    @Test
    public void nullListIsRejected() {
        expectException(
                NullPointerException.class,
                () -> SendQueue.ordered(null)
        );
    }

    // 7. A null message inside the list should be rejected.

    @Test
    public void nullMessageInsideListIsRejected() {
        List<Message> messages = Arrays.asList(
                message("M101", 3, 1000),
                null
        );

        expectException(
                NullPointerException.class,
                () -> SendQueue.ordered(messages)
        );
    }

    // 8. A message with a null ID should be rejected.

    @Test
    public void nullMessageIdIsRejected() {
        List<Message> messages = Collections.singletonList(
                message(null, 3, 1000)
        );

        expectException(
                IllegalArgumentException.class,
                () -> SendQueue.ordered(messages)
        );
    }

    // 9. A message with a blank ID should be rejected.

    @Test
    public void blankMessageIdIsRejected() {
        List<Message> messages = Collections.singletonList(
                message("   ", 3, 1000)
        );

        expectException(
                IllegalArgumentException.class,
                () -> SendQueue.ordered(messages)
        );
    }

    // 10. The returned list should contain all input messages.

    @Test
    public void orderedListPreservesAllMessages() {
        List<Message> messages = Arrays.asList(
                message("M101", 2, 1000),
                message("M102", 5, 2000),
                message("M103", 3, 1500)
        );

        List<Message> ordered = SendQueue.ordered(messages);

        assertEquals(3, ordered.size());
        assertEquals(3, messages.size());
    }
}