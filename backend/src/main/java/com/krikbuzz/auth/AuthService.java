package com.krikbuzz.auth;

import com.krikbuzz.auth.AuthDtos.AuthResponse;
import com.krikbuzz.auth.AuthDtos.LoginRequest;
import com.krikbuzz.auth.AuthDtos.RegisterRequest;
import com.krikbuzz.common.ConflictException;
import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import com.krikbuzz.user.UserResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final String BAD_LOGIN = "Invalid username/email or password";
    private static final String BAD_REFRESH = "Invalid or expired refresh token";

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokenService;
    private final SecurityProperties props;
    private final Clock clock;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
                       TokenService tokenService, SecurityProperties props, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.tokenService = tokenService;
        this.props = props;
        this.clock = clock;
    }

    @Transactional
    public AuthResponse register(RegisterRequest req) {
        if (users.existsByEmailIgnoreCase(req.email())) {
            throw new ConflictException("Email is already registered");
        }
        if (users.existsByUsernameIgnoreCase(req.username())) {
            throw new ConflictException("Username is taken");
        }
        User user = createUser(req.email(), req.username(), req.password(), req.displayName(), Role.USER);
        return issueTokens(user);
    }

    @Transactional
    public AuthResponse login(LoginRequest req) {
        String login = req.login().trim();
        User user = (login.contains("@") ? users.findByEmailIgnoreCase(login) : users.findByUsernameIgnoreCase(login))
                .orElse(null);
        if (user == null || !user.isEnabled() || !passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new InvalidCredentialsException(BAD_LOGIN);
        }
        return issueTokens(user);
    }

    /**
     * Rotates a refresh token. Presenting an already-revoked token is treated as theft:
     * every active refresh token of that user is revoked.
     */
    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public AuthResponse refresh(String rawToken) {
        RefreshToken token = refreshTokens.findByTokenHash(TokenService.hash(rawToken))
                .orElseThrow(() -> new InvalidCredentialsException(BAD_REFRESH));
        Instant now = clock.instant();
        if (token.getRevokedAt() != null) {
            int revoked = refreshTokens.revokeAllActiveForUser(token.getUser().getId(), now);
            log.warn("Reuse of revoked refresh token for user {}; revoked {} active tokens", token.getUser().getId(), revoked);
            throw new InvalidCredentialsException(BAD_REFRESH);
        }
        if (!token.getExpiresAt().isAfter(now) || !token.getUser().isEnabled()) {
            throw new InvalidCredentialsException(BAD_REFRESH);
        }
        token.setRevokedAt(now);
        return issueTokens(token.getUser());
    }

    @Transactional
    public void logout(String rawToken) {
        refreshTokens.findByTokenHash(TokenService.hash(rawToken))
                .filter(t -> t.getRevokedAt() == null)
                .ifPresent(t -> t.setRevokedAt(clock.instant()));
    }

    @Transactional
    public User createUser(String email, String username, String rawPassword, String displayName, Role role) {
        User user = new User();
        user.setEmail(email.trim());
        user.setUsername(username.trim());
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setDisplayName(displayName == null || displayName.isBlank() ? username.trim() : displayName.trim());
        user.setRole(role);
        return users.save(user);
    }

    private AuthResponse issueTokens(User user) {
        TokenService.IssuedAccessToken access = tokenService.issueAccessToken(user);
        String rawRefresh = tokenService.newRefreshToken();
        RefreshToken refresh = new RefreshToken();
        refresh.setUser(user);
        refresh.setTokenHash(TokenService.hash(rawRefresh));
        refresh.setExpiresAt(clock.instant().plus(props.refreshTokenTtl()));
        refreshTokens.save(refresh);
        return new AuthResponse(access.token(), access.expiresAt(), rawRefresh, refresh.getExpiresAt(), "Bearer",
                UserResponse.from(user));
    }
}
