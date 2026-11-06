
package com.disastermesh.meshapp;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class UrgencyScorerTest {

    @Test
    public void criticalKeywordRaisesUrgencyToFive() {
        assertEquals(5, UrgencyScorer.score("Person is bleeding", 2));
        assertEquals(5, UrgencyScorer.score("People are trapped", 3));
    }

    @Test
    public void highKeywordRaisesUrgencyToFour() {
        assertEquals(4, UrgencyScorer.score("Need medicine", 2));
        assertEquals(4, UrgencyScorer.score("Need water", 1));
    }

    @Test
    public void existingHigherUrgencyIsPreserved() {
        assertEquals(5, UrgencyScorer.score("Need water", 5));
    }

    @Test
    public void normalDescriptionPreservesUserUrgency() {
        assertEquals(3, UrgencyScorer.score("Need blankets", 3));
    }

    @Test
    public void urgencyIsClampedBetweenOneAndFive() {
        assertEquals(1, UrgencyScorer.score("No keywords", 0));
        assertEquals(5, UrgencyScorer.score("No keywords", 8));
    }

    @Test
    public void nullDescriptionDoesNotCrash() {
        assertEquals(3, UrgencyScorer.score(null, 3));
    }
}
