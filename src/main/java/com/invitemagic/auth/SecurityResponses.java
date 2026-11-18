package com.invitemagic.auth;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.json.JsonMapper;
import java.util.Map;
import java.io.IOException;

final class SecurityResponses {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SecurityResponses() {}
    static void write(HttpServletRequest request, HttpServletResponse response, int status, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setHeader("Cache-Control", "private, no-store");
        if (status == 401) response.setHeader("WWW-Authenticate", "Bearer");
        var locale = CustomerMessages.locale(request);
        if (locale.getLanguage().equals("hi")) response.setCharacterEncoding("UTF-8");
        response.getWriter().write(JSON.writeValueAsString(Map.of("status", status,
                "detail", CustomerMessages.detail(detail, locale))));
    }
}
