package com.twinchainstudios.ourkanban.configuration;

import com.twinchainstudios.ourkanban.api.service.SessionTracker;
import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.service.auth.TokenAuthenticator;
import org.springframework.beans.factory.annotation.Autowired;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final TokenAuthenticator tokenAuthenticator;

    /** Records browser sessions for GET /v1/me/sessions. Optional so tests can build the filter alone. */
    @Autowired(required = false)
    private SessionTracker sessionTracker;

    public JwtAuthenticationFilter(TokenAuthenticator tokenAuthenticator) {
        this.tokenAuthenticator = tokenAuthenticator;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            // An invalid or missing token leaves the context unauthenticated;
            // authorizeHttpRequests then answers 401 for protected routes.
            tokenAuthenticator.authenticateHeader(request.getHeader("Authorization")).ifPresent(auth -> {
                auth.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(auth);
                if (sessionTracker != null && auth.getPrincipal() instanceof UserPrincipal p) {
                    sessionTracker.seen(p.getId(), 0, request.getHeader("Authorization").substring(7), request);
                }
            });
        }
        filterChain.doFilter(request, response);
    }
}
