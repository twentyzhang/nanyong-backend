package com.nanyong.user.domain;

import java.time.Instant;

/** /me 展示用资料投影（不含密码散列）。 */
public record UserProfile(long id, String username, String nickname, Instant createdAt) {
}
