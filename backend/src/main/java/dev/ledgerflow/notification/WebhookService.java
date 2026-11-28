package dev.ledgerflow.notification;

import dev.ledgerflow.audit.AuditLog;
import dev.ledgerflow.common.Actor;
import dev.ledgerflow.common.ForbiddenException;
import dev.ledgerflow.common.NotFoundException;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.id.uuid.UuidVersion7Strategy;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class WebhookService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_ENDPOINTS_PER_USER = 5;

    private final WebhookEndpointRepository endpoints;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookUrlValidator validator;
    private final WebhookDispatcher dispatcher;
    private final AuditLog audit;
    private final Clock clock;

    WebhookService(WebhookEndpointRepository endpoints, WebhookDeliveryRepository deliveries, WebhookUrlValidator validator,
                   WebhookDispatcher dispatcher, AuditLog audit, Clock clock) {
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.validator = validator;
        this.dispatcher = dispatcher;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    WebhookEndpoint register(Actor actor, String url) {
        if (actor.isOperator()) {
            throw new ForbiddenException("operators do not receive customer webhooks");
        }
        validator.validate(url);
        if (endpoints.findByOwnerRefAndActiveTrueOrderByCreatedAtDesc(actor.username()).size() >= MAX_ENDPOINTS_PER_USER) {
            throw new ForbiddenException("at most " + MAX_ENDPOINTS_PER_USER + " webhook endpoints per user");
        }
        byte[] secret = new byte[24];
        RANDOM.nextBytes(secret);
        WebhookEndpoint endpoint = endpoints.save(new WebhookEndpoint(UuidVersion7Strategy.INSTANCE.generateUuid(null),
                actor.username(), url, "whsec_" + HexFormat.of().formatHex(secret), clock.instant()));
        audit.record(actor, "webhook.registered", "webhook", endpoint.getId(), Map.of("url", url));
        return endpoint;
    }

    @Transactional(readOnly = true)
    List<WebhookEndpoint> list(Actor actor) {
        return endpoints.findByOwnerRefAndActiveTrueOrderByCreatedAtDesc(actor.username());
    }

    @Transactional
    void deactivate(Actor actor, UUID id) {
        WebhookEndpoint endpoint = owned(actor, id);
        endpoint.deactivate();
        audit.record(actor, "webhook.deleted", "webhook", id, Map.of());
    }

    @Transactional(readOnly = true)
    List<WebhookDelivery> deliveries(Actor actor, UUID endpointId) {
        owned(actor, endpointId);
        return deliveries.findByEndpointIdOrderByCreatedAtDesc(endpointId, Limit.of(50));
    }

    @Transactional(readOnly = true)
    List<WebhookDelivery> failedDeliveries() {
        return deliveries.findByStatusInOrderByUpdatedAtDesc(
                List.of(WebhookDelivery.Status.FAILED, WebhookDelivery.Status.DEAD), Limit.of(100));
    }

    /** Deliberately not @Transactional: the HTTP call must not hold a database connection. */
    WebhookDelivery redeliver(Actor operator, UUID deliveryId) {
        deliveries.findById(deliveryId).orElseThrow(() -> new NotFoundException("webhook_delivery", deliveryId));
        dispatcher.redeliver(deliveryId);
        audit.record(operator, "webhook.redelivered", "webhook_delivery", deliveryId, Map.of());
        return deliveries.findById(deliveryId).orElseThrow();
    }

    private WebhookEndpoint owned(Actor actor, UUID id) {
        WebhookEndpoint endpoint = endpoints.findById(id).orElseThrow(() -> new NotFoundException("webhook", id));
        if (!actor.owns(endpoint.getOwnerRef()) || !endpoint.isActive()) {
            throw new NotFoundException("webhook", id);
        }
        return endpoint;
    }
}
