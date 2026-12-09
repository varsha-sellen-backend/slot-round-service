package com.slotsim.rg;

import com.slotsim.MutableClock;
import com.slotsim.engine.MathEngine;
import com.slotsim.settlement.ScriptedEngine;
import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Movable clock and a no-win engine, so limits can be tested exactly. */
@TestConfiguration
public class RgTestSupport {

    @Bean
    @Primary
    MutableClock testClock() {
        return new MutableClock(Instant.parse("2026-06-01T10:00:00Z"));
    }

    @Bean
    @Primary
    MathEngine noWinEngine() {
        ScriptedEngine engine = new ScriptedEngine();
        engine.winEverySpin(0);
        return engine;
    }
}
