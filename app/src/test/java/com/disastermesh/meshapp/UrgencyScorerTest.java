package com.disastermesh.meshapp;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class UrgencyScorerTest {

    // 1. Critical keywords should raise urgency to five.

    @Test
    public void criticalKeywordRaisesUrgencyToFive() {
        assertEquals(5, UrgencyScorer.score("Person is bleeding", 2));
        assertEquals(5, UrgencyScorer.score("People are trapped", 3));
        assertEquals(5, UrgencyScorer.score("There is a fire", 1));
        assertEquals(5, UrgencyScorer.score("Building collapse", 2));
        assertEquals(5, UrgencyScorer.score("Person is injured", 2));
        assertEquals(5, UrgencyScorer.score("Emergency situation", 1));
    }

    // 2. High-priority keywords should raise urgency to at least four.

    @Test
    public void highKeywordRaisesUrgencyToFour() {
        assertEquals(4, UrgencyScorer.score("Need medicine", 2));
        assertEquals(4, UrgencyScorer.score("Need water", 1));
        assertEquals(4, UrgencyScorer.score("There is a child", 2));
        assertEquals(4, UrgencyScorer.score("Children need help", 1));
        assertEquals(4, UrgencyScorer.score("Pregnant woman needs help", 2));
    }

    // 3. An existing higher urgency should be preserved.

    @Test
    public void existingHigherUrgencyIsPreserved() {
        assertEquals(5, UrgencyScorer.score("Need water", 5));
        assertEquals(5, UrgencyScorer.score("Need medicine", 5));
    }

    // 4. Normal descriptions should preserve user urgency.

    @Test
    public void normalDescriptionPreservesUserUrgency() {
        assertEquals(3, UrgencyScorer.score("Need blankets", 3));
        assertEquals(2, UrgencyScorer.score("Food required", 2));
    }

    // 5. Urgency should always remain between one and five.

    @Test
    public void urgencyIsClampedBetweenOneAndFive() {
        assertEquals(1, UrgencyScorer.score("No keywords", 0));
        assertEquals(1, UrgencyScorer.score("No keywords", -5));
        assertEquals(5, UrgencyScorer.score("No keywords", 8));
        assertEquals(5, UrgencyScorer.score("No keywords", 100));
    }

    // 6. Null descriptions should not cause an exception.

    @Test
    public void nullDescriptionDoesNotCrash() {
        assertEquals(3, UrgencyScorer.score(null, 3));
        assertEquals(1, UrgencyScorer.score(null, 0));
        assertEquals(5, UrgencyScorer.score(null, 8));
    }

    // 7. Keyword matching should be case-insensitive.

    @Test
    public void keywordMatchingIsCaseInsensitive() {
        assertEquals(5, UrgencyScorer.score("BLEEDING PERSON", 2));
        assertEquals(5, UrgencyScorer.score("FIRE REPORTED", 2));
        assertEquals(4, UrgencyScorer.score("NEED MEDICINE", 2));
    }

    // 8. Words containing a keyword as part of a larger word
    // should not trigger a false positive.

    @Test
    public void keywordMatchingUsesWordBoundaries() {
        assertEquals(2, UrgencyScorer.score("Firefighter needed", 2));
        assertEquals(2, UrgencyScorer.score("Waterproof supplies needed", 2));
        assertEquals(2, UrgencyScorer.score("Medical supplies available", 2));
    }

    // 9. A critical keyword should take priority over a high keyword.

    @Test
    public void criticalKeywordTakesPriorityOverHighKeyword() {
        assertEquals(
                5,
                UrgencyScorer.score("Need water and emergency medicine", 1)
        );
    }

    // 10. A high-priority keyword should not reduce existing urgency.

    @Test
    public void highKeywordDoesNotReduceExistingUrgency() {
        assertEquals(5, UrgencyScorer.score("Need water", 5));
        assertEquals(4, UrgencyScorer.score("Need medicine", 4));
    }

    // 11. Descriptions without keywords should retain the base score.

    @Test
    public void descriptionWithoutKeywordsKeepsBaseScore() {
        assertEquals(1, UrgencyScorer.score("Need food", 1));
        assertEquals(2, UrgencyScorer.score("Need shelter", 2));
        assertEquals(3, UrgencyScorer.score("Need clothes", 3));
    }

    // 12. A keyword surrounded by punctuation should still be detected.

    @Test
    public void keywordWithPunctuationIsDetected() {
        assertEquals(5, UrgencyScorer.score("URGENT! Bleeding!", 2));
        assertEquals(4, UrgencyScorer.score("Water, please!", 2));
    }

    // 13. A keyword at the beginning or end should be detected.

    @Test
    public void keywordAtDescriptionBoundaryIsDetected() {
        assertEquals(5, UrgencyScorer.score("Fire reported", 2));
        assertEquals(5, UrgencyScorer.score("Person injured", 2));
        assertEquals(4, UrgencyScorer.score("Need water", 2));
    }

    // 14. Empty descriptions should preserve the clamped base urgency.

    @Test
    public void emptyDescriptionPreservesBaseUrgency() {
        assertEquals(3, UrgencyScorer.score("", 3));
        assertEquals(1, UrgencyScorer.score("", 0));
        assertEquals(5, UrgencyScorer.score("", 8));
    }
}