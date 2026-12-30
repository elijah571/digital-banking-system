package org.elibanking.common.web;

import java.util.Locale;

/** What staff type in a search box, as a pattern for SQL {@code LIKE ... ESCAPE '!'}. A % or _ that was typed is only a letter. */
public final class SearchText {

    public static final char ESCAPE = '!';
    private static final int LONGEST = 100;

    private SearchText() {
    }

    /** Null when nothing was typed. */
    public static String contains(String typed) {
        if (typed == null || typed.isBlank()) return null;
        String text = typed.trim().toLowerCase(Locale.ROOT);
        if (text.length() > LONGEST) text = text.substring(0, LONGEST);
        return "%" + text.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }
}
