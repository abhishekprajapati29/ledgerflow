package dev.ledgerflow.identity;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param secret          HMAC key for signing access tokens; at least 32 bytes. Must come from the
 *                        environment (JWT_SECRET) outside local development.
 * @param accessTokenTtl  short, because access tokens cannot be revoked
 * @param refreshTokenTtl long-lived, but stored server-side so it can be revoked
 */
@ConfigurationProperties("ledgerflow.security.jwt")
public record JwtProperties(String secret, Duration accessTokenTtl, Duration refreshTokenTtl, String issuer) {

    public JwtProperties {
        if (secret == null || secret.getBytes(java.nio.charset.StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("ledgerflow.security.jwt.secret must be at least 32 bytes");
        }
    }
}
