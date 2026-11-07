
package com.disastermesh.meshapp;

import java.util.HashSet;
import java.util.Objects;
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
            Set<String> theirMessageIds
    ) {

        validateIds(myMessageIds);
        validateIds(theirMessageIds);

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
            Set<String> theirMessageIds
    ) {

        validateIds(myMessageIds);
        validateIds(theirMessageIds);

        Set<String> result = new HashSet<>(myMessageIds);
        result.removeAll(theirMessageIds);

        return result;
    }

    private static void validateIds(Set<String> messageIds) {

        Objects.requireNonNull(
                messageIds,
                "Message ID set cannot be null"
        );

        for (String id : messageIds) {

            if (id == null || id.trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "Message IDs cannot be null or blank"
                );
            }
        }
    }
}
