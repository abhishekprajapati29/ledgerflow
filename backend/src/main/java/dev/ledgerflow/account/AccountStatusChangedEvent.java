package dev.ledgerflow.account;

import java.time.Instant;
import java.util.UUID;

public record AccountStatusChangedEvent(UUID accountId, AccountStatus status, String reason, Instant changedAt) {
}
