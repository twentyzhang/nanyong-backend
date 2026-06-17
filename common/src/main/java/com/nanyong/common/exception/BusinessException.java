package com.nanyong.common.exception;

/** 统一业务异常，携带业务错误码（见 dev-rules.md 错误码定义）。 */
public class BusinessException extends RuntimeException {
    private final int code;

    public BusinessException(int code, String message) {
        super(message);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
