package dev.ledgerflow.outbox;

import java.time.Clock;
import java.util.UUID;
import org.hibernate.id.uuid.UuidVersion7Strategy;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Appends an event to the outbox table. Must run inside the caller's transaction so that the
 * event is committed if and only if the business change is committed.
 */
@Component
public class OutboxWriter {

    private final OutboxRepository repository;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    OutboxWriter(OutboxRepository repository, JsonMapper jsonMapper, Clock clock) {
        this.repository = repository;
        this.jsonMapper = jsonMapper;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(String aggregateType, UUID aggregateId, String eventType, Object payload) {
        UUID eventId = UuidVersion7Strategy.INSTANCE.generateUuid(null);
        repository.save(new OutboxEvent(eventId, aggregateType, aggregateId, eventType,
                jsonMapper.writeValueAsString(payload), clock.instant()));
    }
}
