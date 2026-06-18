package com.nanyong.user.repo;

import com.nanyong.user.domain.User;
import com.nanyong.user.domain.UserProfile;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public class JdbcUserRepository implements UserRepository {

    private static final RowMapper<UserProfile> PROFILE_MAPPER = (rs, n) -> new UserProfile(
            rs.getLong("id"),
            rs.getString("username"),
            rs.getString("nickname"),
            rs.getTimestamp("created_at").toInstant());

    private static final RowMapper<User> MAPPER = (rs, n) -> new User(
            rs.getLong("id"),
            rs.getString("username"),
            rs.getString("password_hash"),
            rs.getString("nickname"));

    private final JdbcTemplate jdbc;

    public JdbcUserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean existsByUsername(String username) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(1) FROM users WHERE username = ? AND deleted = 0", Integer.class, username);
        return n != null && n > 0;
    }

    @Override
    public void save(User user) {
        jdbc.update("INSERT INTO users(id, username, password_hash, nickname) VALUES (?,?,?,?)",
                user.id(), user.username(), user.passwordHash(), user.nickname());
    }

    @Override
    public Optional<User> findByUsername(String username) {
        try {
            return Optional.ofNullable(jdbc.queryForObject(
                    "SELECT id, username, password_hash, nickname FROM users WHERE username = ? AND deleted = 0",
                    MAPPER, username));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    @Override
    public Optional<User> findById(long id) {
        try {
            return Optional.ofNullable(jdbc.queryForObject(
                    "SELECT id, username, password_hash, nickname FROM users WHERE id = ? AND deleted = 0",
                    MAPPER, id));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }

    @Override
    /** 直接存入调用方传来的散列；编码由 Service 层负责，勿在此再 encode（防双重编码）。 */
    public void updatePassword(long userId, String newHash) {
        jdbc.update("UPDATE users SET password_hash = ? WHERE id = ? AND deleted = 0", newHash, userId);
    }

    @Override
    public Optional<UserProfile> findProfileById(long userId) {
        try {
            return Optional.ofNullable(jdbc.queryForObject(
                    "SELECT id, username, nickname, created_at FROM users WHERE id = ? AND deleted = 0",
                    PROFILE_MAPPER, userId));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        }
    }
}
