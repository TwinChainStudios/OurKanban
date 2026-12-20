package com.twinchainstudios.ourkanban.service.auth;

import com.twinchainstudios.ourkanban.service.auth.user.CustomUserDetailsService;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Turns a JWT into a Spring Security Authentication. Shared by the HTTP filter and the
 * STOMP channel interceptor so both transports validate tokens the same way.
 */
@Component
public class TokenAuthenticator {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final CustomUserDetailsService userDetailsService;

    public TokenAuthenticator(JwtService jwtService, CustomUserDetailsService userDetailsService) {
        this.jwtService = jwtService;
        this.userDetailsService = userDetailsService;
    }

    /** Accepts a raw "Authorization" header value ("Bearer <jwt>"). Empty if missing or invalid. */
    public Optional<UsernamePasswordAuthenticationToken> authenticateHeader(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith(BEARER_PREFIX)) {
            return Optional.empty();
        }
        return authenticate(authorizationHeader.substring(BEARER_PREFIX.length()));
    }

    public Optional<UsernamePasswordAuthenticationToken> authenticate(String token) {
        try {
            // extractUsername verifies the signature and expiry, and throws if either fails.
            String username = jwtService.extractUsername(token);
            if (username == null) {
                return Optional.empty();
            }
            UserDetails user = userDetailsService.loadUserByUsername(username);
            if (!jwtService.isTokenValid(token, user.getUsername())) {
                return Optional.empty();
            }
            return Optional.of(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
        } catch (Exception e) {
            return Optional.empty();
        }
    }
}
