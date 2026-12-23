package com.xiaomi.web;

import com.xiaomi.model.ApiResponse;
import com.xiaomi.infra.Json;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * 统一的 JSON 输出。
 */
public final class JsonWriter {

    private JsonWriter() {
    }

    public static void write(HttpServletResponse response, int status, ApiResponse<?> body) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        Json.mapper().writeValue(response.getWriter(), body);
    }

    public static void ok(HttpServletResponse response, Object data) throws IOException {
        write(response, HttpServletResponse.SC_OK, ApiResponse.ok(data));
    }
}