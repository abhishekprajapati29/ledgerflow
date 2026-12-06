package dev.ledgerflow.outbox;

import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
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
 * <p>A failed send stops the batch at that event, so events for one aggregate are never published
 * out of order.
 */
@Component
class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository repository;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final int batchSize;
    private final Tracer tracer;

    OutboxRelay(OutboxRepository repository, KafkaTemplate<String, String> kafka, TransactionTemplate tx, Clock clock,
                @Value("${ledgerflow.outbox.batch-size:100}") int batchSize, Tracer tracer) {
        this.tracer = tracer;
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

    /**
     * Sends the whole claimed batch without waiting between records, then waits for the acks in order
     * and marks the successful prefix published. The idempotent producer keeps per-partition order with
     * several requests in flight, so pipelining does not reorder events for one aggregate. If a send
     * fails, the rows from that point stay unpublished and are retried; any later record that Kafka did
     * accept is sent again (at-least-once, consumers de-duplicate on eventId).
     */
    private int publishBatch() {
        List<OutboxEvent> batch = repository.claimBatch(batchSize);
        List<CompletableFuture<?>> acks = new ArrayList<>(batch.size());
        for (OutboxEvent event : batch) {
            Span span = publishSpan(event);
            try (var scope = tracer.withSpan(span)) {
                acks.add(kafka.send(toRecord(event)).whenComplete((result, error) -> {
                    if (error != null) {
                        span.error(error);
                    }
                    span.end();
                }));
            } catch (RuntimeException e) {
                span.error(e);
                span.end();
                acks.add(CompletableFuture.failedFuture(e));
            }
        }
        int sent = 0;
        for (int i = 0; i < batch.size(); i++) {
            OutboxEvent event = batch.get(i);
            try {
                acks.get(i).get(10, TimeUnit.SECONDS);
                event.markPublished(clock.instant());
                sent++;
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
                log.warn("Outbox publish failed for event {} ({}), will retry", event.getId(), event.getEventType(), cause);
                event.markFailed(cause.getClass().getSimpleName() + ": " + cause.getMessage());
                break;
            }
        }
        return sent;
    }

    /**
     * The publish continues the trace of the request that wrote the event, so the Kafka send (and the
     * consumers it reaches) appear under that request instead of under an unrelated polling trace.
     */
    private Span publishSpan(OutboxEvent event) {
        Span.Builder builder = tracer.spanBuilder().name("outbox publish " + event.getEventType())
                .tag("outbox.event_id", event.getId().toString());
        TraceParent.parse(tracer, event.getTraceparent()).ifPresentOrElse(builder::setParent, builder::setNoParent);
        return builder.start();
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
