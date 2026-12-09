package com.slotsim.round;

import static org.assertj.core.api.Assertions.assertThat;

import com.slotsim.TestcontainersConfig;
import com.slotsim.wallet.MockOperatorWallet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
class RoundIdempotencyTest {

    @Autowired TestRestTemplate http;
    @Autowired MockOperatorWallet wallet;
    @Autowired RoundRepository rounds;

    @Test
    void sameKeyReturnsSameResultAndDebitsOnce() {
        String player = newPlayer();
        ResponseEntity<String> first = post("key-1", player, 100);
        ResponseEntity<String> second = post("key-1", player, 100);

        assertThat(first.getStatusCode().value()).isEqualTo(201);
        assertThat(second.getStatusCode().value()).isEqualTo(201);
        assertThat(second.getBody()).isEqualTo(first.getBody());
        assertThat(second.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(debits(player)).isEqualTo(1);
        assertThat(rounds.countForPlayer(player)).isEqualTo(1);
    }

    @Test
    void concurrentRequestsWithSameKeyDebitOnce() throws Exception {
        String player = newPlayer();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Callable<ResponseEntity<String>>> calls = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            calls.add(() -> post("same-key", player, 100));
        }
        List<ResponseEntity<String>> responses = new ArrayList<>();
        for (Future<ResponseEntity<String>> f : pool.invokeAll(calls)) {
            responses.add(f.get());
        }
        pool.shutdown();

        assertThat(responses).allSatisfy(r -> assertThat(r.getStatusCode().value()).isIn(201, 409));
        assertThat(debits(player)).isEqualTo(1);
        assertThat(rounds.countForPlayer(player)).isEqualTo(1);
    }

    @Test
    void sameKeyWithDifferentBodyIsRejected() {
        String player = newPlayer();
        post("key-2", player, 100);
        ResponseEntity<String> reused = post("key-2", player, 200);

        assertThat(reused.getStatusCode().value()).isEqualTo(422);
        assertThat(reused.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(debits(player)).isEqualTo(1);
    }

    @Test
    void differentKeysAreDifferentRounds() {
        String player = newPlayer();
        post("a", player, 100);
        post("b", player, 100);
        assertThat(debits(player)).isEqualTo(2);
    }

    @Test
    void missingIdempotencyKeyIsABadRequest() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> response = http.postForEntity("/rounds",
                new HttpEntity<>(Map.of("playerId", newPlayer(), "gameId", "g1", "bet", 100), headers), String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(400);
    }

    private ResponseEntity<String> post(String key, String player, long bet) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return http.postForEntity("/rounds",
                new HttpEntity<>(Map.of("playerId", player, "gameId", "g1", "bet", bet), headers), String.class);
    }

    private long debits(String player) {
        return wallet.transactionsFor(player).stream().filter(t -> t.type() == MockOperatorWallet.Type.DEBIT).count();
    }

    private static String newPlayer() {
        return "p-" + UUID.randomUUID();
    }
}
