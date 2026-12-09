package com.slotsim.round;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.TestcontainersConfig;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
class HistoryAndReplayTest {

    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired JdbcClient jdbc;

    @Test
    void historyIsPaginatedNewestFirstWithoutGapsOrDuplicates() throws Exception {
        String player = "p-" + UUID.randomUUID();
        List<String> placed = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            placed.add(json.readTree(post("k" + i, player).getBody()).get("roundId").asText());
        }

        JsonNode first = get("/players/" + player + "/rounds?page=0&size=3");
        JsonNode third = get("/players/" + player + "/rounds?page=2&size=3");

        assertThat(first.get("totalElements").asInt()).isEqualTo(7);
        assertThat(first.get("totalPages").asInt()).isEqualTo(3);
        assertThat(first.get("items")).hasSize(3);
        assertThat(third.get("items")).hasSize(1);

        Set<String> seen = new HashSet<>();
        for (int page = 0; page < 3; page++) {
            get("/players/" + player + "/rounds?page=" + page + "&size=3").get("items")
                    .forEach(item -> seen.add(item.get("roundId").asText()));
        }
        assertThat(seen).containsExactlyInAnyOrderElementsOf(placed);
        assertThat(first.get("items").get(0).get("roundId").asText()).isEqualTo(placed.get(6));
    }

    @Test
    void oversizedPageIsRejected() {
        ResponseEntity<String> r = http.getForEntity("/players/x/rounds?size=1000", String.class);
        assertThat(r.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void replayReproducesTheStoredOutcome() throws Exception {
        String player = "p-" + UUID.randomUUID();
        for (int i = 0; i < 10; i++) {
            String roundId = json.readTree(post("k" + i, player).getBody()).get("roundId").asText();
            JsonNode replay = get("/rounds/" + roundId + "/replay");
            assertThat(replay.get("matches").asBoolean()).isTrue();
            assertThat(replay.get("replayed")).isEqualTo(replay.get("stored"));
        }
    }

    @Test
    void replayRefusesARoundFromAnotherPaytable() throws Exception {
        String roundId = json.readTree(post("k", "p-" + UUID.randomUUID()).getBody()).get("roundId").asText();
        jdbc.sql("UPDATE rounds SET paytable_version = 'v0' WHERE id = :id").param("id", UUID.fromString(roundId)).update();

        ResponseEntity<String> r = http.getForEntity("/rounds/" + roundId + "/replay", String.class);
        assertThat(r.getStatusCode().value()).isEqualTo(409);
    }

    @Test
    void replayOfUnknownRoundIs404() {
        assertThat(http.getForEntity("/rounds/" + UUID.randomUUID() + "/replay", String.class).getStatusCode().value())
                .isEqualTo(404);
    }

    private JsonNode get(String path) throws Exception {
        ResponseEntity<String> r = http.getForEntity(path, String.class);
        assertThat(r.getStatusCode().value()).isEqualTo(200);
        return json.readTree(r.getBody());
    }

    private ResponseEntity<String> post(String key, String player) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return http.postForEntity("/rounds",
                new HttpEntity<>(Map.of("playerId", player, "gameId", "g1", "bet", 100), headers), String.class);
    }
}
