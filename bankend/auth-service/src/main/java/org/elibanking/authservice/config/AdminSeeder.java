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
import java.util.Optional;
import java.util.Set;

/** Creates the first two super admins, from ADMIN_* and SECOND_ADMIN_*, if no user with that email exists yet. */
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
        seed("ADMIN", props.adminEmail(), props.adminPassword());
        if (!isBlank(props.secondAdminPassword()) && props.secondAdminPassword().equals(props.adminPassword())) {
            log.warn("Refusing to seed the second admin: SECOND_ADMIN_PASSWORD is the same as ADMIN_PASSWORD. Two people need two passwords.");
            return;
        }
        if (!isBlank(props.secondAdminEmail()) && props.secondAdminEmail().trim().equalsIgnoreCase(props.adminEmail() == null ? "" : props.adminEmail().trim())) {
            log.warn("SECOND_ADMIN_EMAIL is the same as ADMIN_EMAIL, so there is no second admin. Use the email of a different person.");
            return;
        }
        seed("SECOND_ADMIN", props.secondAdminEmail(), props.secondAdminPassword());
    }

    private void seed(String name, String configuredEmail, String password) {
        if (isBlank(configuredEmail) || isBlank(password)) {
            log.info("{}_EMAIL / {}_PASSWORD not set — no such admin account seeded", name, name);
            return;
        }
        if (isPlaceholderPassword(password)) {
            log.warn("Refusing to seed admin: {}_PASSWORD is unset or a placeholder; set a strong password.", name);
            return;
        }
        String email = configuredEmail.trim().toLowerCase(Locale.ROOT);
        Optional<User> existing = userRepository.findByEmailIgnoreCase(email);
        if (existing.isPresent()) {
            if (!existing.get().getRole().isStaff()) {
                log.warn("{}_EMAIL belongs to a customer, so it was not made an admin. Use an email that is not registered.", name);
            }
            return;
        }
        User admin = new User();
        admin.setFullName("ADMIN".equals(name) ? "Administrator" : "Second Administrator");
        admin.setEmail(email);
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setRole(Role.ADMIN);
        admin.setEmailVerified(true);
        userRepository.save(admin);
        log.info("Seeded SUPER_ADMIN account from {}_EMAIL", name);
    }

    private static boolean isPlaceholderPassword(String password) {
        return isBlank(password) || PLACEHOLDER_PASSWORDS.contains(password.trim().toLowerCase(Locale.ROOT));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
