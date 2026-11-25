package dev.ledgerflow.account;

import dev.ledgerflow.audit.AuditLog;
import dev.ledgerflow.common.Actor;
import dev.ledgerflow.common.ForbiddenException;
import dev.ledgerflow.common.NotFoundException;
import dev.ledgerflow.outbox.OutboxWriter;
import java.time.Clock;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Account access rules: a customer sees only accounts they own, and someone else's account answers
 * 404 rather than 403 so that account ids cannot be probed. Operators see everything.
 */
@Service
public class AccountService {

    private final AccountRepository accounts;
    private final OutboxWriter outbox;
    private final AuditLog audit;
    private final Clock clock;

    public AccountService(AccountRepository accounts, OutboxWriter outbox, AuditLog audit, Clock clock) {
        this.accounts = accounts;
        this.outbox = outbox;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public Account open(Actor actor, Currency currency) {
        if (actor.isOperator()) {
            throw new ForbiddenException("operators cannot hold customer accounts");
        }
        Account account = accounts.save(Account.openCustomerAccount(actor.username(), currency, clock.instant()));
        outbox.append("account", account.getId(), "AccountOpened", new AccountOpenedEvent(
                account.getId(), account.getOwnerRef(), account.getCurrency().getCurrencyCode(), account.getCreatedAt()));
        audit.record(actor, "account.opened", "account", account.getId(), Map.of("currency", currency.getCurrencyCode()));
        return account;
    }

    @Transactional(readOnly = true)
    public Account getVisible(UUID id, Actor actor) {
        Account account = accounts.findById(id).orElseThrow(() -> new NotFoundException("account", id));
        if (!actor.isOperator() && !actor.owns(account.getOwnerRef())) {
            throw new NotFoundException("account", id);
        }
        return account;
    }

    @Transactional(readOnly = true)
    public List<Account> list(Actor actor, String ownerFilter, int limit) {
        if (!actor.isOperator()) {
            return accounts.findByOwnerRefAndTypeOrderByCreatedAtDesc(actor.username(), AccountType.CUSTOMER, Limit.of(limit));
        }
        return ownerFilter == null
                ? accounts.findByTypeOrderByCreatedAtDesc(AccountType.CUSTOMER, Limit.of(limit))
                : accounts.findByOwnerRefAndTypeOrderByCreatedAtDesc(ownerFilter, AccountType.CUSTOMER, Limit.of(limit));
    }

    /** Owner usernames for a set of accounts, for access checks in other modules. */
    @Transactional(readOnly = true)
    public Map<UUID, String> owners(List<UUID> ids) {
        return accounts.findAllById(ids).stream()
                .collect(java.util.stream.Collectors.toMap(Account::getId, Account::getOwnerRef));
    }

    @Transactional
    public Account freeze(UUID id, Actor operator, String reason) {
        Account account = accounts.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("account", id));
        account.freeze(clock.instant());
        audit.record(operator, "account.frozen", "account", id, Map.of("reason", reason));
        outbox.append("account", id, "AccountFrozen", new AccountStatusChangedEvent(id, account.getStatus(), reason, clock.instant()));
        return account;
    }

    @Transactional
    public Account unfreeze(UUID id, Actor operator, String reason) {
        Account account = accounts.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("account", id));
        account.unfreeze(clock.instant());
        audit.record(operator, "account.unfrozen", "account", id, Map.of("reason", reason));
        outbox.append("account", id, "AccountUnfrozen", new AccountStatusChangedEvent(id, account.getStatus(), reason, clock.instant()));
        return account;
    }
}
