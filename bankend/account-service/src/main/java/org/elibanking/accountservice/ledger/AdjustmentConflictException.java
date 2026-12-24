package org.elibanking.accountservice.ledger;

/** The adjustment request was already decided, or it is too old. */
public class AdjustmentConflictException extends LedgerException {

    public AdjustmentConflictException(String message) {
        super(message);
    }
}
