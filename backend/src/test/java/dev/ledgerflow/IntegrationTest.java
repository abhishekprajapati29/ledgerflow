package dev.ledgerflow;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;
import org.junit.jupiter.api.BeforeEach;

/** Base class: boots the full app on a random port and talks to it over real HTTP. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
public abstract class IntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    protected JdbcTemplate jdbc;

    protected RestClient http;

    @BeforeEach
    void setUpClient() {
        http = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { }) // let tests assert on errors
                .build();
    }

    @SuppressWarnings("unchecked")
    protected UUID openAccount(String currency) {
        Map<String, Object> body = http.post().uri("/api/v1/accounts")
                .body(Map.of("ownerRef", "user-" + UUID.randomUUID(), "currency", currency))
                .retrieve().body(Map.class);
        return UUID.fromString((String) body.get("id"));
    }

    protected ResponseEntity<Map> deposit(UUID account, String amount, String currency) {
        return http.post().uri("/api/v1/accounts/{id}/deposits", account)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(Map.of("amount", new BigDecimal(amount), "currency", currency))
                .retrieve().toEntity(Map.class);
    }

    protected ResponseEntity<Map> transfer(String key, UUID from, UUID to, String amount, String currency) {
        return http.post().uri("/api/v1/transfers")
                .header("Idempotency-Key", key)
                .body(Map.of("sourceAccountId", from, "destinationAccountId", to,
                        "amount", new BigDecimal(amount), "currency", currency))
                .retrieve().toEntity(Map.class);
    }

    @SuppressWarnings("unchecked")
    protected BigDecimal balance(UUID account) {
        Map<String, Object> body = http.get().uri("/api/v1/accounts/{id}", account).retrieve().body(Map.class);
        return new BigDecimal(body.get("balance").toString());
    }

    /** The core ledger invariant: across all accounts, credits minus debits is exactly zero. */
    protected long ledgerImbalance() {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE direction WHEN 'CREDIT' THEN amount_minor ELSE -amount_minor END), 0)
                FROM ledger_entries""", Long.class);
    }

    /** The cached balance column must equal what the ledger says, for every account. */
    protected long accountsOutOfSyncWithLedger() {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM accounts a
                WHERE a.balance_minor <> COALESCE((
                    SELECT SUM(CASE e.direction WHEN 'CREDIT' THEN e.amount_minor ELSE -e.amount_minor END)
                    FROM ledger_entries e WHERE e.account_id = a.id), 0)""", Long.class);
    }
}
