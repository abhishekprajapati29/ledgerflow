package dev.ledgerflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class TransferIntegrationTest extends IntegrationTest {

    @AfterEach
    void ledgerStaysConsistent() {
        assertThat(ledgerImbalance()).as("sum of credits minus debits").isZero();
        assertThat(accountsOutOfSyncWithLedger()).as("accounts whose balance disagrees with the ledger").isZero();
    }

    @Test
    void depositThenTransferMovesMoneyAndWritesTwoEntriesPerTransfer() {
        UUID alice = openAccount("USD");
        UUID bob = openAccount("USD");

        assertThat(deposit(alice, "100.00", "USD").getStatusCode()).isEqualTo(HttpStatus.CREATED);
        ResponseEntity<Map> response = transfer(UUID.randomUUID().toString(), alice, bob, "30.25", "USD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("false");
        assertThat(balance(alice)).isEqualByComparingTo("69.75");
        assertThat(balance(bob)).isEqualByComparingTo("30.25");

        Map<?, ?> statement = http.get().uri("/api/v1/accounts/{id}/entries", alice).retrieve().body(Map.class);
        assertThat((java.util.List<?>) statement.get("entries")).hasSize(2);
    }

    @Test
    void rejectsTransferThatWouldOverdrawAndChangesNothing() {
        UUID alice = openAccount("USD");
        UUID bob = openAccount("USD");
        deposit(alice, "10.00", "USD");

        ResponseEntity<Map> response = transfer(UUID.randomUUID().toString(), alice, bob, "10.01", "USD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(response.getBody()).containsEntry("code", "insufficient_funds");
        assertThat(balance(alice)).isEqualByComparingTo("10.00");
        assertThat(balance(bob)).isEqualByComparingTo("0.00");
    }

    @Test
    void rejectsCurrencyMismatch() {
        UUID usd = openAccount("USD");
        UUID eur = openAccount("EUR");
        deposit(usd, "10.00", "USD");

        ResponseEntity<Map> response = transfer(UUID.randomUUID().toString(), usd, eur, "1.00", "USD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(response.getBody()).containsEntry("code", "currency_mismatch");
    }

    @Test
    void rejectsTooManyDecimalPlaces() {
        UUID alice = openAccount("USD");
        ResponseEntity<Map> response = deposit(alice, "1.001", "USD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).containsEntry("code", "invalid_amount");
    }

    @Test
    void requiresIdempotencyKey() {
        UUID alice = openAccount("USD");
        ResponseEntity<Map> response = http.post().uri("/api/v1/accounts/{id}/deposits", alice)
                .body(Map.of("amount", 5, "currency", "USD"))
                .retrieve().toEntity(Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void unknownAccountReturns404() {
        ResponseEntity<Map> response = http.get().uri("/api/v1/accounts/{id}", UUID.randomUUID())
                .retrieve().toEntity(Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("code", "account_not_found");
    }
}
