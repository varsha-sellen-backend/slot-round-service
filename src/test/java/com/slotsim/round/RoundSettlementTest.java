package com.slotsim.round;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.TestcontainersConfig;
import com.slotsim.engine.MathEngine;
import com.slotsim.engine.SpinOutcome;
import com.slotsim.wallet.MockOperatorWallet;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
class RoundSettlementTest {

    @Autowired TestRestTemplate http;
    @Autowired MockOperatorWallet wallet;
    @Autowired RoundRepository rounds;
    @Autowired MathEngine engine;
    @Autowired ObjectMapper json;

    @Test
    void roundStoresSeedAndOutcomeAndPaysTheWin() throws Exception {
        String player = "p-" + UUID.randomUUID();
        long before = wallet.balance(player);
        long totalBet = 0;
        long totalWin = 0;
        for (int i = 0; i < 30; i++) {
            ResponseEntity<String> response = post("k" + i, player, 100);
            assertThat(response.getStatusCode().value()).isEqualTo(201);
            JsonNode body = json.readTree(response.getBody());
            Round round = rounds.findById(UUID.fromString(body.get("roundId").asText())).orElseThrow();

            assertThat(round.state()).isEqualTo(RoundState.SETTLED);
            SpinOutcome recomputed = engine.spin(round.seed(), round.betMinor());
            assertThat(json.readValue(round.outcomeJson(), SpinOutcome.class)).isEqualTo(recomputed);
            assertThat(round.winMinor()).isEqualTo(recomputed.totalWin());
            totalBet += 100;
            totalWin += round.winMinor();
        }
        assertThat(wallet.balance(player)).isEqualTo(before - totalBet + totalWin);
    }

    @Test
    void betThatIsNotAMultipleOfThePaylinesIsRejected() {
        ResponseEntity<String> response = post("k", "p-" + UUID.randomUUID(), 15);
        assertThat(response.getStatusCode().value()).isEqualTo(400);
    }

    private ResponseEntity<String> post(String key, String player, long bet) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return http.postForEntity("/rounds",
                new HttpEntity<>(Map.of("playerId", player, "gameId", "g1", "bet", bet), headers), String.class);
    }
}
