package com.nanyong.user.web.dto;

public class AuthDtos {
    public record RegisterRequest(String username, String password) {}
    public record LoginRequest(String username, String password) {}
    public record RefreshRequest(String refreshToken) {}
    public record TokenResponse(String accessToken, String refreshToken) {}
    public record RegisterResponse(long userId) {}
}
