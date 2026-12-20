package com.twinchainstudios.ourkanban.security;

import com.twinchainstudios.ourkanban.dto.auth.UserPrincipal;
import com.twinchainstudios.ourkanban.model.auth.User;
import com.twinchainstudios.ourkanban.service.auth.JwtService;
import com.twinchainstudios.ourkanban.service.auth.TokenAuthenticator;
import com.twinchainstudios.ourkanban.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

class TokenAuthenticatorTest extends IntegrationTest {

    @Autowired JwtService jwtService;
    @Autowired TokenAuthenticator tokenAuthenticator;

    @Test
    void validTokenAuthenticatesTheUserById() {
        User alice = createUser("alice");
        String token = jwtService.generateToken(alice);

        var auth = tokenAuthenticator.authenticateHeader("Bearer " + token);

        assertThat(auth).isPresent();
        assertThat(((UserPrincipal) auth.get().getPrincipal()).getId()).isEqualTo(alice.getId());
    }

    @Test
    void missingMalformedOrTamperedTokensAreRejected() {
        User alice = createUser("alice");
        String token = jwtService.generateToken(alice);
        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("AA") ? "BB" : "AA");

        assertThat(tokenAuthenticator.authenticateHeader(null)).isEmpty();
        assertThat(tokenAuthenticator.authenticateHeader(token)).isEmpty(); // no "Bearer "
        assertThat(tokenAuthenticator.authenticateHeader("Bearer not-a-jwt")).isEmpty();
        assertThat(tokenAuthenticator.authenticateHeader("Bearer " + tampered)).isEmpty();
    }

    @Test
    void tokenSurvivesRenameButNotTokenVersionBump() {
        User alice = createUser("alice");
        String token = jwtService.generateToken(alice);

        alice.setUsername("alice-renamed");
        userRepository.save(alice);
        flushAndClear();
        assertThat(tokenAuthenticator.authenticate(token)).isPresent();

        User reloaded = userRepository.findById(alice.getId()).orElseThrow();
        reloaded.incrementTokenVersion(); // what a password change does
        userRepository.save(reloaded);
        flushAndClear();
        assertThat(tokenAuthenticator.authenticate(token)).isEmpty();
    }

    @Test
    void someoneTakingAnOldUsernameIsNotAuthenticatedByOldTokens() {
        User alice = createUser("alice");
        String aliceToken = jwtService.generateToken(alice);
        alice.setUsername("alice2");
        userRepository.save(alice);
        flushAndClear(); // free the old username before someone else takes it
        User impostor = createUser("alice");
        flushAndClear();

        var auth = tokenAuthenticator.authenticate(aliceToken).orElseThrow();
        assertThat(((UserPrincipal) auth.getPrincipal()).getId())
                .isEqualTo(alice.getId())
                .isNotEqualTo(impostor.getId());
    }
}
