package com.slotsim.sim;

import static org.assertj.core.api.Assertions.assertThat;

import com.slotsim.engine.MathEngine;
import com.slotsim.engine.PaytableLoader;
import org.junit.jupiter.api.Test;

class RtpSimulatorTest {

    private final MathEngine engine = new MathEngine(PaytableLoader.fromClasspath("paytable.yml"));

    @Test
    void sameMasterSeedGivesTheSameMeasurement() {
        assertThat(RtpSimulator.run(engine, 20_000, 42, 100)).isEqualTo(RtpSimulator.run(engine, 20_000, 42, 100));
    }

    @Test
    void measurementIsInternallyConsistent() {
        RtpSimulator.Result r = RtpSimulator.run(engine, 20_000, 7, 100);
        assertThat(r.totalBet()).isEqualTo(2_000_000);
        assertThat(r.hits()).isPositive().isLessThanOrEqualTo(r.spins());
        assertThat(r.rtp()).isEqualTo((double) r.totalWin() / r.totalBet());
        assertThat(r.rtpConfidence95()).isPositive();
    }
}
