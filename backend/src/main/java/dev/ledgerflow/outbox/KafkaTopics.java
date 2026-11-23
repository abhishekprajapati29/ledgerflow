package dev.ledgerflow.outbox;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration(proxyBeanMethods = false)
class KafkaTopics {

    @Bean
    NewTopic accountEvents() {
        return TopicBuilder.name(OutboxRelay.topicFor("account")).partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic transferEvents() {
        return TopicBuilder.name(OutboxRelay.topicFor("transfer")).partitions(3).replicas(1).build();
    }
}
