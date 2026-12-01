package dev.ledgerflow.insight;

import dev.ledgerflow.account.AccountService;
import dev.ledgerflow.audit.AuditLog;
import dev.ledgerflow.common.Actor;
import dev.ledgerflow.ledger.ActivityQuery;
import dev.ledgerflow.ledger.ActivityQuery.ActivityItem;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;

/**
 * Explains an account's activity. Order of preference: the configured model, guarded by a timeout
 * and a circuit breaker; then the deterministic rule-based explainer. A model problem therefore
 * degrades the answer's style, never availability or accuracy.
 */
@Service
class InsightService {

    private static final Logger log = LoggerFactory.getLogger(InsightService.class);
    static final int MAX_ENTRIES = 200;

    private final AccountService accounts;
    private final ActivityQuery activity;
    private final RuleBasedExplainer rules;
    private final Optional<LlmExplainer> llm;
    private final CircuitBreaker breaker;
    private final AuditLog audit;
    private final MeterRegistry meters;
    private final Clock clock;
    private final Duration timeout;

    InsightService(AccountService accounts, ActivityQuery activity, RuleBasedExplainer rules,
                   ObjectProvider<ChatModel> chatModel, CircuitBreakerRegistry breakers, AuditLog audit,
                   MeterRegistry meters, Clock clock,
                   @Value("${ledgerflow.ai.timeout:20s}") Duration timeout,
                   @Value("${ledgerflow.ai.model-label:${spring.ai.model.chat:none}}") String modelLabel) {
        this.accounts = accounts;
        this.activity = activity;
        this.rules = rules;
        this.llm = Optional.ofNullable(chatModel.getIfAvailable()).map(m -> new LlmExplainer(m, modelLabel));
        this.breaker = breakers.circuitBreaker("ai");
        this.audit = audit;
        this.meters = meters;
        this.clock = clock;
        this.timeout = timeout;
        log.info("Account explanations: {}", llm.isPresent() ? "model " + modelLabel + " with rule-based fallback" : "rule-based only");
    }

    Explanation explain(Actor actor, UUID accountId, String question, int days) {
        accounts.getVisible(accountId, actor); // 404 for other people's accounts
        List<ActivityItem> entries = activity.recent(accountId, clock.instant().minus(Duration.ofDays(days)), MAX_ENTRIES);
        Explanation result = llm.map(model -> viaModel(model, question, entries, days))
                .orElseGet(() -> rules.explain(question, entries, days));
        meters.counter("ledgerflow.ai.explanations", "source", result.source().startsWith("llm") ? "llm" : "rules",
                "grounded", Boolean.toString(result.grounded())).increment();
        audit.record(actor, "account.explained", "account", accountId,
                Map.of("source", result.source(), "entries", entries.size(), "removedCitations", result.removedCitations()));
        return result;
    }

    private Explanation viaModel(LlmExplainer model, String question, List<ActivityItem> entries, int days) {
        Timer.Sample sample = Timer.start(meters);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Explanation answer = breaker.executeCallable(() -> CompletableFuture
                    .supplyAsync(() -> model.explain(question, entries, days), executor)
                    .get(timeout.toMillis(), TimeUnit.MILLISECONDS));
            if (!answer.grounded()) {
                log.warn("Model answer was not grounded ({} invented citations); using rule-based answer", answer.removedCitations());
                Explanation fallback = rules.explain(question, entries, days);
                return new Explanation(fallback.answer(), fallback.citations(), "rules (model answer rejected)", true,
                        answer.removedCitations(), entries.size());
            }
            return answer;
        } catch (Exception e) {
            log.warn("Model call failed ({}); using rule-based answer", e.toString());
            Explanation fallback = rules.explain(question, entries, days);
            return new Explanation(fallback.answer(), fallback.citations(), "rules (model unavailable)", true, 0, entries.size());
        } finally {
            sample.stop(meters.timer("ledgerflow.ai.latency"));
        }
    }
}
