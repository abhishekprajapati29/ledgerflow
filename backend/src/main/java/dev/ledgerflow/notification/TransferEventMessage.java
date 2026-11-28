package dev.ledgerflow.notification;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.UUID;

/**
 * This module's own view of a transfer event. It reads only the fields it needs and ignores the
 * rest ("tolerant reader"), so the producer can add fields without breaking this consumer, and this
 * module does not depend on the transfer module's classes.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record TransferEventMessage(UUID transferId, String type, UUID sourceAccountId, UUID destinationAccountId,
                            String amount, String currency, String completedAt) {
}
