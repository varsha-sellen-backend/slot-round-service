package com.slotsim.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.TestcontainersConfig;
import com.slotsim.analytics.HourlyStatsRepository;
import com.slotsim.round.RoundRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.kafka.KafkaConnectionDetails;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfig.class)
class OutboxAndAnalyticsTest {

    @Autowired TestRestTemplate http;
    @Autowired ObjectMapper json;
    @Autowired OutboxRepository outbox;
    @Autowired RoundRepository rounds;
    @Autowired HourlyStatsRepository stats;
    @Autowired KafkaTemplate<String, String> kafka;
    @Autowired KafkaConnectionDetails kafkaConnection;

    @Test
    void settledRoundsArePublishedAndAggregatedPerGamePerHour() throws Exception {
        String game = "game-" + UUID.randomUUID();
        String player = "p-" + UUID.randomUUID();
        long expectedWin = 0;
        for (int i = 0; i < 5; i++) {
            String body = post("k" + i, player, game).getBody();
            UUID roundId = UUID.fromString(json.readTree(body).get("roundId").asText());
            assertThat(outbox.countFor(roundId)).isEqualTo(1);
            expectedWin += rounds.findById(roundId).orElseThrow().winMinor();
        }

        long win = expectedWin;
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            List<HourlyStatsRepository.HourlyStats> rows = stats.forGame(game);
            assertThat(rows).hasSize(1);
            assertThat(rows.get(0).rounds()).isEqualTo(5);
            assertThat(rows.get(0).totalBet()).isEqualTo(500);
            assertThat(rows.get(0).totalWin()).isEqualTo(win);
        });
    }

    @Test
    void aRedeliveredEventIsCountedOnce() throws Exception {
        String game = "game-" + UUID.randomUUID();
        Instant settledAt = Instant.parse("2026-06-01T10:15:00Z");
        RoundSettledEvent event = new RoundSettledEvent(UUID.randomUUID(), UUID.randomUUID(), "p", game, 100, 40, settledAt);
        String payload = json.writeValueAsString(event);

        kafka.send(KafkaTopicsConfig.ROUND_SETTLED, event.roundId().toString(), payload).get();
        kafka.send(KafkaTopicsConfig.ROUND_SETTLED, event.roundId().toString(), payload).get();
        // A later event on the same partition proves the duplicate has been consumed by then.
        RoundSettledEvent marker = new RoundSettledEvent(UUID.randomUUID(), event.roundId(), "p", game, 10, 0, settledAt);
        kafka.send(KafkaTopicsConfig.ROUND_SETTLED, event.roundId().toString(), json.writeValueAsString(marker)).get();

        Instant hour = settledAt.truncatedTo(ChronoUnit.HOURS);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(stats.find(game, hour)).hasValueSatisfying(s -> {
                    assertThat(s.rounds()).isEqualTo(2);
                    assertThat(s.totalBet()).isEqualTo(110);
                    assertThat(s.totalWin()).isEqualTo(40);
                }));
    }

    @Test
    void badMessagesGoToTheDeadLetterTopic() throws Exception {
        String key = "bad-" + UUID.randomUUID();
        kafka.send(KafkaTopicsConfig.ROUND_SETTLED, key, "this is not json").get();
        kafka.send(KafkaTopicsConfig.ROUND_SETTLED, key, "{\"eventId\":null}").get();

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, String.join(",", kafkaConnection.getBootstrapServers()),
                ConsumerConfig.GROUP_ID_CONFIG, "dlt-test-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(KafkaTopicsConfig.ROUND_SETTLED_DLT));
            java.util.List<String> seen = new java.util.ArrayList<>();
            // KafkaConsumer is single-threaded, so Awaitility must poll on this thread.
            await().pollInSameThread().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(500))) {
                    if (key.equals(r.key())) {
                        seen.add(r.value());
                    }
                }
                assertThat(seen).containsExactlyInAnyOrder("this is not json", "{\"eventId\":null}");
            });
        }
    }

    @Test
    void outboxDrains() {
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(outbox.countUnpublished()).isZero());
    }

    private org.springframework.http.ResponseEntity<String> post(String key, String player, String game) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Idempotency-Key", key);
        return http.postForEntity("/rounds",
                new HttpEntity<>(Map.of("playerId", player, "gameId", game, "bet", 100), headers), String.class);
    }
}
