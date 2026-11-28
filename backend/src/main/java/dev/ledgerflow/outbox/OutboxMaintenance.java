package dev.ledgerflow.outbox;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Exposes the publish backlog as a metric and deletes published events after the retention period. */
@Component
class OutboxMaintenance {

    private static final Logger log = LoggerFactory.getLogger(OutboxMaintenance.class);

    private final JdbcClient jdbc;
    private final Clock clock;
    private final Duration retention;

    OutboxMaintenance(JdbcClient jdbc, Clock clock, MeterRegistry meters,
                      @Value("${ledgerflow.outbox.retention:7d}") Duration retention) {
        this.jdbc = jdbc;
        this.clock = clock;
        this.retention = retention;
        // Alert on this: a growing backlog means Kafka is unreachable or the relay is stuck.
        Gauge.builder("ledgerflow.outbox.backlog", this, OutboxMaintenance::backlog)
                .description("events written but not yet published to Kafka").register(meters);
    }

    long backlog() {
        return jdbc.sql("SELECT COUNT(*) FROM outbox_events WHERE published_at IS NULL").query(Long.class).single();
    }

    @Scheduled(cron = "${ledgerflow.outbox.cleanup-cron:0 30 3 * * *}")
    void deletePublished() {
        int deleted = jdbc.sql("DELETE FROM outbox_events WHERE published_at < ?")
                .param(java.sql.Timestamp.from(clock.instant().minus(retention))).update();
        log.info("Deleted {} published outbox events older than {}", deleted, retention);
    }
}
