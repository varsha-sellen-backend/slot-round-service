package com.slotsim.round;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class RoundStateTest {

    private static final Set<String> LEGAL = Set.of(
            "STARTED->DEBITED", "STARTED->FAILED", "DEBITED->SETTLED", "DEBITED->ROLLED_BACK");

    @Test
    void onlyTheTableTransitionsAreAllowed() {
        for (RoundState from : RoundState.values()) {
            for (RoundState to : RoundState.values()) {
                boolean expected = LEGAL.contains(from + "->" + to);
                assertThat(from.canMoveTo(to)).as(from + "->" + to).isEqualTo(expected);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = RoundState.class, names = {"SETTLED", "ROLLED_BACK", "FAILED"})
    void terminalStatesCannotMove(RoundState terminal) {
        assertThat(terminal.isTerminal()).isTrue();
        for (RoundState to : RoundState.values()) {
            assertThatThrownBy(() -> terminal.checkTransition(to)).isInstanceOf(IllegalStateTransitionException.class);
        }
    }

    @Test
    void settledCannotBeRolledBack() {
        assertThatThrownBy(() -> RoundState.SETTLED.checkTransition(RoundState.ROLLED_BACK))
                .isInstanceOf(IllegalStateTransitionException.class)
                .hasMessageContaining("SETTLED -> ROLLED_BACK");
    }
}
