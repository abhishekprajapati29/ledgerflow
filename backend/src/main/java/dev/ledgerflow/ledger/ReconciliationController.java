package dev.ledgerflow.ledger;

import dev.ledgerflow.common.Actor;
import dev.ledgerflow.common.ConflictException;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReconciliationController {

    private final ReconciliationService service;

    public ReconciliationController(ReconciliationService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/ops/reconciliation/runs")
    public ReconciliationService.Run run(Actor actor) {
        return service.run(actor).orElseThrow(() ->
                new ConflictException("reconciliation_running", "a reconciliation run is already in progress"));
    }

    @GetMapping("/api/v1/ops/reconciliation/runs")
    public List<ReconciliationService.Run> recent() {
        return service.recent(20);
    }
}
