package dev.ledgerflow.notification;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface WebhookEndpointRepository extends JpaRepository<WebhookEndpoint, UUID> {

    List<WebhookEndpoint> findByOwnerRefInAndActiveTrue(Collection<String> owners);

    List<WebhookEndpoint> findByOwnerRefAndActiveTrueOrderByCreatedAtDesc(String owner);
}

interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {

    Optional<WebhookDelivery> findByEventIdAndEndpointId(UUID eventId, UUID endpointId);

    List<WebhookDelivery> findByEndpointIdOrderByCreatedAtDesc(UUID endpointId, Limit limit);

    List<WebhookDelivery> findByStatusInOrderByUpdatedAtDesc(Collection<WebhookDelivery.Status> statuses, Limit limit);

    /** Called once Kafka retries are exhausted: whatever is still failing for this event is now dead. */
    @Modifying
    @Query("update WebhookDelivery d set d.status = 'DEAD', d.updatedAt = CURRENT_TIMESTAMP "
            + "where d.eventId = :eventId and d.status = 'FAILED'")
    int markDead(UUID eventId);
}
