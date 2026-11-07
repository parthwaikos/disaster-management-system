
package com.disastermesh.meshapp;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.PriorityQueue;

public class SendQueue {

    private static final Comparator<Message> MESSAGE_COMPARATOR =
            Comparator.comparingInt(Message::getUrgency)
                    .reversed()
                    .thenComparing(
                            Comparator.comparingLong(Message::getTimestamp)
                                    .reversed()
                    )
                    .thenComparing(Message::getId);

    public static List<Message> ordered(List<Message> messages) {

        Objects.requireNonNull(
                messages,
                "Message list cannot be null"
        );

        for (Message message : messages) {

            Objects.requireNonNull(
                    message,
                    "Message list cannot contain null entries"
            );

            if (message.getId() == null
                    || message.getId().trim().isEmpty()) {

                throw new IllegalArgumentException(
                        "Message ID cannot be null or blank"
                );
            }
        }

        PriorityQueue<Message> queue =
                new PriorityQueue<>(MESSAGE_COMPARATOR);

        queue.addAll(messages);

        List<Message> result = new ArrayList<>(queue.size());

        while (!queue.isEmpty()) {
            result.add(queue.poll());
        }

        return result;
    }
}
