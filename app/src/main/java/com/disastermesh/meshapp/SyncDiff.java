package com.disastermesh.meshapp;

import java.util.HashSet;
import java.util.Set;

/**
 * ID set differences used by the IDS/NEED handshake.
 *
 * <ul>
 *   <li>{@link #computeMissing} = peer IDs minus local IDs (what this phone needs).</li>
 *   <li>{@link #computeOutgoing} = local IDs minus peer IDs (what the peer lacks).</li>
 * </ul>
 *
 * <p>Null sets and blank ids are treated as absent instead of throwing, because
 * a truncated or hostile IDS payload must not crash the receive path.
 */
public final class SyncDiff {

    private SyncDiff() {
    }

    public static Set<String> computeMissing(
            Set<String> myMessageIds,
            Set<String> theirMessageIds) {

        Set<String> result = sanitize(theirMessageIds);
        result.removeAll(sanitize(myMessageIds));
        return result;
    }

    public static Set<String> computeOutgoing(
            Set<String> myMessageIds,
            Set<String> theirMessageIds) {

        Set<String> result = sanitize(myMessageIds);
        result.removeAll(sanitize(theirMessageIds));
        return result;
    }

    private static Set<String> sanitize(Set<String> ids) {
        Set<String> result = new HashSet<>();
        if (ids == null) {
            return result;
        }
        for (String id : ids) {
            if (id != null && !id.trim().isEmpty()) {
                result.add(id.trim());
            }
        }
        return result;
    }
}
