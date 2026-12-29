package org.elibanking.notificationservice.notice;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** One line for the bell. {@code kind} chooses only the icon. {@code link} is the page to open, such as
 * {@code support/12}, or null. */
public record Notice(Kind kind, String title, String message, String link) {

    public enum Kind { MONEY_IN, MONEY_OUT, SECURITY, ACCOUNT, SUPPORT }

    public Notice(Kind kind, String title, String message) {
        this(kind, title, message, null);
    }

    /** 5000.00 becomes ₦5,000.00. A text that is not an amount stays as it is. */
    public static String money(String amount, String currency) {
        try {
            String number = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(new BigDecimal(amount.trim()));
            return "NGN".equals(currency) ? "₦" + number : number + " " + currency;
        } catch (NumberFormatException notAnAmount) {
            return amount;
        }
    }

    /** Only the last four digits of an account number. */
    public static String account(String number) {
        return number == null || number.length() < 4 ? "your account" : "•••• " + number.substring(number.length() - 4);
    }
}
