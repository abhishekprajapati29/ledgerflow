package dev.ledgerflow.identity;

import dev.ledgerflow.common.Actor;
import dev.ledgerflow.common.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.time.Instant;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The access token goes in the JSON body (the SPA keeps it in memory only). The refresh token goes
 * in an HttpOnly, SameSite=Strict cookie scoped to /api/v1/auth: JavaScript cannot read it (XSS
 * cannot steal it) and browsers do not send it cross-site (no CSRF on the refresh endpoint).
 */
@RestController
public class AuthController {

    static final String REFRESH_COOKIE = "lf_refresh";

    private final AuthService auth;
    private final JwtProperties properties;

    public AuthController(AuthService auth, JwtProperties properties) {
        this.auth = auth;
        this.properties = properties;
    }

    @PostMapping("/api/v1/auth/register")
    public ResponseEntity<TokenResponse> register(@Valid @RequestBody RegisterRequest request) {
        return withSession(HttpStatus.CREATED, auth.register(request.username(), request.password()));
    }

    @PostMapping("/api/v1/auth/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request) {
        return withSession(HttpStatus.OK, auth.login(request.username(), request.password()));
    }

    @PostMapping("/api/v1/auth/refresh")
    public ResponseEntity<TokenResponse> refresh(@CookieValue(name = REFRESH_COOKIE, required = false) String cookie) {
        if (cookie == null) {
            throw new AuthService.InvalidCredentialsException();
        }
        return withSession(HttpStatus.OK, auth.refresh(cookie));
    }

    @PostMapping("/api/v1/auth/logout")
    public ResponseEntity<Void> logout(@CookieValue(name = REFRESH_COOKIE, required = false) String cookie) {
        auth.logout(cookie);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, refreshCookie("", Duration.ZERO)).build();
    }

    @GetMapping("/api/v1/me")
    public Me me(Actor actor) {
        return new Me(actor.username(), actor.role());
    }

    private ResponseEntity<TokenResponse> withSession(HttpStatus status, AuthService.Session session) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, refreshCookie(session.refreshToken(), properties.refreshTokenTtl()))
                .body(new TokenResponse(session.accessToken(), "Bearer", session.accessTokenExpiresAt(),
                        session.username(), session.role()));
    }

    private static String refreshCookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(maxAge)
                .build()
                .toString();
    }

    public record RegisterRequest(
            @NotBlank @Size(min = 3, max = 32) @Pattern(regexp = "[a-z0-9._-]+", message = "lowercase letters, digits, . _ - only")
            String username,
            @NotBlank @Size(min = 10, max = 72, message = "must be 10 to 72 characters") String password) {
    }

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {
    }

    public record TokenResponse(String accessToken, String tokenType, Instant expiresAt, String username, Role role) {
    }

    public record Me(String username, Role role) {
    }
}
