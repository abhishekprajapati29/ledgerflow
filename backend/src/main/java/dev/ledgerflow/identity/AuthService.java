package dev.ledgerflow.identity;

import dev.ledgerflow.audit.AuditLog;
import dev.ledgerflow.common.ConflictException;
import dev.ledgerflow.common.DomainException;
import dev.ledgerflow.common.Role;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import org.hibernate.id.uuid.UuidVersion7Strategy;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    /** Compared against when the username does not exist, so both paths cost one bcrypt check (no user enumeration by timing). */
    private final String dummyHash;

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final JwtProperties properties;
    private final AuditLog audit;
    private final Clock clock;

    AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
                TokenService tokens, JwtProperties properties, AuditLog audit, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.properties = properties;
        this.audit = audit;
        this.clock = clock;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    @Transactional
    public Session register(String username, String password) {
        if (users.existsByUsername(username)) {
            throw new ConflictException("username_taken", "username '%s' is already taken".formatted(username));
        }
        User user = users.save(new User(username, passwordEncoder.encode(password), Role.CUSTOMER, clock.instant()));
        audit.record(username, "user.registered");
        return startSession(user);
    }

    @Transactional
    public void ensureUser(String username, String password, Role role) {
        if (!users.existsByUsername(username)) {
            users.save(new User(username, passwordEncoder.encode(password), role, clock.instant()));
            audit.record("system", "user.bootstrapped." + role.name().toLowerCase());
        }
    }

    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public Session login(String username, String password) {
        User user = users.findByUsername(username).orElse(null);
        String hash = user == null ? dummyHash : user.getPasswordHash();
        if (!passwordEncoder.matches(password, hash) || user == null) {
            audit.record(username, "login.failed");
            throw new InvalidCredentialsException();
        }
        audit.record(username, "login.succeeded");
        return startSession(user);
    }

    /**
     * Rotates the refresh token. If a token that was already rotated is presented again, someone
     * kept a copy of it: we revoke every session of that user and force a new login.
     */
    @Transactional(noRollbackFor = InvalidCredentialsException.class)
    public Session refresh(String presentedToken) {
        Instant now = clock.instant();
        RefreshToken current = refreshTokens.findByTokenHash(sha256(presentedToken))
                .orElseThrow(InvalidCredentialsException::new);
        User user = users.findById(current.getUserId()).orElseThrow(InvalidCredentialsException::new);
        if (current.wasRotated()) {
            refreshTokens.revokeAllForUser(user.getId(), now);
            audit.record(user.getUsername(), "refresh_token.reuse_detected");
            throw new InvalidCredentialsException();
        }
        if (!current.isActive(now)) {
            throw new InvalidCredentialsException();
        }
        Session session = startSession(user);
        current.rotateTo(session.refreshTokenId(), now);
        return session;
    }

    @Transactional
    public void logout(String presentedToken) {
        if (presentedToken == null) {
            return;
        }
        refreshTokens.findByTokenHash(sha256(presentedToken)).ifPresent(t -> t.revoke(clock.instant()));
    }

    private Session startSession(User user) {
        Instant now = clock.instant();
        String refreshValue = TokenService.newOpaqueToken();
        UUID refreshId = UuidVersion7Strategy.INSTANCE.generateUuid(null);
        refreshTokens.save(new RefreshToken(refreshId, user.getId(), sha256(refreshValue),
                now.plus(properties.refreshTokenTtl()), now));
        TokenService.IssuedAccessToken access = tokens.accessToken(user);
        return new Session(user.getUsername(), user.getRole(), access.value(), access.expiresAt(),
                refreshValue, refreshId);
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public record Session(String username, Role role, String accessToken, Instant accessTokenExpiresAt,
                          String refreshToken, UUID refreshTokenId) {
    }

    public static class InvalidCredentialsException extends DomainException {
        InvalidCredentialsException() {
            super(HttpStatus.UNAUTHORIZED, "invalid_credentials", "invalid username, password or session");
        }
    }
}
