package dev.ledgerflow.transfer;

import dev.ledgerflow.common.Money;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
public class TransferController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String REPLAYED = "Idempotent-Replayed";

    private final TransferService service;

    public TransferController(TransferService service) {
        this.service = service;
    }

    @Operation(summary = "Move money between two customer accounts",
            description = "Safe to retry: repeat the request with the same Idempotency-Key and the original result is returned.")
    @PostMapping("/api/v1/transfers")
    public ResponseEntity<TransferResponse> transfer(
            @RequestHeader(IDEMPOTENCY_KEY) @NotBlank @Size(max = 128) String idempotencyKey,
            @Valid @RequestBody CreateTransferRequest request) {
        var command = new TransferCommand(TransferType.TRANSFER, request.sourceAccountId(),
                request.destinationAccountId(), Money.of(request.amount().toPlainString(), request.currency()).requirePositive());
        return respond(service.submit(command, idempotencyKey));
    }

    @Operation(summary = "Add money to a customer account from outside the platform")
    @PostMapping("/api/v1/accounts/{accountId}/deposits")
    public ResponseEntity<TransferResponse> deposit(
            @PathVariable UUID accountId,
            @RequestHeader(IDEMPOTENCY_KEY) @NotBlank @Size(max = 128) String idempotencyKey,
            @Valid @RequestBody DepositRequest request) {
        var command = new TransferCommand(TransferType.DEPOSIT, null, accountId,
                Money.of(request.amount().toPlainString(), request.currency()).requirePositive());
        return respond(service.submit(command, idempotencyKey));
    }

    @GetMapping("/api/v1/transfers/{id}")
    public TransferResponse get(@PathVariable UUID id) {
        return TransferResponse.from(service.get(id));
    }

    private static ResponseEntity<TransferResponse> respond(TransferService.TransferResult result) {
        Transfer t = result.transfer();
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .location(URI.create("/api/v1/transfers/" + t.getId()))
                .header(REPLAYED, Boolean.toString(result.replayed()))
                .body(TransferResponse.from(t));
    }

    public record CreateTransferRequest(
            @NotNull UUID sourceAccountId,
            @NotNull UUID destinationAccountId,
            @NotNull @Positive BigDecimal amount,
            @NotBlank @Pattern(regexp = "USD|EUR|GBP|INR", message = "must be one of USD, EUR, GBP, INR") String currency) {
    }

    public record DepositRequest(
            @NotNull @Positive BigDecimal amount,
            @NotBlank @Pattern(regexp = "USD|EUR|GBP|INR", message = "must be one of USD, EUR, GBP, INR") String currency) {
    }

    public record TransferResponse(UUID id, TransferType type, UUID sourceAccountId, UUID destinationAccountId,
                                   BigDecimal amount, String currency, TransferStatus status, Instant createdAt) {
        static TransferResponse from(Transfer t) {
            return new TransferResponse(t.getId(), t.getType(), t.getSourceAccountId(), t.getDestinationAccountId(),
                    t.getAmount().toDecimal(), t.getAmount().currency().getCurrencyCode(), t.getStatus(), t.getCreatedAt());
        }
    }
}
