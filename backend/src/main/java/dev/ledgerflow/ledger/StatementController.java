package dev.ledgerflow.ledger;

import com.fasterxml.jackson.annotation.JsonFormat;
import dev.ledgerflow.common.Actor;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
public class StatementController {

    private final StatementService service;

    public StatementController(StatementService service) {
        this.service = service;
    }

    /** Pass the response's nextCursor as {@code before} to fetch the next (older) page. */
    @GetMapping("/api/v1/accounts/{accountId}/entries")
    public StatementPage statement(Actor actor, @PathVariable UUID accountId,
                                   @RequestParam(required = false) Long before,
                                   @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        StatementService.Page page = service.statement(actor, accountId, before, limit);
        return new StatementPage(page.entries().stream().map(EntryResponse::from).toList(), page.nextCursor());
    }

    public record StatementPage(List<EntryResponse> entries, Long nextCursor) {
    }

    public record EntryResponse(long id, UUID transferId, Direction direction,
                                @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount, String currency,
                                @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal balanceAfter, Instant createdAt) {
        static EntryResponse from(LedgerEntry e) {
            int digits = Currency.getInstance(e.getCurrency()).getDefaultFractionDigits();
            return new EntryResponse(e.getId(), e.getTransferId(), e.getDirection(),
                    BigDecimal.valueOf(e.getAmountMinor(), digits), e.getCurrency(),
                    BigDecimal.valueOf(e.getBalanceAfterMinor(), digits), e.getCreatedAt());
        }
    }
}
