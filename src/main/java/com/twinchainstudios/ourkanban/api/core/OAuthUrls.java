package com.twinchainstudios.ourkanban.api.core;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;

/**
 * Public addresses used by the OAuth flow. They come from configuration, never from the
 * Host header; the header only chooses between the site's two configured names, because
 * clients require the documents to match the exact URL they were given.
 */
@Component
public class OAuthUrls {

    public static final String RESOURCE_METADATA = "/.well-known/oauth-protected-resource";
    public static final String MCP = "/api/v1/mcp";
    public static final String DEFAULT_SCOPE = "read write";

    private final String site;
    private final String www;

    public OAuthUrls(@Value("${app.frontend-url}") String site, @Value("${app.frontend-url-www}") String www) {
        this.site = trim(site);
        this.www = trim(www);
    }

    /** The site's address, which is also the OAuth issuer. */
    public String base(HttpServletRequest request) {
        return request.getServerName().equalsIgnoreCase(URI.create(www).getHost()) ? www : site;
    }

    /** Whether this is the MCP server's address, under either name. */
    public boolean isMcp(String resource) {
        String r = trim(resource);
        return r.equals(site + MCP) || r.equals(www + MCP);
    }

    /** Whether this is the whole public API or the site itself, under either name. */
    public boolean isApi(String resource) {
        String r = trim(resource);
        return r.equals(site) || r.equals(www) || r.equals(site + "/api/v1") || r.equals(www + "/api/v1");
    }

    /** On a 401 from the MCP server, tells the client where to start signing in (RFC 9728). */
    public void challenge(HttpServletRequest request, HttpServletResponse response, boolean invalidToken) {
        if (!isMcpPath(request)) return;
        response.setHeader("WWW-Authenticate", "Bearer " + (invalidToken ? "error=\"invalid_token\", " : "")
                + "resource_metadata=\"" + base(request) + RESOURCE_METADATA + MCP + "\", scope=\"" + DEFAULT_SCOPE + "\"");
    }

    public static boolean isMcpPath(HttpServletRequest request) {
        return ApiPaths.path(request).equals(ApiPaths.PREFIX + "/mcp");
    }

    private static String trim(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
