
package com.disastermesh.meshapp;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public class UrgencyScorer {

    private static final List<Pattern> CRITICAL = Arrays.asList(
            Pattern.compile("\\bbleeding\\b"),
            Pattern.compile("\\binjured\\b"),
            Pattern.compile("\\bemergency\\b"),
            Pattern.compile("\\btrapped\\b"),
            Pattern.compile("\\bfire\\b"),
            Pattern.compile("\\bcollapse\\b")
    );

    private static final List<Pattern> HIGH = Arrays.asList(
            Pattern.compile("\\bwater\\b"),
            Pattern.compile("\\bmedicine\\b"),
            Pattern.compile("\\bchild\\b"),
            Pattern.compile("\\bchildren\\b"),
            Pattern.compile("\\bpregnant\\b")
    );

    public static int score(String description, int userUrgency) {

        String text = description == null
                ? ""
                : description.toLowerCase(Locale.ROOT);

        int baseUrgency = Math.max(1, Math.min(userUrgency, 5));

        if (containsKeyword(text, CRITICAL)) {
            return 5;
        }

        if (containsKeyword(text, HIGH)) {
            return Math.max(baseUrgency, 4);
        }

        return baseUrgency;
    }

    private static boolean containsKeyword(
            String text,
            List<Pattern> keywords
    ) {

        for (Pattern pattern : keywords) {

            if (pattern.matcher(text).find()) {
                return true;
            }
        }

        return false;
    }
}
