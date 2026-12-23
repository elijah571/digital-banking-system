package org.elibanking.common.web;

import java.util.regex.Pattern;

/** Hides account numbers in log lines. Many people and tools can read a log, and it is kept for a long time. */
public final class Mask {

    private static final Pattern ACCOUNT_NUMBER = Pattern.compile("(?<![A-Za-z0-9-])\\d{6}(\\d{4})(?![A-Za-z0-9-])");

    private Mask() {
    }

    /** Only the last four digits: {@code ******6789}. */
    public static String account(String accountNumber) {
        if (accountNumber == null || accountNumber.length() <= 4) {
            return "****";
        }
        return "******" + accountNumber.substring(accountNumber.length() - 4);
    }

    /** Hides each ten-digit account number inside a text, for example in the address of a failed call. */
    public static String accounts(String text) {
        return text == null ? null : ACCOUNT_NUMBER.matcher(text).replaceAll("******$1");
    }
}
