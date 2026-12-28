package org.elibanking.paymentservice.payout;

/**
 * Converts the wallet's compact payout key ({@code out-{id}}) to a stable, zero-padded provider transfer reference and back
 * (wallet-plan 8.42, 9.5). The mapping is deterministic, so a resend uses the same reference and a webhook maps it back to the
 * internal key. Kept provider-neutral so any payout provider can reuse it.
 */
public final class PayoutReference {

    private static final int MINIMUM_DIGITS = 12;

    private PayoutReference() {
    }

    public static String fromPayoutKey(String key) {
        if (key == null || !key.matches("out-[1-9][0-9]*")) {
            throw new IllegalArgumentException("payout key must be out-{positive id}");
        }
        String id = key.substring(4);
        String reference = "out-" + "0".repeat(Math.max(0, MINIMUM_DIGITS - id.length())) + id;
        if (reference.length() > 50) {
            throw new IllegalArgumentException("payout id is too long for a provider reference");
        }
        return reference;
    }

    /**
     * With a tag the reference is {@code out-{tag}-{id}}. A database that starts again counts its payouts from 1 again, but the provider
     * remembers the old ones, so each fresh database needs its own tag ({@code PAYOUT_REFERENCE_TAG}). An empty tag changes nothing.
     */
    public static String fromPayoutKey(String key, String tag) {
        String reference = fromPayoutKey(key);
        return checked(tag).isEmpty() ? reference : "out-" + tag + reference.substring(3);
    }

    /** Refuses a reference with another tag: it is a payout of an older database. */
    public static String toPayoutKey(String reference, String tag) {
        if (checked(tag).isEmpty()) return toPayoutKey(reference);
        String start = "out-" + tag + "-";
        if (reference == null || !reference.startsWith(start)) {
            throw new IllegalArgumentException("reference is not a payout reference of this database");
        }
        return toPayoutKey("out-" + reference.substring(start.length()));
    }

    private static String checked(String tag) {
        if (tag == null || !tag.matches("[a-z0-9]{0,16}")) {
            throw new IllegalArgumentException("PAYOUT_REFERENCE_TAG must be up to 16 small letters and digits");
        }
        return tag;
    }

    public static String toPayoutKey(String reference) {
        if (reference == null || !reference.matches("out-0*[1-9][0-9]*")) {
            throw new IllegalArgumentException("reference is not a payout reference");
        }
        return "out-" + reference.substring(4).replaceFirst("^0+", "");
    }
}
