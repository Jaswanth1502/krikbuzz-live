package com.krikbuzz.support;

import com.krikbuzz.auth.AuthService;
import com.krikbuzz.auth.TokenService;
import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Creates real users and signs real JWTs for integration tests. */
@Component
public class TestUsers {

    private final AuthService authService;
    private final TokenService tokenService;

    public TestUsers(AuthService authService, TokenService tokenService) {
        this.authService = authService;
        this.tokenService = tokenService;
    }

    public String bearer(Role role) {
        return "Bearer " + tokenService.issueAccessToken(create(role)).token();
    }

    public User create(Role role) {
        String name = "t" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        return authService.createUser(name + "@example.com", name, "password123", null, role);
    }
}
