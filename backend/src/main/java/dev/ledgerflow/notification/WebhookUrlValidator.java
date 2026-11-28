package dev.ledgerflow.notification;

import dev.ledgerflow.common.DomainException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Server-side request forgery (SSRF) guard. Customers choose webhook URLs, and our servers call
 * them, so without this check a customer could make us call internal services (the metadata
 * endpoint 169.254.169.254, the database, the admin port). Checked at registration and again
 * before every delivery, because DNS can change in between.
 */
@Component
class WebhookUrlValidator {

    private final WebhookProperties properties;

    WebhookUrlValidator(WebhookProperties properties) {
        this.properties = properties;
    }

    URI validate(String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new InvalidWebhookUrlException("not a valid URL");
        }
        boolean https = "https".equalsIgnoreCase(uri.getScheme());
        boolean http = "http".equalsIgnoreCase(uri.getScheme());
        if (!https && !(http && properties.allowPrivateTargets())) {
            throw new InvalidWebhookUrlException("webhook URLs must use https");
        }
        if (uri.getHost() == null || uri.getUserInfo() != null) {
            throw new InvalidWebhookUrlException("webhook URL must have a host and no credentials");
        }
        if (!properties.allowPrivateTargets()) {
            try {
                for (InetAddress address : InetAddress.getAllByName(uri.getHost())) {
                    if (address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress()
                            || address.isAnyLocalAddress() || address.isMulticastAddress()) {
                        throw new InvalidWebhookUrlException("webhook URL resolves to a private address");
                    }
                }
            } catch (UnknownHostException e) {
                throw new InvalidWebhookUrlException("webhook host does not resolve");
            }
        }
        return uri;
    }

    static class InvalidWebhookUrlException extends DomainException {
        InvalidWebhookUrlException(String message) {
            super(HttpStatus.BAD_REQUEST, "invalid_webhook_url", message);
        }
    }
}
