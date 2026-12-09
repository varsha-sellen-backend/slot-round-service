package com.slotsim.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MathEngineTest {

    private final MathEngine engine = new MathEngine(PaytableLoader.fromClasspath("paytable.yml"));

    @Test
    void sameSeedAlwaysProducesTheSameOutcome() {
        for (long seed = -50; seed < 50; seed++) {
            assertThat(engine.spin(seed, 100)).isEqualTo(engine.spin(seed, 100));
        }
    }

    @Test
    void sameSeedIsStableAcrossEngineInstances() {
        MathEngine other = new MathEngine(PaytableLoader.fromClasspath("paytable.yml"));
        assertThat(other.spin(123_456_789L, 200)).isEqualTo(engine.spin(123_456_789L, 200));
    }

    @Test
    void differentSeedsProduceDifferentGrids() {
        Set<List<Integer>> stops = new HashSet<>();
        for (long seed = 0; seed < 100; seed++) {
            stops.add(engine.spin(seed, 10).stops());
        }
        assertThat(stops.size()).isGreaterThan(90);
    }

    @Test
    void gridIsFiveReelsByThreeRows() {
        SpinOutcome outcome = engine.spin(1, 10);
        assertThat(outcome.grid()).hasSize(3).allSatisfy(row -> assertThat(row).hasSize(5));
        assertThat(outcome.stops()).hasSize(5);
    }

    @Test
    void totalWinIsTheSumOfLineWins() {
        for (long seed = 0; seed < 2_000; seed++) {
            SpinOutcome o = engine.spin(seed, 100);
            assertThat(o.totalWin()).isEqualTo(o.lineWins().stream().mapToLong(SpinOutcome.LineWin::amount).sum());
        }
    }

    @Test
    void evaluatesLeftToRightRunsOnPaylines() {
        List<List<String>> grid = List.of(
                List.of("A", "A", "A", "A", "K"),
                List.of("SEVEN", "SEVEN", "SEVEN", "SEVEN", "SEVEN"),
                List.of("T", "J", "T", "T", "T"));
        List<SpinOutcome.LineWin> wins = engine.evaluate(grid, 10);

        // payline 1 is the middle row: five SEVENs pay 4000 x line bet
        assertThat(wins).contains(new SpinOutcome.LineWin(1, "SEVEN", 5, 40_000));
        // payline 2 is the top row: four A pay 120 x line bet
        assertThat(wins).contains(new SpinOutcome.LineWin(2, "A", 4, 1_200));
        // payline 3 is the bottom row: T then J, no win
        assertThat(wins).noneMatch(w -> w.payline() == 3);
    }

    @Test
    void betMustBeAMultipleOfThePaylines() {
        assertThatThrownBy(() -> engine.spin(1, 15)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void splitMix64MatchesTheReferenceOutputForSeedZero() {
        // Reference value from the published SplitMix64 algorithm, pins the RNG so replays never drift.
        assertThat(new SplitMix64(0).nextLong()).isEqualTo(0xE220A8397B1DCDAFL);
    }
}
