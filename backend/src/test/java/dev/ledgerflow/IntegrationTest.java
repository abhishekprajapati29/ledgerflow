package dev.ledgerflow;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.client.RestClient;

/** Base class: boots the full app on a random port and talks to it over real HTTP as real users. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "ledgerflow.bootstrap.operator-username=" + IntegrationTest.OPERATOR,
        "ledgerflow.bootstrap.operator-password=" + IntegrationTest.OPERATOR_PASSWORD,
        "ledgerflow.outbox.poll-interval=200ms",
        "ledgerflow.rate-limit.auth-per-ip=100000",
        "ledgerflow.webhooks.allow-private-targets=true",
        "ledgerflow.webhooks.max-attempts=3",
        "ledgerflow.webhooks.initial-backoff=100ms"
})
@Import(TestcontainersConfiguration.class)
public abstract class IntegrationTest {

    protected static final String OPERATOR = "ops-admin";
    protected static final String OPERATOR_PASSWORD = "operator-password-123";
    protected static final String PASSWORD = "correct-horse-battery";

    @LocalServerPort
    int port;

    @Autowired
    protected JdbcTemplate jdbc;

    /** Unauthenticated client. Non-2xx responses are returned, not thrown, so tests can assert on them. */
    protected RestClient anonymous;

    @BeforeEach
    void setUpClient() {
        anonymous = client(null);
    }

    protected RestClient client(String bearerToken) {
        RestClient.Builder builder = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { });
        if (bearerToken != null) {
            builder.defaultHeader("Authorization", "Bearer " + bearerToken);
        }
        return builder.build();
    }

    protected TestUser newCustomer() {
        String username = "u-" + UUID.randomUUID().toString().substring(0, 12);
        ResponseEntity<Map> response = anonymous.post().uri("/api/v1/auth/register")
                .body(Map.of("username", username, "password", PASSWORD)).retrieve().toEntity(Map.class);
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new AssertionError("register failed: " + response);
        }
        return new TestUser(username, client((String) response.getBody().get("accessToken")));
    }

    protected TestUser operator() {
        Map<?, ?> body = anonymous.post().uri("/api/v1/auth/login")
                .body(Map.of("username", OPERATOR, "password", OPERATOR_PASSWORD)).retrieve().body(Map.class);
        return new TestUser(OPERATOR, client((String) body.get("accessToken")));
    }

    /** A logged-in user and their HTTP client, with helpers for the common calls. */
    protected record TestUser(String username, RestClient http) {

        public UUID openAccount(String currency) {
            Map<?, ?> body = http.post().uri("/api/v1/accounts").body(Map.of("currency", currency))
                    .retrieve().body(Map.class);
            return UUID.fromString((String) body.get("id"));
        }

        public ResponseEntity<Map> deposit(UUID account, String amount, String currency) {
            return http.post().uri("/api/v1/accounts/{id}/deposits", account)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .body(Map.of("amount", amount, "currency", currency))
                    .retrieve().toEntity(Map.class);
        }

        public ResponseEntity<Map> transfer(String key, UUID from, UUID to, String amount, String currency) {
            return http.post().uri("/api/v1/transfers")
                    .header("Idempotency-Key", key)
                    .body(Map.of("sourceAccountId", from, "destinationAccountId", to,
                            "amount", amount, "currency", currency))
                    .retrieve().toEntity(Map.class);
        }

        public ResponseEntity<Map> getAccount(UUID account) {
            return http.get().uri("/api/v1/accounts/{id}", account).retrieve().toEntity(Map.class);
        }

        public BigDecimal balance(UUID account) {
            return new BigDecimal(getAccount(account).getBody().get("balance").toString());
        }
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
