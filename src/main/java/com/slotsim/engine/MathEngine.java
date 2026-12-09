package com.slotsim.engine;

import java.util.ArrayList;
import java.util.List;

/** Deterministic: the same seed and bet always give the same outcome. */
public class MathEngine {

    private final Paytable paytable;

    public MathEngine(Paytable paytable) {
        this.paytable = paytable;
    }

    public int paylineCount() {
        return paytable.paylines().size();
    }

    public String paytableVersion() {
        return paytable.version();
    }

    public SpinOutcome spin(long seed, long bet) {
        if (bet <= 0 || bet % paylineCount() != 0) {
            throw new IllegalArgumentException("Bet must be a positive multiple of " + paylineCount());
        }
        long lineBet = bet / paylineCount();
        SplitMix64 rng = new SplitMix64(seed);

        int reelCount = paytable.reels().size();
        List<Integer> stops = new ArrayList<>(reelCount);
        for (List<String> strip : paytable.reels()) {
            stops.add(rng.nextInt(strip.size()));
        }

        List<List<String>> grid = new ArrayList<>(paytable.rows());
        for (int row = 0; row < paytable.rows(); row++) {
            List<String> line = new ArrayList<>(reelCount);
            for (int reel = 0; reel < reelCount; reel++) {
                List<String> strip = paytable.reels().get(reel);
                line.add(strip.get((stops.get(reel) + row) % strip.size()));
            }
            grid.add(List.copyOf(line));
        }

        List<SpinOutcome.LineWin> wins = evaluate(grid, lineBet);
        long total = wins.stream().mapToLong(SpinOutcome.LineWin::amount).sum();
        return new SpinOutcome(paytable.version(), seed, bet, List.copyOf(stops), List.copyOf(grid), wins, total);
    }

    /** Left-to-right, 3 or more of the same symbol starting on the first reel. */
    List<SpinOutcome.LineWin> evaluate(List<List<String>> grid, long lineBet) {
        List<SpinOutcome.LineWin> wins = new ArrayList<>();
        for (int i = 0; i < paytable.paylines().size(); i++) {
            List<Integer> rows = paytable.paylines().get(i);
            String first = grid.get(rows.get(0)).get(0);
            int count = 1;
            while (count < rows.size() && grid.get(rows.get(count)).get(count).equals(first)) {
                count++;
            }
            List<Integer> pays = paytable.pays().get(first);
            if (count >= 3 && pays != null) {
                long multiplier = pays.get(count - 3);
                wins.add(new SpinOutcome.LineWin(i + 1, first, count, Math.multiplyExact(lineBet, multiplier)));
            }
        }
        return List.copyOf(wins);
    }
}
