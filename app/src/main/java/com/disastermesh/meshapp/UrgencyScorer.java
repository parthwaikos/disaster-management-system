
package com.disastermesh.meshapp;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public class UrgencyScorer {

    private static final List<String> CRITICAL = Arrays.asList(
            "bleeding", "injured", "emergency",
            "trapped", "fire", "collapse"
    );

    private static final List<String> HIGH = Arrays.asList(
            "water", "medicine", "child", "pregnant"
    );

    public static int score(String description, int userUrgency) {
        String text = description == null
                ? ""
                : description.toLowerCase(Locale.ROOT);

        int textUrgency = userUrgency;

        for (String word : CRITICAL) {
            if (text.contains(word)) {
                textUrgency = 5;
                break;
            }
        }

        if (textUrgency != 5) {
            for (String word : HIGH) {
                if (text.contains(word)) {
                    textUrgency = Math.max(textUrgency, 4);
                    break;
                }
            }
        }

        int result = Math.max(userUrgency, textUrgency);
        return Math.min(Math.max(result, 1), 5);
    }
}
