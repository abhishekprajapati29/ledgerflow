-- W3C traceparent of the request that wrote the event. The relay publishes the event as a child of that
-- trace, so one trace covers HTTP request -> commit -> Kafka publish -> webhook delivery.
ALTER TABLE outbox_events ADD COLUMN traceparent VARCHAR(55);
