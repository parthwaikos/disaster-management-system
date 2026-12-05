package com.disastermesh.meshapp;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SyncDiffTest {

    private Set<String> ids(String... values) {
        return new HashSet<>(Arrays.asList(values));
    }

    @Test
    public void setDifferenceFindsOnlyMissingIds() {
        assertEquals(ids("c"), SyncDiff.computeMissing(ids("a", "b"), ids("b", "c")));
    }

    @Test
    public void outgoingIsTheOppositeDirection() {
        assertEquals(ids("a"), SyncDiff.computeOutgoing(ids("a", "b"), ids("b", "c")));
    }

    @Test
    public void identicalSetsProduceNoWork() {
        assertTrue(SyncDiff.computeMissing(ids("a", "b"), ids("a", "b")).isEmpty());
        assertTrue(SyncDiff.computeOutgoing(ids("a", "b"), ids("a", "b")).isEmpty());
    }

    @Test
    public void disjointSetsReturnEverythingBothWays() {
        assertEquals(ids("c", "d"), SyncDiff.computeMissing(ids("a", "b"), ids("c", "d")));
        assertEquals(ids("a", "b"), SyncDiff.computeOutgoing(ids("a", "b"), ids("c", "d")));
    }

    @Test
    public void nullAndBlankIdsAreIgnored() {
        assertTrue(SyncDiff.computeMissing(null, null).isEmpty());
        assertEquals(ids("c"), SyncDiff.computeMissing(null, ids("c", " ")));
        assertEquals(Collections.emptySet(), SyncDiff.computeOutgoing(null, ids("a")));
        assertEquals(ids("a"), SyncDiff.computeOutgoing(ids("a"), null));
    }
}
