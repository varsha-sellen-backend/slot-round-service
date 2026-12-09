package com.slotsim.rg;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** Small HTTP helpers shared by the responsible gaming tests. */
record RgHttp(TestRestTemplate http, ObjectMapper json) {

    ResponseEntity<String> bet(String player, String key, long bet) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return http.postForEntity("/rounds",
                new HttpEntity<>(Map.of("playerId", player, "gameId", "g1", "bet", bet), headers), String.class);
    }

    JsonNode putLimits(String player, Map<String, Object> body) throws Exception {
        ResponseEntity<String> r = http.exchange("/players/" + player + "/limits", HttpMethod.PUT,
                new HttpEntity<>(body), String.class);
        if (!r.getStatusCode().is2xxSuccessful()) {
            throw new AssertionError("PUT limits failed: " + r);
        }
        return json.readTree(r.getBody());
    }

    String reasonCode(ResponseEntity<String> r) throws Exception {
        return json.readTree(r.getBody()).path("reasonCode").asText(null);
    }
}
