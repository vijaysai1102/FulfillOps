package com.fulfillops.identity;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class IdentityDtos {

    /** BCrypt ignores everything after 72 bytes, so longer passwords are refused instead of truncated. */
    private static final int MAX_PASSWORD_LENGTH = 72;
    private static final int MIN_PASSWORD_LENGTH = 10;

    private IdentityDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = MIN_PASSWORD_LENGTH, max = MAX_PASSWORD_LENGTH) String password,
            @NotBlank @Size(max = 120) String fullName) {
    }

    public record LoginRequest(@NotBlank String email, @NotBlank @Size(max = MAX_PASSWORD_LENGTH) String password) {
    }

    public record RefreshRequest(@NotBlank String refreshToken) {
    }

    public record UpdateProfileRequest(@NotBlank @Size(max = 120) String fullName) {
    }

    public record ChangePasswordRequest(
            @NotBlank String currentPassword,
            @NotBlank @Size(min = MIN_PASSWORD_LENGTH, max = MAX_PASSWORD_LENGTH) String newPassword) {
    }

    public record UpdateRolesRequest(@NotEmpty Set<@NotBlank String> roles) {
    }

    public record UpdateStatusRequest(@NotNull Boolean enabled) {
    }

    public record TokenResponse(String accessToken, String refreshToken, String tokenType, long expiresInSeconds,
                                UserResponse user) {
    }

    public record UserResponse(UUID id, String email, String fullName, boolean enabled, List<String> roles,
                               List<String> permissions, Instant createdAt) {

        static UserResponse from(User user) {
            return new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.isEnabled(),
                    user.roleNames(), user.permissions(), user.getCreatedAt());
        }
    }

    public record RoleResponse(String name, String description, Set<String> permissions) {
    }
}
