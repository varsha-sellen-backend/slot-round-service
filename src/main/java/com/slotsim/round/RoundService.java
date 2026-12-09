package com.slotsim.round;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.engine.MathEngine;
import com.slotsim.engine.SpinOutcome;
import com.slotsim.wallet.InsufficientFundsException;
import com.slotsim.wallet.WalletPort;
import java.security.SecureRandom;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RoundService {

    private static final Logger log = LoggerFactory.getLogger(RoundService.class);

    private final IdempotencyRepository idempotency;
    private final RoundRepository rounds;
    private final WalletPort wallet;
    private final MathEngine engine;
    private final RoundProblems problems;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final SecureRandom seeds = new SecureRandom();

    public RoundService(IdempotencyRepository idempotency, RoundRepository rounds, WalletPort wallet,
                        MathEngine engine, RoundProblems problems, TransactionTemplate tx, ObjectMapper json) {
        this.idempotency = idempotency;
        this.rounds = rounds;
        this.wallet = wallet;
        this.engine = engine;
        this.problems = problems;
        this.tx = tx;
        this.json = json;
    }

    public RoundResult placeBet(String idempotencyKey, PlaceBetRequest request) {
        if (request.bet() % engine.paylineCount() != 0) {
            return problems.problem(HttpStatus.BAD_REQUEST, "invalid-bet", "Invalid bet",
                    "Bet must be a multiple of " + engine.paylineCount() + " (one line bet per payline).", Map.of());
        }
        UUID roundId = UUID.randomUUID();
        IdempotencyRepository.Claim claim =
                idempotency.claim(request.playerId(), idempotencyKey, request.fingerprint(), roundId);
        if (!claim.claimed()) {
            return answerForExistingKey(claim.existing(), request);
        }

        MDC.put("roundId", roundId.toString());
        try {
            RoundResult result = play(roundId, request);
            idempotency.complete(request.playerId(), idempotencyKey, result);
            return result;
        } finally {
            MDC.remove("roundId");
        }
    }

    private RoundResult answerForExistingKey(IdempotencyRepository.Entry existing, PlaceBetRequest request) {
        if (!existing.requestHash().equals(request.fingerprint())) {
            return problems.problem(HttpStatus.UNPROCESSABLE_ENTITY, "idempotency-key-reused",
                    "Idempotency-Key reused", "This Idempotency-Key was already used with a different request.",
                    Map.of());
        }
        if (existing.status() == IdempotencyRepository.Status.IN_PROGRESS) {
            return problems.problem(HttpStatus.CONFLICT, "request-in-progress", "Request in progress",
                    "A request with this Idempotency-Key is still being processed. Retry later.",
                    Map.of("roundId", existing.roundId()));
        }
        return existing.result().asReplay();
    }

    private RoundResult play(UUID roundId, PlaceBetRequest request) {
        long seed = seeds.nextLong();
        tx.executeWithoutResult(s -> rounds.insertStarted(roundId, request, seed, engine.paytableVersion()));
        log.info("round started player={} game={} bet={}", request.playerId(), request.gameId(), request.bet());

        try {
            wallet.debit(request.playerId(), request.bet(), debitRef(roundId));
        } catch (InsufficientFundsException e) {
            // A clean business rejection: no money moved, so the write-ahead STARTED row is removed.
            tx.executeWithoutResult(s -> rounds.deleteStarted(roundId));
            log.info("round rejected: insufficient funds");
            return problems.problem(HttpStatus.PAYMENT_REQUIRED, "insufficient-funds", "Insufficient funds",
                    "The player's balance is lower than the bet.",
                    Map.of("balance", e.balanceMinor(), "bet", e.requestedMinor()));
        }
        tx.executeWithoutResult(s -> rounds.transition(roundId, RoundState.STARTED, RoundState.DEBITED));

        SpinOutcome outcome = engine.spin(seed, request.bet());
        rounds.storeOutcome(roundId, outcome.totalWin(), toJson(outcome));

        if (outcome.totalWin() > 0) {
            wallet.credit(request.playerId(), outcome.totalWin(), creditRef(roundId));
        }
        tx.executeWithoutResult(s -> rounds.transition(roundId, RoundState.DEBITED, RoundState.SETTLED));
        log.info("round settled win={}", outcome.totalWin());

        Round settled = rounds.findById(roundId).orElseThrow();
        return problems.ok(HttpStatus.CREATED, RoundResponse.from(settled, outcome));
    }

    static String debitRef(UUID roundId) {
        return "debit:" + roundId;
    }

    static String creditRef(UUID roundId) {
        return "credit:" + roundId;
    }

    private String toJson(SpinOutcome outcome) {
        try {
            return json.writeValueAsString(outcome);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
