package com.disastermesh.meshapp;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class SyncDiffTest {

    private Set<String> set(String... ids) {
        return new HashSet<>(Arrays.asList(ids));
    }

    private void expectException(
            Class<? extends Exception> expected,
            Runnable action
    ) {
        try {
            action.run();
            fail("Expected exception: " + expected.getSimpleName());
        } catch (Exception e) {
            assertTrue(
                    "Unexpected exception: " + e,
                    expected.isInstance(e)
            );
        }
    }

    // 1. Finds IDs present remotely but missing locally.

    @Test
    public void setDifferenceFindsOnlyMissingIds() {
        Set<String> mine = set("a", "b");
        Set<String> theirs = set("b", "c");

        Set<String> missing = SyncDiff.computeMissing(mine, theirs);

        assertEquals(set("c"), missing);
    }

    // 2. Finds IDs present locally but not remotely.

    @Test
    public void computeOutgoingFindsOnlyExtraIds() {
        Set<String> mine = set("a", "b");
        Set<String> theirs = set("b", "c");

        Set<String> outgoing = SyncDiff.computeOutgoing(mine, theirs);

        assertEquals(set("a"), outgoing);
    }

    // 3. Both empty sets should return empty results.

    @Test
    public void bothEmptySetsReturnEmptyResults() {
        Set<String> mine = set();
        Set<String> theirs = set();

        assertTrue(SyncDiff.computeMissing(mine, theirs).isEmpty());
        assertTrue(SyncDiff.computeOutgoing(mine, theirs).isEmpty());
    }

    // 4. Identical sets should return empty results.

    @Test
    public void identicalSetsReturnEmptyResults() {
        Set<String> mine = set("a", "b", "c");
        Set<String> theirs = set("a", "b", "c");

        assertTrue(SyncDiff.computeMissing(mine, theirs).isEmpty());
        assertTrue(SyncDiff.computeOutgoing(mine, theirs).isEmpty());
    }

    // 5. An empty local set means all remote IDs are missing locally.

    @Test
    public void emptyLocalSetReturnsAllTheirIdsAsMissing() {
        Set<String> mine = set();
        Set<String> theirs = set("a", "b", "c");

        assertEquals(
                set("a", "b", "c"),
                SyncDiff.computeMissing(mine, theirs)
        );

        assertTrue(SyncDiff.computeOutgoing(mine, theirs).isEmpty());
    }

    // 6. An empty remote set means all local IDs are outgoing.

    @Test
    public void emptyRemoteSetReturnsAllMyIdsAsOutgoing() {
        Set<String> mine = set("a", "b", "c");
        Set<String> theirs = set();

        assertTrue(SyncDiff.computeMissing(mine, theirs).isEmpty());

        assertEquals(
                set("a", "b", "c"),
                SyncDiff.computeOutgoing(mine, theirs)
        );
    }

    // 7. Completely different sets should return all IDs.

    @Test
    public void completelyDifferentSetsReturnAllIds() {
        Set<String> mine = set("a", "b");
        Set<String> theirs = set("c", "d");

        assertEquals(
                set("c", "d"),
                SyncDiff.computeMissing(mine, theirs)
        );

        assertEquals(
                set("a", "b"),
                SyncDiff.computeOutgoing(mine, theirs)
        );
    }

    // 8. Original input sets should remain unchanged.

    @Test
    public void originalSetsRemainUnchanged() {
        Set<String> mine = set("a", "b");
        Set<String> theirs = set("b", "c");

        Set<String> originalMine = new HashSet<>(mine);
        Set<String> originalTheirs = new HashSet<>(theirs);

        SyncDiff.computeMissing(mine, theirs);
        SyncDiff.computeOutgoing(mine, theirs);

        assertEquals(originalMine, mine);
        assertEquals(originalTheirs, theirs);
    }

    // 9. Missing and outgoing results should not overlap.

    @Test
    public void missingAndOutgoingResultsDoNotOverlap() {
        Set<String> mine = set("a", "b");
        Set<String> theirs = set("b", "c");

        Set<String> missing = SyncDiff.computeMissing(mine, theirs);
        Set<String> outgoing = SyncDiff.computeOutgoing(mine, theirs);

        Set<String> common = new HashSet<>(missing);
        common.retainAll(outgoing);

        assertTrue(common.isEmpty());
    }

    // 10. A null local set should be rejected.

    @Test
    public void nullLocalSetIsRejected() {
        Set<String> theirs = set("a", "b");

        expectException(
                NullPointerException.class,
                () -> SyncDiff.computeMissing(null, theirs)
        );
    }

    // 11. A null remote set should be rejected.

    @Test
    public void nullRemoteSetIsRejected() {
        Set<String> mine = set("a", "b");

        expectException(
                NullPointerException.class,
                () -> SyncDiff.computeMissing(mine, null)
        );
    }

    // 12. A null ID inside the local set should be rejected.

    @Test
    public void nullIdInLocalSetIsRejected() {
        Set<String> mine = new HashSet<>();
        mine.add("a");
        mine.add(null);

        Set<String> theirs = set("a", "b");

        expectException(
                IllegalArgumentException.class,
                () -> SyncDiff.computeMissing(mine, theirs)
        );
    }

    // 13. A null ID inside the remote set should be rejected.

    @Test
    public void nullIdInRemoteSetIsRejected() {
        Set<String> mine = set("a", "b");

        Set<String> theirs = new HashSet<>();
        theirs.add("a");
        theirs.add(null);

        expectException(
                IllegalArgumentException.class,
                () -> SyncDiff.computeMissing(mine, theirs)
        );
    }

    // 14. A blank ID inside the local set should be rejected.

    @Test
    public void blankIdInLocalSetIsRejected() {
        Set<String> mine = set("a", "   ");
        Set<String> theirs = set("a", "b");

        expectException(
                IllegalArgumentException.class,
                () -> SyncDiff.computeMissing(mine, theirs)
        );
    }

    // 15. A blank ID inside the remote set should be rejected.

    @Test
    public void blankIdInRemoteSetIsRejected() {
        Set<String> mine = set("a", "b");
        Set<String> theirs = set("a", "   ");

        expectException(
                IllegalArgumentException.class,
                () -> SyncDiff.computeMissing(mine, theirs)
        );
    }
}