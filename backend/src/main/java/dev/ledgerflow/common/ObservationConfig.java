package dev.ledgerflow.common;

import io.micrometer.observation.ObservationPredicate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;

/**
 * Keeps traces about requests and events rather than machinery: no spans for Prometheus scrapes,
 * health probes, or the scheduled polls that run every few hundred milliseconds. (Each event the
 * outbox relay publishes still gets its own span, parented to the request that created it.)
 */
@Configuration(proxyBeanMethods = false)
class ObservationConfig {

    @Bean
    ObservationPredicate skipInfrastructureObservations() {
        return (name, context) -> {
            if (context instanceof ServerRequestObservationContext request) {
                return !request.getCarrier().getRequestURI().startsWith("/actuator");
            }
            return !name.equals("tasks.scheduled.execution");
        };
    }
}
