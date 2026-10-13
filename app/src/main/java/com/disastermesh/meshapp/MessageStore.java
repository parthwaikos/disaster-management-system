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
        if (existing == null) return incoming;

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
        // Equal timestamps: prefer RESOLVED, then lexicographic description for stability
        if (a.getStatus().equals("RESOLVED") && !b.getStatus().equals("RESOLVED")) return a;
        if (b.getStatus().equals("RESOLVED") && !a.getStatus().equals("RESOLVED")) return b;
        return a.getDescription().compareTo(b.getDescription()) >= 0 ? a : b;
    }

    private Message protectResolved(Message winner, Message incoming, Message existing) {
        Message older = incoming.getTimestamp() <= existing.getTimestamp() ? incoming : existing;
        Message newer = incoming.getTimestamp() > existing.getTimestamp() ? incoming : existing;

        if (newer.getStatus().equals("OPEN") && older.getStatus().equals("RESOLVED")
                && newer.getTimestamp() < older.getTimestamp()) {
            return older;
        }
        // Stronger rule from the brief: never let RESOLVED be overwritten by an OLDER OPEN
        if (existing.getStatus().equals("RESOLVED") && incoming.getStatus().equals("OPEN")
                && incoming.getTimestamp() < existing.getTimestamp()) {
            return existing;
        }
        return winner;
    }

    public void mergeIncomingList(List<Message> incomingMessages) {
        for (Message incoming : incomingMessages) {
            Message existing = byId.get(incoming.getId());
            byId.put(incoming.getId(), merge(incoming, existing));
        }
    }

    public void clearForTests() {
        byId.clear();
    }
}