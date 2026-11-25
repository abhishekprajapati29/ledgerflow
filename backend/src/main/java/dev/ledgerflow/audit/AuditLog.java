package dev.ledgerflow.audit;

import dev.ledgerflow.common.Actor;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Records security- and money-relevant actions. Joins the caller's transaction, so an audit row
 * exists if and only if the action it describes was committed.
 */
@Service
public class AuditLog {

    private final AuditRepository repository;
    private final JsonMapper json;
    private final Clock clock;

    AuditLog(AuditRepository repository, JsonMapper json, Clock clock) {
        this.repository = repository;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public void record(Actor actor, String action, String targetType, Object targetId, Map<String, ?> details) {
        repository.save(new AuditEvent(actor.username(), action, targetType,
                targetId == null ? null : targetId.toString(),
                details == null || details.isEmpty() ? null : json.writeValueAsString(details),
                clock.instant()));
    }

    @Transactional
    public void record(String username, String action) {
        repository.save(new AuditEvent(username, action, null, null, null, clock.instant()));
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> recent(String actor, Long before, int limit) {
        long cursor = before == null ? Long.MAX_VALUE : before;
        return actor == null
                ? repository.findByIdLessThanOrderByIdDesc(cursor, Limit.of(limit))
                : repository.findByActorAndIdLessThanOrderByIdDesc(actor, cursor, Limit.of(limit));
    }
}
