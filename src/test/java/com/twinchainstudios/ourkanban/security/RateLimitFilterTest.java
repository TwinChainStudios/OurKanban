package com.twinchainstudios.ourkanban.security;

import com.twinchainstudios.ourkanban.configuration.RateLimitFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTest {

    private final RateLimitFilter filter = new RateLimitFilter();

    private int call(String method, String path, String remoteAddr, String realIp) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest(method, path);
        req.setRemoteAddr(remoteAddr);
        if (realIp != null) req.addHeader("X-Real-IP", realIp);
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        return res.getStatus();
    }

    @Test
    void eleventhLoginInAMinuteIsRejected() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(call("POST", "/auth/login", "203.0.113.7", null)).isEqualTo(200);
        }
        assertThat(call("POST", "/auth/login", "203.0.113.7", null)).isEqualTo(429);
        // A different client is not affected.
        assertThat(call("POST", "/auth/login", "203.0.113.8", null)).isEqualTo(200);
    }

    @Test
    void unlimitedPathsAreNeverBlocked() throws Exception {
        for (int i = 0; i < 50; i++) {
            assertThat(call("GET", "/workgroups/mine", "203.0.113.9", null)).isEqualTo(200);
        }
    }

    @Test
    void realIpHeaderIsOnlyTrustedFromThePrivateNetwork() throws Exception {
        // Behind nginx (private peer): each X-Real-IP gets its own bucket.
        for (int i = 0; i < 5; i++) {
            assertThat(call("POST", "/auth/register", "172.18.0.3", "198.51.100." + i)).isEqualTo(200);
        }
        // From the internet, a spoofed header doesn't help: all count as the same peer.
        for (int i = 0; i < 5; i++) {
            call("POST", "/auth/register", "203.0.113.50", "198.51.100." + (100 + i));
        }
        assertThat(call("POST", "/auth/register", "203.0.113.50", "198.51.100.200")).isEqualTo(429);
    }
}
