
package com.disastermesh.meshapp;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MessageStore {

    private final Map<String, Message> byId = new HashMap<>();

    public List<Message> getAll() {
        return new ArrayList<>(byId.values());
    }

    public Message getById(String id) {
        return byId.get(id);
    }

    public Message merge(Message incoming, Message existing) {
        if (existing == null) {
            return incoming;
        }

        Message winnerByTime;

        if (incoming.getTimestamp() > existing.getTimestamp()) {
            winnerByTime = incoming;
        } else if (incoming.getTimestamp() < existing.getTimestamp()) {
            winnerByTime = existing;
        } else {
            winnerByTime = pickTie(incoming, existing);
        }

        return protectResolved(winnerByTime, incoming, existing);
    }

    private Message pickTie(Message a, Message b) {
        if ("RESOLVED".equals(a.getStatus())
                && !"RESOLVED".equals(b.getStatus())) {
            return a;
        }

        if ("RESOLVED".equals(b.getStatus())
                && !"RESOLVED".equals(a.getStatus())) {
            return b;
        }

        String descriptionA = a.getDescription() == null
                ? ""
                : a.getDescription();

        String descriptionB = b.getDescription() == null
                ? ""
                : b.getDescription();

        return descriptionA.compareTo(descriptionB) >= 0 ? a : b;
    }

    private Message protectResolved(
            Message winner,
            Message incoming,
            Message existing
    ) {
        if ("RESOLVED".equals(existing.getStatus())
                && "OPEN".equals(incoming.getStatus())
                && incoming.getTimestamp() < existing.getTimestamp()) {
            return existing;
        }

        return winner;
    }

    public void mergeIncomingList(List<Message> incomingMessages) {
        for (Message incoming : incomingMessages) {
            Message existing = byId.get(incoming.getId());

            Message winner = merge(incoming, existing);

            byId.put(incoming.getId(), winner);
        }
    }

    public void clearForTests() {
        byId.clear();
    }
}
