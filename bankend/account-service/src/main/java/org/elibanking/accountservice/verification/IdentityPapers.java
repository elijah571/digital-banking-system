package org.elibanking.accountservice.verification;

/** The papers of one application, opened for the person who decides. {@code residentialAddress} is only for an account upgrade. */
public record IdentityPapers(String documentImage, String faceVideo, String residentialAddress) {
    @Override
    public String toString() {
        return "IdentityPapers[hidden]";
    }
}
