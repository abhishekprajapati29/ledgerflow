package dev.ledgerflow.notification;

import dev.ledgerflow.account.AccountService;
import dev.ledgerflow.common.Actor;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Pushes transfer events to connected browsers over Server-Sent Events. Each instance keeps its own
 * connections and reads every event (see liveListenerFactory), then forwards it to the owners of
 * both accounts and to every connected operator.
 */
@Component
class LiveUpdates {

    private static final Duration CONNECTION_LIFETIME = Duration.ofMinutes(30);

    private record Subscriber(Actor actor, SseEmitter emitter) {
    }

    private final Map<String, List<Subscriber>> byUser = new ConcurrentHashMap<>();
    private final AccountService accounts;
    private final JsonMapper json;

    LiveUpdates(AccountService accounts, JsonMapper json) {
        this.accounts = accounts;
        this.json = json;
    }

    SseEmitter subscribe(Actor actor) {
        SseEmitter emitter = new SseEmitter(CONNECTION_LIFETIME.toMillis());
        Subscriber subscriber = new Subscriber(actor, emitter);
        byUser.computeIfAbsent(actor.username(), k -> new CopyOnWriteArrayList<>()).add(subscriber);
        Runnable remove = () -> byUser.getOrDefault(actor.username(), List.of()).remove(subscriber);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        send(subscriber, SseEmitter.event().name("ready").data("{}"));
        return emitter;
    }

    @KafkaListener(id = "live-updates", idIsGroup = false, topics = "ledgerflow.transfer.events", containerFactory = "liveListenerFactory")
    void onTransferEvent(ConsumerRecord<String, String> record) {
        if (byUser.isEmpty()) {
            return;
        }
        TransferEventMessage event = json.readValue(record.value(), TransferEventMessage.class);
        Set<String> owners = accounts.owners(List.of(event.sourceAccountId(), event.destinationAccountId()))
                .values().stream().collect(Collectors.toSet());
        String payload = record.value();
        byUser.values().forEach(subscribers -> subscribers.forEach(s -> {
            if (s.actor().isOperator() || owners.contains(s.actor().username())) {
                send(s, SseEmitter.event().id(EventHeaders.eventId(record).toString()).name("transfer").data(payload));
            }
        }));
    }

    /** Keeps proxies and load balancers from closing idle connections. */
    @Scheduled(fixedRate = 20_000)
    void heartbeat() {
        byUser.values().forEach(subscribers -> subscribers.forEach(s -> send(s, SseEmitter.event().comment("ping"))));
    }

    int connectionCount() {
        return byUser.values().stream().mapToInt(List::size).sum();
    }

    private void send(Subscriber subscriber, SseEmitter.SseEventBuilder event) {
        try {
            subscriber.emitter().send(event);
        } catch (IOException | IllegalStateException e) {
            subscriber.emitter().completeWithError(e);
        }
    }

}
