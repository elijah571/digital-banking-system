package org.elibanking.transactionservice.dto;

/**
 * What happened to a payment whose answer the client never got. ACCEPTED has the id to follow. REFUSED has the reason, and no money
 * moved. PROCESSING means ask again soon. NEVER_RECEIVED means that nothing happened and the key is closed, so a new payment is safe.
 */
public record PaymentAttempt(State state, String transactionId, Long payoutId, String reason) {

    public enum State { ACCEPTED, REFUSED, PROCESSING, NEVER_RECEIVED }

    public static PaymentAttempt transfer(String transactionId) {
        return new PaymentAttempt(State.ACCEPTED, transactionId, null, null);
    }

    public static PaymentAttempt payout(long payoutId) {
        return new PaymentAttempt(State.ACCEPTED, null, payoutId, null);
    }

    public static PaymentAttempt refused(String reason) {
        return new PaymentAttempt(State.REFUSED, null, null, reason);
    }

    public static PaymentAttempt processing() {
        return new PaymentAttempt(State.PROCESSING, null, null, null);
    }
}
