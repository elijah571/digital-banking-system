package org.elibanking.accountservice.exception;

/** The account or the request is not in the state that this action needs, for example because someone else was first. */
public class AccountStateConflictException extends RuntimeException {

    public AccountStateConflictException(String message) {
        super(message);
    }
}
