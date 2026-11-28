package dev.ledgerflow.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "webhook_endpoints")
class WebhookEndpoint {

    @Id
    private UUID id;

    @Column(name = "owner_ref", nullable = false)
    private String ownerRef;

    @Column(nullable = false)
    private String url;

    /** Shared HMAC secret, shown to the owner once at creation. */
    @Column(nullable = false)
    private String secret;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected WebhookEndpoint() {
        // for JPA
    }

    WebhookEndpoint(UUID id, String ownerRef, String url, String secret, Instant createdAt) {
        this.id = id;
        this.ownerRef = ownerRef;
        this.url = url;
        this.secret = secret;
        this.active = true;
        this.createdAt = createdAt;
    }

    void deactivate() {
        active = false;
    }

    UUID getId() { return id; }
    String getOwnerRef() { return ownerRef; }
    String getUrl() { return url; }
    String getSecret() { return secret; }
    boolean isActive() { return active; }
    Instant getCreatedAt() { return createdAt; }
}
