package org.elibanking.authservice.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.elibanking.authservice.dto.AccessRequestView;
import org.elibanking.authservice.dto.NewStaffRequest;
import org.elibanking.authservice.dto.UpdateUserRequest;
import org.elibanking.authservice.dto.UserResponse;
import org.elibanking.authservice.exception.AuthException;
import org.elibanking.authservice.service.UserAdminService;
import org.elibanking.authservice.service.UserSearch;
import org.elibanking.common.security.AdminRbac;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** ADMIN only — enforced by the gateway and checked again here. */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "User management (ADMIN)", description = "List users, change roles, enable/disable accounts")
public class UserAdminController {

    private final UserAdminService userAdminService;
    private final UserSearch search;

    @GetMapping
    @Operation(summary = "List all users (newest first)", description = "With `page` (from 0) this is a search instead: `q` looks in the name and "
            + "the email, and the `X-Total-Count` header has the number of matches.")
    @ApiResponse(responseCode = "200", description = "Users")
    @ApiResponse(responseCode = "403", description = "Not an admin")
    public ResponseEntity<List<UserResponse>> list(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                   @RequestParam(required = false) Integer page,
                                                   @RequestParam(defaultValue = "20") int limit,
                                                   @RequestParam(required = false) String q,
                                                   @RequestParam(defaultValue = "true") boolean contacts,
                                                   @RequestParam(required = false) Boolean enabled,
                                                   @RequestParam(defaultValue = "NEWEST") UserSearch.Order sort) {
        boolean includeStaff = hasPermission(jwt, AdminRbac.ADMIN_USERS_READ);
        if (!includeStaff) requirePermission(jwt, AdminRbac.CUSTOMERS_READ);
        if (page == null) return ResponseEntity.ok(userAdminService.listUsers(includeStaff));
        var found = search.find(new UserSearch.Wanted(q, contacts, enabled, includeStaff), sort, page, limit);
        return ResponseEntity.ok().header("X-Total-Count", String.valueOf(found.getTotalElements())).body(found.getContent());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a user")
    @ApiResponse(responseCode = "200", description = "User")
    @ApiResponse(responseCode = "404", description = "Not found", content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public UserResponse get(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                            @PathVariable String id) {
        UserResponse user = userAdminService.getUser(id);
        requirePermission(jwt, user.role().isStaff() ? AdminRbac.ADMIN_USERS_READ : AdminRbac.CUSTOMERS_READ);
        return user;
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Change a user's role and/or enable/disable them",
            description = "Disabling a user logs them out (refresh tokens revoked) and blocks future logins. "
                    + "An admin cannot demote or disable themselves. Giving or changing staff access answers 202 with a request, "
                    + "and another super admin must approve it.")
    @ApiResponse(responseCode = "200", description = "Updated user")
    @ApiResponse(responseCode = "202", description = "Nothing changed yet: waiting for another super admin")
    @ApiResponse(responseCode = "404", description = "Not found", content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "Admin tried to demote/disable themselves",
            content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<Object> update(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                               @PathVariable String id,
                               @RequestBody UpdateUserRequest request) {
        UserResponse existing = userAdminService.getUser(id);
        String managePermission = request.role() != null || existing.role().isStaff()
                ? AdminRbac.ADMIN_USERS_MANAGE : AdminRbac.CUSTOMERS_MANAGE;
        requirePermission(jwt, managePermission);
        UserAdminService.UpdateResult result = userAdminService.updateUser(jwt.getSubject(), id, request);
        return result.request() == null ? ResponseEntity.ok(result.user()) : ResponseEntity.accepted().body(result.request());
    }

    @PostMapping("/staff")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Operation(summary = "Create a member of staff", description = "Another super admin must approve it. Then the person gets an email with "
            + "a link to choose a password. Nobody else ever knows that password.")
    public AccessRequestView createStaff(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody NewStaffRequest request) {
        requirePermission(jwt, AdminRbac.ADMIN_USERS_MANAGE);
        return userAdminService.createStaff(jwt.getSubject(), request);
    }

    @GetMapping("/access-requests")
    @Operation(summary = "List requests to give or change staff access")
    public List<AccessRequestView> accessRequests(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt,
                                                  @RequestParam(defaultValue = "PENDING") String status) {
        requirePermission(jwt, AdminRbac.ADMIN_USERS_READ);
        return userAdminService.accessRequests(status);
    }

    @PostMapping("/access-requests/{requestId}/approve")
    @Operation(summary = "Approve a staff access request", description = "Only a super admin who did not make the request, and is not its subject.")
    public AccessRequestView approve(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @PathVariable long requestId) {
        requirePermission(jwt, AdminRbac.ADMIN_USERS_MANAGE);
        return userAdminService.approve(jwt.getSubject(), requestId);
    }

    @PostMapping("/access-requests/{requestId}/reject")
    @Operation(summary = "Reject a staff access request, or take back your own")
    public AccessRequestView reject(@Parameter(hidden = true) @AuthenticationPrincipal Jwt jwt, @PathVariable long requestId) {
        requirePermission(jwt, AdminRbac.ADMIN_USERS_MANAGE);
        return userAdminService.reject(jwt.getSubject(), requestId);
    }

    private static boolean hasPermission(Jwt jwt, String permission) {
        if (jwt == null) return false;
        java.util.List<String> authorities = java.util.Optional.ofNullable(jwt.getClaimAsStringList("authorities")).orElse(java.util.List.of());
        java.util.List<String> roles = java.util.Optional.ofNullable(jwt.getClaimAsStringList("roles")).orElse(java.util.List.of());
        boolean legacyAdmin = "ADMIN".equals(jwt.getClaimAsString("role")) && roles.isEmpty() && authorities.isEmpty();
        return legacyAdmin || authorities.contains(permission);
    }

    private static void requirePermission(Jwt jwt, String permission) {
        if (!hasPermission(jwt, permission)) {
            throw new AuthException(HttpStatus.FORBIDDEN, "Required permission: " + permission);
        }
    }
}
