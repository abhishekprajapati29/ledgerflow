package dev.ledgerflow.account;

import java.time.Instant;
import java.util.UUID;

public record AccountOpenedEvent(UUID accountId, String ownerRef, String currency, Instant openedAt) {
}
