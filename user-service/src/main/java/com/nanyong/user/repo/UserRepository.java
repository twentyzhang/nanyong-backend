package com.nanyong.user.repo;

import com.nanyong.user.domain.User;

import java.util.Optional;

public interface UserRepository {
    boolean existsByUsername(String username);
    void save(User user);
    Optional<User> findByUsername(String username);
    Optional<User> findById(long id);
    void updatePassword(long userId, String newHash);
}
