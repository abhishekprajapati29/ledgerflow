package dev.ledgerflow.insight;

import dev.ledgerflow.ledger.ActivityQuery.ActivityItem;
import dev.ledgerflow.ledger.Direction;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Deterministic explanation with no model at all. Used when no AI provider is configured, when the
 * model fails or times out, and when the model's answer cannot be grounded. Every number it states
 * is computed from the entries, and every claim cites them.
 */
@Component
class RuleBasedExplainer implements Explainer {

    @Override
    public Explanation explain(String question, List<ActivityItem> entries, int days) {
        if (entries.isEmpty()) {
            return new Explanation("There was no activity on this account in the last %d days.".formatted(days),
                    List.of(), "rules", true, 0, 0);
        }
        String currency = entries.getFirst().currency();
        List<ActivityItem> in = entries.stream().filter(e -> e.direction() == Direction.CREDIT).toList();
        List<ActivityItem> out = entries.stream().filter(e -> e.direction() == Direction.DEBIT).toList();
        BigDecimal totalIn = sum(in);
        BigDecimal totalOut = sum(out);
        ActivityItem newest = entries.getFirst();
        ActivityItem oldest = entries.getLast();
        BigDecimal opening = oldest.direction() == Direction.CREDIT
                ? oldest.balanceAfter().subtract(oldest.amount()) : oldest.balanceAfter().add(oldest.amount());

        Set<ActivityItem> cited = new LinkedHashSet<>();
        List<String> sentences = new ArrayList<>();
        sentences.add("In the last %d days the balance went from %s to %s %s [%s] [%s]."
                .formatted(days, opening.toPlainString(), newest.balanceAfter().toPlainString(), currency,
                        ref(oldest), ref(newest)));
        cited.add(oldest);
        cited.add(newest);
        sentences.add("Money in: %s %s across %d payment(s). Money out: %s %s across %d payment(s)."
                .formatted(totalIn.toPlainString(), currency, in.size(), totalOut.toPlainString(), currency, out.size()));

        largest(in).ifPresent(e -> {
            sentences.add("The largest incoming payment was %s %s from %s [%s].".formatted(
                    e.amount().toPlainString(), currency, e.counterparty(), ref(e)));
            cited.add(e);
        });
        largest(out).ifPresent(e -> {
            sentences.add("The largest outgoing payment was %s %s to %s [%s].".formatted(
                    e.amount().toPlainString(), currency, e.counterparty(), ref(e)));
            cited.add(e);
        });
        topCounterparty(out).ifPresent(top -> sentences.add(
                "You sent the most money to %s: %s %s in total.".formatted(top.getKey(), top.getValue().toPlainString(), currency)));

        return new Explanation(String.join(" ", sentences), List.copyOf(cited), "rules", true, 0, entries.size());
    }

    static String ref(ActivityItem e) {
        return "E" + e.entryId();
    }

    private static BigDecimal sum(List<ActivityItem> items) {
        return items.stream().map(ActivityItem::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static Optional<ActivityItem> largest(List<ActivityItem> items) {
        return items.stream().max(Comparator.comparing(ActivityItem::amount));
    }

    private static Optional<Map.Entry<String, BigDecimal>> topCounterparty(List<ActivityItem> out) {
        return out.stream()
                .collect(Collectors.groupingBy(ActivityItem::counterparty,
                        Collectors.reducing(BigDecimal.ZERO, ActivityItem::amount, BigDecimal::add)))
                .entrySet().stream().max(Map.Entry.comparingByValue());
    }
}
