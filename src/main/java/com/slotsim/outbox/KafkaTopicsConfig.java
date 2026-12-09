package com.slotsim.outbox;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicsConfig {

    public static final String ROUND_SETTLED = RoundSettledEvent.TYPE;
    public static final String ROUND_SETTLED_DLT = ROUND_SETTLED + ".DLT";

    @Bean
    NewTopic roundSettled() {
        return TopicBuilder.name(ROUND_SETTLED).partitions(3).replicas(1).build();
    }

    /** Same partition count as the source topic: the recoverer keeps the original partition. */
    @Bean
    NewTopic roundSettledDlt() {
        return TopicBuilder.name(ROUND_SETTLED_DLT).partitions(3).replicas(1).build();
    }
}
