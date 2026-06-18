package com.nanyong.user.repo;

import com.nanyong.user.domain.User;
import com.nanyong.user.domain.UserProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@JdbcTest
@Import(JdbcUserRepository.class)
@TestPropertySource(properties = "spring.sql.init.mode=never")
class JdbcUserRepositoryTest {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    JdbcUserRepository repo;

    @BeforeEach
    void setup() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS users (" +
                "id BIGINT PRIMARY KEY, username VARCHAR(64) NOT NULL UNIQUE, " +
                "password_hash VARCHAR(100) NOT NULL, nickname VARCHAR(64), " +
                "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, " +
                "updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, " +
                "deleted TINYINT NOT NULL DEFAULT 0)");
        jdbc.update("DELETE FROM users");
    }

    @Test
    void save_then_find_by_username() {
        repo.save(new User(100L, "alice", "hash1", "Alice"));
        Optional<User> found = repo.findByUsername("alice");
        assertTrue(found.isPresent());
        assertEquals(100L, found.get().id());
        assertEquals("hash1", found.get().passwordHash());
    }

    @Test
    void save_then_find_by_id() {
        repo.save(new User(200L, "carol", "h", "Carol"));
        assertEquals("carol", repo.findById(200L).orElseThrow().username());
    }

    @Test
    void exists_by_username() {
        assertFalse(repo.existsByUsername("bob"));
        repo.save(new User(101L, "bob", "h", null));
        assertTrue(repo.existsByUsername("bob"));
    }

    @Test
    void find_missing_returns_empty() {
        assertTrue(repo.findByUsername("ghost").isEmpty());
        assertTrue(repo.findById(999L).isEmpty());
    }

    @Test
    void update_password_changes_hash() {
        repo.save(new User(300L, "dave", "oldhash", "Dave"));
        repo.updatePassword(300L, "newhash");
        assertEquals("newhash", repo.findById(300L).orElseThrow().passwordHash());
    }

    @Test
    void find_profile_returns_fields_without_hash() {
        repo.save(new User(400L, "erin", "secret-hash", "Erin"));
        UserProfile p = repo.findProfileById(400L).orElseThrow();
        assertEquals(400L, p.id());
        assertEquals("erin", p.username());
        assertEquals("Erin", p.nickname());
        Instant now = Instant.now();
        assertTrue(p.createdAt().isAfter(now.minusSeconds(3600))
                        && p.createdAt().isBefore(now.plusSeconds(3600)),
                "createdAt 应为接近当前时间的真实时间戳（防列映射错配）");
    }
}
