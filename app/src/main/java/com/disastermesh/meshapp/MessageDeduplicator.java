package com.disastermesh.meshapp;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Per-peer send deduplication (Person 2's component, wired into MeshManager's
 * real report path).
 *
 * <p>{@link #tryBeginSend} atomically reserves a report for one peer, which
 * suppresses duplicate or concurrent sends to that peer without blocking sends
 * to any other peer. {@link #markSent} completes the reservation after the
 * Nearby transfer succeeds and {@link #markFailed} releases it so a retry is
 * possible.
 *
 * <p>The state is in memory only and is cleared for a peer when it disconnects.
 */
public class MessageDeduplicator {

    private final Map<String, Set<String>> sentIdsByDevice = new HashMap<>();

    private final Map<String, Set<String>> pendingIdsByDevice = new HashMap<>();

    public synchronized boolean hasBeenSent(String deviceId, String messageId) {
        validateIdentifiers(deviceId, messageId);

        Set<String> sentIds = sentIdsByDevice.get(deviceId);
        return sentIds != null && sentIds.contains(messageId);
    }

    public synchronized boolean isPending(String deviceId, String messageId) {
        validateIdentifiers(deviceId, messageId);

        Set<String> pendingIds = pendingIdsByDevice.get(deviceId);
        return pendingIds != null && pendingIds.contains(messageId);
    }

    /**
     * Reserves a report for one peer.
     *
     * @return false when the report was already sent or another attempt is
     *         already in flight for that peer.
     */
    public synchronized boolean tryBeginSend(String deviceId, String messageId) {
        validateIdentifiers(deviceId, messageId);

        Set<String> sentIds = sentIdsByDevice.get(deviceId);
        if (sentIds != null && sentIds.contains(messageId)) {
            return false;
        }

        Set<String> pendingIds = pendingIdsByDevice.computeIfAbsent(
                deviceId,
                key -> new HashSet<>()
        );

        return pendingIds.add(messageId);
    }

    public synchronized void markSent(String deviceId, String messageId) {
        validateIdentifiers(deviceId, messageId);

        removePending(deviceId, messageId);

        sentIdsByDevice
                .computeIfAbsent(deviceId, key -> new HashSet<>())
                .add(messageId);
    }

    public synchronized void markFailed(String deviceId, String messageId) {
        validateIdentifiers(deviceId, messageId);

        removePending(deviceId, messageId);
    }

    public synchronized void clearDevice(String deviceId) {
        if (deviceId == null || deviceId.trim().isEmpty()) {
            return;
        }

        sentIdsByDevice.remove(deviceId);
        pendingIdsByDevice.remove(deviceId);
    }

    public synchronized void clearAll() {
        sentIdsByDevice.clear();
        pendingIdsByDevice.clear();
    }

    private void removePending(String deviceId, String messageId) {
        Set<String> pendingIds = pendingIdsByDevice.get(deviceId);
        if (pendingIds == null) {
            return;
        }

        pendingIds.remove(messageId);
        if (pendingIds.isEmpty()) {
            pendingIdsByDevice.remove(deviceId);
        }
    }

    private void validateIdentifiers(String deviceId, String messageId) {
        if (deviceId == null || deviceId.trim().isEmpty()) {
            throw new IllegalArgumentException("Device ID cannot be null or blank");
        }
        if (messageId == null || messageId.trim().isEmpty()) {
            throw new IllegalArgumentException("Message ID cannot be null or blank");
        }
    }
}
