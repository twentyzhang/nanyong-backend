package com.nanyong.user.service;

import com.nanyong.common.jwt.JwtService;
import com.nanyong.user.domain.User;
import com.nanyong.user.domain.UserProfile;
import com.nanyong.user.id.UserIdProvider;
import com.nanyong.user.repo.UserRepository;
import com.nanyong.user.token.RefreshTokenStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class AuthServiceTest {

    // —— 内存假实现 ——
    static class InMemoryUserRepo implements UserRepository {
        final Map<String, User> byName = new HashMap<>();
        public boolean existsByUsername(String u) { return byName.containsKey(u); }
        public void save(User user) { byName.put(user.username(), user); }
        public Optional<User> findByUsername(String u) { return Optional.ofNullable(byName.get(u)); }
        public Optional<User> findById(long id) {
            return byName.values().stream().filter(u -> u.id() == id).findFirst();
        }
        public void updatePassword(long id, String newHash) {
            findById(id).ifPresent(u -> byName.put(u.username(),
                    new User(u.id(), u.username(), newHash, u.nickname())));
        }
        public Optional<UserProfile> findProfileById(long id) {
            return findById(id).map(u -> new UserProfile(
                    u.id(), u.username(), u.nickname(), java.time.Instant.EPOCH));
        }
    }

    static class InMemoryRefreshStore implements RefreshTokenStore {
        final Map<Long, String> map = new HashMap<>();
        public void save(long id, String t, Duration ttl) { map.put(id, t); }
        public Optional<String> find(long id) { return Optional.ofNullable(map.get(id)); }
        public void delete(long id) { map.remove(id); }
    }

    InMemoryUserRepo users;
    InMemoryRefreshStore store;
    JwtService jwt;
    PasswordEncoder encoder;
    AtomicLong idSeq;
    AuthService auth;

    @BeforeEach
    void setup() {
        users = new InMemoryUserRepo();
        store = new InMemoryRefreshStore();
        jwt = new JwtService("0123456789abcdef0123456789abcdef", 1800, 604800);
        encoder = new BCryptPasswordEncoder();
        idSeq = new AtomicLong(1000);
        UserIdProvider idProvider = idSeq::incrementAndGet;
        auth = new AuthService(users, store, jwt, encoder, idProvider, 604800, 86400);
    }

    @Test
    void register_creates_hashed_user() {
        long id = auth.register("alice", "pw123456");
        assertEquals(1001L, id);
        User u = users.findByUsername("alice").orElseThrow();
        assertNotEquals("pw123456", u.passwordHash(), "密码必须散列存储");
        assertTrue(encoder.matches("pw123456", u.passwordHash()));
    }

    @Test
    void register_duplicate_username_throws_409() {
        auth.register("alice", "pw123456");
        AuthException ex = assertThrows(AuthException.class, () -> auth.register("alice", "other"));
        assertEquals(409, ex.getCode());
    }

    @Test
    void login_returns_tokens_and_stores_refresh() {
        long id = auth.register("alice", "pw123456");
        TokenPair tp = auth.login("alice", "pw123456");
        assertTrue(jwt.isAccessToken(jwt.parse(tp.accessToken())));
        assertEquals(tp.refreshToken(), store.find(id).orElseThrow());
    }

    @Test
    void login_wrong_password_throws_401() {
        auth.register("alice", "pw123456");
        AuthException ex = assertThrows(AuthException.class, () -> auth.login("alice", "wrong"));
        assertEquals(401, ex.getCode());
    }

    @Test
    void login_unknown_user_throws_401() {
        AuthException ex = assertThrows(AuthException.class, () -> auth.login("ghost", "x"));
        assertEquals(401, ex.getCode());
    }

    @Test
    void refresh_returns_new_access_and_keeps_refresh_when_far_from_expiry() {
        auth.register("alice", "pw123456");
        TokenPair login = auth.login("alice", "pw123456");
        TokenPair refreshed = auth.refresh(login.refreshToken());
        assertTrue(jwt.isAccessToken(jwt.parse(refreshed.accessToken())));
        // 远未过期 → refresh 不变
        assertEquals(login.refreshToken(), refreshed.refreshToken());
    }

    @Test
    void refresh_rotates_when_near_expiry() {
        long id = auth.register("alice", "pw123456");
        // refresh 有效期仅 100s，阈值 86400 → 必然 < 阈值 → 滑动续期
        JwtService shortJwt = new JwtService("0123456789abcdef0123456789abcdef", 1800, 100);
        AuthService a2 = new AuthService(users, store, shortJwt, encoder, idSeq::incrementAndGet, 100, 86400);
        TokenPair login = a2.login("alice", "pw123456");
        TokenPair refreshed = a2.refresh(login.refreshToken());
        assertNotEquals(login.refreshToken(), refreshed.refreshToken(), "近过期应换新 refresh");
        assertEquals(refreshed.refreshToken(), store.find(id).orElseThrow());
    }

    @Test
    void refresh_rejects_token_not_in_store() {
        long id = auth.register("alice", "pw123456");
        TokenPair login = auth.login("alice", "pw123456");
        auth.logout(id); // 删掉存储的 refresh
        AuthException ex = assertThrows(AuthException.class, () -> auth.refresh(login.refreshToken()));
        assertEquals(401, ex.getCode());
    }

    @Test
    void refresh_rejects_access_token_used_as_refresh() {
        auth.register("alice", "pw123456");
        TokenPair login = auth.login("alice", "pw123456");
        AuthException ex = assertThrows(AuthException.class, () -> auth.refresh(login.accessToken()));
        assertEquals(401, ex.getCode());
    }

    @Test
    void logout_deletes_refresh() {
        long id = auth.register("alice", "pw123456");
        auth.login("alice", "pw123456");
        auth.logout(id);
        assertTrue(store.find(id).isEmpty());
    }

    @Test
    void should_changePassword_and_revoke_refresh_when_old_password_correct() {
        long id = auth.register("alice", "pw123456");
        auth.login("alice", "pw123456");
        auth.changePassword(id, "pw123456", "newpass123");
        User u = users.findById(id).orElseThrow();
        assertTrue(encoder.matches("newpass123", u.passwordHash()), "应存新密码散列");
        assertTrue(store.find(id).isEmpty(), "改密后应撤销 refresh，强制重登");
    }

    @Test
    void should_throw401_when_old_password_wrong() {
        long id = auth.register("alice", "pw123456");
        AuthException ex = assertThrows(AuthException.class,
                () -> auth.changePassword(id, "wrong", "newpass123"));
        assertEquals(401, ex.getCode());
        assertEquals("bad credentials", ex.getMessage());
    }

    @Test
    void should_throw401_when_user_not_found_on_change_password() {
        AuthException ex = assertThrows(AuthException.class,
                () -> auth.changePassword(999L, "x", "newpass123"));
        assertEquals(401, ex.getCode());
        assertEquals("user not found", ex.getMessage());
    }

    @Test
    void should_return_profile_when_user_exists() {
        long id = auth.register("alice", "pw123456");
        UserProfile p = auth.getProfile(id);
        assertEquals(id, p.id());
        assertEquals("alice", p.username());
        assertEquals("用户" + id, p.nickname());
    }

    @Test
    void should_throw404_when_profile_user_not_found() {
        AuthException ex = assertThrows(AuthException.class, () -> auth.getProfile(999L));
        assertEquals(404, ex.getCode());
    }
}
