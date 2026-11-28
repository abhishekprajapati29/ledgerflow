package dev.ledgerflow.notification;

import dev.ledgerflow.common.Actor;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class LiveUpdatesController {

    private final LiveUpdates live;

    LiveUpdatesController(LiveUpdates live, MeterRegistry meters) {
        this.live = live;
        Gauge.builder("ledgerflow.live.connections", live, LiveUpdates::connectionCount).register(meters);
    }

    /** Server-Sent Events stream of the caller's transfers (all transfers for operators). */
    @GetMapping(path = "/api/v1/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(Actor actor) {
        return live.subscribe(actor);
    }
}
