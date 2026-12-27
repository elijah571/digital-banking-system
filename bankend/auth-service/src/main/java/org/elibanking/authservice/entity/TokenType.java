package org.elibanking.authservice.entity;

public enum TokenType {
    /** Only in old rows: an email is confirmed with an {@link EmailCode} now. */
    EMAIL_VERIFICATION,
    PASSWORD_RESET,
    REFRESH
}
