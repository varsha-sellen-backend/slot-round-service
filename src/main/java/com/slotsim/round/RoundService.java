package com.slotsim.round;

import com.slotsim.wallet.InsufficientFundsException;
import com.slotsim.wallet.WalletPort;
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
    private final RoundProblems problems;
    private final TransactionTemplate tx;

    public RoundService(IdempotencyRepository idempotency, RoundRepository rounds, WalletPort wallet,
                        RoundProblems problems, TransactionTemplate tx) {
        this.idempotency = idempotency;
        this.rounds = rounds;
        this.wallet = wallet;
        this.problems = problems;
        this.tx = tx;
    }

    public RoundResult placeBet(String idempotencyKey, PlaceBetRequest request) {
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
        tx.executeWithoutResult(s -> rounds.insertStarted(roundId, request));
        log.info("round started player={} game={} bet={}", request.playerId(), request.gameId(), request.bet());

        try {
            wallet.debit(request.playerId(), request.bet(), "debit:" + roundId);
        } catch (InsufficientFundsException e) {
            // A clean business rejection: no money moved, so the write-ahead STARTED row is removed.
            tx.executeWithoutResult(s -> rounds.deleteStarted(roundId));
            log.info("round rejected: insufficient funds");
            return problems.problem(HttpStatus.PAYMENT_REQUIRED, "insufficient-funds", "Insufficient funds",
                    "The player's balance is lower than the bet.",
                    Map.of("balance", e.balanceMinor(), "bet", e.requestedMinor()));
        }
        rounds.changeState(roundId, RoundState.STARTED, RoundState.DEBITED);

        long win = 0;
        tx.executeWithoutResult(s -> {
            rounds.setWin(roundId, win);
            rounds.changeState(roundId, RoundState.DEBITED, RoundState.SETTLED);
        });
        log.info("round settled win={}", win);

        Round settled = rounds.findById(roundId).orElseThrow();
        return problems.ok(HttpStatus.CREATED, RoundResponse.from(settled));
    }
}
