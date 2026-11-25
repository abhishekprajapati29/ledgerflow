package dev.ledgerflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaAdmin;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class OutboxIntegrationTest extends IntegrationTest {

    /** Holds the Testcontainers broker address (the yml default would point at localhost:9092). */
    @Autowired
    KafkaAdmin kafkaAdmin;

    @Autowired
    JsonMapper json;

    @Test
    void completedTransferIsPublishedToKafkaWithEventHeaders() {
        TestUser alice = newCustomer();
        UUID from = alice.openAccount("USD");
        UUID to = newCustomer().openAccount("USD");
        alice.deposit(from, "20.00", "USD");
        Map<?, ?> transfer = alice.transfer(UUID.randomUUID().toString(), from, to, "7.00", "USD").getBody();
        String transferId = (String) transfer.get("id");

        ConsumerRecord<String, String> record = awaitRecord("ledgerflow.transfer.events", transferId);

        JsonNode event = json.readTree(record.value());
        assertThat(event.get("transferId").asString()).isEqualTo(transferId);
        assertThat(event.get("amountMinor").asLong()).isEqualTo(700);
        assertThat(event.get("currency").asString()).isEqualTo("USD");
        assertThat(event.get("schemaVersion").asInt()).isEqualTo(1);
        assertThat(new String(record.headers().lastHeader("eventType").value(), StandardCharsets.UTF_8))
                .isEqualTo("TransferCompleted");
        assertThat(record.headers().lastHeader("eventId")).isNotNull();
        assertThat(jdbc.queryForObject(
                "SELECT published_at IS NOT NULL FROM outbox_events WHERE aggregate_id = ?::uuid",
                Boolean.class, transferId)).isTrue();
    }

    private ConsumerRecord<String, String> awaitRecord(String topic, String key) {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                kafkaAdmin.getConfigurationProperties().get(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG));
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (var consumer = new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(topic));
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            List<String> seen = new ArrayList<>();
            while (System.nanoTime() < deadline) {
                for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(500))) {
                    if (key.equals(r.key())) {
                        return r;
                    }
                    seen.add(r.key());
                }
            }
            throw new AssertionError("No record with key " + key + " on " + topic + " within 30s; saw " + seen);
        }
    }
}
