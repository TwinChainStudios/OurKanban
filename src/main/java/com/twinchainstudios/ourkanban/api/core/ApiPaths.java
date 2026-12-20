package com.twinchainstudios.ourkanban.api.core;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;

public final class ApiPaths {
    private ApiPaths() {}

    /** The backend sees /v1/... (nginx strips the public /api prefix). */
    public static final String PREFIX = "/v1";

    public static String path(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    public static boolean isApi(HttpServletRequest request) {
        String p = path(request);
        return p.equals(PREFIX) || p.startsWith(PREFIX + "/");
    }

    public static void problem(HttpServletResponse response, int status, String code, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.setCharacterEncoding("UTF-8");
        String safe = detail.replace("\\", "\\\\").replace("\"", "\\\"");
        response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"" + ApiProblemHandler.title(status)
                + "\",\"status\":" + status + ",\"code\":\"" + code + "\",\"detail\":\"" + safe + "\"}");
    }

    /** Same trust rule as RateLimitFilter: X-Real-IP only from a private (proxy) peer. */
    public static String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Real-IP");
        if (forwarded != null && !forwarded.isBlank() && isPrivate(remote)) return forwarded.trim();
        return remote;
    }

    private static boolean isPrivate(String ip) {
        try {
            InetAddress a = InetAddress.getByName(ip);
            return a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
