package dev.ledgerflow.insight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.ledgerflow.account.AccountService;
import dev.ledgerflow.audit.AuditLog;
import dev.ledgerflow.common.Actor;
import dev.ledgerflow.common.Role;
import dev.ledgerflow.ledger.ActivityQuery;
import dev.ledgerflow.ledger.ActivityQuery.ActivityItem;
import dev.ledgerflow.ledger.Direction;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.ObjectProvider;

class InsightServiceTest {

    private static final Actor ALICE = new Actor("alice", Role.CUSTOMER);
    private static final UUID ACCOUNT = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");

    private final List<ActivityItem> entries = List.of(
            item(12, Direction.DEBIT, "TRANSFER", "40.00", "bob", "60.00"),
            item(11, Direction.CREDIT, "DEPOSIT", "100.00", "external deposit", "100.00"));

    @Test
    void groundedModelAnswerIsReturnedWithVerifiedCitations() {
        InsightService service = service(prompt -> "You deposited 100.00 USD [E11] and sent 40.00 USD to bob [E12].");

        Explanation result = service.explain(ALICE, ACCOUNT, null, 30);

        assertThat(result.source()).isEqualTo("llm:test-model");
        assertThat(result.grounded()).isTrue();
        assertThat(result.citations()).extracting(ActivityItem::entryId).containsExactly(11L, 12L);
    }

    @Test
    void inventedCitationsAreDetectedAndTheAnswerFallsBackToRules() {
        InsightService service = service(prompt -> "You received 5,000 USD from carol [E999] and sent 40.00 USD [E12].");

        Explanation result = service.explain(ALICE, ACCOUNT, null, 30);

        assertThat(result.source()).isEqualTo("rules (model answer rejected)");
        assertThat(result.removedCitations()).isEqualTo(1);
        assertThat(result.answer()).doesNotContain("carol").doesNotContain("E999");
        assertThat(result.citations()).extracting(ActivityItem::entryId).containsOnly(11L, 12L);
    }

    @Test
    void anAnswerWithoutAnyCitationIsRejected() {
        InsightService service = service(prompt -> "Your account looks healthy overall.");

        Explanation result = service.explain(ALICE, ACCOUNT, null, 30);

        assertThat(result.source()).isEqualTo("rules (model answer rejected)");
    }

    @Test
    void modelFailureFallsBackToRules() {
        InsightService service = service(prompt -> {
            throw new IllegalStateException("connection refused");
        });

        Explanation result = service.explain(ALICE, ACCOUNT, null, 30);

        assertThat(result.source()).isEqualTo("rules (model unavailable)");
        assertThat(result.answer()).contains("60.00").contains("[E12]");
    }

    @Test
    void promptContainsOnlyRetrievedEntriesAndTheGuardrails() {
        AtomicReference<String> seen = new AtomicReference<>();
        InsightService service = service(prompt -> {
            seen.set(prompt.getContents());
            return "Sent 40.00 USD [E12].";
        });

        service.explain(ALICE, ACCOUNT, "Where did my money go?", 30);

        assertThat(seen.get())
                .contains("E12 | 2026-12-03 | OUT | TRANSFER | 40.00 USD | bob | 60.00")
                .contains("Use ONLY the ledger entries provided")
                .contains("Question: Where did my money go?");
    }

    @Test
    void ruleBasedOnlyWhenNoModelIsConfigured() {
        InsightService service = service(null);

        Explanation result = service.explain(ALICE, ACCOUNT, null, 30);

        assertThat(result.source()).isEqualTo("rules");
        assertThat(result.answer()).contains("from 0.00 to 60.00 USD")
                .contains("Money in: 100.00 USD across 1 payment(s). Money out: 40.00 USD across 1 payment(s).")
                .contains("largest outgoing payment was 40.00 USD to bob [E12]");
    }

    private InsightService service(java.util.function.Function<Prompt, String> model) {
        AccountService accounts = mock(AccountService.class);
        ActivityQuery activity = mock(ActivityQuery.class);
        when(activity.recent(eq(ACCOUNT), any(), anyInt())).thenReturn(entries);
        ChatModel chatModel = model == null ? null : new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                return new ChatResponse(List.of(new Generation(new AssistantMessage(model.apply(prompt)))));
            }
        };
        @SuppressWarnings("unchecked")
        ObjectProvider<ChatModel> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(chatModel);
        return new InsightService(accounts, activity, new RuleBasedExplainer(), provider, CircuitBreakerRegistry.ofDefaults(),
                mock(AuditLog.class), new SimpleMeterRegistry(), Clock.fixed(NOW, java.time.ZoneOffset.UTC),
                Duration.ofSeconds(5), "test-model");
    }

    private static ActivityItem item(long id, Direction direction, String type, String amount, String counterparty,
                                     String balanceAfter) {
        return new ActivityItem(id, UUID.randomUUID(), direction, type, new BigDecimal(amount), "USD",
                new BigDecimal(balanceAfter), counterparty, NOW.minus(Duration.ofDays(13 - id)));
    }
}
