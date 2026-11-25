package dev.ledgerflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;

/**
 * Fires requests at the same instant to prove the guarantees hold under contention, not just in
 * sequential happy-path tests.
 */
class ConcurrencyIntegrationTest extends IntegrationTest {

    @AfterEach
    void ledgerStaysConsistent() {
        assertThat(ledgerImbalance()).isZero();
        assertThat(accountsOutOfSyncWithLedger()).isZero();
    }

    @Test
    void parallelTransfersNeverOverdrawAnAccount() throws Exception {
        TestUser alice = newCustomer();
        TestUser bob = newCustomer();
        UUID source = alice.openAccount("USD");
        UUID destination = bob.openAccount("USD");
        alice.deposit(source, "10.00", "USD");

        // 50 requests for 1.00 each against a balance of 10.00: exactly 10 can succeed.
        List<HttpStatusCode> statuses = runConcurrently(50,
                i -> alice.transfer(UUID.randomUUID().toString(), source, destination, "1.00", "USD"));

        assertThat(statuses).filteredOn(s -> s.value() == 201).hasSize(10);
        assertThat(statuses).filteredOn(s -> s.value() == 422).hasSize(40);
        assertThat(alice.balance(source)).isEqualByComparingTo("0.00");
        assertThat(bob.balance(destination)).isEqualByComparingTo("10.00");
    }

    @Test
    void opposingTransfersDoNotDeadlock() throws Exception {
        TestUser alice = newCustomer();
        TestUser bob = newCustomer();
        UUID a = alice.openAccount("EUR");
        UUID b = bob.openAccount("EUR");
        alice.deposit(a, "100.00", "EUR");
        bob.deposit(b, "100.00", "EUR");

        // Half go A->B, half go B->A. Without ordered locking this deadlocks under load.
        List<HttpStatusCode> statuses = runConcurrently(40, i -> i % 2 == 0
                ? alice.transfer(UUID.randomUUID().toString(), a, b, "1.00", "EUR")
                : bob.transfer(UUID.randomUUID().toString(), b, a, "1.00", "EUR"));

        assertThat(statuses).allMatch(s -> s.value() == 201);
        assertThat(alice.balance(a)).isEqualByComparingTo("100.00");
        assertThat(bob.balance(b)).isEqualByComparingTo("100.00");
    }

    @Test
    void sameIdempotencyKeyInParallelMovesMoneyExactlyOnce() throws Exception {
        TestUser alice = newCustomer();
        UUID source = alice.openAccount("GBP");
        UUID destination = newCustomer().openAccount("GBP");
        alice.deposit(source, "50.00", "GBP");
        String key = "retry-storm-" + UUID.randomUUID();

        List<ResponseEntity<Map>> responses = runConcurrentlyForResponses(20,
                i -> alice.transfer(key, source, destination, "5.00", "GBP"));

        assertThat(responses).allMatch(r -> r.getStatusCode().is2xxSuccessful());
        assertThat(responses).extracting(r -> r.getBody().get("id")).containsOnly(responses.getFirst().getBody().get("id"));
        assertThat(responses).filteredOn(r -> "false".equals(r.getHeaders().getFirst("Idempotent-Replayed"))).hasSize(1);
        assertThat(alice.balance(source)).isEqualByComparingTo("45.00");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM transfers WHERE idempotency_key = ?", Long.class, key))
                .isEqualTo(1);
    }

    @Test
    void reusingAKeyWithADifferentBodyIsRejected() {
        TestUser alice = newCustomer();
        UUID source = alice.openAccount("INR");
        UUID destination = alice.openAccount("INR");
        alice.deposit(source, "500.00", "INR");
        String key = UUID.randomUUID().toString();

        assertThat(alice.transfer(key, source, destination, "100.00", "INR").getStatusCode().value()).isEqualTo(201);
        ResponseEntity<Map> second = alice.transfer(key, source, destination, "200.00", "INR");

        assertThat(second.getStatusCode().value()).isEqualTo(422);
        assertThat(second.getBody()).containsEntry("code", "idempotency_key_reused");
        assertThat(alice.balance(source)).isEqualByComparingTo("400.00");
    }

    private interface Request {
        ResponseEntity<Map> send(int index);
    }

    private List<HttpStatusCode> runConcurrently(int count, Request request) throws Exception {
        return runConcurrentlyForResponses(count, request).stream().map(ResponseEntity::getStatusCode).toList();
    }

    /** Starts all requests behind a latch so they hit the server at the same moment. */
    private List<ResponseEntity<Map>> runConcurrentlyForResponses(int count, Request request) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(count)) {
            List<Future<ResponseEntity<Map>>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int index = i;
                Callable<ResponseEntity<Map>> task = () -> {
                    start.await();
                    return request.send(index);
                };
                futures.add(pool.submit(task));
            }
            start.countDown();
            List<ResponseEntity<Map>> results = new ArrayList<>();
            for (Future<ResponseEntity<Map>> f : futures) {
                results.add(f.get());
            }
            return results;
        }
    }
}
