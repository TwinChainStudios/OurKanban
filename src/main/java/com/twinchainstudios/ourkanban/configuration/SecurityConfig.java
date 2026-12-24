package com.twinchainstudios.ourkanban.configuration;

import com.twinchainstudios.ourkanban.api.core.ApiKeyAuthFilter;
import com.twinchainstudios.ourkanban.api.core.ApiPaths;
import com.twinchainstudios.ourkanban.api.core.ApiRequestFilter;
import com.twinchainstudios.ourkanban.api.core.IdempotencyFilter;
import com.twinchainstudios.ourkanban.api.core.OAuthTokenFilter;
import com.twinchainstudios.ourkanban.api.core.OAuthUrls;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final RateLimitFilter rateLimitFilter;
    private final ApiKeyAuthFilter apiKeyAuthFilter;
    private final ApiRequestFilter apiRequestFilter;
    private final IdempotencyFilter idempotencyFilter;
    private final OAuthTokenFilter oauthTokenFilter;
    private final OAuthUrls oauthUrls;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter, RateLimitFilter rateLimitFilter,
                          ApiKeyAuthFilter apiKeyAuthFilter, ApiRequestFilter apiRequestFilter,
                          IdempotencyFilter idempotencyFilter, OAuthTokenFilter oauthTokenFilter, OAuthUrls oauthUrls) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.rateLimitFilter = rateLimitFilter;
        this.apiKeyAuthFilter = apiKeyAuthFilter;
        this.apiRequestFilter = apiRequestFilter;
        this.idempotencyFilter = idempotencyFilter;
        this.oauthTokenFilter = oauthTokenFilter;
        this.oauthUrls = oauthUrls;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            // Stateless JWT in the Authorization header, no cookies: CSRF does not apply.
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e -> e.authenticationEntryPoint((request, response, ex) -> {
                // The public API answers with problem details; the web app's endpoints keep a bare 401.
                if (ApiPaths.isApi(request)) {
                    oauthUrls.challenge(request, response, false);
                    ApiPaths.problem(response, 401, "unauthenticated", "Missing, expired or revoked token");
                } else {
                    new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED).commence(request, response, ex);
                }
            }))
            .authorizeHttpRequests(auth -> auth
                // Only the endpoints that must work before logging in are public.
                .requestMatchers("/", "/error",
                        "/auth/register", "/auth/login", "/auth/login/google", "/auth/verify-email").permitAll()
                // Uploaded files are loaded by img tags, which cannot send the JWT.
                .requestMatchers("/uploads/**").permitAll()
                // The SockJS handshake is public; the STOMP CONNECT frame is authenticated
                // by JwtChannelInterceptor.
                .requestMatchers("/ws", "/ws/**").permitAll()
                // Public API: discovery endpoints, calendar feeds and signed file links
                // authenticate with their own token, or need none.
                .requestMatchers("/v1", "/v1/", "/v1/openapi.json", "/v1/health", "/v1/changelog",
                        "/v1/webhooks/event-types", "/v1/projects/*/calendar.ics", "/v1/files/*/content",
                        "/v1/projects/*/themes/*/download").permitAll()
                .requestMatchers(HttpMethod.PUT, "/v1/files/uploads/*").permitAll()
                // OAuth: the client proves itself with a code, a refresh token or nothing at all.
                // Approving a connection (/v1/oauth/authorize) does need a signed-in user.
                .requestMatchers("/v1/oauth/token", "/v1/oauth/register", "/v1/oauth/revoke", "/.well-known/**").permitAll()
                .anyRequest().authenticated()
            )
            .addFilterBefore(apiKeyAuthFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(oauthTokenFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterAfter(apiRequestFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterAfter(idempotencyFilter, ApiRequestFilter.class);

        return http.build();
    }
}
