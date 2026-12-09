package com.slotsim.round;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.slotsim.TestcontainersConfig;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@Import(TestcontainersConfig.class)
class RoundTransitionPersistenceTest {

    @Autowired RoundRepository rounds;
    @Autowired TransactionTemplate tx;

    @Test
    void legalTransitionsAreStoredAndAudited() {
        UUID id = newRound();
        tx.executeWithoutResult(s -> rounds.transition(id, RoundState.STARTED, RoundState.DEBITED));
        tx.executeWithoutResult(s -> rounds.transition(id, RoundState.DEBITED, RoundState.SETTLED));

        assertThat(rounds.findById(id).orElseThrow().state()).isEqualTo(RoundState.SETTLED);
        assertThat(rounds.transitionsOf(id)).containsExactly("STARTED->DEBITED", "DEBITED->SETTLED");
    }

    @Test
    void illegalTransitionIsRejectedAndNothingChanges() {
        UUID id = newRound();
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> rounds.transition(id, RoundState.STARTED, RoundState.SETTLED)))
                .isInstanceOf(IllegalStateTransitionException.class);
        assertThat(rounds.findById(id).orElseThrow().state()).isEqualTo(RoundState.STARTED);
        assertThat(rounds.transitionsOf(id)).isEmpty();
    }

    @Test
    void staleExpectedStateIsRejected() {
        UUID id = newRound();
        tx.executeWithoutResult(s -> rounds.transition(id, RoundState.STARTED, RoundState.DEBITED));
        // A second writer that still thinks the round is STARTED loses.
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> rounds.transition(id, RoundState.STARTED, RoundState.FAILED)))
                .isInstanceOf(IllegalStateTransitionException.class)
                .hasMessageContaining("but was DEBITED");
        assertThat(rounds.findById(id).orElseThrow().state()).isEqualTo(RoundState.DEBITED);
    }

    private UUID newRound() {
        UUID id = UUID.randomUUID();
        tx.executeWithoutResult(s ->
                rounds.insertStarted(id, new PlaceBetRequest("p-" + id, "g1", 100), 1L, "v1"));
        return id;
    }
}
