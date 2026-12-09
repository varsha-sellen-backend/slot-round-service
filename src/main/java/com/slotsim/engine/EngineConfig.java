package com.slotsim.engine;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class EngineConfig {

    @Bean
    public MathEngine mathEngine(@Value("${slot.paytable:paytable.yml}") String paytableResource) {
        return new MathEngine(PaytableLoader.fromClasspath(paytableResource));
    }
}
