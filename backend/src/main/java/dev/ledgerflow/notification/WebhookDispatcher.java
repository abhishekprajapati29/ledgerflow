package dev.ledgerflow.notification;

import dev.ledgerflow.account.AccountService;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.hibernate.id.uuid.UuidVersion7Strategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Delivers transfer events to the webhook endpoints of both account owners.
 *
 * <ul>
 *   <li><b>Idempotent consumer:</b> one webhook_deliveries row per (eventId, endpoint). A redelivered
 *       Kafka record skips endpoints that already got it.</li>
 *   <li><b>Retries:</b> if any endpoint fails, the listener throws; the Kafka error handler retries
 *       with exponential backoff, then publishes the record to the dead-letter topic (KafkaConsumerConfig).</li>
 *   <li><b>No DB connection held during HTTP calls:</b> each status change is its own short transaction.</li>
 *   <li><b>Circuit breaker per endpoint:</b> an endpoint that keeps failing is skipped quickly instead of
 *       tying up the consumer with timeouts.</li>
 * </ul>
 */
@Component
class WebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(WebhookDispatcher.class);
    private static final String SYSTEM_OWNER = "system:cash";

    private final AccountService accounts;
    private final WebhookEndpointRepository endpoints;
    private final WebhookDeliveryRepository deliveries;
    private final WebhookUrlValidator urlValidator;
    private final CircuitBreakerRegistry circuitBreakers;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    private final MeterRegistry meters;
    private final Clock clock;
    private final RestClient http;

    WebhookDispatcher(AccountService accounts, WebhookEndpointRepository endpoints, WebhookDeliveryRepository deliveries,
                      WebhookUrlValidator urlValidator, CircuitBreakerRegistry circuitBreakers, TransactionTemplate tx,
                      JsonMapper json, MeterRegistry meters, Clock clock, WebhookProperties properties) {
        this.accounts = accounts;
        this.endpoints = endpoints;
        this.deliveries = deliveries;
        this.urlValidator = urlValidator;
        this.circuitBreakers = circuitBreakers;
        this.tx = tx;
        this.json = json;
        this.meters = meters;
        this.clock = clock;
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());
        this.http = RestClient.builder().requestFactory(requestFactory).build();
    }

    @KafkaListener(id = "webhooks", topics = "ledgerflow.transfer.events", groupId = "ledgerflow-webhooks",
            containerFactory = "webhookListenerFactory")
    void onTransferEvent(ConsumerRecord<String, String> record) {
        UUID eventId = EventHeaders.eventId(record);
        String eventType = EventHeaders.eventType(record);
        TransferEventMessage event = json.readValue(record.value(), TransferEventMessage.class);

        Set<String> owners = accounts.owners(List.of(event.sourceAccountId(), event.destinationAccountId()))
                .values().stream().filter(o -> !SYSTEM_OWNER.equals(o)).collect(Collectors.toSet());
        if (owners.isEmpty()) {
            return;
        }
        List<String> failures = new ArrayList<>();
        for (WebhookEndpoint endpoint : endpoints.findByOwnerRefInAndActiveTrue(owners)) {
            WebhookDelivery delivery = findOrCreate(eventId, eventType, endpoint, record.value());
            if (delivery.getStatus() == WebhookDelivery.Status.DELIVERED) {
                continue; // already done in an earlier attempt
            }
            String error = attempt(endpoint, delivery);
            if (error != null) {
                failures.add(endpoint.getId() + ": " + error);
            }
        }
        if (!failures.isEmpty()) {
            throw new WebhookDeliveryFailedException(eventId, failures);
        }
    }

    /** Operator "retry now" for a dead delivery. Returns null on success or the error. */
    String redeliver(UUID deliveryId) {
        WebhookDelivery delivery = deliveries.findById(deliveryId).orElseThrow();
        WebhookEndpoint endpoint = endpoints.findById(delivery.getEndpointId()).orElseThrow();
        return attempt(endpoint, delivery);
    }

    private String attempt(WebhookEndpoint endpoint, WebhookDelivery delivery) {
        CircuitBreaker breaker = circuitBreakers.circuitBreaker("webhook-" + endpoint.getId());
        Integer code = null;
        String error = null;
        try {
            code = breaker.executeSupplier(() -> send(endpoint, delivery));
        } catch (RestClientResponseException e) {
            code = e.getStatusCode().value();
            error = "HTTP " + code;
        } catch (CallNotPermittedException e) {
            error = "circuit open: endpoint failing repeatedly";
        } catch (RuntimeException e) {
            error = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        Integer finalCode = code;
        String finalError = error;
        Instant now = clock.instant();
        tx.executeWithoutResult(s -> {
            WebhookDelivery managed = deliveries.findById(delivery.getId()).orElseThrow();
            if (finalError == null) {
                managed.succeeded(finalCode, now);
            } else {
                managed.failed(finalCode, finalError, now);
            }
        });
        meters.counter("ledgerflow.webhooks.deliveries", "outcome", error == null ? "delivered" : "failed").increment();
        if (error != null) {
            log.warn("Webhook delivery {} to endpoint {} failed: {}", delivery.getId(), endpoint.getId(), error);
        }
        return error;
    }

    private int send(WebhookEndpoint endpoint, WebhookDelivery delivery) {
        urlValidator.validate(endpoint.getUrl()); // DNS may have changed since registration
        long timestamp = clock.instant().getEpochSecond();
        return http.post().uri(endpoint.getUrl())
                .header("Content-Type", "application/json")
                .header("X-LedgerFlow-Event-Id", delivery.getEventId().toString())
                .header("X-LedgerFlow-Event-Type", delivery.getEventType())
                .header("X-LedgerFlow-Signature", WebhookSigner.sign(endpoint.getSecret(), timestamp, delivery.getPayload()))
                .body(delivery.getPayload())
                .retrieve()
                .toBodilessEntity()
                .getStatusCode().value();
    }

    private WebhookDelivery findOrCreate(UUID eventId, String eventType, WebhookEndpoint endpoint, String payload) {
        return deliveries.findByEventIdAndEndpointId(eventId, endpoint.getId()).orElseGet(() -> {
            try {
                return tx.execute(s -> deliveries.save(new WebhookDelivery(UuidVersion7Strategy.INSTANCE.generateUuid(null),
                        eventId, eventType, endpoint.getId(), payload, clock.instant())));
            } catch (DataIntegrityViolationException raced) {
                return deliveries.findByEventIdAndEndpointId(eventId, endpoint.getId()).orElseThrow();
            }
        });
    }

    static class WebhookDeliveryFailedException extends RuntimeException {
        WebhookDeliveryFailedException(UUID eventId, List<String> failures) {
            super("event " + eventId + " failed for " + failures.size() + " endpoint(s): "
                    + String.join("; ", failures.stream().map(Objects::toString).toList()));
        }
    }
}
