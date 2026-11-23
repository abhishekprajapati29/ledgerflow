package dev.ledgerflow.account;

import dev.ledgerflow.common.NotFoundException;
import dev.ledgerflow.outbox.OutboxWriter;
import java.time.Clock;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final AccountRepository accounts;
    private final OutboxWriter outbox;
    private final Clock clock;

    public AccountService(AccountRepository accounts, OutboxWriter outbox, Clock clock) {
        this.accounts = accounts;
        this.outbox = outbox;
        this.clock = clock;
    }

    @Transactional
    public Account open(String ownerRef, Currency currency) {
        Account account = accounts.save(Account.openCustomerAccount(ownerRef, currency, clock.instant()));
        outbox.append("account", account.getId(), "AccountOpened", new AccountOpenedEvent(
                account.getId(), account.getOwnerRef(), account.getCurrency().getCurrencyCode(), account.getCreatedAt()));
        return account;
    }

    @Transactional(readOnly = true)
    public Account get(UUID id) {
        return accounts.findById(id).orElseThrow(() -> new NotFoundException("account", id));
    }

    @Transactional(readOnly = true)
    public List<Account> list(String ownerRef, int limit) {
        return ownerRef == null
                ? accounts.findByTypeOrderByCreatedAtDesc(AccountType.CUSTOMER, Limit.of(limit))
                : accounts.findByOwnerRefAndTypeOrderByCreatedAtDesc(ownerRef, AccountType.CUSTOMER, Limit.of(limit));
    }
}
