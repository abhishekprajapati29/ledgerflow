package dev.ledgerflow.transfer;

import dev.ledgerflow.account.Account;
import dev.ledgerflow.account.AccountRepository;
import dev.ledgerflow.audit.AuditLog;
import dev.ledgerflow.common.Actor;
import dev.ledgerflow.common.ForbiddenException;
import dev.ledgerflow.common.NotFoundException;
import dev.ledgerflow.ledger.Direction;
import dev.ledgerflow.ledger.LedgerEntry;
import dev.ledgerflow.ledger.LedgerEntryRepository;
import dev.ledgerflow.outbox.OutboxWriter;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Runs one transfer in one database transaction: lock both accounts, move the balance, write
 * the transfer, both ledger entries and the outbox event. Either all of it commits or none of it.
 */
@Component
class TransferExecutor {

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final LedgerEntryRepository entries;
    private final OutboxWriter outbox;
    private final AuditLog audit;
    private final Clock clock;

    TransferExecutor(AccountRepository accounts, TransferRepository transfers, LedgerEntryRepository entries,
                     OutboxWriter outbox, AuditLog audit, Clock clock) {
        this.accounts = accounts;
        this.transfers = transfers;
        this.entries = entries;
        this.outbox = outbox;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    Transfer execute(TransferCommand command, Actor actor, String idempotencyKey, String requestHash) {
        if (actor.isOperator()) {
            throw new ForbiddenException("operators cannot move customer money");
        }
        UUID sourceId = command.source() != null
                ? command.source()
                : accounts.findSystemAccount(command.amount().currency().getCurrencyCode())
                        .orElseThrow(() -> new NotFoundException("system_account", command.amount().currency()))
                        .getId();
        UUID destinationId = command.destination();
        if (sourceId.equals(destinationId)) {
            throw new SameAccountException();
        }

        // Always lock in the same (id) order. Two opposite transfers A->B and B->A would otherwise
        // each hold one lock and wait for the other: a deadlock.
        Account first = lock(sourceId.compareTo(destinationId) < 0 ? sourceId : destinationId);
        Account second = lock(sourceId.compareTo(destinationId) < 0 ? destinationId : sourceId);
        Account source = first.getId().equals(sourceId) ? first : second;
        Account destination = source == first ? second : first;

        // Ownership is checked on the locked rows. Someone else's account answers 404, like a missing one.
        Account mustOwn = command.type() == TransferType.DEPOSIT ? destination : source;
        if (!actor.owns(mustOwn.getOwnerRef())) {
            throw new NotFoundException("account", mustOwn.getId());
        }

        Instant now = clock.instant();
        source.debit(command.amount(), now);
        destination.credit(command.amount(), now);

        Transfer transfer = transfers.save(Transfer.completed(command.type(), sourceId, destinationId,
                command.amount(), actor.username(), idempotencyKey, requestHash, now));

        String currency = command.amount().currency().getCurrencyCode();
        long amount = command.amount().minorUnits();
        entries.saveAll(List.of(
                new LedgerEntry(transfer.getId(), sourceId, Direction.DEBIT, amount, currency,
                        source.getBalance().minorUnits(), now),
                new LedgerEntry(transfer.getId(), destinationId, Direction.CREDIT, amount, currency,
                        destination.getBalance().minorUnits(), now)));

        outbox.append("transfer", transfer.getId(), "TransferCompleted", new TransferCompletedEvent(
                1, transfer.getId(), transfer.getType(), sourceId, destinationId, amount,
                command.amount().toDecimal(), currency, now));
        audit.record(actor, command.type() == TransferType.DEPOSIT ? "deposit.completed" : "transfer.completed",
                "transfer", transfer.getId(), Map.of("amount", command.amount().toString(),
                        "source", sourceId.toString(), "destination", destinationId.toString()));
        return transfer;
    }

    private Account lock(UUID id) {
        return accounts.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("account", id));
    }
}
