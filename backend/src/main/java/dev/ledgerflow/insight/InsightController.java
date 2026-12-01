package dev.ledgerflow.insight;

import com.fasterxml.jackson.annotation.JsonFormat;
import dev.ledgerflow.common.Actor;
import dev.ledgerflow.ledger.ActivityQuery.ActivityItem;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InsightController {

    private final InsightService service;

    InsightController(InsightService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/accounts/{id}/explain")
    public ExplainResponse explain(Actor actor, @PathVariable UUID id, @Valid @RequestBody(required = false) ExplainRequest request) {
        ExplainRequest r = request == null ? new ExplainRequest(null, null) : request;
        int days = r.days() == null ? 30 : r.days();
        Explanation e = service.explain(actor, id, r.question(), days);
        return new ExplainResponse(e.answer(), e.citations().stream().map(Citation::from).toList(), e.source(),
                e.grounded(), e.removedCitations(), e.entriesConsidered(), days);
    }

    public record ExplainRequest(@Size(max = 300) String question, @Min(1) @Max(90) Integer days) {
    }

    public record ExplainResponse(String answer, List<Citation> citations, String source, boolean grounded,
                                  int removedCitations, int entriesConsidered, int days) {
    }

    public record Citation(String ref, long entryId, UUID transferId, String direction, String type,
                           @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount, String currency,
                           String counterparty, Instant createdAt) {
        static Citation from(ActivityItem i) {
            return new Citation("E" + i.entryId(), i.entryId(), i.transferId(), i.direction().name(), i.transferType(),
                    i.amount(), i.currency(), i.counterparty(), i.createdAt());
        }
    }
}
