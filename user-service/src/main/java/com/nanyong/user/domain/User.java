package com.nanyong.user.domain;

public record User(long id, String username, String passwordHash, String nickname) {
}
