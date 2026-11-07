
package com.disastermesh.meshapp;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

public class SendQueue {

    public static List<Message> ordered(List<Message> messages) {
        PriorityQueue<Message> queue = new PriorityQueue<>(
                Comparator.comparingInt(Message::getUrgency)
                        .reversed()
                        .thenComparing(
                                Comparator.comparingLong(Message::getTimestamp)
                                        .reversed()
                        )
        );

        queue.addAll(messages);

        List<Message> result = new ArrayList<>();

        while (!queue.isEmpty()) {
            result.add(queue.poll());
        }

        return result;
    }
}
