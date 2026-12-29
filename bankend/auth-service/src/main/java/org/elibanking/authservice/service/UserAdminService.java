package org.elibanking.authservice.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.elibanking.authservice.config.AuthProperties;
import org.elibanking.authservice.dto.AccessRequestView;
import org.elibanking.authservice.dto.NewStaffRequest;
import org.elibanking.authservice.dto.UpdateUserRequest;
import org.elibanking.authservice.dto.UserResponse;
import org.elibanking.authservice.entity.Role;
import org.elibanking.authservice.entity.TokenType;
import org.elibanking.authservice.entity.User;
import org.elibanking.authservice.exception.AuthException;
import org.elibanking.authservice.repository.UserRepository;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserAdminService {

    /** Longer than for a forgotten password, because the person does not wait for this email. */
    private static final Duration INVITATION_TTL = Duration.ofHours(48);

    private final UserRepository userRepository;
    private final OpaqueTokenService tokenService;
    private final JdbcTemplate jdbc;
    private final EntityManager entityManager;
    private final StaffAccessRequests requests;
    private final AuthEventPublisher events;
    private final PasswordEncoder passwordEncoder;
    private final AuthProperties props;

    @Transactional(readOnly = true)
    public List<UserResponse> listUsers(boolean includeStaff) {
        return userRepository.findAll(Sort.by(Sort.Direction.DESC, "createdAt")).stream()
                .filter(user -> includeStaff || user.getRole() == Role.USER)
                .map(UserResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public UserResponse getUser(String id) {
        return UserResponse.from(find(id));
    }

    /** Exactly one of the two is set: the changed user, or the request that waits for a second admin. */
    public record UpdateResult(UserResponse user, AccessRequestView request) {
    }

    /**
     * Changes a role, or enables or disables a user. Giving or changing staff access only makes a request, and another super admin
     * approves it (ROLE-1): with one stolen admin login, nobody can make a second admin to approve payments with. Taking access away
     * works at once, so a stolen login can be stopped quickly.
     */
    @Transactional
    public UpdateResult updateUser(String adminId, String id, UpdateUserRequest request) {
        User user = lock(id);
        Role role = request.role() == null ? user.getRole() : request.role();
        boolean enabled = request.enabled() == null ? user.isEnabled() : request.enabled();
        boolean roleChanged = role != user.getRole();
        if (user.getId().equals(adminId) && (roleChanged || !enabled)) {
            throw new AuthException(HttpStatus.CONFLICT, "Admins cannot change their own role or disable themselves");
        }
        if (user.getRole().isStaff() || role.isStaff()) {
            requireActiveSuperAdmin(adminId, "You are not an active super admin");
        }
        boolean givesStaffAccess = role.isStaff() && (roleChanged || (enabled && !user.isEnabled()));
        if (givesStaffAccess) {
            AccessRequestView open = requests.findSame(user, role, enabled, adminId).orElseGet(() -> {
                AccessRequestView created = requests.create(user, role, enabled, adminId);
                audit(adminId, "STAFF_ACCESS_REQUESTED", created);
                return created;
            });
            return new UpdateResult(null, open);
        }
        apply(adminId, user, role, enabled);
        return new UpdateResult(UserResponse.from(user), null);
    }

    /** A login for a new member of staff. It cannot sign in until another super admin approves it and the person opens the invitation. */
    @Transactional
    public AccessRequestView createStaff(String adminId, NewStaffRequest request) {
        requireActiveSuperAdmin(adminId, "You are not an active super admin");
        if (!request.role().isStaff()) throw new AuthException(HttpStatus.BAD_REQUEST, "Choose a staff role");
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String shared = props.sharedLoginsDomain();
        if (shared != null && !shared.isBlank() && email.endsWith("@" + shared.trim().toLowerCase(Locale.ROOT))) {
            throw new AuthException(HttpStatus.BAD_REQUEST, "Use a real email. This one gets no emails, and everybody can use the logins of its domain");
        }
        if (userRepository.findByEmailIgnoreCase(email).isPresent()) {
            throw new AuthException(HttpStatus.CONFLICT, "Somebody already has a login with this email. Change their role instead");
        }
        User user = new User();
        user.setFullName(request.fullName().trim());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(UUID.randomUUID().toString()));   // nobody knows it
        userRepository.saveAndFlush(user);
        return updateUser(adminId, user.getId(), new UpdateUserRequest(request.role(), null)).request();
    }

    /** Who never confirmed the email gets a link to choose a password. Opening it proves that the mailbox is theirs. */
    private void invite(User user) {
        if (user.isEmailVerified() || !user.isEnabled()) return;
        tokenService.revokeAll(user, TokenType.PASSWORD_RESET);
        String token = tokenService.issue(user, TokenType.PASSWORD_RESET, INVITATION_TTL);
        events.staffInvited(user, token, props.passwordResetUrl() + "?token=" + token, INVITATION_TTL);
    }

    @Transactional(readOnly = true)
    public List<AccessRequestView> accessRequests(String status) {
        return requests.list(status);
    }

    @Transactional
    public AccessRequestView approve(String adminId, long requestId) {
        requireActiveSuperAdmin(adminId, "You are not an active super admin");
        AccessRequestView request = requests.lock(requestId);
        if (request.status().equals("APPROVED") && adminId.equals(request.decidedBy())) {
            return request;   // the same click again
        }
        requirePending(request);
        if (adminId.equalsIgnoreCase(request.requestedBy())) {
            throw new AuthException(HttpStatus.FORBIDDEN, "You asked for this change, so another super admin must approve it");
        }
        if (adminId.equalsIgnoreCase(request.userId())) {
            throw new AuthException(HttpStatus.FORBIDDEN, "This is your own access, so another super admin must approve it");
        }
        requireActiveSuperAdmin(request.requestedBy(), "The admin who asked for this is no longer an active super admin");
        User user = lock(request.userId());
        if (user.getRole() != request.previousRole() || user.isEnabled() != request.previousEnabled()) {
            throw new AuthException(HttpStatus.CONFLICT, "The user has changed since this request. Reject it and ask again");
        }
        apply(adminId, user, request.requestedRole(), request.requestedEnabled());
        invite(user);
        AccessRequestView approved = requests.decide(requestId, "APPROVED", adminId);
        audit(adminId, "STAFF_ACCESS_APPROVED", approved);
        return approved;
    }

    /** The requester may do this too, to take back a mistake. */
    @Transactional
    public AccessRequestView reject(String adminId, long requestId) {
        requireActiveSuperAdmin(adminId, "You are not an active super admin");
        AccessRequestView request = requests.lock(requestId);
        if (request.status().equals("REJECTED") && adminId.equals(request.decidedBy())) {
            return request;
        }
        requirePending(request);
        AccessRequestView rejected = requests.decide(requestId, "REJECTED", adminId);
        audit(adminId, "STAFF_ACCESS_REJECTED", rejected);
        return rejected;
    }

    private void apply(String adminId, User user, Role role, boolean enabled) {
        Role previousRole = user.getRole();
        boolean previousEnabled = user.isEnabled();
        if (previousRole == role && previousEnabled == enabled) {
            return;
        }
        user.setRole(role);
        user.setEnabled(enabled);
        if (previousRole != role || !enabled) {
            tokenService.revokeAll(user, TokenType.REFRESH);
        }
        jdbc.update("INSERT INTO auth_audit_log (actor, action, entity_type, entity_id, details) "
                        + "VALUES (?, 'ADMIN_USER_ACCESS_UPDATED', 'USER', ?, "
                        + "JSON_OBJECT('previousRole', ?, 'role', ?, 'previousEnabled', ?, 'enabled', ?))",
                adminId, user.getId(), previousRole.name(), role.name(), previousEnabled, enabled);
        log.info("Admin {} updated user access {}: role={} enabled={}", adminId, user.getId(), role, enabled);
    }

    private void audit(String adminId, String action, AccessRequestView request) {
        jdbc.update("INSERT INTO auth_audit_log (actor, action, entity_type, entity_id, details) VALUES (?, ?, 'USER', ?, "
                        + "JSON_OBJECT('requestId', ?, 'previousRole', ?, 'role', ?, 'enabled', ?, 'requestedBy', ?))",
                adminId, action, request.userId(), request.id(), request.previousRole().name(), request.requestedRole().name(),
                request.requestedEnabled(), request.requestedBy());
    }

    private static void requirePending(AccessRequestView request) {
        if (!request.status().equals("PENDING")) {
            throw new AuthException(HttpStatus.CONFLICT, "This access request is already " + request.status());
        }
    }

    /** Asks the database, not the token: a token stays valid for some minutes after its owner lost the role. */
    private void requireActiveSuperAdmin(String adminId, String message) {
        boolean active = adminId != null && userRepository.findById(adminId)
                .filter(admin -> admin.isEnabled() && "ROLE_SUPER_ADMIN".equals(admin.getRole().staffRoleClaim())).isPresent();
        if (!active) {
            throw new AuthException(HttpStatus.FORBIDDEN, message);
        }
    }

    /** Reads the user again under a lock, so two changes at the same moment happen one after the other. */
    private User lock(String id) {
        User user = find(id);
        entityManager.refresh(user, LockModeType.PESSIMISTIC_WRITE);
        return user;
    }

    private User find(String id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new AuthException(HttpStatus.NOT_FOUND, "User not found: " + id));
    }
}
