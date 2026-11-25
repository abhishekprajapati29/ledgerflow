package dev.ledgerflow;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class SecurityIntegrationTest extends IntegrationTest {

    @Test
    void apiRequiresABearerToken() {
        ResponseEntity<Map> response = anonymous.get().uri("/api/v1/accounts").retrieve().toEntity(Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).containsEntry("code", "unauthenticated");
    }

    @Test
    void forgedTokenIsRejected() {
        String forged = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJvcHMtYWRtaW4iLCJyb2xlIjoiT1BFUkFUT1IifQ.c2lnbmF0dXJl";
        ResponseEntity<Map> response = client(forged).get().uri("/api/v1/accounts").retrieve().toEntity(Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void wrongPasswordAndUnknownUserGetTheSameAnswer() {
        TestUser alice = newCustomer();
        ResponseEntity<Map> wrongPassword = anonymous.post().uri("/api/v1/auth/login")
                .body(Map.of("username", alice.username(), "password", "wrong-password-xx")).retrieve().toEntity(Map.class);
        ResponseEntity<Map> unknownUser = anonymous.post().uri("/api/v1/auth/login")
                .body(Map.of("username", "nobody-" + UUID.randomUUID(), "password", "wrong-password-xx"))
                .retrieve().toEntity(Map.class);

        assertThat(wrongPassword.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknownUser.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(wrongPassword.getBody().get("detail")).isEqualTo(unknownUser.getBody().get("detail"));
    }

    @Test
    void duplicateUsernameIsRejected() {
        TestUser alice = newCustomer();
        ResponseEntity<Map> response = anonymous.post().uri("/api/v1/auth/register")
                .body(Map.of("username", alice.username(), "password", PASSWORD)).retrieve().toEntity(Map.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).containsEntry("code", "username_taken");
    }

    @Test
    void refreshTokenIsAnHttpOnlyStrictCookieAndRotates() {
        String username = "u-" + UUID.randomUUID().toString().substring(0, 12);
        ResponseEntity<Map> registered = anonymous.post().uri("/api/v1/auth/register")
                .body(Map.of("username", username, "password", PASSWORD)).retrieve().toEntity(Map.class);
        String setCookie = registered.getHeaders().getFirst(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).contains("HttpOnly").contains("SameSite=Strict").contains("Path=/api/v1/auth");
        String firstToken = cookieValue(setCookie);

        ResponseEntity<Map> refreshed = refresh(firstToken);
        assertThat(refreshed.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(refreshed.getBody().get("accessToken")).isNotNull();
        String secondToken = cookieValue(refreshed.getHeaders().getFirst(HttpHeaders.SET_COOKIE));
        assertThat(secondToken).isNotEqualTo(firstToken);
    }

    @Test
    void reusingARotatedRefreshTokenRevokesTheWholeSession() {
        String username = "u-" + UUID.randomUUID().toString().substring(0, 12);
        ResponseEntity<Map> registered = anonymous.post().uri("/api/v1/auth/register")
                .body(Map.of("username", username, "password", PASSWORD)).retrieve().toEntity(Map.class);
        String stolen = cookieValue(registered.getHeaders().getFirst(HttpHeaders.SET_COOKIE));

        // The legitimate client refreshes; the attacker then replays the old token.
        String legitimate = cookieValue(refresh(stolen).getHeaders().getFirst(HttpHeaders.SET_COOKIE));
        assertThat(refresh(stolen).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // Every token in the family is now dead, including the legitimate one.
        assertThat(refresh(legitimate).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_events WHERE actor = ? AND action = ?",
                Long.class, username, "refresh_token.reuse_detected")).isEqualTo(1);
    }

    @Test
    void customersCannotSeeOrSpendOtherCustomersAccounts() {
        TestUser alice = newCustomer();
        TestUser mallory = newCustomer();
        UUID aliceAccount = alice.openAccount("USD");
        UUID malloryAccount = mallory.openAccount("USD");
        alice.deposit(aliceAccount, "100.00", "USD");

        // 404, not 403: Mallory cannot even learn that the account exists.
        assertThat(mallory.getAccount(aliceAccount).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(mallory.http().get().uri("/api/v1/accounts/{id}/entries", aliceAccount)
                .retrieve().toEntity(Map.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(mallory.transfer(UUID.randomUUID().toString(), aliceAccount, malloryAccount, "50.00", "USD")
                .getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(mallory.deposit(aliceAccount, "1.00", "USD").getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(alice.balance(aliceAccount)).isEqualByComparingTo("100.00");

        List<?> malloryList = mallory.http().get().uri("/api/v1/accounts").retrieve().body(List.class);
        assertThat(malloryList).hasSize(1);
    }

    @Test
    void idempotencyKeysAreScopedPerUser() {
        TestUser alice = newCustomer();
        TestUser mallory = newCustomer();
        UUID a1 = alice.openAccount("USD");
        UUID a2 = alice.openAccount("USD");
        UUID m1 = mallory.openAccount("USD");
        UUID m2 = mallory.openAccount("USD");
        alice.deposit(a1, "10.00", "USD");
        mallory.deposit(m1, "10.00", "USD");
        String sharedKey = "same-key-" + UUID.randomUUID();

        ResponseEntity<Map> aliceTransfer = alice.transfer(sharedKey, a1, a2, "1.00", "USD");
        ResponseEntity<Map> malloryTransfer = mallory.transfer(sharedKey, m1, m2, "1.00", "USD");

        assertThat(aliceTransfer.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(malloryTransfer.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(malloryTransfer.getBody().get("id")).isNotEqualTo(aliceTransfer.getBody().get("id"));
    }

    @Test
    void operatorsCanFreezeAccountsAndCustomersCannot() {
        TestUser alice = newCustomer();
        UUID account = alice.openAccount("EUR");
        UUID other = alice.openAccount("EUR");
        alice.deposit(account, "20.00", "EUR");

        ResponseEntity<Map> byCustomer = alice.http().post().uri("/api/v1/ops/accounts/{id}/freeze", account)
                .body(Map.of("reason", "self")).retrieve().toEntity(Map.class);
        assertThat(byCustomer.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        TestUser ops = operator();
        ResponseEntity<Map> frozen = ops.http().post().uri("/api/v1/ops/accounts/{id}/freeze", account)
                .body(Map.of("reason", "suspected fraud")).retrieve().toEntity(Map.class);
        assertThat(frozen.getBody()).containsEntry("status", "FROZEN");

        ResponseEntity<Map> blocked = alice.transfer(UUID.randomUUID().toString(), account, other, "1.00", "EUR");
        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(blocked.getBody()).containsEntry("code", "account_not_active");

        List<Map<String, Object>> audit = ops.http().get().uri("/api/v1/ops/audit?limit=200").retrieve().body(List.class);
        assertThat(audit).anySatisfy(e -> {
            assertThat(e).containsEntry("action", "account.frozen").containsEntry("actor", OPERATOR)
                    .containsEntry("targetId", account.toString());
        });
    }

    @Test
    void operatorsCannotMoveCustomerMoney() {
        TestUser alice = newCustomer();
        UUID account = alice.openAccount("USD");
        UUID other = newCustomer().openAccount("USD");
        alice.deposit(account, "20.00", "USD");

        ResponseEntity<Map> response = operator().transfer(UUID.randomUUID().toString(), account, other, "5.00", "USD");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(alice.balance(account)).isEqualByComparingTo("20.00");
    }

    private ResponseEntity<Map> refresh(String refreshToken) {
        return anonymous.post().uri("/api/v1/auth/refresh")
                .header(HttpHeaders.COOKIE, "lf_refresh=" + refreshToken)
                .retrieve().toEntity(Map.class);
    }

    private static String cookieValue(String setCookie) {
        return setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
    }
}
