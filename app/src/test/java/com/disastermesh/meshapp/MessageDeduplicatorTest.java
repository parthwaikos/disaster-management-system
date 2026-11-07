package com.disastermesh.meshapp;

import org.junit.Test;

import static org.junit.Assert.*;

public class MessageDeduplicatorTest {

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

    // 1. A message should not be marked as sent initially.

    @Test
    public void messageIsNotSentInitially() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        assertFalse(deduplicator.hasBeenSent("deviceA", "M101"));
    }

    // 2. A successfully sent message should be tracked.

    @Test
    public void successfullySentMessageIsTracked() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        deduplicator.markSent("deviceA", "M101");

        assertTrue(deduplicator.hasBeenSent("deviceA", "M101"));
    }

    // 3. The same message should be tracked only once.

    @Test
    public void sameMessageIsTrackedOnlyOnce() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        deduplicator.markSent("deviceA", "M101");
        deduplicator.markSent("deviceA", "M101");

        assertTrue(deduplicator.hasBeenSent("deviceA", "M101"));
    }

    // 4. Different devices should have separate tracking.

    @Test
    public void devicesHaveSeparateTracking() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        deduplicator.markSent("deviceA", "M101");

        assertTrue(deduplicator.hasBeenSent("deviceA", "M101"));
        assertFalse(deduplicator.hasBeenSent("deviceB", "M101"));
    }

    // 5. Different messages should be tracked separately.

    @Test
    public void differentMessagesAreTrackedSeparately() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        deduplicator.markSent("deviceA", "M101");
        deduplicator.markSent("deviceA", "M102");

        assertTrue(deduplicator.hasBeenSent("deviceA", "M101"));
        assertTrue(deduplicator.hasBeenSent("deviceA", "M102"));
        assertFalse(deduplicator.hasBeenSent("deviceA", "M103"));
    }

    // 6. Clearing a device should allow its messages to be sent again.

    @Test
    public void clearingDeviceAllowsMessagesToBeSentAgain() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        deduplicator.markSent("deviceA", "M101");
        deduplicator.clearDevice("deviceA");

        assertFalse(deduplicator.hasBeenSent("deviceA", "M101"));
    }

    // 7. Clearing one device should not affect other devices.

    @Test
    public void clearingOneDeviceDoesNotAffectOtherDevices() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        deduplicator.markSent("deviceA", "M101");
        deduplicator.markSent("deviceB", "M101");

        deduplicator.clearDevice("deviceA");

        assertFalse(deduplicator.hasBeenSent("deviceA", "M101"));
        assertTrue(deduplicator.hasBeenSent("deviceB", "M101"));
    }

    // 8. clearAll should remove all tracking information.

    @Test
    public void clearAllRemovesAllTracking() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        deduplicator.markSent("deviceA", "M101");
        deduplicator.markSent("deviceB", "M102");

        deduplicator.clearAll();

        assertFalse(deduplicator.hasBeenSent("deviceA", "M101"));
        assertFalse(deduplicator.hasBeenSent("deviceB", "M102"));
    }

    // 9. A new message should be successfully reserved for sending.

    @Test
    public void tryBeginSendAllowsFirstAttempt() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        assertTrue(deduplicator.tryBeginSend("deviceA", "M101"));
    }

    // 10. A pending message should not be reserved twice.

    @Test
    public void pendingMessageCannotBeReservedAgain() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        assertTrue(deduplicator.tryBeginSend("deviceA", "M101"));
        assertFalse(deduplicator.tryBeginSend("deviceA", "M101"));
    }

    // 11. A previously sent message should not be reserved again.

    @Test
    public void alreadySentMessageCannotBeReservedAgain() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        deduplicator.markSent("deviceA", "M101");

        assertFalse(deduplicator.tryBeginSend("deviceA", "M101"));
    }

    // 12. markSent should complete a pending send reservation.

    @Test
    public void markSentCompletesPendingReservation() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        assertTrue(deduplicator.tryBeginSend("deviceA", "M101"));

        deduplicator.markSent("deviceA", "M101");

        assertTrue(deduplicator.hasBeenSent("deviceA", "M101"));
        assertFalse(deduplicator.tryBeginSend("deviceA", "M101"));
    }

    // 13. A failed send should release the reservation for retry.

    @Test
    public void failedSendCanBeRetried() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        assertTrue(deduplicator.tryBeginSend("deviceA", "M101"));

        deduplicator.markFailed("deviceA", "M101");

        assertTrue(deduplicator.tryBeginSend("deviceA", "M101"));
    }

    // 14. A failed message should not be marked as successfully sent.

    @Test
    public void failedSendIsNotMarkedAsSent() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        deduplicator.tryBeginSend("deviceA", "M101");
        deduplicator.markFailed("deviceA", "M101");

        assertFalse(deduplicator.hasBeenSent("deviceA", "M101"));
    }

    // 15. Clearing a device should also remove its pending reservations.

    @Test
    public void clearingDeviceRemovesPendingReservations() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        deduplicator.tryBeginSend("deviceA", "M101");
        deduplicator.clearDevice("deviceA");

        assertTrue(deduplicator.tryBeginSend("deviceA", "M101"));
    }

    // 16. Different devices can reserve the same message independently.

    @Test
    public void differentDevicesCanReserveSameMessage() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        assertTrue(deduplicator.tryBeginSend("deviceA", "M101"));
        assertTrue(deduplicator.tryBeginSend("deviceB", "M101"));
    }

    // 17. A null device ID should be rejected.

    @Test
    public void nullDeviceIdIsRejected() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        expectException(
                IllegalArgumentException.class,
                () -> deduplicator.tryBeginSend(null, "M101")
        );
    }

    // 18. A blank device ID should be rejected.

    @Test
    public void blankDeviceIdIsRejected() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        expectException(
                IllegalArgumentException.class,
                () -> deduplicator.tryBeginSend("   ", "M101")
        );
    }

    // 19. A null message ID should be rejected.

    @Test
    public void nullMessageIdIsRejected() {
        MessageDeduplicator deduplicator = new MessageDeduplicator();

        expectException(
                IllegalArgumentException.class,
                () -> deduplicator.tryBeginSend("deviceA", null)
        );
    }
}