package dev.ledgerflow.account;

import com.fasterxml.jackson.annotation.JsonFormat;
import dev.ledgerflow.common.Actor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
public class AccountController {

    private final AccountService service;

    public AccountController(AccountService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/accounts")
    public ResponseEntity<AccountResponse> open(Actor actor, @Valid @RequestBody OpenAccountRequest request) {
        Account account = service.open(actor, Currency.getInstance(request.currency()));
        return ResponseEntity.created(URI.create("/api/v1/accounts/" + account.getId()))
                .body(AccountResponse.from(account));
    }

    @GetMapping("/api/v1/accounts/{id}")
    public AccountResponse get(Actor actor, @PathVariable UUID id) {
        return AccountResponse.from(service.getVisible(id, actor));
    }

    /** Customers get their own accounts; operators get all accounts, optionally filtered by owner. */
    @GetMapping("/api/v1/accounts")
    public List<AccountResponse> list(Actor actor,
                                      @RequestParam(required = false) String ownerRef,
                                      @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return service.list(actor, ownerRef, limit).stream().map(AccountResponse::from).toList();
    }

    @PostMapping("/api/v1/ops/accounts/{id}/freeze")
    public AccountResponse freeze(Actor actor, @PathVariable UUID id, @Valid @RequestBody StatusChangeRequest request) {
        return AccountResponse.from(service.freeze(id, actor, request.reason()));
    }

    @PostMapping("/api/v1/ops/accounts/{id}/unfreeze")
    public AccountResponse unfreeze(Actor actor, @PathVariable UUID id, @Valid @RequestBody StatusChangeRequest request) {
        return AccountResponse.from(service.unfreeze(id, actor, request.reason()));
    }

    public record OpenAccountRequest(
            @NotBlank @Pattern(regexp = "USD|EUR|GBP|INR", message = "must be one of USD, EUR, GBP, INR") String currency) {
    }

    public record StatusChangeRequest(@NotBlank @Size(max = 200) String reason) {
    }

    /** Amounts are strings so JavaScript clients never round them through floating point. */
    public record AccountResponse(UUID id, String ownerRef, AccountType type, String currency,
                                  @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal balance,
                                  AccountStatus status, Instant createdAt) {
        static AccountResponse from(Account a) {
            return new AccountResponse(a.getId(), a.getOwnerRef(), a.getType(), a.getCurrency().getCurrencyCode(),
                    a.getBalance().toDecimal(), a.getStatus(), a.getCreatedAt());
        }
    }
}
