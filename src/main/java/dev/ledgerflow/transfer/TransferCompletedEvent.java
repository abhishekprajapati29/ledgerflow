package dev.ledgerflow.transfer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Published to ledgerflow.transfer.events. Add fields only; never rename or remove them (consumers depend on them). */
public record TransferCompletedEvent(
        int schemaVersion,
        UUID transferId,
        TransferType type,
        UUID sourceAccountId,
        UUID destinationAccountId,
        long amountMinor,
        BigDecimal amount,
        String currency,
        Instant completedAt) {
}
