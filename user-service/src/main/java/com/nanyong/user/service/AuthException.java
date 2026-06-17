package com.nanyong.user.service;

import com.nanyong.common.exception.BusinessException;

/** 认证相关业务异常（401 凭证错误、409 用户名占用等），统一继承 BusinessException。 */
public class AuthException extends BusinessException {
    public AuthException(int code, String message) {
        super(code, message);
    }
}
