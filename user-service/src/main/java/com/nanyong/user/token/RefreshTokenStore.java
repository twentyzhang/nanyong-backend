package com.nanyong.user.token;

import java.time.Duration;
import java.util.Optional;

/** 每个用户保存一个有效 refresh token（单设备会话）。 */
public interface RefreshTokenStore {
    void save(long userId, String refreshToken, Duration ttl);
    Optional<String> find(long userId);
    void delete(long userId);
}
