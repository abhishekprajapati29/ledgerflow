package dev.ledgerflow.outbox;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes committed outbox rows to Kafka. Delivery is at-least-once: if the app crashes after
 * Kafka acknowledges but before the row is marked published, the event is sent again. Consumers
 * de-duplicate using the eventId header.
 *
 * <p>A failed send stops the batch so that events for the same aggregate stay in order.
 */
@Component
class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository repository;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final int batchSize;

    OutboxRelay(OutboxRepository repository, KafkaTemplate<String, String> kafka, TransactionTemplate tx, Clock clock,
                @Value("${ledgerflow.outbox.batch-size:100}") int batchSize) {
        this.repository = repository;
        this.kafka = kafka;
        this.tx = tx;
        this.clock = clock;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${ledgerflow.outbox.poll-interval:500ms}")
    void publishPending() {
        Integer published;
        do {
            published = tx.execute(status -> publishBatch());
        } while (published != null && published == batchSize);
    }

    private int publishBatch() {
        List<OutboxEvent> batch = repository.claimBatch(batchSize);
        int sent = 0;
        for (OutboxEvent event : batch) {
            try {
                kafka.send(toRecord(event)).get(10, TimeUnit.SECONDS);
                event.markPublished(clock.instant());
                sent++;
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                log.warn("Outbox publish failed for event {} ({}), will retry", event.getId(), event.getEventType(), e);
                event.markFailed(e.getClass().getSimpleName() + ": " + e.getMessage());
                break;
            }
        }
        return sent;
    }

    static String topicFor(String aggregateType) {
        return "ledgerflow." + aggregateType + ".events";
    }

    private ProducerRecord<String, String> toRecord(OutboxEvent event) {
        var record = new ProducerRecord<>(topicFor(event.getAggregateType()),
                event.getAggregateId().toString(), event.getPayload());
        record.headers().add("eventId", event.getId().toString().getBytes(StandardCharsets.UTF_8));
        record.headers().add("eventType", event.getEventType().getBytes(StandardCharsets.UTF_8));
        return record;
    }
}
