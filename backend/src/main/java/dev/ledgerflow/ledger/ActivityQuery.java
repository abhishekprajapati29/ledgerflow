package dev.ledgerflow.ledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read model for "what happened on this account": each ledger entry joined with the other side of
 * its transfer, so a reader can say who the money came from or went to. Access checks are the
 * caller's job.
 */
@Component
public class ActivityQuery {

    private final JdbcClient jdbc;

    public ActivityQuery(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<ActivityItem> recent(UUID accountId, Instant since, int limit) {
        return jdbc.sql("""
                SELECT e.id, e.transfer_id, e.direction, e.amount_minor, e.currency, e.balance_after_minor, e.created_at,
                       t.type AS transfer_type, oa.owner_ref AS counterparty, oa.type AS counterparty_type
                FROM ledger_entries e
                JOIN transfers t ON t.id = e.transfer_id
                JOIN ledger_entries o ON o.transfer_id = e.transfer_id AND o.id <> e.id
                JOIN accounts oa ON oa.id = o.account_id
                WHERE e.account_id = ? AND e.created_at >= ?
                ORDER BY e.id DESC
                LIMIT ?""")
                .params(accountId, java.sql.Timestamp.from(since), limit)
                .query((rs, i) -> {
                    int digits = Currency.getInstance(rs.getString("currency")).getDefaultFractionDigits();
                    boolean external = "SYSTEM".equals(rs.getString("counterparty_type"));
                    return new ActivityItem(rs.getLong("id"), rs.getObject("transfer_id", UUID.class),
                            Direction.valueOf(rs.getString("direction")), rs.getString("transfer_type"),
                            BigDecimal.valueOf(rs.getLong("amount_minor"), digits), rs.getString("currency"),
                            BigDecimal.valueOf(rs.getLong("balance_after_minor"), digits),
                            external ? "external deposit" : rs.getString("counterparty"),
                            rs.getTimestamp("created_at").toInstant());
                })
                .list();
    }

    public record ActivityItem(long entryId, UUID transferId, Direction direction, String transferType,
                               BigDecimal amount, String currency, BigDecimal balanceAfter, String counterparty,
                               Instant createdAt) {
    }
}
