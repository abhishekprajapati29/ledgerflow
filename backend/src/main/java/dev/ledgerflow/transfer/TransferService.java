package dev.ledgerflow.transfer;

import dev.ledgerflow.common.NotFoundException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotent entry point for moving money.
 *
 * <p>The idempotency key is enforced by a UNIQUE constraint on transfers.idempotency_key, in the
 * same transaction as the money movement. If two identical requests race, the second insert waits
 * on the first one's unique index entry, then fails once the first commits; we then return the
 * first result. No separate lock table and no Redis is needed for correctness.
 */
@Service
public class TransferService {

    private static final String IDEMPOTENCY_CONSTRAINT = "ux_transfers_idempotency_key";

    private final TransferRepository transfers;
    private final TransferExecutor executor;

    TransferService(TransferRepository transfers, TransferExecutor executor) {
        this.transfers = transfers;
        this.executor = executor;
    }

    public TransferResult submit(TransferCommand command, String idempotencyKey) {
        String requestHash = command.fingerprint();
        Optional<TransferResult> replay = findReplay(idempotencyKey, requestHash);
        if (replay.isPresent()) {
            return replay.get();
        }
        try {
            return new TransferResult(executor.execute(command, idempotencyKey, requestHash), false);
        } catch (DataIntegrityViolationException e) {
            if (!isIdempotencyConflict(e)) {
                throw e;
            }
            // Lost the race against a concurrent request with the same key: it has committed now.
            return findReplay(idempotencyKey, requestHash).orElseThrow(() -> e);
        }
    }

    @Transactional(readOnly = true)
    public Transfer get(UUID id) {
        return transfers.findById(id).orElseThrow(() -> new NotFoundException("transfer", id));
    }

    private Optional<TransferResult> findReplay(String idempotencyKey, String requestHash) {
        return transfers.findByIdempotencyKey(idempotencyKey).map(existing -> {
            if (!existing.getRequestHash().equals(requestHash)) {
                throw new IdempotencyKeyReusedException(idempotencyKey);
            }
            return new TransferResult(existing, true);
        });
    }

    private static boolean isIdempotencyConflict(DataIntegrityViolationException e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(IDEMPOTENCY_CONSTRAINT)) {
                return true;
            }
        }
        return false;
    }

    public record TransferResult(Transfer transfer, boolean replayed) {
    }
}
