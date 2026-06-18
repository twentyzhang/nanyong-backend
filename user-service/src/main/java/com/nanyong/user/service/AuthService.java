package com.nanyong.user.service;

import com.nanyong.common.jwt.JwtService;
import com.nanyong.user.domain.User;
import com.nanyong.user.domain.UserProfile;
import com.nanyong.user.id.UserIdProvider;
import com.nanyong.user.repo.UserRepository;
import com.nanyong.user.token.RefreshTokenStore;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;

/** 普通类（非 @Service），由 AuthConfig 以 @Bean + @Value 装配，便于注入配置的 ttl/阈值。 */
public class AuthService {

    private final UserRepository users;
    private final RefreshTokenStore refreshStore;
    private final JwtService jwt;
    private final PasswordEncoder encoder;
    private final UserIdProvider idProvider;
    private final long refreshTtlSeconds;
    private final long renewThresholdSeconds;

    public AuthService(UserRepository users, RefreshTokenStore refreshStore, JwtService jwt,
                       PasswordEncoder encoder, UserIdProvider idProvider,
                       long refreshTtlSeconds, long renewThresholdSeconds) {
        this.users = users;
        this.refreshStore = refreshStore;
        this.jwt = jwt;
        this.encoder = encoder;
        this.idProvider = idProvider;
        this.refreshTtlSeconds = refreshTtlSeconds;
        this.renewThresholdSeconds = renewThresholdSeconds;
    }

    public long register(String username, String rawPassword) {
        if (users.existsByUsername(username)) {
            throw new AuthException(409, "username already taken");
        }
        long userId = idProvider.nextUserId();
        String hash = encoder.encode(rawPassword);
        users.save(new User(userId, username, hash, "用户" + userId));
        return userId;
    }

    public TokenPair login(String username, String rawPassword) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new AuthException(401, "bad credentials"));
        if (!encoder.matches(rawPassword, user.passwordHash())) {
            throw new AuthException(401, "bad credentials");
        }
        String access = jwt.generateAccessToken(user.id(), user.username());
        String refresh = jwt.generateRefreshToken(user.id());
        refreshStore.save(user.id(), refresh, Duration.ofSeconds(refreshTtlSeconds));
        return new TokenPair(access, refresh);
    }

    public TokenPair refresh(String refreshToken) {
        Claims claims;
        try {
            claims = jwt.parse(refreshToken);
        } catch (JwtException e) {
            throw new AuthException(401, "invalid refresh token");
        }
        if (jwt.isAccessToken(claims)) {
            throw new AuthException(401, "not a refresh token");
        }
        long userId = jwt.getUserId(claims);
        String stored = refreshStore.find(userId)
                .orElseThrow(() -> new AuthException(401, "refresh token revoked"));
        if (!stored.equals(refreshToken)) {
            throw new AuthException(401, "refresh token mismatch");
        }

        String username = users.findById(userId)
                .map(User::username)
                .orElseThrow(() -> new AuthException(401, "user not found"));
        String newAccess = jwt.generateAccessToken(userId, username);
        String resultRefresh = refreshToken;
        // 近过期则滑动续期
        if (jwt.remainingSeconds(claims) < renewThresholdSeconds) {
            resultRefresh = jwt.generateRefreshToken(userId);
            refreshStore.save(userId, resultRefresh, Duration.ofSeconds(refreshTtlSeconds));
        }
        return new TokenPair(newAccess, resultRefresh);
    }

    public void logout(long userId) {
        refreshStore.delete(userId);
    }

    public UserProfile getProfile(long userId) {
        return users.findProfileById(userId)
                .orElseThrow(() -> new AuthException(404, "user not found"));
    }

    public void changePassword(long userId, String oldRawPassword, String newRawPassword) {
        User user = users.findById(userId)
                .orElseThrow(() -> new AuthException(401, "user not found"));
        if (!encoder.matches(oldRawPassword, user.passwordHash())) {
            throw new AuthException(401, "bad credentials");
        }
        users.updatePassword(userId, encoder.encode(newRawPassword));
        refreshStore.delete(userId);
    }
}
