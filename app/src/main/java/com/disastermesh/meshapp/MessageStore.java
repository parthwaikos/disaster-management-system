package com.disastermesh.meshapp;

/**
 * Canonical merge policy for two versions of the same report id.
 *
 * <p>This is the Android twin of {@code backend/src/merge.js}: both layers must
 * pick the same winner or phones and the server can disagree about a report.
 * The policy is a total order, so the result does not depend on arrival order
 * (it is commutative, associative and idempotent):
 *
 * <ol>
 *   <li>Greater timestamp wins (milliseconds).</li>
 *   <li>Equal timestamp: RESOLVED beats OPEN.</li>
 *   <li>Equal status: greater description wins.</li>
 *   <li>Equal description: originDeviceId, type, urgency, latitude, longitude.</li>
 * </ol>
 *
 * <p>This replaced Person 2's original "last arrival wins" fallback, which was
 * not commutative and could let two relays end up with different coordinates
 * for one id.
 *
 * <p>The store is deliberately stateless: Room is the only source of truth, the
 * repository asks this class which version wins and persists the result.
 */
public final class MessageStore {

    private static final int STATUS_UNKNOWN = -1;
    private static final int STATUS_OPEN = 0;
    private static final int STATUS_RESOLVED = 1;

    private static final String STATUS_OPEN_NAME = "OPEN";
    private static final String STATUS_RESOLVED_NAME = "RESOLVED";

    private MessageStore() {
    }

    /**
     * Returns the winning version for one report id. {@code existing} is the
     * version currently persisted (or {@code null}); {@code incoming} is the new
     * version (or {@code null}). Never mutates its arguments.
     */
    public static Message merge(Message existing, Message incoming) {
        if (existing == null) {
            return incoming;
        }
        if (incoming == null) {
            return existing;
        }
        return compare(incoming, existing) > 0 ? incoming : existing;
    }

    /**
     * Total order over two versions of a report.
     *
     * @return a positive value when {@code a} wins, a negative value when
     *         {@code b} wins, 0 when every contract field is equal.
     */
    public static int compare(Message a, Message b) {
        int byTimestamp = Long.compare(a.getTimestamp(), b.getTimestamp());
        if (byTimestamp != 0) {
            return byTimestamp;
        }

        int byStatus = Integer.compare(statusRank(a.getStatus()), statusRank(b.getStatus()));
        if (byStatus != 0) {
            return byStatus;
        }

        int byDescription = compareText(a.getDescription(), b.getDescription());
        if (byDescription != 0) {
            return byDescription;
        }

        int byOrigin = compareText(a.getOriginDeviceId(), b.getOriginDeviceId());
        if (byOrigin != 0) {
            return byOrigin;
        }

        int byType = compareText(a.getType(), b.getType());
        if (byType != 0) {
            return byType;
        }

        int byUrgency = Integer.compare(a.getUrgency(), b.getUrgency());
        if (byUrgency != 0) {
            return byUrgency;
        }

        int byLatitude = Double.compare(a.getLatitude(), b.getLatitude());
        if (byLatitude != 0) {
            return byLatitude;
        }

        return Double.compare(a.getLongitude(), b.getLongitude());
    }

    private static int statusRank(String status) {
        if (STATUS_RESOLVED_NAME.equals(status)) {
            return STATUS_RESOLVED;
        }
        if (STATUS_OPEN_NAME.equals(status)) {
            return STATUS_OPEN;
        }
        return STATUS_UNKNOWN;
    }

    private static int compareText(String a, String b) {
        String left = a == null ? "" : a;
        String right = b == null ? "" : b;
        return Integer.compare(left.compareTo(right), 0);
    }
}
