
package com.disastermesh.meshapp;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class MessageStore {

    private final Map<String, Message> byId = new HashMap<>();

    public synchronized List<Message> getAll() {
        return new ArrayList<>(byId.values());
    }

    public synchronized Message getById(String id) {
        return byId.get(id);
    }

    public Message merge(Message incoming, Message existing) {

        validateMessage(incoming);

        if (existing == null) {
            return incoming;
        }

        validateMessage(existing);

        if (!incoming.getId().equals(existing.getId())) {
            throw new IllegalArgumentException(
                    "Cannot merge messages with different IDs"
            );
        }

        if (incoming.getTimestamp() != existing.getTimestamp()) {
            return incoming.getTimestamp() > existing.getTimestamp()
                    ? incoming
                    : existing;
        }

        return compareMessages(incoming, existing) >= 0
                ? incoming
                : existing;
    }

    private void validateMessage(Message message) {

        Objects.requireNonNull(message, "Message cannot be null");

        String id = message.getId();

        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Message ID cannot be null or empty"
            );
        }
    }

    private int compareMessages(Message a, Message b) {

        int result = compareStatus(a.getStatus(), b.getStatus());
        if (result != 0) return result;

        result = compareStrings(a.getDescription(), b.getDescription());
        if (result != 0) return result;

        result = Integer.compare(a.getUrgency(), b.getUrgency());
        if (result != 0) return result;

        result = compareStrings(a.getType(), b.getType());
        if (result != 0) return result;

        result = Double.compare(a.getLatitude(), b.getLatitude());
        if (result != 0) return result;

        result = Double.compare(a.getLongitude(), b.getLongitude());
        if (result != 0) return result;

        return compareStrings(
                a.getOriginDeviceId(),
                b.getOriginDeviceId()
        );
    }

    private int compareStatus(String a, String b) {

        int priorityA = "RESOLVED".equals(a) ? 1 : 0;
        int priorityB = "RESOLVED".equals(b) ? 1 : 0;

        int result = Integer.compare(priorityA, priorityB);

        if (result != 0) {
            return result;
        }

        return compareStrings(a, b);
    }

    private int compareStrings(String a, String b) {

        if (a == null && b == null) {
            return 0;
        }

        if (a == null) {
            return -1;
        }

        if (b == null) {
            return 1;
        }

        return a.compareTo(b);
    }

    public synchronized void mergeIncomingList(
            List<Message> incomingMessages
    ) {

        Objects.requireNonNull(
                incomingMessages,
                "Incoming message list cannot be null"
        );

        // Validate the entire list before changing the store.
        for (Message incoming : incomingMessages) {
            validateMessage(incoming);
        }

        for (Message incoming : incomingMessages) {

            Message existing = byId.get(incoming.getId());

            Message winner = merge(incoming, existing);

            byId.put(incoming.getId(), winner);
        }
    }

    synchronized void clearForTests() {
        byId.clear();
    }
}
