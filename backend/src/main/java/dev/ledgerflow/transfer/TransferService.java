package dev.ledgerflow.transfer;

import dev.ledgerflow.account.AccountService;
import dev.ledgerflow.common.Actor;
import dev.ledgerflow.common.NotFoundException;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Idempotent entry point for moving money.
 *
 * <p>The idempotency key is enforced by UNIQUE (initiated_by, idempotency_key) on transfers, in the
 * same transaction as the money movement. If two identical requests race, the second insert waits
 * on the first one's index entry, then fails once the first commits; we then return the first
 * result. No separate lock table and no Redis is needed for correctness.
 */
@Service
public class TransferService {

    private static final String IDEMPOTENCY_CONSTRAINT = "ux_transfers_idempotency_key";

    private final TransferRepository transfers;
    private final TransferExecutor executor;
    private final AccountService accounts;
    private final MeterRegistry meters;

    TransferService(TransferRepository transfers, TransferExecutor executor, AccountService accounts, MeterRegistry meters) {
        this.transfers = transfers;
        this.executor = executor;
        this.accounts = accounts;
        this.meters = meters;
    }

    public TransferResult submit(TransferCommand command, Actor actor, String idempotencyKey) {
        String requestHash = command.fingerprint();
        Optional<TransferResult> replay = findReplay(actor, idempotencyKey, requestHash);
        if (replay.isPresent()) {
            return replay.get();
        }
        try {
            Transfer transfer = executor.execute(command, actor, idempotencyKey, requestHash);
            meters.counter("ledgerflow.transfers.completed", "type", command.type().name(),
                    "currency", command.amount().currency().getCurrencyCode()).increment();
            return new TransferResult(transfer, false);
        } catch (dev.ledgerflow.common.DomainException e) {
            meters.counter("ledgerflow.transfers.rejected", "code", e.code()).increment();
            throw e;
        } catch (DataIntegrityViolationException e) {
            if (!isIdempotencyConflict(e)) {
                throw e;
            }
            meters.counter("ledgerflow.transfers.idempotent_race").increment();
            // Lost the race against a concurrent request with the same key: it has committed now.
            return findReplay(actor, idempotencyKey, requestHash).orElseThrow(() -> e);
        }
    }

    /** Visible to operators and to the owners of either side of the transfer. */
    @Transactional(readOnly = true)
    public Transfer get(UUID id, Actor actor) {
        Transfer transfer = transfers.findById(id).orElseThrow(() -> new NotFoundException("transfer", id));
        if (!actor.isOperator()) {
            Map<UUID, String> owners = accounts.owners(List.of(transfer.getSourceAccountId(), transfer.getDestinationAccountId()));
            if (owners.values().stream().noneMatch(actor::owns)) {
                throw new NotFoundException("transfer", id);
            }
        }
        return transfer;
    }

    private Optional<TransferResult> findReplay(Actor actor, String idempotencyKey, String requestHash) {
        return transfers.findByInitiatedByAndIdempotencyKey(actor.username(), idempotencyKey).map(existing -> {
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
