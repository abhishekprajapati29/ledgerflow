package dev.ledgerflow.outbox;

import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import java.util.Optional;
import java.util.regex.Pattern;

/** W3C trace-context {@code traceparent} values: {@code 00-<32 hex trace id>-<16 hex span id>-<flags>}. */
final class TraceParent {

    private static final Pattern FORMAT = Pattern.compile("00-([0-9a-f]{32})-([0-9a-f]{16})-([0-9a-f]{2})");

    private TraceParent() {
    }

    static String format(TraceContext context) {
        boolean sampled = Boolean.TRUE.equals(context.sampled());
        return "00-" + context.traceId() + "-" + context.spanId() + (sampled ? "-01" : "-00");
    }

    static Optional<TraceContext> parse(Tracer tracer, String value) {
        if (value == null) {
            return Optional.empty();
        }
        var match = FORMAT.matcher(value);
        if (!match.matches()) {
            return Optional.empty();
        }
        return Optional.of(tracer.traceContextBuilder()
                .traceId(match.group(1))
                .spanId(match.group(2))
                .sampled("01".equals(match.group(3)))
                .build());
    }
}
