package org.elibanking.common.security;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.interfaces.ECKey;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads the key pairs that services use to prove who they are. Each calling service has its own P-256 private key, which no other
 * service has. The services it calls have only its public key, which can check a signature and cannot make one. So a stolen key lets a
 * thief act as one service, and not as all of them.
 *
 * <p>A key is one line of Base64 (DER: PKCS#8 for a private key, X.509 for a public one). An error never shows a key.
 */
public final class ServiceKeys {

    private ServiceKeys() {
    }

    /** Reads the key with which this service signs its calls. */
    public static ECPrivateKey privateKey(String base64) {
        return privateKey("INTERNAL_PRIVATE_KEY", base64);
    }

    /** Reads a private key. {@code name} is the setting, for the error message. */
    public static ECPrivateKey privateKey(String name, String base64) {
        if (base64 == null || base64.isBlank()) {
            throw new IllegalArgumentException(name + " is not set");
        }
        try {
            return p256((ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(decode(base64))));
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new IllegalArgumentException(name + " is not a valid P-256 private key");
        }
    }

    /** Reads one public key. {@code name} is the setting, for the error message. */
    public static ECPublicKey publicKey(String name, String base64) {
        if (base64 == null || base64.isBlank()) {
            throw new IllegalArgumentException(name + " is not set");
        }
        try {
            return p256((ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(decode(base64))));
        } catch (GeneralSecurityException | RuntimeException e) {
            throw new IllegalArgumentException(name + " is not a valid P-256 public key");
        }
    }

    /** Reads {@code service=key,service=key}: the callers that a service accepts, each with its public key. */
    public static Map<String, ECPublicKey> publicKeys(String list) {
        if (list == null || list.isBlank()) {
            throw new IllegalArgumentException("INTERNAL_PUBLIC_KEYS is not set");
        }
        Map<String, ECPublicKey> keys = new LinkedHashMap<>();
        for (String entry : list.split(",")) {
            int equals = entry.indexOf('=');
            String service = equals < 1 ? "" : entry.substring(0, equals).trim();
            if (service.isEmpty()) {
                throw new IllegalArgumentException("INTERNAL_PUBLIC_KEYS must look like service=key,service=key");
            }
            ECPublicKey key;
            try {
                key = publicKey("INTERNAL_PUBLIC_KEYS", entry.substring(equals + 1));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("INTERNAL_PUBLIC_KEYS has no valid P-256 public key for " + service);
            }
            for (Map.Entry<String, ECPublicKey> other : keys.entrySet()) {
                if (other.getValue().getW().equals(key.getW())) {
                    throw new IllegalArgumentException("INTERNAL_PUBLIC_KEYS has the same key for " + other.getKey() + " and " + service);
                }
            }
            if (keys.put(service, key) != null) {
                throw new IllegalArgumentException("INTERNAL_PUBLIC_KEYS names " + service + " twice");
            }
        }
        return Map.copyOf(keys);
    }

    /** True if the two keys are one pair. */
    static boolean belongTogether(ECPrivateKey privateKey, ECPublicKey publicKey) {
        try {
            byte[] probe = {1, 2, 3};
            Signature signature = Signature.getInstance("SHA256withECDSA");
            signature.initSign(privateKey);
            signature.update(probe);
            byte[] signed = signature.sign();
            signature.initVerify(publicKey);
            signature.update(probe);
            return signature.verify(signed);
        } catch (GeneralSecurityException e) {
            return false;
        }
    }

    private static byte[] decode(String base64) {
        return Base64.getDecoder().decode(base64.trim());
    }

    private static <K extends ECKey> K p256(K key) {
        if (key.getParams().getOrder().bitLength() != 256) {
            throw new IllegalArgumentException("not a P-256 key");
        }
        return key;
    }
}
