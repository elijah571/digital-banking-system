package org.elibanking.authservice.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.authservice.entity.Role;
import org.elibanking.authservice.entity.User;
import org.elibanking.authservice.repository.UserRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Set;

/** Creates the first ADMIN from ADMIN_EMAIL / ADMIN_PASSWORD if no user with that email exists yet. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminSeeder implements ApplicationRunner {

    /**
     * Passwords that must never be accepted as a real admin secret: the .env.example placeholder and obvious
     * weak defaults. Matched case-insensitively; the actual password value is never logged.
     */
    private static final Set<String> PLACEHOLDER_PASSWORDS = Set.of(
            "change-me-1234567890*", "password", "admin", "changeme", "change-me");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthProperties props;

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (isBlank(props.adminEmail()) || isBlank(props.adminPassword())) {
            log.info("ADMIN_EMAIL / ADMIN_PASSWORD not set — no admin account seeded");
            return;
        }
        if (isPlaceholderPassword(props.adminPassword())) {
            log.warn("Refusing to seed admin: ADMIN_PASSWORD is unset or a placeholder; set a strong password.");
            return;
        }
        String email = props.adminEmail().trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(email)) {
            return;
        }
        User admin = new User();
        admin.setFullName("Administrator");
        admin.setEmail(email);
        admin.setPasswordHash(passwordEncoder.encode(props.adminPassword()));
        admin.setRole(Role.ADMIN);
        admin.setEmailVerified(true);
        userRepository.save(admin);
        log.info("Seeded initial SUPER_ADMIN account");
    }

    private static boolean isPlaceholderPassword(String password) {
        return isBlank(password) || PLACEHOLDER_PASSWORDS.contains(password.trim().toLowerCase(Locale.ROOT));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
