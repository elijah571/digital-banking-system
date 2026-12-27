package org.elibanking.authservice.service;

import lombok.RequiredArgsConstructor;
import org.elibanking.authservice.config.AuthProperties;
import org.elibanking.authservice.entity.EmailCode;
import org.elibanking.authservice.entity.User;
import org.elibanking.authservice.repository.EmailCodeRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * The 6-digit codes that confirm an email. There are only a million codes, so guessing is limited: a code has {@link #TRIES} tries and a
 * short life, the next one can be asked for after {@link #WAIT}, and a person gets at most {@link #CODES_PER_HOUR} in an hour.
 *
 * <p>Call it inside of a transaction. A wrong try must be committed too.
 */
@Service
@RequiredArgsConstructor
public class EmailCodeService {

    public static final int TRIES = 5;
    public static final int CODES_PER_HOUR = 5;
    /** The website and the app show this countdown. */
    public static final Duration WAIT = Duration.ofSeconds(30);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailCodeRepository codes;
    private final PasswordEncoder encoder;
    private final AuthProperties props;

    /** @return the new code, or nothing when the person must wait. Then the last code still works. */
    public Optional<String> issue(User user) {
        Instant now = Instant.now();
        EmailCode row = codes.findLocked(user.getId()).orElse(null);
        if (row == null) {
            row = new EmailCode();
            row.setUserId(user.getId());
            row.setHourStartedAt(now);
        } else {
            if (row.getSentAt().plus(WAIT).isAfter(now)) return Optional.empty();
            if (!row.getHourStartedAt().plus(Duration.ofHours(1)).isAfter(now)) {
                row.setHourStartedAt(now);
                row.setSentThisHour(0);
            }
            if (row.getSentThisHour() >= CODES_PER_HOUR) return Optional.empty();
        }
        String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
        row.setCodeHash(encoder.encode(code));
        row.setExpiresAt(now.plus(props.verificationCodeTtl()));
        row.setTriesLeft(TRIES);
        row.setSentAt(now);
        row.setSentThisHour(row.getSentThisHour() + 1);
        codes.save(row);
        return Optional.of(code);
    }

    /** Uses one try. A right code works once. */
    public boolean accept(User user, String code) {
        EmailCode row = codes.findLocked(user.getId()).orElse(null);
        if (row == null || row.getTriesLeft() <= 0 || !row.getExpiresAt().isAfter(Instant.now())) return false;
        boolean right = encoder.matches(code, row.getCodeHash());
        row.setTriesLeft(right ? 0 : row.getTriesLeft() - 1);
        return right;
    }
}
