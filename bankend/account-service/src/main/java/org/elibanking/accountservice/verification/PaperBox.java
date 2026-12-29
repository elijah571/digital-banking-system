package org.elibanking.accountservice.verification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Locks the identity papers with AES-256-GCM before they go into the database, so a stolen database or backup shows no passport. The key
 * is {@code KYC_ENCRYPTION_KEY}, and it is never in the database. Each paper is tied to its owner and its place: moved to another
 * customer, it does not open.
 */
@Component
public class PaperBox {

    private static final String VERSION = "v1:";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public PaperBox(@Value("${kyc.encryption-key}") String secret) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(("elipay-identity-papers|" + secret).getBytes(StandardCharsets.UTF_8));
            this.key = new SecretKeySpec(hash, "AES");
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public String lock(String paper, String ownerId, String place) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            byte[] locked = cipher(Cipher.ENCRYPT_MODE, nonce, ownerId, place).doFinal(paper.getBytes(StandardCharsets.UTF_8));
            return VERSION + Base64.getEncoder().encodeToString(ByteBuffer.allocate(NONCE_BYTES + locked.length).put(nonce).put(locked).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("A paper could not be locked", e);
        }
    }

    /** A paper from before the encryption is returned as it is. */
    public String open(String saved, String ownerId, String place) {
        if (saved == null || !saved.startsWith(VERSION)) return saved;
        byte[] bytes = Base64.getDecoder().decode(saved.substring(VERSION.length()));
        byte[] nonce = java.util.Arrays.copyOf(bytes, NONCE_BYTES);
        try {
            return new String(cipher(Cipher.DECRYPT_MODE, nonce, ownerId, place).doFinal(bytes, NONCE_BYTES, bytes.length - NONCE_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("A paper could not be opened. Was KYC_ENCRYPTION_KEY changed?", e);
        }
    }

    private Cipher cipher(int mode, byte[] nonce, String ownerId, String place) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD((place + "|" + ownerId).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }
}
