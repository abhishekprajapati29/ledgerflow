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
        TestUser alice = newCustomer();
        TestUser bob = newCustomer();
        UUID aliceAcc = alice.openAccount("USD");
        UUID bobAcc = bob.openAccount("USD");

        assertThat(alice.deposit(aliceAcc, "100.00", "USD").getStatusCode()).isEqualTo(HttpStatus.CREATED);
        ResponseEntity<Map> response = alice.transfer(UUID.randomUUID().toString(), aliceAcc, bobAcc, "30.25", "USD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("false");
        assertThat(response.getBody()).containsEntry("amount", "30.25");
        assertThat(alice.balance(aliceAcc)).isEqualByComparingTo("69.75");
        assertThat(bob.balance(bobAcc)).isEqualByComparingTo("30.25");

        Map<?, ?> statement = alice.http().get().uri("/api/v1/accounts/{id}/entries", aliceAcc).retrieve().body(Map.class);
        assertThat((java.util.List<?>) statement.get("entries")).hasSize(2);
    }

    @Test
    void rejectsTransferThatWouldOverdrawAndChangesNothing() {
        TestUser alice = newCustomer();
        UUID from = alice.openAccount("USD");
        UUID to = alice.openAccount("USD");
        alice.deposit(from, "10.00", "USD");

        ResponseEntity<Map> response = alice.transfer(UUID.randomUUID().toString(), from, to, "10.01", "USD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(response.getBody()).containsEntry("code", "insufficient_funds");
        assertThat(alice.balance(from)).isEqualByComparingTo("10.00");
        assertThat(alice.balance(to)).isEqualByComparingTo("0.00");
    }

    @Test
    void rejectsCurrencyMismatch() {
        TestUser alice = newCustomer();
        UUID usd = alice.openAccount("USD");
        UUID eur = alice.openAccount("EUR");
        alice.deposit(usd, "10.00", "USD");

        ResponseEntity<Map> response = alice.transfer(UUID.randomUUID().toString(), usd, eur, "1.00", "USD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(response.getBody()).containsEntry("code", "currency_mismatch");
    }

    @Test
    void rejectsTooManyDecimalPlaces() {
        TestUser alice = newCustomer();
        ResponseEntity<Map> response = alice.deposit(alice.openAccount("USD"), "1.001", "USD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).containsEntry("code", "invalid_amount");
    }

    @Test
    void requiresIdempotencyKey() {
        TestUser alice = newCustomer();
        ResponseEntity<Map> response = alice.http().post().uri("/api/v1/accounts/{id}/deposits", alice.openAccount("USD"))
                .body(Map.of("amount", 5, "currency", "USD"))
                .retrieve().toEntity(Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void unknownAccountReturns404() {
        ResponseEntity<Map> response = newCustomer().getAccount(UUID.randomUUID());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).containsEntry("code", "account_not_found");
    }
}
