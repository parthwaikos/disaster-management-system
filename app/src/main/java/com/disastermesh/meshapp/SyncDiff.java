package com.disastermesh.meshapp;

import java.util.HashSet;
import java.util.Set;

public class SyncDiff {

    /**
     * Finds message IDs that the other device has
     * but this device does not have.
     *
     * These are the messages this device should request.
     */
    public static Set<String> computeMissing(
            Set<String> myMessageIds,
            Set<String> theirMessageIds) {

        Set<String> result = new HashSet<>(theirMessageIds);

        result.removeAll(myMessageIds);

        return result;
    }

    /**
     * Finds message IDs that this device has
     * but the other device does not have.
     *
     * These are the messages this device should send.
     */
    public static Set<String> computeOutgoing(
            Set<String> myMessageIds,
            Set<String> theirMessageIds) {

        Set<String> result = new HashSet<>(myMessageIds);

        result.removeAll(theirMessageIds);

        return result;
    }
}