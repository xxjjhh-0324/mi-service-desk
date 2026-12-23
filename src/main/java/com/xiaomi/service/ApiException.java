package com.xiaomi.service;

/**
 * 业务异常：带业务错误码与 HTTP 状态码，由 web 层统一转成 JSON。
 */
public class ApiException extends RuntimeException {

    private final int code;
    private final int httpStatus;

    public ApiException(int code, int httpStatus, String message) {
        super(message);
        this.code = code;
        this.httpStatus = httpStatus;
    }

    public int getCode() {
        return code;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public static ApiException badRequest(String message) {
        return new ApiException(1001, 400, message);
    }

    public static ApiException unauthorized(String message) {
        return new ApiException(1002, 401, message);
    }

    public static ApiException forbidden(String message) {
        return new ApiException(1003, 403, message);
    }

    public static ApiException notFound(String message) {
        return new ApiException(1004, 404, message);
    }

    public static ApiException conflict(String message) {
        return new ApiException(1005, 409, message);
    }
}