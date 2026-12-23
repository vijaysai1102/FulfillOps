package com.fulfillops.common.event;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaAdmin;

class TopicInitializerTest {

    @Test
    void retriesUntilTheBrokerAnswersAndThenStops() {
        KafkaAdmin kafkaAdmin = mock(KafkaAdmin.class);
        when(kafkaAdmin.initialize()).thenReturn(false, false, true);
        TopicInitializer initializer = new TopicInitializer(kafkaAdmin);

        for (int attempt = 0; attempt < 5; attempt++) {
            initializer.createMissingTopics();
        }

        verify(kafkaAdmin, times(3)).initialize();
    }
}
