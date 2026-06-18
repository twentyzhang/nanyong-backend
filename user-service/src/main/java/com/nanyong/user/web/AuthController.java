package com.nanyong.user.web;

import com.nanyong.common.api.Result;
import com.nanyong.user.domain.UserProfile;
import com.nanyong.user.service.AuthService;
import com.nanyong.user.service.TokenPair;
import com.nanyong.user.web.dto.AuthDtos.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public Result<RegisterResponse> register(@Valid @RequestBody RegisterRequest req) {
        long id = authService.register(req.username(), req.password());
        return Result.ok(new RegisterResponse(id));
    }

    @PostMapping("/login")
    public Result<TokenResponse> login(@Valid @RequestBody LoginRequest req) {
        TokenPair tp = authService.login(req.username(), req.password());
        return Result.ok(new TokenResponse(tp.accessToken(), tp.refreshToken()));
    }

    @PostMapping("/refresh")
    public Result<TokenResponse> refresh(@Valid @RequestBody RefreshRequest req) {
        TokenPair tp = authService.refresh(req.refreshToken());
        return Result.ok(new TokenResponse(tp.accessToken(), tp.refreshToken()));
    }

    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader("X-User-Id") long userId) {
        authService.logout(userId);
        return Result.ok(null);
    }

    @GetMapping("/me")
    public Result<UserProfileResponse> me(@RequestHeader("X-User-Id") long userId) {
        UserProfile p = authService.getProfile(userId);
        return Result.ok(new UserProfileResponse(p.id(), p.username(), p.nickname(), p.createdAt()));
    }

    @PostMapping("/password")
    public Result<Void> changePassword(@RequestHeader("X-User-Id") long userId,
                                       @Valid @RequestBody ChangePasswordRequest req) {
        authService.changePassword(userId, req.oldPassword(), req.newPassword());
        return Result.ok(null);
    }
}
