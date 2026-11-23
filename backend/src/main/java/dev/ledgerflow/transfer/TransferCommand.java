package dev.ledgerflow.transfer;

import dev.ledgerflow.common.Money;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * A validated request to move money. {@code source} is null for deposits: the service resolves
 * it to the currency's SYSTEM account.
 */
record TransferCommand(TransferType type, UUID source, UUID destination, Money amount) {

    /**
     * Fingerprint of the request body. Re-using an idempotency key with a different body is a
     * client bug, and we must reject it rather than silently return the first result.
     */
    String fingerprint() {
        String canonical = String.join("|", type.name(), String.valueOf(source), destination.toString(),
                Long.toString(amount.minorUnits()), amount.currency().getCurrencyCode());
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every JVM", e);
        }
    }
}
