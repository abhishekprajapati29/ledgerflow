package dev.ledgerflow.ratelimit;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param moneyPerUser login/registration attempts are limited per client IP; money movements per user
 */
@ConfigurationProperties("ledgerflow.rate-limit")
record RateLimitProperties(int authPerIp, int moneyPerUser, int aiPerUser, Duration window) {
}
