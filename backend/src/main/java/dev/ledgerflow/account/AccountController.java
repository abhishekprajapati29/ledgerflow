package dev.ledgerflow.account;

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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/accounts")
@Validated
public class AccountController {

    private final AccountService service;

    public AccountController(AccountService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<AccountResponse> open(@Valid @RequestBody OpenAccountRequest request) {
        Account account = service.open(request.ownerRef(), Currency.getInstance(request.currency()));
        return ResponseEntity.created(URI.create("/api/v1/accounts/" + account.getId()))
                .body(AccountResponse.from(account));
    }

    @GetMapping("/{id}")
    public AccountResponse get(@PathVariable UUID id) {
        return AccountResponse.from(service.get(id));
    }

    @GetMapping
    public List<AccountResponse> list(@RequestParam(required = false) String ownerRef,
                                      @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return service.list(ownerRef, limit).stream().map(AccountResponse::from).toList();
    }

    public record OpenAccountRequest(
            @NotBlank @Size(max = 64) String ownerRef,
            @NotBlank @Pattern(regexp = "USD|EUR|GBP|INR", message = "must be one of USD, EUR, GBP, INR") String currency) {
    }

    public record AccountResponse(UUID id, String ownerRef, AccountType type, String currency,
                                  BigDecimal balance, AccountStatus status, Instant createdAt) {
        static AccountResponse from(Account a) {
            return new AccountResponse(a.getId(), a.getOwnerRef(), a.getType(), a.getCurrency().getCurrencyCode(),
                    a.getBalance().toDecimal(), a.getStatus(), a.getCreatedAt());
        }
    }
}
