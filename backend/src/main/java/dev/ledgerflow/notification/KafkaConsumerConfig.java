package dev.ledgerflow.notification;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.UUID;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonLoggingErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.backoff.ExponentialBackOff;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WebhookProperties.class)
class KafkaConsumerConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConsumerConfig.class);

    static final String DEAD_LETTER_SUFFIX = ".DLT";

    @Bean
    NewTopic transferEventsDeadLetter() {
        return TopicBuilder.name("ledgerflow.transfer.events" + DEAD_LETTER_SUFFIX).partitions(3).replicas(1).build();
    }

    /**
     * Webhook consumers share one group: each event is handled by exactly one instance.
     * Failures retry with exponential backoff, then go to the dead-letter topic and the remaining
     * failed deliveries are marked DEAD so operators can see and replay them.
     */
    @Bean
    ConcurrentKafkaListenerContainerFactory<String, String> webhookListenerFactory(
            ConsumerFactory<?, ?> bootConsumerFactory, KafkaTemplate<String, String> template, WebhookProperties properties,
            WebhookDeliveryRepository deliveries, TransactionTemplate tx) {
        // Start from Boot's consumer settings so connection details (bootstrap servers, security) stay in one place.
        var props = new java.util.HashMap<>(bootConsumerFactory.getConfigurationProperties());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(props,
                new org.apache.kafka.common.serialization.StringDeserializer(),
                new org.apache.kafka.common.serialization.StringDeserializer()));

        var deadLetter = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> new TopicPartition(record.topic() + DEAD_LETTER_SUFFIX, record.partition()));
        ExponentialBackOff backOff = new ExponentialBackOff(properties.initialBackoff().toMillis(), 2.0);
        backOff.setMaxAttempts(properties.maxAttempts() - 1);
        var errorHandler = new DefaultErrorHandler((record, ex) -> {
            deadLetter.accept(record, ex);
            try {
                @SuppressWarnings("unchecked")
                var typed = (org.apache.kafka.clients.consumer.ConsumerRecord<String, String>) record;
                var eventId = EventHeaders.eventId(typed);
                tx.executeWithoutResult(s -> deliveries.markDead(eventId));
            } catch (RuntimeException e) {
                log.warn("Could not mark deliveries dead for {}", record, e);
            }
            log.error("Event moved to dead-letter topic after retries: {}", ex.getMessage());
        }, backOff);
        // A record we cannot even parse will never succeed: skip retries, go straight to the DLT.
        errorHandler.addNotRetryableExceptions(DeserializationException.class, IllegalArgumentException.class);
        factory.setCommonErrorHandler(errorHandler);
        // Continue the producer's trace (from the record's traceparent header) into the delivery.
        factory.getContainerProperties().setObservationEnabled(true);
        return factory;
    }

    /**
     * Live updates need every instance to see every event (each instance holds different browser
     * connections), so each instance uses its own random group id: broadcast, not competing consumers.
     * Only new events matter, and a failure is logged and skipped.
     */
    @Bean
    ConcurrentKafkaListenerContainerFactory<String, String> liveListenerFactory(ConsumerFactory<?, ?> bootConsumerFactory) {
        var props = new java.util.HashMap<>(bootConsumerFactory.getConfigurationProperties());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "ledgerflow-live-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "latest");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, true);
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(props,
                new org.apache.kafka.common.serialization.StringDeserializer(),
                new org.apache.kafka.common.serialization.StringDeserializer()));
        factory.setCommonErrorHandler(new CommonLoggingErrorHandler());
        return factory;
    }

    @Bean
    CircuitBreakerRegistry circuitBreakerRegistry(MeterRegistry meters) {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(2)
                .build();
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(config);
        TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry).bindTo(meters);
        return registry;
    }
}
