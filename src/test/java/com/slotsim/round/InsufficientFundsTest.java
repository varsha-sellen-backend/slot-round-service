package com.slotsim.round;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.TestcontainersConfig;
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
class InsufficientFundsTest {

    @Autowired TestRestTemplate http;
    @Autowired MockOperatorWallet wallet;
    @Autowired RoundRepository rounds;
    @Autowired ObjectMapper json;

    @Test
    void insufficientFundsReturnsProblemAndStoresNoRound() throws Exception {
        String player = "p-" + UUID.randomUUID();
        wallet.setBalance(player, 50);

        ResponseEntity<String> response = post("k1", player, 100);

        assertThat(response.getStatusCode().value()).isEqualTo(402);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        JsonNode problem = json.readTree(response.getBody());
        assertThat(problem.get("type").asText()).endsWith("/insufficient-funds");
        assertThat(problem.get("status").asInt()).isEqualTo(402);
        assertThat(problem.get("balance").asLong()).isEqualTo(50);
        assertThat(rounds.countForPlayer(player)).isZero();
        assertThat(wallet.balance(player)).isEqualTo(50);
    }

    @Test
    void retryOfARejectedBetReturnsTheSameProblem() {
        String player = "p-" + UUID.randomUUID();
        wallet.setBalance(player, 50);
        ResponseEntity<String> first = post("k1", player, 100);
        wallet.setBalance(player, 1_000);
        ResponseEntity<String> retry = post("k1", player, 100);

        assertThat(retry.getStatusCode().value()).isEqualTo(402);
        assertThat(retry.getBody()).isEqualTo(first.getBody());
        assertThat(wallet.balance(player)).isEqualTo(1_000);
    }

    private ResponseEntity<String> post(String key, String player, long bet) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return http.postForEntity("/rounds",
                new HttpEntity<>(Map.of("playerId", player, "gameId", "g1", "bet", bet), headers), String.class);
    }
}
