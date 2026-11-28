package dev.ledgerflow.notification;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

final class EventHeaders {

    private EventHeaders() {
    }

    static UUID eventId(ConsumerRecord<String, String> record) {
        return UUID.fromString(header(record, "eventId"));
    }

    static String eventType(ConsumerRecord<String, String> record) {
        return header(record, "eventType");
    }

    private static String header(ConsumerRecord<String, String> record, String name) {
        Header header = record.headers().lastHeader(name);
        if (header == null) {
            throw new IllegalArgumentException("missing header " + name);
        }
        return new String(header.value(), StandardCharsets.UTF_8);
    }
}
