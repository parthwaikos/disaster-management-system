package com.disastermesh.meshapp;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

public class MessageStoreTest {

    private Message msg(String id, long timestamp, String status) {
        return new Message(
                id,
                "GENERAL",
                3,
                "Test message",
                18.5204,
                73.8567,
                timestamp,
                "device1",
                status
        );
    }

    private Message msg(long timestamp, String status) {
        return msg("test-id", timestamp, status);
    }

    private Message msg(long timestamp) {
        return msg(timestamp, "OPEN");
    }

    private Message customMsg(int urgency, String description, String status) {
        return new Message(
                "test-id",
                "GENERAL",
                urgency,
                description,
                18.5204,
                73.8567,
                1000L,
                "device1",
                status
        );
    }

    private Message fullMsg(
            String type,
            int urgency,
            String description,
            double latitude,
            double longitude,
            String origin,
            String status
    ) {
        return new Message(
                "test-id",
                type,
                urgency,
                description,
                latitude,
                longitude,
                1000L,
                origin,
                status
        );
    }

    private void mergeBothWays(Message a, Message b) {
        MessageStore store = new MessageStore();

        Message result1 = store.merge(a, b);
        Message result2 = store.merge(b, a);

        assertEquals(result1, result2);
    }

    private void expectException(
            Class<? extends Exception> expected,
            Runnable action
    ) {
        try {
            action.run();
            fail("Expected exception: " + expected.getSimpleName());
        } catch (Exception e) {
            assertTrue(
                    "Unexpected exception: " + e,
                    expected.isInstance(e)
            );
        }
    }

    // 1. Merging the same message twice should not create duplicates.

    @Test
    public void mergingSameMessageTwiceDoesNotDuplicate() {
        MessageStore store = new MessageStore();

        Message message = msg("msg1", 1000L, "OPEN");

        store.mergeIncomingList(Collections.singletonList(message));
        store.mergeIncomingList(Collections.singletonList(message));

        assertEquals(1, store.getAll().size());
        assertEquals(message, store.getById("msg1"));
    }

    // 2. A message with a newer timestamp should win.

    @Test
    public void newerTimestampWins() {
        MessageStore store = new MessageStore();

        Message older = msg(1000L, "OPEN");
        Message newer = msg(2000L, "OPEN");

        Message result = store.merge(newer, older);

        assertEquals(newer, result);
    }

    // 3. Merge order should not affect the result.

    @Test
    public void mergeOrderDoesNotChangeResult() {
        MessageStore store = new MessageStore();

        Message a = msg(1000L, "OPEN");
        Message b = msg(2000L, "OPEN");

        Message result1 = store.merge(a, b);
        Message result2 = store.merge(b, a);

        assertEquals(result1, result2);
    }

    // 4. An older OPEN message should not override a newer RESOLVED message.

    @Test
    public void olderOpenDoesNotOverrideNewerResolved() {
        MessageStore store = new MessageStore();

        Message resolved = msg(2000L, "RESOLVED");
        Message open = msg(1000L, "OPEN");

        Message result = store.merge(open, resolved);

        assertEquals(resolved, result);
    }

    // 5. RESOLVED should win when timestamps are equal.

    @Test
    public void resolvedWinsWhenTimestampsAreEqual() {
        MessageStore store = new MessageStore();

        Message open = msg(1000L, "OPEN");
        Message resolved = msg(1000L, "RESOLVED");

        Message result = store.merge(open, resolved);

        assertEquals(resolved, result);
    }

    // 6. Higher urgency should win when other fields are equal.

    @Test
    public void higherUrgencyWinsWhenOtherFieldsAreEqual() {
        MessageStore store = new MessageStore();

        Message low = customMsg(2, "Emergency situation", "OPEN");
        Message high = customMsg(5, "Emergency situation", "OPEN");

        Message result = store.merge(low, high);

        assertEquals(high, result);
    }

    // 7. Merge should be commutative.

    @Test
    public void mergeIsCommutative() {
        Message a = msg(1000L, "OPEN");
        Message b = msg(2000L, "RESOLVED");

        mergeBothWays(a, b);
    }

    // 8. Merge should be associative.

    @Test
    public void mergeIsAssociative() {
        MessageStore store = new MessageStore();

        Message a = msg(1000L, "OPEN");
        Message b = msg(2000L, "OPEN");
        Message c = msg(3000L, "RESOLVED");

        Message result1 = store.merge(store.merge(a, b), c);
        Message result2 = store.merge(a, store.merge(b, c));

        assertEquals(result1, result2);
    }

    // 9. Merging a message with itself should return the same result.

    @Test
    public void mergeIsIdempotent() {
        MessageStore store = new MessageStore();

        Message message = msg(1000L, "OPEN");

        Message result = store.merge(message, message);

        assertEquals(message, result);
    }

    // 10. Description should act as a deterministic tie-breaker.

    @Test
    public void descriptionTieBreakerIsDeterministic() {
        Message a = fullMsg(
                "GENERAL", 3, "Alpha", 18.5, 73.8, "device1", "OPEN"
        );

        Message b = fullMsg(
                "GENERAL", 3, "Beta", 18.5, 73.8, "device1", "OPEN"
        );

        mergeBothWays(a, b);
    }

    // 11. Type should act as a deterministic tie-breaker.

    @Test
    public void typeTieBreakerIsDeterministic() {
        Message a = fullMsg(
                "FIRE", 3, "Same description", 18.5, 73.8,
                "device1", "OPEN"
        );

        Message b = fullMsg(
                "MEDICAL", 3, "Same description", 18.5, 73.8,
                "device1", "OPEN"
        );

        mergeBothWays(a, b);
    }

    // 12. Latitude should act as a deterministic tie-breaker.

    @Test
    public void latitudeTieBreakerIsDeterministic() {
        Message a = fullMsg(
                "GENERAL", 3, "Same", 18.5, 73.8,
                "device1", "OPEN"
        );

        Message b = fullMsg(
                "GENERAL", 3, "Same", 19.5, 73.8,
                "device1", "OPEN"
        );

        mergeBothWays(a, b);
    }

    // 13. Longitude should act as a deterministic tie-breaker.

    @Test
    public void longitudeTieBreakerIsDeterministic() {
        Message a = fullMsg(
                "GENERAL", 3, "Same", 18.5, 73.8,
                "device1", "OPEN"
        );

        Message b = fullMsg(
                "GENERAL", 3, "Same", 18.5, 74.8,
                "device1", "OPEN"
        );

        mergeBothWays(a, b);
    }

    // 14. Origin device ID should act as a deterministic tie-breaker.

    @Test
    public void originDeviceTieBreakerIsDeterministic() {
        Message a = fullMsg(
                "GENERAL", 3, "Same", 18.5, 73.8,
                "device1", "OPEN"
        );

        Message b = fullMsg(
                "GENERAL", 3, "Same", 18.5, 73.8,
                "device2", "OPEN"
        );

        mergeBothWays(a, b);
    }

    // 15. Null descriptions should be handled safely.

    @Test
    public void nullDescriptionIsHandledSafely() {
        Message a = fullMsg(
                "GENERAL", 3, null, 18.5, 73.8,
                "device1", "OPEN"
        );

        Message b = fullMsg(
                "GENERAL", 3, "Description", 18.5, 73.8,
                "device1", "OPEN"
        );

        mergeBothWays(a, b);
    }

    // 16. Null types should be handled safely.

    @Test
    public void nullTypeIsHandledSafely() {
        Message a = fullMsg(
                null, 3, "Same", 18.5, 73.8,
                "device1", "OPEN"
        );

        Message b = fullMsg(
                "GENERAL", 3, "Same", 18.5, 73.8,
                "device1", "OPEN"
        );

        mergeBothWays(a, b);
    }

    // 17. Null origin device IDs should be handled safely.

    @Test
    public void nullOriginDeviceIdIsHandledSafely() {
        Message a = fullMsg(
                "GENERAL", 3, "Same", 18.5, 73.8,
                null, "OPEN"
        );

        Message b = fullMsg(
                "GENERAL", 3, "Same", 18.5, 73.8,
                "device1", "OPEN"
        );

        mergeBothWays(a, b);
    }

    // 18. Null statuses should be handled safely.

    @Test
    public void nullStatusIsHandledSafely() {
        Message a = fullMsg(
                "GENERAL", 3, "Same", 18.5, 73.8,
                "device1", null
        );

        Message b = fullMsg(
                "GENERAL", 3, "Same", 18.5, 73.8,
                "device1", "OPEN"
        );

        mergeBothWays(a, b);
    }

    // 19. A null incoming message should be rejected.

    @Test
    public void nullIncomingMessageIsRejected() {
        MessageStore store = new MessageStore();

        expectException(
                NullPointerException.class,
                () -> store.merge(null, null)
        );
    }

    // 20. A null message ID should be rejected.

    @Test
    public void nullMessageIdIsRejected() {
        MessageStore store = new MessageStore();

        Message invalid = msg(null, 1000L, "OPEN");

        expectException(
                IllegalArgumentException.class,
                () -> store.mergeIncomingList(
                        Collections.singletonList(invalid)
                )
        );
    }

    // 21. A blank message ID should be rejected.

    @Test
    public void blankMessageIdIsRejected() {
        MessageStore store = new MessageStore();

        Message invalid = msg("   ", 1000L, "OPEN");

        expectException(
                IllegalArgumentException.class,
                () -> store.mergeIncomingList(
                        Collections.singletonList(invalid)
                )
        );
    }

    // 22. Messages with different IDs should not be merged.

    @Test
    public void differentMessageIdsCannotBeMerged() {
        MessageStore store = new MessageStore();

        Message a = msg("id1", 1000L, "OPEN");
        Message b = msg("id2", 2000L, "OPEN");

        expectException(
                IllegalArgumentException.class,
                () -> store.merge(a, b)
        );
    }

    // 23. A null incoming list should be rejected.

    @Test
    public void nullIncomingListIsRejected() {
        MessageStore store = new MessageStore();

        expectException(
                NullPointerException.class,
                () -> store.mergeIncomingList(null)
        );
    }

    // 24. A null message inside the incoming list should be rejected.

    @Test
    public void nullMessageInsideListIsRejected() {
        MessageStore store = new MessageStore();

        List<Message> messages = Arrays.asList(
                msg("id1", 1000L, "OPEN"),
                null
        );

        expectException(
                NullPointerException.class,
                () -> store.mergeIncomingList(messages)
        );
    }

    // 25. Invalid input should not partially update the store.

    @Test
    public void invalidListDoesNotPartiallyUpdateStore() {
        MessageStore store = new MessageStore();

        Message existing = msg("existing", 1000L, "OPEN");
        store.mergeIncomingList(Collections.singletonList(existing));

        Message newMessage = msg("new-id", 2000L, "OPEN");

        List<Message> invalidList = Arrays.asList(
                newMessage,
                null
        );

        expectException(
                NullPointerException.class,
                () -> store.mergeIncomingList(invalidList)
        );

        assertEquals(1, store.getAll().size());
        assertNull(store.getById("new-id"));
        assertEquals(existing, store.getById("existing"));
    }

    // 26. getAll should return an independent list.

    @Test
    public void getAllReturnsIndependentList() {
        MessageStore store = new MessageStore();

        Message message = msg("id1", 1000L, "OPEN");
        store.mergeIncomingList(Collections.singletonList(message));

        List<Message> retrieved = store.getAll();
        retrieved.clear();

        assertEquals(1, store.getAll().size());
        assertEquals(message, store.getById("id1"));
    }

    // 27. getById should return null for a missing message.

    @Test
    public void getByIdReturnsNullForMissingMessage() {
        MessageStore store = new MessageStore();

        assertNull(store.getById("missing-id"));
    }
}