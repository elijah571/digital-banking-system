package org.elibanking.walletservice.withdrawal;

/**
 * What happened to a payment whose answer the client never got. ACCEPTED has the id to follow. REFUSED has the reason, and no money
 * moved. PROCESSING means ask again soon. NEVER_RECEIVED means that nothing happened and the key is closed, so a new payment is safe.
 */
public record PaymentAttempt(State state, Long payoutId, String reason) {

    public enum State { ACCEPTED, REFUSED, PROCESSING, NEVER_RECEIVED }

    static PaymentAttempt of(State state) {
        return new PaymentAttempt(state, null, null);
    }
}
