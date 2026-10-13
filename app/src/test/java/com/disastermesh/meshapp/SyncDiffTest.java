package com.disastermesh.meshapp;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public class SyncDiffTest {

    @Test
    public void setDifferenceFindsOnlyMissingIds() {

        Set<String> mine = new HashSet<>(
                java.util.Arrays.asList("a", "b")
        );

        Set<String> theirs = new HashSet<>(
                java.util.Arrays.asList("b", "c")
        );

        Set<String> missing = SyncDiff.computeMissing(
                mine,
                theirs
        );

        assertEquals(
                new HashSet<>(
                        java.util.Collections.singletonList("c")
                ),
                missing
        );
    }
}

