package dev.ledgerflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaTemplate;

class ReliabilityIntegrationTest extends IntegrationTest {

    static WebhookReceiver receiver;

    @Autowired
    KafkaTemplate<String, String> kafka;

    @Autowired
    KafkaAdmin kafkaAdmin;

    @BeforeAll
    static void startReceiver() throws Exception {
        receiver = new WebhookReceiver();
    }

    @AfterAll
    static void stopReceiver() {
        receiver.close();
    }

    @Test
    void transferIsDeliveredToTheRecipientsWebhookWithAValidSignature() throws Exception {
        TestUser alice = newCustomer();
        TestUser bob = newCustomer();
        String path = "/bob-" + UUID.randomUUID();
        Map<?, ?> endpoint = registerWebhook(bob, receiver.url(path)).getBody();
        String secret = (String) endpoint.get("secret");

        UUID from = alice.openAccount("USD");
        UUID to = bob.openAccount("USD");
        alice.deposit(from, "50.00", "USD");
        String transferId = (String) alice.transfer(UUID.randomUUID().toString(), from, to, "12.00", "USD").getBody().get("id");

        await().atMost(Duration.ofSeconds(20)).until(() -> receiver.at(path).stream().anyMatch(r -> r.body().contains(transferId)));
        WebhookReceiver.Received call = receiver.at(path).stream().filter(r -> r.body().contains(transferId)).findFirst().orElseThrow();

        assertThat(call.header("X-LedgerFlow-Event-Type")).isEqualTo("TransferCompleted");
        String signature = call.header("X-LedgerFlow-Signature");
        long timestamp = Long.parseLong(signature.substring(2, signature.indexOf(',')));
        assertThat(signature).isEqualTo("t=" + timestamp + ",v1=" + hmac(secret, timestamp + "." + call.body()));
    }

    @Test
    void failingEndpointIsRetriedThenDeadLetteredThenRedeliveredByAnOperator() {
        TestUser alice = newCustomer();
        String path = "/flaky-" + UUID.randomUUID();
        receiver.flakyStatus.set(500);
        String endpointId = (String) registerWebhook(alice, receiver.url(path)).getBody().get("id");

        UUID account = alice.openAccount("EUR");
        alice.deposit(account, "5.00", "EUR");

        // 3 attempts (max-attempts=3 in tests), then the delivery is DEAD and the record is on the DLT.
        await().atMost(Duration.ofSeconds(30)).until(() -> "DEAD".equals(deliveryStatus(endpointId)));
        assertThat(receiver.at(path)).hasSize(3);
        assertThat(readDeadLetters()).anySatisfy(r -> assertThat(r.value()).contains(account.toString()));

        TestUser ops = operator();
        List<Map<String, Object>> failed = ops.http().get().uri("/api/v1/ops/webhook-deliveries/failed").retrieve().body(List.class);
        Map<String, Object> dead = failed.stream().filter(d -> endpointId.equals(d.get("endpointId"))).findFirst().orElseThrow();

        receiver.flakyStatus.set(200); // the customer fixed their endpoint
        Map<?, ?> redelivered = ops.http().post().uri("/api/v1/ops/webhook-deliveries/{id}/redeliver", dead.get("id"))
                .retrieve().body(Map.class);
        assertThat(redelivered.get("status")).isEqualTo("DELIVERED");
        assertThat(redelivered.get("attempts")).isEqualTo(4);
    }

    @Test
    void aRedeliveredKafkaRecordDoesNotCallTheEndpointTwice() throws Exception {
        TestUser alice = newCustomer();
        String path = "/once-" + UUID.randomUUID();
        String endpointId = (String) registerWebhook(alice, receiver.url(path)).getBody().get("id");
        UUID account = alice.openAccount("GBP");
        alice.deposit(account, "9.00", "GBP");
        await().atMost(Duration.ofSeconds(20)).until(() -> receiver.at(path).size() == 1);

        // Simulate at-least-once delivery: the relay publishes the same event again (same eventId).
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT id, aggregate_id, payload::text AS payload FROM outbox_events WHERE event_type = 'TransferCompleted' "
                        + "AND payload->>'destinationAccountId' = ?", account.toString());
        var duplicate = new ProducerRecord<>("ledgerflow.transfer.events", row.get("aggregate_id").toString(), (String) row.get("payload"));
        duplicate.headers().add("eventId", row.get("id").toString().getBytes(StandardCharsets.UTF_8));
        duplicate.headers().add("eventType", "TransferCompleted".getBytes(StandardCharsets.UTF_8));
        kafka.send(duplicate).get();

        Thread.sleep(3000);
        assertThat(receiver.at(path)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM webhook_deliveries WHERE endpoint_id = ?::uuid",
                Long.class, endpointId)).isEqualTo(1);
    }

    @Test
    void reconciliationDetectsABalanceThatDisagreesWithTheLedger() {
        TestUser alice = newCustomer();
        UUID account = alice.openAccount("USD");
        alice.deposit(account, "30.00", "USD");
        TestUser ops = operator();

        Map<?, ?> clean = ops.http().post().uri("/api/v1/ops/reconciliation/runs").retrieve().body(Map.class);
        assertThat(clean.get("status")).isEqualTo("OK");

        // Simulate a bug that changed a balance without a ledger entry.
        jdbc.update("UPDATE accounts SET balance_minor = balance_minor + 1 WHERE id = ?", account);
        try {
            Map<?, ?> run = ops.http().post().uri("/api/v1/ops/reconciliation/runs").retrieve().body(Map.class);
            assertThat(run.get("status")).isEqualTo("MISMATCH");
            assertThat(run.get("mismatched")).isEqualTo(1);
            assertThat((List<Map<String, Object>>) run.get("mismatches")).singleElement()
                    .satisfies(m -> assertThat(m).containsEntry("accountId", account.toString())
                            .containsEntry("cachedBalanceMinor", 3001).containsEntry("ledgerBalanceMinor", 3000));
        } finally {
            jdbc.update("UPDATE accounts SET balance_minor = balance_minor - 1 WHERE id = ?", account);
        }
        assertThat(alice.http().post().uri("/api/v1/ops/reconciliation/runs").retrieve().toEntity(Map.class)
                .getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void moneyMovementsAreRateLimitedPerUser() {
        TestUser alice = newCustomer();
        UUID account = alice.openAccount("INR");
        ResponseEntity<Map> last = null;
        for (int i = 0; i < 61; i++) {   // limit is 60 per minute
            last = alice.deposit(account, "1.00", "INR");
        }
        assertThat(last.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(last.getBody()).containsEntry("code", "rate_limited");
        assertThat(last.getHeaders().getFirst("Retry-After")).isNotBlank();
        assertThat(alice.balance(account)).isEqualByComparingTo("60.00");

        // Another user is not affected.
        TestUser bob = newCustomer();
        assertThat(bob.deposit(bob.openAccount("INR"), "1.00", "INR").getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void liveStreamPushesTransfersToTheirOwnersOnly() throws Exception {
        TestUser alice = newCustomer();
        TestUser bob = newCustomer();
        TestUser carol = newCustomer();
        UUID from = alice.openAccount("USD");
        UUID to = bob.openAccount("USD");
        alice.deposit(from, "10.00", "USD");

        try (HttpClient client = HttpClient.newHttpClient()) {
            assertLiveStream(client, alice, bob, carol, from, to);
            client.shutdownNow(); // close the open SSE connections so the test JVM can exit promptly
        }
    }

    private void assertLiveStream(HttpClient client, TestUser alice, TestUser bob, TestUser carol, UUID from, UUID to)
            throws Exception {
        CompletableFuture<HttpResponse<Stream<String>>> bobStream = openStream(client, token(bob.username()));
        CompletableFuture<HttpResponse<Stream<String>>> carolStream = openStream(client, token(carol.username()));
        var bobLines = new java.util.concurrent.LinkedBlockingQueue<String>();
        var carolLines = new java.util.concurrent.LinkedBlockingQueue<String>();
        Thread.ofVirtual().start(() -> bobStream.join().body().forEach(bobLines::add));
        Thread.ofVirtual().start(() -> carolStream.join().body().forEach(carolLines::add));
        await().atMost(Duration.ofSeconds(10)).until(() -> bobLines.contains("event:ready") && carolLines.contains("event:ready"));
        Thread.sleep(1500); // let the live consumer finish joining its partitions

        String transferId = (String) alice.transfer(UUID.randomUUID().toString(), from, to, "4.00", "USD").getBody().get("id");

        await().atMost(Duration.ofSeconds(15)).until(() -> bobLines.stream().anyMatch(l -> l.contains(transferId)));
        assertThat(bobLines).contains("event:transfer");
        Thread.sleep(1000);
        assertThat(carolLines).noneMatch(l -> l.contains(transferId));
    }

    private CompletableFuture<HttpResponse<Stream<String>>> openStream(HttpClient client, String token) {
        return client.sendAsync(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/stream"))
                .header("Authorization", "Bearer " + token).header("Accept", "text/event-stream").build(),
                HttpResponse.BodyHandlers.ofLines());
    }

    private String token(String username) {
        return (String) anonymous.post().uri("/api/v1/auth/login")
                .body(Map.of("username", username, "password", PASSWORD)).retrieve().body(Map.class).get("accessToken");
    }

    private ResponseEntity<Map> registerWebhook(TestUser user, String url) {
        ResponseEntity<Map> response = user.http().post().uri("/api/v1/webhooks").body(Map.of("url", url))
                .retrieve().toEntity(Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response;
    }

    private String deliveryStatus(String endpointId) {
        List<String> statuses = jdbc.queryForList("SELECT status FROM webhook_deliveries WHERE endpoint_id = ?::uuid",
                String.class, endpointId);
        return statuses.isEmpty() ? null : statuses.getFirst();
    }

    private List<ConsumerRecord<String, String>> readDeadLetters() {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG,
                kafkaAdmin.getConfigurationProperties().get(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG));
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "dlt-test-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (var consumer = new KafkaConsumer<>(props, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("ledgerflow.transfer.events.DLT"));
            List<ConsumerRecord<String, String>> all = new java.util.ArrayList<>();
            long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (System.nanoTime() < deadline) {
                consumer.poll(Duration.ofMillis(500)).forEach(all::add);
                if (!all.isEmpty()) {
                    break;
                }
            }
            return all;
        }
    }

    private static String hmac(String secret, String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
    }
}
