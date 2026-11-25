package dev.ledgerflow.audit;

import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

interface AuditRepository extends JpaRepository<AuditEvent, Long> {

    List<AuditEvent> findByIdLessThanOrderByIdDesc(long beforeId, Limit limit);

    List<AuditEvent> findByActorAndIdLessThanOrderByIdDesc(String actor, long beforeId, Limit limit);
}
