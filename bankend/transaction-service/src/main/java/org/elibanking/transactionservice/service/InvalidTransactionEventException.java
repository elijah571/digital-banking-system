package org.elibanking.transactionservice.service;

/** An event that can never be applied, however often it is retried. It goes straight to the dead-letter topic. */
public class InvalidTransactionEventException extends RuntimeException {

    public InvalidTransactionEventException(String message) {
        super(message);
    }
}
