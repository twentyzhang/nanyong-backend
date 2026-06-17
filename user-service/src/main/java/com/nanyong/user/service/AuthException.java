package com.nanyong.user.service;

/** 带业务码的认证异常（401 凭证错误、409 用户名占用等）。 */
public class AuthException extends RuntimeException {
    private final int code;

    public AuthException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
