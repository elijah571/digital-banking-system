package org.elibanking.frauddetectionservice.service;

/** An event that can never be checked, however often it is retried. It goes straight to the dead-letter topic. */
public class InvalidFraudEventException extends RuntimeException {

    public InvalidFraudEventException(String message) {
        super(message);
    }
}
