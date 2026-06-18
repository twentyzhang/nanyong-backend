package com.nanyong.user.web.dto;

import jakarta.validation.constraints.NotBlank;
import java.time.Instant;

public class AuthDtos {
    public record RegisterRequest(
            @NotBlank(message = "username must not be blank") String username,
            @NotBlank(message = "password must not be blank") String password) {}

    public record LoginRequest(
            @NotBlank(message = "username must not be blank") String username,
            @NotBlank(message = "password must not be blank") String password) {}

    public record RefreshRequest(
            @NotBlank(message = "refreshToken must not be blank") String refreshToken) {}

    public record TokenResponse(String accessToken, String refreshToken) {}

    public record RegisterResponse(long userId) {}

    public record ChangePasswordRequest(
            @NotBlank(message = "oldPassword must not be blank") String oldPassword,
            @NotBlank(message = "newPassword must not be blank") String newPassword) {}

    public record UserProfileResponse(long id, String username, String nickname, Instant createdAt) {}
}
