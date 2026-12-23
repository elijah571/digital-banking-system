package org.elibanking.accountservice.service;

/** An event that can never be applied, however often it is retried. It goes straight to the dead-letter topic. */
public class InvalidAccountEventException extends RuntimeException {

    public InvalidAccountEventException(String message) {
        super(message);
    }
}
