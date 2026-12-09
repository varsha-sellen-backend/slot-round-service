package com.slotsim.round;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.engine.MathEngine;
import com.slotsim.engine.SpinOutcome;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RoundQueryController {

    static final int MAX_PAGE_SIZE = 100;

    public record Page(List<RoundResponse> items, int page, int size, long totalElements, int totalPages) {
    }

    public record Replay(UUID roundId, long seed, String paytableVersion, boolean matches,
                         SpinOutcome stored, SpinOutcome replayed) {
    }

    private final RoundRepository rounds;
    private final MathEngine engine;
    private final ObjectMapper json;

    public RoundQueryController(RoundRepository rounds, MathEngine engine, ObjectMapper json) {
        this.rounds = rounds;
        this.engine = engine;
        this.json = json;
    }

    @GetMapping("/players/{playerId}/rounds")
    public ResponseEntity<?> history(@PathVariable String playerId,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            return ResponseEntity.badRequest().body(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                    "page must be >= 0 and size between 1 and " + MAX_PAGE_SIZE));
        }
        long total = rounds.countForPlayer(playerId);
        List<RoundResponse> items = rounds.findPageForPlayer(playerId, page, size).stream()
                .map(r -> RoundResponse.from(r, readOutcome(r)))
                .toList();
        int totalPages = (int) ((total + size - 1) / size);
        return ResponseEntity.ok(new Page(items, page, size, total, totalPages));
    }

    @GetMapping("/rounds/{roundId}/replay")
    public ResponseEntity<?> replay(@PathVariable UUID roundId) {
        Round round = rounds.findById(roundId).orElse(null);
        if (round == null) {
            return problem(HttpStatus.NOT_FOUND, "Round " + roundId + " not found");
        }
        SpinOutcome stored = readOutcome(round);
        if (stored == null) {
            return problem(HttpStatus.CONFLICT, "Round " + roundId + " has no outcome to replay (state " + round.state() + ")");
        }
        if (!engine.paytableVersion().equals(round.paytableVersion())) {
            return problem(HttpStatus.CONFLICT, "Round was played on paytable " + round.paytableVersion()
                    + " but the engine now runs " + engine.paytableVersion());
        }
        SpinOutcome replayed = engine.spin(round.seed(), round.betMinor());
        return ResponseEntity.ok(new Replay(roundId, round.seed(), round.paytableVersion(),
                replayed.equals(stored), stored, replayed));
    }

    private SpinOutcome readOutcome(Round round) {
        if (round.outcomeJson() == null) {
            return null;
        }
        try {
            return json.readValue(round.outcomeJson(), SpinOutcome.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored outcome unreadable for round " + round.id(), e);
        }
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail) {
        return ResponseEntity.status(status).body(ProblemDetail.forStatusAndDetail(status, detail));
    }
}
