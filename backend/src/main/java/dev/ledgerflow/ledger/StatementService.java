package dev.ledgerflow.ledger;

import dev.ledgerflow.account.AccountService;
import dev.ledgerflow.common.Actor;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Account statement with keyset (cursor) pagination. Unlike OFFSET paging, a page stays stable
 * while new entries are being written, and page 10,000 costs the same as page 1.
 */
@Service
public class StatementService {

    private final AccountService accounts;
    private final LedgerEntryRepository entries;

    public StatementService(AccountService accounts, LedgerEntryRepository entries) {
        this.accounts = accounts;
        this.entries = entries;
    }

    @Transactional(readOnly = true)
    public Page statement(Actor actor, UUID accountId, Long before, int limit) {
        accounts.getVisible(accountId, actor); // 404 for unknown or someone else's account
        List<LedgerEntry> rows = entries.findByAccountIdAndIdLessThanOrderByIdDesc(
                accountId, before == null ? Long.MAX_VALUE : before, Limit.of(limit + 1));
        boolean hasMore = rows.size() > limit;
        List<LedgerEntry> page = rows.subList(0, Math.min(limit, rows.size()));
        return new Page(page, hasMore ? page.getLast().getId() : null);
    }

    public record Page(List<LedgerEntry> entries, Long nextCursor) {
    }
}
