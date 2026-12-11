package org.elibanking.authservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Login / refresh JSON body. The refresh token is NO LONGER returned here (cookie-auth migration #1): it is delivered
 * only as the HttpOnly {@code refresh_token} cookie and must never appear in JSON.
 */
public record TokenResponse(
        @Schema(description = "JWT — send as `Authorization: Bearer <token>`") String accessToken,
        String tokenType,
        @Schema(description = "Access token lifetime in seconds") long expiresIn,
        UserResponse user
) {
}
