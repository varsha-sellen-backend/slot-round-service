package com.slotsim.settlement;

import com.slotsim.engine.MathEngine;
import com.slotsim.engine.PaytableLoader;
import com.slotsim.engine.SpinOutcome;
import java.util.List;

/** Test engine: either throws, or returns a fixed win, so failure paths are deterministic. */
public class ScriptedEngine extends MathEngine {

    public enum Mode { THROW, FIXED_WIN }

    private volatile Mode mode = Mode.FIXED_WIN;
    private volatile long fixedWin = 500;

    public ScriptedEngine() {
        super(PaytableLoader.fromClasspath("paytable.yml"));
    }

    public void throwOnSpin() {
        mode = Mode.THROW;
    }

    public void winEverySpin(long amount) {
        mode = Mode.FIXED_WIN;
        fixedWin = amount;
    }

    @Override
    public SpinOutcome spin(long seed, long bet) {
        if (mode == Mode.THROW) {
            throw new IllegalStateException("Scripted engine failure");
        }
        SpinOutcome real = super.spin(seed, bet);
        List<SpinOutcome.LineWin> wins = fixedWin == 0 ? List.of() : List.of(new SpinOutcome.LineWin(1, "SCRIPTED", 5, fixedWin));
        return new SpinOutcome(real.paytableVersion(), seed, bet, real.stops(), real.grid(), wins, fixedWin);
    }
}
