package com.xiaomi.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.xiaomi.infra.Json;
import com.xiaomi.model.ApiResponse;
import com.xiaomi.service.ApiException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

/**
 * 所有 API Servlet 的父类：把异常统一转成 JSON，避免每个 Servlet 重复 try/catch。
 */
public abstract class ApiServlet extends HttpServlet {

    private static final Logger log = LoggerFactory.getLogger(ApiServlet.class);

    @FunctionalInterface
    protected interface ApiAction {
        void run() throws IOException;
    }

    protected void handle(HttpServletResponse response, ApiAction action) {
        try {
            action.run();
        } catch (ApiException e) {
            writeError(response, e.httpStatus(), e.getCode(), e.getMessage());
        } catch (JsonProcessingException e) {
            writeError(response, 400, 1001, "请求体不是合法 JSON");
        } catch (Exception e) {
            log.error("接口处理失败", e);
            writeError(response, 500, 1007, "服务端错误");
        }
    }

    protected <T> T readBody(HttpServletRequest request, Class<T> type) throws IOException {
        T value = Json.mapper().readValue(request.getInputStream(), type);
        if (value == null) {
            throw ApiException.badRequest("请求体不能为空");
        }
        return value;
    }

    private void writeError(HttpServletResponse response, int status, int code, String message) {
        if (response.isCommitted()) {
            return;
        }
        try {
            JsonWriter.write(response, status, ApiResponse.error(code, message, null));
        } catch (IOException e) {
            log.warn("写错误响应失败：{}", e.getMessage());
        }
    }
}