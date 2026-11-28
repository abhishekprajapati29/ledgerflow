package dev.ledgerflow.ledger;

import dev.ledgerflow.audit.AuditLog;
import dev.ledgerflow.common.Actor;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.hibernate.id.uuid.UuidVersion7Strategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Independent check that the books balance:
 * <ol>
 *   <li>every account's cached balance equals the sum of its ledger entries, and</li>
 *   <li>credits minus debits over the whole ledger is zero.</li>
 * </ol>
 * Runs nightly and on demand. Uses a PostgreSQL advisory lock so only one instance runs it at a time
 * (no extra scheduler-lock library), and REPEATABLE READ so all checks see the same snapshot even
 * while transfers keep running.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);
    private static final long ADVISORY_LOCK_KEY = 0x4c65646765724cL; // "LedgerL"

    private final JdbcClient jdbc;
    private final AuditLog audit;
    private final JsonMapper json;
    private final Clock clock;
    private final AtomicLong lastMismatches = new AtomicLong();

    public ReconciliationService(JdbcClient jdbc, AuditLog audit, JsonMapper json, Clock clock, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.json = json;
        this.clock = clock;
        Gauge.builder("ledgerflow.reconciliation.mismatched_accounts", lastMismatches, AtomicLong::get)
                .description("accounts whose balance disagreed with the ledger in the last run")
                .register(meters);
    }

    @Scheduled(cron = "${ledgerflow.reconciliation.cron:0 0 2 * * *}")
    void nightly() {
        run(Actor.SYSTEM).ifPresentOrElse(
                r -> log.info("Reconciliation finished: {}", r),
                () -> log.info("Reconciliation skipped: another instance is running it"));
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Optional<Run> run(Actor actor) {
        Boolean locked = jdbc.sql("SELECT pg_try_advisory_xact_lock(?)").param(ADVISORY_LOCK_KEY)
                .query(Boolean.class).single();
        if (!Boolean.TRUE.equals(locked)) {
            return Optional.empty();
        }
        Instant started = clock.instant();
        long accountsChecked = jdbc.sql("SELECT COUNT(*) FROM accounts").query(Long.class).single();
        List<Mismatch> mismatches = jdbc.sql("""
                SELECT a.id, a.currency, a.balance_minor,
                       COALESCE(SUM(CASE e.direction WHEN 'CREDIT' THEN e.amount_minor ELSE -e.amount_minor END), 0) AS ledger_minor
                FROM accounts a LEFT JOIN ledger_entries e ON e.account_id = a.id
                GROUP BY a.id, a.currency, a.balance_minor
                HAVING a.balance_minor <> COALESCE(SUM(CASE e.direction WHEN 'CREDIT' THEN e.amount_minor ELSE -e.amount_minor END), 0)
                LIMIT 100
                """).query((rs, i) -> new Mismatch(rs.getObject("id", UUID.class), rs.getString("currency"),
                        rs.getLong("balance_minor"), rs.getLong("ledger_minor"))).list();
        long imbalance = jdbc.sql("""
                SELECT COALESCE(SUM(CASE direction WHEN 'CREDIT' THEN amount_minor ELSE -amount_minor END), 0)
                FROM ledger_entries""").query(Long.class).single();

        String status = mismatches.isEmpty() && imbalance == 0 ? "OK" : "MISMATCH";
        Run run = new Run(UuidVersion7Strategy.INSTANCE.generateUuid(null), started, clock.instant(), actor.username(),
                accountsChecked, mismatches.size(), imbalance, status, mismatches);
        jdbc.sql("""
                INSERT INTO reconciliation_runs (id, started_at, finished_at, triggered_by, accounts_checked,
                                                 mismatched, imbalance_minor, status, details)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)""")
                .params(run.id(), java.sql.Timestamp.from(run.startedAt()), java.sql.Timestamp.from(run.finishedAt()),
                        run.triggeredBy(), run.accountsChecked(), run.mismatched(), run.imbalanceMinor(), run.status(),
                        json.writeValueAsString(Map.of("mismatches", mismatches)))
                .update();
        lastMismatches.set(mismatches.size());
        audit.record(actor, "reconciliation.run", "reconciliation", run.id(),
                Map.of("status", status, "mismatched", mismatches.size(), "imbalanceMinor", imbalance));
        if (!"OK".equals(status)) {
            log.error("RECONCILIATION MISMATCH: {} account(s), ledger imbalance {}", mismatches.size(), imbalance);
        }
        return Optional.of(run);
    }

    @Transactional(readOnly = true)
    public List<Run> recent(int limit) {
        return jdbc.sql("""
                SELECT id, started_at, finished_at, triggered_by, accounts_checked, mismatched, imbalance_minor, status
                FROM reconciliation_runs ORDER BY started_at DESC LIMIT ?""").param(limit)
                .query((rs, i) -> new Run(rs.getObject("id", UUID.class), rs.getTimestamp("started_at").toInstant(),
                        rs.getTimestamp("finished_at").toInstant(), rs.getString("triggered_by"),
                        rs.getLong("accounts_checked"), rs.getLong("mismatched"), rs.getLong("imbalance_minor"),
                        rs.getString("status"), List.of()))
                .list();
    }

    public record Mismatch(UUID accountId, String currency, long cachedBalanceMinor, long ledgerBalanceMinor) {
    }

    public record Run(UUID id, Instant startedAt, Instant finishedAt, String triggeredBy, long accountsChecked,
                      long mismatched, long imbalanceMinor, String status, List<Mismatch> mismatches) {
    }
}
