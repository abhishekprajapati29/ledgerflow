package dev.ledgerflow.audit;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Operator-only (enforced in SecurityConfig for /api/v1/ops/**). */
@RestController
@Validated
public class AuditController {

    private final AuditLog auditLog;

    public AuditController(AuditLog auditLog) {
        this.auditLog = auditLog;
    }

    @GetMapping("/api/v1/ops/audit")
    public List<AuditEntry> recent(@RequestParam(required = false) String actor,
                                   @RequestParam(required = false) Long before,
                                   @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return auditLog.recent(actor, before, limit).stream().map(AuditEntry::from).toList();
    }

    public record AuditEntry(long id, String actor, String action, String targetType, String targetId,
                             String details, Instant createdAt) {
        static AuditEntry from(AuditEvent e) {
            return new AuditEntry(e.getId(), e.getActor(), e.getAction(), e.getTargetType(), e.getTargetId(),
                    e.getDetails(), e.getCreatedAt());
        }
    }
}
