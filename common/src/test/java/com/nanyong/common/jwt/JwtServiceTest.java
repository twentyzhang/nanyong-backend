package com.nanyong.common.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef"; // 32 bytes

    private JwtService service(long accessTtl, long refreshTtl) {
        return new JwtService(SECRET, accessTtl, refreshTtl);
    }

    @Test
    void access_token_round_trips_with_claims() {
        JwtService jwt = service(1800, 604800);
        String token = jwt.generateAccessToken(42L, "alice");
        Claims c = jwt.parse(token);
        assertEquals("42", c.getSubject());
        assertEquals("alice", c.get("username"));
        assertEquals("access", c.get("type"));
        assertTrue(jwt.isAccessToken(c));
        assertEquals(42L, jwt.getUserId(c));
    }

    @Test
    void refresh_token_has_type_and_jti() {
        JwtService jwt = service(1800, 604800);
        String token = jwt.generateRefreshToken(7L);
        Claims c = jwt.parse(token);
        assertEquals("7", c.getSubject());
        assertEquals("refresh", c.get("type"));
        assertNotNull(c.getId(), "refresh 应带 jti");
        assertFalse(jwt.isAccessToken(c));
    }

    @Test
    void expired_token_is_rejected() {
        JwtService jwt = service(-1, -1); // 立即过期
        String token = jwt.generateAccessToken(1L, "bob");
        assertThrows(JwtException.class, () -> jwt.parse(token));
    }

    @Test
    void tampered_token_is_rejected() {
        JwtService jwt = service(1800, 604800);
        String token = jwt.generateAccessToken(1L, "bob");
        String tampered = token.substring(0, token.length() - 2) + "xx";
        assertThrows(JwtException.class, () -> jwt.parse(tampered));
    }

    @Test
    void token_signed_with_other_secret_is_rejected() {
        String token = service(1800, 604800).generateAccessToken(1L, "bob");
        JwtService other = new JwtService("ffffffffffffffffffffffffffffffff", 1800, 604800);
        assertThrows(JwtException.class, () -> other.parse(token));
    }

    @Test
    void remaining_seconds_is_positive_for_fresh_token() {
        JwtService jwt = service(1800, 604800);
        Claims c = jwt.parse(jwt.generateRefreshToken(1L));
        assertTrue(jwt.remainingSeconds(c) > 1700);
    }
}
