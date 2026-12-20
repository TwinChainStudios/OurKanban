package com.twinchainstudios.ourkanban.service.auth;

import com.twinchainstudios.ourkanban.model.auth.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * Issues and parses JWTs.
 *
 * The subject is the user's id (stable across renames, so an old token can never
 * authenticate someone who later takes the same username), and the "ver" claim is the
 * user's tokenVersion, which TokenAuthenticator compares against the database.
 */
@Service
public class JwtService {

    static final String VERSION_CLAIM = "ver";
    /** Display-only: the frontend reads it to show who is logged in. Never trusted server-side. */
    static final String USERNAME_CLAIM = "username";

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.expiration}")
    private long expirationMs;

    private SecretKey getSigningKey() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String generateToken(User user) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .claim(VERSION_CLAIM, user.getTokenVersion())
                .claim(USERNAME_CLAIM, user.getUsername())
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expirationMs))
                .signWith(getSigningKey())
                .compact();
    }

    /**
     * Verifies the signature and expiry and returns the claims.
     * Throws a JwtException if the token is malformed, forged or expired.
     */
    public Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
