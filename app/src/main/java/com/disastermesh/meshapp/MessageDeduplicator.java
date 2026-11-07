
package com.disastermesh.meshapp;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class MessageDeduplicator {

    private final Map<String, Set<String>> sentIdsByDevice =
            new HashMap<>();

    private final Map<String, Set<String>> pendingIdsByDevice =
            new HashMap<>();

    /**
     * Checks whether a message was successfully sent
     * to a particular device.
     */
    public synchronized boolean hasBeenSent(
            String deviceId,
            String messageId
    ) {

        validateIdentifiers(deviceId, messageId);

        Set<String> sentIds = sentIdsByDevice.get(deviceId);

        return sentIds != null && sentIds.contains(messageId);
    }

    /**
     * Atomically reserves a message for transmission.
     *
     * Returns false if the message is already sent
     * or another thread is already sending it.
     */
    public synchronized boolean tryBeginSend(
            String deviceId,
            String messageId
    ) {

        validateIdentifiers(deviceId, messageId);

        Set<String> sentIds = sentIdsByDevice.get(deviceId);

        if (sentIds != null && sentIds.contains(messageId)) {
            return false;
        }

        Set<String> pendingIds =
                pendingIdsByDevice.computeIfAbsent(
                        deviceId,
                        k -> new HashSet<>()
                );

        return pendingIds.add(messageId);
    }

    /**
     * Marks a message as successfully transmitted.
     */
    public synchronized void markSent(
            String deviceId,
            String messageId
    ) {

        validateIdentifiers(deviceId, messageId);

        Set<String> pendingIds = pendingIdsByDevice.get(deviceId);

        if (pendingIds != null) {
            pendingIds.remove(messageId);

            if (pendingIds.isEmpty()) {
                pendingIdsByDevice.remove(deviceId);
            }
        }

        sentIdsByDevice
                .computeIfAbsent(deviceId, k -> new HashSet<>())
                .add(messageId);
    }

    /**
     * Releases a pending message after transmission failure,
     * allowing it to be retried.
     */
    public synchronized void markFailed(
            String deviceId,
            String messageId
    ) {

        validateIdentifiers(deviceId, messageId);

        Set<String> pendingIds = pendingIdsByDevice.get(deviceId);

        if (pendingIds != null) {
            pendingIds.remove(messageId);

            if (pendingIds.isEmpty()) {
                pendingIdsByDevice.remove(deviceId);
            }
        }
    }

    /**
     * Clears sent and pending records for one device.
     */
    public synchronized void clearDevice(String deviceId) {

        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Device ID cannot be null or blank"
            );
        }

        sentIdsByDevice.remove(deviceId);
        pendingIdsByDevice.remove(deviceId);
    }

    /**
     * Clears all deduplication records.
     */
    public synchronized void clearAll() {
        sentIdsByDevice.clear();
        pendingIdsByDevice.clear();
    }

    private void validateIdentifiers(
            String deviceId,
            String messageId
    ) {

        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Device ID cannot be null or blank"
            );
        }

        if (messageId == null || messageId.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Message ID cannot be null or blank"
            );
        }
    }
}
