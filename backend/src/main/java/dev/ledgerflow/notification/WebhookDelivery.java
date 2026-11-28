package dev.ledgerflow.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "webhook_deliveries")
class WebhookDelivery {

    enum Status { PENDING, DELIVERED, FAILED, DEAD }

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Column(name = "endpoint_id", nullable = false)
    private UUID endpointId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "response_code")
    private Integer responseCode;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected WebhookDelivery() {
        // for JPA
    }

    WebhookDelivery(UUID id, UUID eventId, String eventType, UUID endpointId, String payload, Instant now) {
        this.id = id;
        this.eventId = eventId;
        this.eventType = eventType;
        this.endpointId = endpointId;
        this.payload = payload;
        this.status = Status.PENDING;
        this.createdAt = now;
        this.updatedAt = now;
    }

    void succeeded(int code, Instant now) {
        attempts++;
        status = Status.DELIVERED;
        responseCode = code;
        lastError = null;
        updatedAt = now;
    }

    void failed(Integer code, String error, Instant now) {
        attempts++;
        status = Status.FAILED;
        responseCode = code;
        lastError = error == null ? null : error.substring(0, Math.min(500, error.length()));
        updatedAt = now;
    }

    void dead(Instant now) {
        status = Status.DEAD;
        updatedAt = now;
    }

    UUID getId() { return id; }
    UUID getEventId() { return eventId; }
    String getEventType() { return eventType; }
    UUID getEndpointId() { return endpointId; }
    String getPayload() { return payload; }
    Status getStatus() { return status; }
    int getAttempts() { return attempts; }
    Integer getResponseCode() { return responseCode; }
    String getLastError() { return lastError; }
    Instant getCreatedAt() { return createdAt; }
    Instant getUpdatedAt() { return updatedAt; }
}
