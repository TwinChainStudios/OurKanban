package com.twinchainstudios.ourkanban.service.auth;

import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.repository.auth.UserRepository;
import io.jsonwebtoken.Claims;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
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
    private final UserRepository userRepository;

    public TokenAuthenticator(JwtService jwtService, UserRepository userRepository) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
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
            Claims claims = jwtService.parseClaims(token); // throws if forged or expired
            Long userId = Long.valueOf(claims.getSubject());
            Integer version = claims.get(JwtService.VERSION_CLAIM, Integer.class);

            Optional<User> user = userRepository.findById(userId);
            if (user.isEmpty() || version == null || version != user.get().getTokenVersion()) {
                return Optional.empty(); // user gone, or token revoked by a password change
            }
            UserPrincipal principal = new UserPrincipal(user.get());
            if (!principal.isEnabled()) {
                return Optional.empty();
            }
            return Optional.of(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        } catch (Exception e) {
            return Optional.empty();
        }
    }
}
