package com.slotsim.rg;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.MutableClock;
import com.slotsim.TestcontainersConfig;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.ResponseEntity;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfig.class, RgTestSupport.class})
class SelfExclusionAndLimitChangesTest {

    @Autowired TestRestTemplate rest;
    @Autowired ObjectMapper json;
    @Autowired MutableClock clock;

    RgHttp http;
    String player;

    @BeforeEach
    void setUp() {
        http = new RgHttp(rest, json);
        player = "p-" + UUID.randomUUID();
        clock.set(Instant.parse("2026-06-01T10:00:00Z"));
    }

    @Test
    void selfExclusionBlocksAllBetsUntilItEnds() throws Exception {
        selfExclude(7);

        ResponseEntity<String> refused = http.bet(player, "k1", 10);
        assertThat(refused.getStatusCode().value()).isEqualTo(403);
        assertThat(http.reasonCode(refused)).isEqualTo("SELF_EXCLUDED");

        clock.advance(Duration.ofDays(7).plusSeconds(1));
        assertThat(http.bet(player, "k2", 10).getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void selfExclusionCanBeExtendedButNotShortened() throws Exception {
        selfExclude(30);
        JsonNode after = selfExclude(1);
        assertThat(Instant.parse(after.get("selfExcludedUntil").asText()))
                .isEqualTo(Instant.parse("2026-07-01T10:00:00Z"));

        clock.advance(Duration.ofDays(2));
        assertThat(http.reasonCode(http.bet(player, "k", 10))).isEqualTo("SELF_EXCLUDED");
    }

    @Test
    void loweringALimitTakesEffectImmediately() throws Exception {
        http.putLimits(player, Map.of("dailyLossLimit", 1_000));
        JsonNode view = http.putLimits(player, Map.of("dailyLossLimit", 100));

        assertThat(view.get("dailyLossLimit").asLong()).isEqualTo(100);
        assertThat(view.get("pending")).isEmpty();
        assertThat(http.bet(player, "k1", 100).getStatusCode().value()).isEqualTo(201);
        assertThat(http.reasonCode(http.bet(player, "k2", 100))).isEqualTo("DAILY_LOSS_LIMIT_REACHED");
    }

    @Test
    void raisingALimitWaitsForTheCoolingPeriod() throws Exception {
        http.putLimits(player, Map.of("dailyLossLimit", 100));
        JsonNode view = http.putLimits(player, Map.of("dailyLossLimit", 1_000));

        assertThat(view.get("dailyLossLimit").asLong()).isEqualTo(100);
        assertThat(view.get("pending").get(0).get("newValue").asLong()).isEqualTo(1_000);
        assertThat(Instant.parse(view.get("pending").get(0).get("effectiveAt").asText()))
                .isEqualTo(Instant.parse("2026-06-02T10:00:00Z"));

        // Next day, but before the 24 hours are up: the old limit still applies.
        clock.set(Instant.parse("2026-06-02T09:00:00Z"));
        assertThat(http.bet(player, "k1", 100).getStatusCode().value()).isEqualTo(201);
        assertThat(http.reasonCode(http.bet(player, "k2", 100))).isEqualTo("DAILY_LOSS_LIMIT_REACHED");

        // After the cooling period the raised limit is live.
        clock.set(Instant.parse("2026-06-02T10:00:01Z"));
        assertThat(http.bet(player, "k3", 100).getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void aStricterRequestCancelsAPendingRaise() throws Exception {
        http.putLimits(player, Map.of("sessionTimeLimitMinutes", 60));
        http.putLimits(player, Map.of("sessionTimeLimitMinutes", 240));
        JsonNode view = http.putLimits(player, Map.of("sessionTimeLimitMinutes", 30));

        assertThat(view.get("sessionTimeLimitSeconds").asInt()).isEqualTo(30 * 60);
        assertThat(view.get("pending")).isEmpty();
    }

    private JsonNode selfExclude(int days) throws Exception {
        ResponseEntity<String> r = rest.postForEntity("/players/" + player + "/self-exclusion",
                Map.of("days", days), String.class);
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        return json.readTree(r.getBody());
    }
}
