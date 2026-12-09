package com.slotsim.analytics;

import com.slotsim.outbox.KafkaTopicsConfig;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class KafkaErrorHandlingConfig {

    /**
     * Transient failures (database down) are retried 3 times, one second apart. Invalid messages skip retries.
     * Either way, a message that still fails is published to round.settled.DLT and the partition moves on.
     */
    @Bean
    CommonErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> template) {
        DefaultErrorHandler handler = new DefaultErrorHandler(
                new DeadLetterPublishingRecoverer(template,
                        (record, e) -> new TopicPartition(KafkaTopicsConfig.ROUND_SETTLED_DLT, record.partition())),
                new FixedBackOff(1_000L, 3));
        handler.addNotRetryableExceptions(InvalidEventException.class);
        return handler;
    }
}
