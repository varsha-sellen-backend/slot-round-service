package com.slotsim.settlement;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.TestcontainersConfig;
import com.slotsim.engine.MathEngine;
import com.slotsim.round.Round;
import com.slotsim.round.RoundRepository;
import com.slotsim.round.RoundState;
import com.slotsim.wallet.MockOperatorWallet;
import com.slotsim.wallet.MockOperatorWallet.Fault;
import com.slotsim.wallet.MockOperatorWallet.Type;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfig.class, FailureHandlingTest.EngineConfig.class})
class FailureHandlingTest {

    @TestConfiguration
    static class EngineConfig {
        @Bean
        @Primary
        MathEngine scriptedEngine() {
            return new ScriptedEngine();
        }
    }

    @Autowired TestRestTemplate http;
    @Autowired MockOperatorWallet wallet;
    @Autowired RoundRepository rounds;
    @Autowired MathEngine engine;
    @Autowired ReconciliationService reconciliation;
    @Autowired ObjectMapper json;

    String player;

    @BeforeEach
    void setUp() {
        player = "p-" + UUID.randomUUID();
        wallet.setBalance(player, 10_000);
        wallet.clearFaults();
        scripted().winEverySpin(500);
    }

    @AfterEach
    void tearDown() {
        wallet.clearFaults();
        scripted().winEverySpin(500);
    }

    @Test
    void engineFailureAfterDebitRollsBackTheDebit() throws Exception {
        scripted().throwOnSpin();

        ResponseEntity<String> response = post("k1", 100);

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        Round round = roundOf(response);
        assertThat(round.state()).isEqualTo(RoundState.ROLLED_BACK);
        assertThat(rounds.transitionsOf(round.id())).containsExactly("STARTED->DEBITED", "DEBITED->ROLLED_BACK");
        assertThat(wallet.balance(player)).isEqualTo(10_000);
        assertThat(count(Type.DEBIT)).isEqualTo(1);
        assertThat(count(Type.ROLLBACK)).isEqualTo(1);

        // The client retries with the same key: same answer, no new money movement.
        ResponseEntity<String> retry = post("k1", 100);
        assertThat(retry.getBody()).isEqualTo(response.getBody());
        assertThat(wallet.balance(player)).isEqualTo(10_000);
    }

    @Test
    void creditThatFailsTwiceIsRetriedAndPaidOnce() throws Exception {
        wallet.injectFaults(Type.CREDIT, Fault.BEFORE_APPLY, Fault.BEFORE_APPLY);

        ResponseEntity<String> response = post("k1", 100);

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(roundOf(response).state()).isEqualTo(RoundState.SETTLED);
        assertThat(count(Type.CREDIT)).isEqualTo(1);
        assertThat(wallet.balance(player)).isEqualTo(10_000 - 100 + 500);
    }

    @Test
    void creditAppliedButResponseLostIsNeverPaidTwice() throws Exception {
        // The operator pays, then the response is lost. The retry uses the same reference.
        wallet.injectFaults(Type.CREDIT, Fault.AFTER_APPLY);

        ResponseEntity<String> response = post("k1", 100);

        assertThat(roundOf(response).state()).isEqualTo(RoundState.SETTLED);
        assertThat(count(Type.CREDIT)).isEqualTo(1);
        assertThat(wallet.balance(player)).isEqualTo(10_000 - 100 + 500);
    }

    @Test
    void creditThatKeepsFailingIsFlaggedThenReconciledOnce() throws Exception {
        wallet.injectFaults(Type.CREDIT, Fault.BEFORE_APPLY, Fault.BEFORE_APPLY, Fault.BEFORE_APPLY, Fault.BEFORE_APPLY);

        ResponseEntity<String> response = post("k1", 100);

        assertThat(response.getStatusCode().value()).isEqualTo(202);
        assertThat(json.readTree(response.getBody()).get("reconciliationPending").asBoolean()).isTrue();
        Round round = roundOf(response);
        assertThat(round.state()).isEqualTo(RoundState.DEBITED);
        assertThat(round.needsReconciliation()).isTrue();
        assertThat(round.reconciliationReason()).isEqualTo("CREDIT_FAILED");
        assertThat(wallet.balance(player)).isEqualTo(10_000 - 100);

        assertThat(reconciliation.reconcile(round.id())).isEqualTo(ReconciliationService.Outcome.RESOLVED);
        assertThat(reconciliation.reconcile(round.id())).isEqualTo(ReconciliationService.Outcome.NOTHING_TO_DO);

        Round after = rounds.findById(round.id()).orElseThrow();
        assertThat(after.state()).isEqualTo(RoundState.SETTLED);
        assertThat(after.needsReconciliation()).isFalse();
        assertThat(count(Type.CREDIT)).isEqualTo(1);
        assertThat(wallet.balance(player)).isEqualTo(10_000 - 100 + 500);
    }

    @Test
    void debitWithUnknownResultIsCancelledAndTheRoundFails() throws Exception {
        // The operator takes the money, then the response is lost.
        wallet.injectFaults(Type.DEBIT, Fault.AFTER_APPLY);

        ResponseEntity<String> response = post("k1", 100);

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        Round round = roundOf(response);
        assertThat(round.state()).isEqualTo(RoundState.FAILED);
        assertThat(wallet.balance(player)).isEqualTo(10_000);
    }

    @Test
    void rollbackThatKeepsFailingIsFlaggedThenReconciled() throws Exception {
        scripted().throwOnSpin();
        wallet.injectFaults(Type.ROLLBACK, Fault.BEFORE_APPLY, Fault.BEFORE_APPLY, Fault.BEFORE_APPLY, Fault.BEFORE_APPLY);

        Round round = roundOf(post("k1", 100));
        assertThat(round.state()).isEqualTo(RoundState.DEBITED);
        assertThat(round.reconciliationReason()).isEqualTo("ROLLBACK_FAILED");
        assertThat(wallet.balance(player)).isEqualTo(10_000 - 100);

        reconciliation.reconcile(round.id());

        assertThat(rounds.findById(round.id()).orElseThrow().state()).isEqualTo(RoundState.ROLLED_BACK);
        assertThat(wallet.balance(player)).isEqualTo(10_000);
    }

    private ScriptedEngine scripted() {
        return (ScriptedEngine) engine;
    }

    private Round roundOf(ResponseEntity<String> response) throws Exception {
        JsonNode body = json.readTree(response.getBody());
        return rounds.findById(UUID.fromString(body.get("roundId").asText())).orElseThrow();
    }

    private long count(Type type) {
        return wallet.transactionsFor(player).stream().filter(t -> t.type() == type).count();
    }

    private ResponseEntity<String> post(String key, long bet) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return http.postForEntity("/rounds",
                new HttpEntity<>(Map.of("playerId", player, "gameId", "g1", "bet", bet), headers), String.class);
    }
}
