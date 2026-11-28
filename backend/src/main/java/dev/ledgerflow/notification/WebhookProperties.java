package dev.ledgerflow.notification;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param allowPrivateTargets allow http and private/loopback addresses; only for local development and tests
 * @param maxAttempts         delivery attempts (first try + retries) before the event goes to the dead-letter topic
 */
@ConfigurationProperties("ledgerflow.webhooks")
record WebhookProperties(boolean allowPrivateTargets, int maxAttempts, Duration initialBackoff,
                         Duration connectTimeout, Duration readTimeout) {
}
