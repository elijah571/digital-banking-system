package org.elibanking.authservice.dto;

/**
 * Internal carrier returned by the service layer: the JSON body ({@link TokenResponse}, no refresh token) plus the
 * raw rotating refresh token, which the controller writes into the HttpOnly {@code refresh_token} cookie and never
 * into JSON. Not serialized to clients.
 */
public record IssuedTokens(TokenResponse body, String rawRefreshToken) {
}
