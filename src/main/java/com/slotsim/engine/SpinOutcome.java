package com.slotsim.engine;

import java.util.List;

/**
 * Result of one spin. grid.get(row).get(reel). Amounts in minor units.
 */
public record SpinOutcome(
        String paytableVersion,
        long seed,
        long bet,
        List<Integer> stops,
        List<List<String>> grid,
        List<LineWin> lineWins,
        long totalWin) {

    public record LineWin(int payline, String symbol, int count, long amount) {
    }
}
