package com.fulfillops.common.event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Creates the topics, and keeps trying until the broker answers. Spring's own creation runs once at startup, so a
 * service that started before Kafka would otherwise never get its topics.
 */
public class TopicInitializer {

    private static final Logger log = LoggerFactory.getLogger(TopicInitializer.class);

    private final KafkaAdmin kafkaAdmin;
    private volatile boolean initialized;

    public TopicInitializer(KafkaAdmin kafkaAdmin) {
        this.kafkaAdmin = kafkaAdmin;
    }

    @Scheduled(fixedDelayString = "${fulfillops.messaging.topic-retry-interval-ms:3000}")
    public void createMissingTopics() {
        if (initialized) {
            return;
        }
        initialized = kafkaAdmin.initialize();
        log.info(initialized ? "Kafka topics are ready" : "Kafka is not reachable yet; topic creation will be retried");
    }
}
