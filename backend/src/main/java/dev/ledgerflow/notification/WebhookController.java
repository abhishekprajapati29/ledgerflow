package dev.ledgerflow.notification;

import dev.ledgerflow.common.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class WebhookController {

    private final WebhookService service;

    WebhookController(WebhookService service) {
        this.service = service;
    }

    /** The signing secret is returned only here, once. */
    @PostMapping("/api/v1/webhooks")
    public ResponseEntity<CreatedEndpoint> register(Actor actor, @Valid @RequestBody RegisterRequest request) {
        WebhookEndpoint e = service.register(actor, request.url());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new CreatedEndpoint(e.getId(), e.getUrl(), e.getSecret(), e.getCreatedAt()));
    }

    @GetMapping("/api/v1/webhooks")
    public List<EndpointResponse> list(Actor actor) {
        return service.list(actor).stream()
                .map(e -> new EndpointResponse(e.getId(), e.getUrl(), e.getCreatedAt())).toList();
    }

    @DeleteMapping("/api/v1/webhooks/{id}")
    public ResponseEntity<Void> delete(Actor actor, @PathVariable UUID id) {
        service.deactivate(actor, id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/v1/webhooks/{id}/deliveries")
    public List<DeliveryResponse> deliveries(Actor actor, @PathVariable UUID id) {
        return service.deliveries(actor, id).stream().map(DeliveryResponse::from).toList();
    }

    @GetMapping("/api/v1/ops/webhook-deliveries/failed")
    public List<DeliveryResponse> failed() {
        return service.failedDeliveries().stream().map(DeliveryResponse::from).toList();
    }

    @PostMapping("/api/v1/ops/webhook-deliveries/{id}/redeliver")
    public DeliveryResponse redeliver(Actor actor, @PathVariable UUID id) {
        return DeliveryResponse.from(service.redeliver(actor, id));
    }

    public record RegisterRequest(@NotBlank @Size(max = 512) String url) {
    }

    public record CreatedEndpoint(UUID id, String url, String secret, Instant createdAt) {
    }

    public record EndpointResponse(UUID id, String url, Instant createdAt) {
    }

    public record DeliveryResponse(UUID id, UUID eventId, String eventType, UUID endpointId, String status,
                                   int attempts, Integer responseCode, String lastError, Instant createdAt,
                                   Instant updatedAt) {
        static DeliveryResponse from(WebhookDelivery d) {
            return new DeliveryResponse(d.getId(), d.getEventId(), d.getEventType(), d.getEndpointId(),
                    d.getStatus().name(), d.getAttempts(), d.getResponseCode(), d.getLastError(),
                    d.getCreatedAt(), d.getUpdatedAt());
        }
    }
}
