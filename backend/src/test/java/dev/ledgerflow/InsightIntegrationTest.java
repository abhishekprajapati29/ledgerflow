package dev.ledgerflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Runs with no model configured (the default), so it exercises the full path with the rule-based explainer. */
class InsightIntegrationTest extends IntegrationTest {

    @Test
    void explainsAnAccountWithCitationsThatBelongToIt() {
        TestUser alice = newCustomer();
        TestUser bob = newCustomer();
        UUID account = alice.openAccount("USD");
        UUID bobAccount = bob.openAccount("USD");
        alice.deposit(account, "100.00", "USD");
        alice.transfer(UUID.randomUUID().toString(), account, bobAccount, "35.50", "USD");

        Map<String, Object> body = alice.http().post().uri("/api/v1/accounts/{id}/explain", account)
                .body(Map.of("days", 7)).retrieve().body(Map.class);

        assertThat(body.get("source")).isEqualTo("rules");
        assertThat((String) body.get("answer")).contains("64.50").contains(bob.username());
        List<Map<String, Object>> citations = (List<Map<String, Object>>) body.get("citations");
        assertThat(citations).isNotEmpty();
        List<Long> accountEntryIds = jdbc.queryForList("SELECT id FROM ledger_entries WHERE account_id = ?", Long.class, account);
        assertThat(citations).allSatisfy(c -> assertThat(accountEntryIds).contains(((Number) c.get("entryId")).longValue()));
        assertThat(citations).anySatisfy(c -> assertThat(c).containsEntry("counterparty", bob.username()).containsEntry("amount", "35.50"));
    }

    @Test
    void cannotExplainSomeoneElsesAccount() {
        UUID account = newCustomer().openAccount("USD");
        ResponseEntity<Map> response = newCustomer().http().post().uri("/api/v1/accounts/{id}/explain", account)
                .body(Map.of()).retrieve().toEntity(Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
