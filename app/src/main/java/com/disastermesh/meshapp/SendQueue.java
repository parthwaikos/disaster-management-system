package com.disastermesh.meshapp;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Outgoing send order: urgency descending, timestamp descending, id ascending.
 *
 * <p>The id tie-break makes the order deterministic for two reports with the
 * same urgency and timestamp. The input list is never mutated.
 */
public final class SendQueue {

    private static final Comparator<Message> SEND_ORDER = Comparator
            .comparingInt((Message message) -> message.getUrgency())
            .reversed()
            .thenComparing(
                    Comparator.comparingLong((Message message) -> message.getTimestamp())
                            .reversed()
            )
            .thenComparing((Message message) ->
                    message.getId() == null ? "" : message.getId());

    private SendQueue() {
    }

    public static List<Message> ordered(List<Message> messages) {
        List<Message> result = new ArrayList<>();
        if (messages == null) {
            return result;
        }
        for (Message message : messages) {
            if (message != null) {
                result.add(message);
            }
        }
        result.sort(SEND_ORDER);
        return result;
    }
}
