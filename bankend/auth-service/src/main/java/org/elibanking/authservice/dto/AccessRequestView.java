package org.elibanking.authservice.dto;

import org.elibanking.authservice.entity.Role;

/** A request to give or change staff access. {@code status} is PENDING, APPROVED, REJECTED, or EXPIRED when nobody decided in time. */
public record AccessRequestView(long id, String status, String userId, String email, Role previousRole, boolean previousEnabled,
                                Role requestedRole, boolean requestedEnabled, String requestedBy, String createdAt, String expiresAt,
                                String decidedBy, String decidedAt) {
}
