package org.elibanking.authservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.elibanking.authservice.entity.Role;

/** A new member of staff. They choose their own password with the link of the invitation email. */
public record NewStaffRequest(
        @Schema(example = "Grace Bello")
        @NotBlank(message = "Full name is required") @Size(max = 100)
        @Pattern(regexp = RegisterRequest.NAME_REGEX, message = "Enter only the name")
        String fullName,

        @Schema(example = "grace@example.com")
        @NotBlank(message = "Email is required") @Email(message = "Invalid email format") @Size(max = 255)
        String email,

        @NotNull(message = "Role is required") Role role
) {
}
