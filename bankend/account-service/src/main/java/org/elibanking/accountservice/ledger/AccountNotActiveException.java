package org.elibanking.accountservice.ledger;

/** A blocked or closed customer account cannot start a payment. Nothing is written. HTTP 422. */
public class AccountNotActiveException extends LedgerException {

    public AccountNotActiveException(String message) {
        super(message);
    }
}
