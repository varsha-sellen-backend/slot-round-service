package com.slotsim.rg;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.MutableClock;
import com.slotsim.TestcontainersConfig;
import com.slotsim.round.RoundRepository;
import com.slotsim.wallet.MockOperatorWallet;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfig.class, RgTestSupport.class})
class ResponsibleGamingLimitsTest {

    @Autowired TestRestTemplate rest;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;
    @Autowired MockOperatorWallet wallet;
    @Autowired RoundRepository rounds;

    RgHttp http;
    String player;

    @BeforeEach
    void setUp() {
        http = new RgHttp(rest, json);
        player = "p-" + UUID.randomUUID();
        clock.set(Instant.parse("2026-06-01T10:00:00Z"));
    }

    @Test
    void betOverTheDailyLossLimitIsRefusedWithAReasonCode() throws Exception {
        http.putLimits(player, Map.of("dailyLossLimit", 300));
        for (int i = 0; i < 3; i++) {
            assertThat(http.bet(player, "k" + i, 100).getStatusCode().value()).isEqualTo(201);
        }
        long balance = wallet.balance(player);

        ResponseEntity<String> refused = http.bet(player, "k3", 100);

        assertThat(refused.getStatusCode().value()).isEqualTo(403);
        assertThat(http.reasonCode(refused)).isEqualTo("DAILY_LOSS_LIMIT_REACHED");
        assertThat(json.readTree(refused.getBody()).get("lossToday").asLong()).isEqualTo(300);
        assertThat(rounds.countForPlayer(player)).isEqualTo(3);
        assertThat(wallet.balance(player)).isEqualTo(balance);
    }

    @Test
    void dailyLossResetsAtUtcMidnight() throws Exception {
        http.putLimits(player, Map.of("dailyLossLimit", 100));
        assertThat(http.bet(player, "k1", 100).getStatusCode().value()).isEqualTo(201);
        assertThat(http.bet(player, "k2", 100).getStatusCode().value()).isEqualTo(403);

        clock.set(Instant.parse("2026-06-02T00:00:01Z"));
        assertThat(http.bet(player, "k3", 100).getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void parallelBetsCannotSlipUnderTheLossLimit() throws Exception {
        http.putLimits(player, Map.of("dailyLossLimit", 300));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Callable<ResponseEntity<String>>> calls = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String key = "k" + i;
            calls.add(() -> http.bet(player, key, 100));
        }
        int accepted = 0;
        for (Future<ResponseEntity<String>> f : pool.invokeAll(calls)) {
            if (f.get().getStatusCode().value() == 201) {
                accepted++;
            }
        }
        pool.shutdown();
        assertThat(accepted).isEqualTo(3);
    }

    @Test
    void sessionTimeLimitRefusesBetsUntilTheSessionGoesIdle() throws Exception {
        http.putLimits(player, Map.of("sessionTimeLimitMinutes", 60));
        assertThat(http.bet(player, "k0", 100).getStatusCode().value()).isEqualTo(201);
        clock.advance(Duration.ofMinutes(20));
        assertThat(http.bet(player, "k1", 100).getStatusCode().value()).isEqualTo(201);
        clock.advance(Duration.ofMinutes(20));
        assertThat(http.bet(player, "k2", 100).getStatusCode().value()).isEqualTo(201);
        clock.advance(Duration.ofMinutes(20));

        ResponseEntity<String> refused = http.bet(player, "k3", 100);
        assertThat(refused.getStatusCode().value()).isEqualTo(403);
        assertThat(http.reasonCode(refused)).isEqualTo("SESSION_TIME_LIMIT_REACHED");

        clock.advance(Duration.ofMinutes(31));
        assertThat(http.bet(player, "k4", 100).getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void refusedBetReplaysTheSameRefusalForTheSameKey() throws Exception {
        http.putLimits(player, Map.of("dailyLossLimit", 0));
        ResponseEntity<String> first = http.bet(player, "k", 100);
        ResponseEntity<String> again = http.bet(player, "k", 100);
        assertThat(again.getBody()).isEqualTo(first.getBody());
        assertThat(rounds.countForPlayer(player)).isZero();
    }
}
