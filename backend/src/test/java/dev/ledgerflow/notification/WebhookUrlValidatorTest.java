package dev.ledgerflow.notification;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WebhookUrlValidatorTest {

    private final WebhookUrlValidator production = new WebhookUrlValidator(
            new WebhookProperties(false, 5, Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(5)));

    @ParameterizedTest
    @ValueSource(strings = {
            "http://example.com/hook",              // plain http
            "https://127.0.0.1/hook",               // loopback
            "https://localhost:8080/hook",          // loopback by name
            "https://10.0.0.5/hook",                // private network
            "https://192.168.1.10/hook",            // private network
            "https://169.254.169.254/latest/meta-data", // cloud metadata endpoint
            "https://user:pass@example.com/hook",   // embedded credentials
            "ftp://example.com/hook",
            "not a url"
    })
    void rejectsUnsafeTargets(String url) {
        assertThatThrownBy(() -> production.validate(url)).isInstanceOf(WebhookUrlValidator.InvalidWebhookUrlException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://93.184.215.14/hook", "https://8.8.8.8:8443/ledgerflow"})
    void acceptsPublicHttpsTargets(String url) {
        assertThatCode(() -> production.validate(url)).doesNotThrowAnyException();
    }
}
