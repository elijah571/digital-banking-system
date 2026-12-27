package org.elibanking.authservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record VerifyEmailRequest(
        @Schema(example = "alice@example.com") @NotBlank @Email String email,
        @Schema(description = "The 6 digits from the email", example = "123456") @NotNull @Pattern(regexp = "[0-9]{6}") String code) {
}
