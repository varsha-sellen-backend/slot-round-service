package com.slotsim.observability;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.TestcontainersConfig;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
@ExtendWith(OutputCaptureExtension.class)
@AutoConfigureObservability   // Spring Boot tests switch metric exporters off unless asked
class ObservabilityTest {

    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired MeterRegistry registry;

    @Test
    void everyRoundLogLineCarriesTheRoundId(CapturedOutput output) throws Exception {
        String roundId = json.readTree(post("k1", "p-" + UUID.randomUUID()).getBody()).get("roundId").asText();

        List<String> roundLines = Arrays.stream(output.getOut().split("\\R"))
                .filter(line -> line.contains("RoundService"))
                .toList();
        assertThat(roundLines).isNotEmpty();
        assertThat(roundLines).allSatisfy(line -> assertThat(line).contains("[roundId=" + roundId + "]"));
    }

    @Test
    void roundAndWalletMetricsAreRecorded() {
        double before = settledCount();
        post("k1", "p-" + UUID.randomUUID());

        assertThat(settledCount()).isEqualTo(before + 1);
        assertThat(registry.find("slot.wallet.latency").tag("operation", "debit").tag("result", "ok").timer())
                .isNotNull()
                .satisfies(t -> assertThat(t.count()).isPositive());
    }

    @Test
    void failuresAreCounted() {
        String player = "p-" + UUID.randomUUID();
        http.put("/mock-operator/players/" + player + "/balance", Map.of("balance", 0));
        post("k1", player);
        assertThat(registry.find("slot.failures").tag("type", "insufficient_funds").counter()).isNotNull();
    }

    @Test
    void healthShowsMoneyAwaitingReconciliation() throws Exception {
        ResponseEntity<String> r = http.getForEntity("/actuator/health", String.class);
        JsonNode health = json.readTree(r.getBody());
        assertThat(health.get("status").asText()).isEqualTo("UP");
        assertThat(health.at("/components/rounds/details/roundsNeedingReconciliation").isNumber()).isTrue();
        assertThat(health.at("/components/db/status").asText()).isEqualTo("UP");
    }

    @Test
    void prometheusEndpointExposesSlotMetrics() {
        post("k1", "p-" + UUID.randomUUID());
        String scrape = http.getForObject("/actuator/prometheus", String.class);
        assertThat(scrape).contains("slot_rounds_total").contains("slot_wallet_latency_seconds");
    }

    private double settledCount() {
        var c = registry.find("slot.rounds").tag("outcome", "settled").counter();
        return c == null ? 0 : c.count();
    }

    private ResponseEntity<String> post(String key, String player) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return http.postForEntity("/rounds",
                new HttpEntity<>(Map.of("playerId", player, "gameId", "g1", "bet", 100), headers), String.class);
    }
}
