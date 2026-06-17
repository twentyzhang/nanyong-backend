package com.nanyong.user.web;

import com.nanyong.common.api.Result;
import com.nanyong.user.service.AuthException;
import com.nanyong.user.service.AuthService;
import com.nanyong.user.service.TokenPair;
import com.nanyong.user.web.dto.AuthDtos.*;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public Result<RegisterResponse> register(@RequestBody RegisterRequest req) {
        try {
            long id = authService.register(req.username(), req.password());
            return Result.ok(new RegisterResponse(id));
        } catch (AuthException e) {
            return Result.fail(e.getCode(), e.getMessage());
        }
    }

    @PostMapping("/login")
    public Result<TokenResponse> login(@RequestBody LoginRequest req) {
        try {
            TokenPair tp = authService.login(req.username(), req.password());
            return Result.ok(new TokenResponse(tp.accessToken(), tp.refreshToken()));
        } catch (AuthException e) {
            return Result.fail(e.getCode(), e.getMessage());
        }
    }

    @PostMapping("/refresh")
    public Result<TokenResponse> refresh(@RequestBody RefreshRequest req) {
        try {
            TokenPair tp = authService.refresh(req.refreshToken());
            return Result.ok(new TokenResponse(tp.accessToken(), tp.refreshToken()));
        } catch (AuthException e) {
            return Result.fail(e.getCode(), e.getMessage());
        }
    }

    @PostMapping("/logout")
    public Result<Void> logout(@RequestHeader("X-User-Id") long userId) {
        authService.logout(userId);
        return Result.ok(null);
    }

    @GetMapping("/me")
    public Result<Map<String, Object>> me(@RequestHeader("X-User-Id") long userId) {
        return Result.ok(Map.of("userId", userId));
    }
}
