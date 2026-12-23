package com.fulfillops.common.test;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;

public abstract class MessagingIntegrationTest extends PostgresIntegrationTest {

    protected static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka-native:3.9.1");

    static {
        KAFKA.start();
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("fulfillops.messaging.initial-backoff-ms", () -> "50");
        registry.add("fulfillops.messaging.max-retries", () -> "2");
    }
}
