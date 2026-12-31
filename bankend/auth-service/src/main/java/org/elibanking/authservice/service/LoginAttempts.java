package org.elibanking.authservice.service;

import org.elibanking.authservice.config.AuthProperties;
import org.elibanking.authservice.exception.RateLimitedException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

/**
 * Stops password guessing. The limit of the gateway is for one internet address, so somebody with many addresses, or much time, could
 * guess on. This one is for the person whose password is guessed.
 * <ul>
 *   <li>From one address: {@link #FROM_ONE_ADDRESS} wrong passwords for one email. The owner, at another address, is not locked out.</li>
 *   <li>From all addresses together: {@link #FROM_EVERYWHERE}. Not for the shared demo logins, or one visitor could close them for all.</li>
 * </ul>
 * Each try takes its place before the password is compared, so many tries at the same moment do not get past the limit. It counts for
 * unknown emails too, so the answer does not say who is registered.
 */
@Service
public class LoginAttempts {

    static final int FROM_ONE_ADDRESS = 10;
    static final int FROM_EVERYWHERE = 50;
    static final Duration WINDOW = Duration.ofMinutes(15);

    private final StringRedisTemplate redis;
    private final String sharedDomain;

    public LoginAttempts(StringRedisTemplate redis, AuthProperties props) {
        this.redis = redis;
        String domain = props.sharedLoginsDomain();
        this.sharedDomain = domain == null || domain.isBlank() ? null : "@" + domain.trim().toLowerCase(Locale.ROOT);
    }

    public void count(String email, String ip) {
        take(addressKey(email, ip), FROM_ONE_ADDRESS);
        if (sharedDomain == null || !email.endsWith(sharedDomain)) {
            take(emailKey(email), FROM_EVERYWHERE);
        }
    }

    /** The password was right, or it is new. */
    public void forget(String email, String ip) {
        redis.delete(List.of(addressKey(email, ip), emailKey(email)));
    }

    private void take(String key, int most) {
        Long count = redis.opsForValue().increment(key);
        if (count == null) {
            throw new IllegalStateException("Redis returned no count for the login");
        }
        Long left = redis.getExpire(key);
        if (left == null || left < 0) {   // a crash between the two calls must not lock somebody out for good
            redis.expire(key, WINDOW);
            left = WINDOW.toSeconds();
        }
        if (count > most) {
            throw new RateLimitedException("Too many wrong passwords. Wait " + Math.max(1, (left + 59) / 60)
                    + " minutes, or choose a new password with \"Forgot password\".", left);
        }
    }

    private static String addressKey(String email, String ip) {
        return "login-tries:" + hash(email) + ":" + (ip == null ? "unknown" : ip);
    }

    private static String emailKey(String email) {
        return "login-tries:" + hash(email);
    }

    /** The email itself is not written to Redis. */
    private static String hash(String email) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(email.getBytes(StandardCharsets.UTF_8)), 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
