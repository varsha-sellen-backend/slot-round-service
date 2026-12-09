package com.slotsim.round;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.engine.MathEngine;
import com.slotsim.engine.SpinOutcome;
import com.slotsim.observability.RoundMetrics;
import com.slotsim.outbox.OutboxRepository;
import com.slotsim.rg.RgDecision;
import com.slotsim.rg.ResponsibleGamingService;
import com.slotsim.settlement.ReconciliationReason;
import com.slotsim.settlement.RetryPolicy;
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

/**
 * One round: claim the Idempotency-Key, write STARTED, debit, spin, store the outcome, credit, settle.
 *
 * <p>Money rules:
 * <ul>
 *   <li>Every wallet call uses a reference derived from the round id, so a retry can never move money twice.</li>
 *   <li>A failure after the debit cancels the debit (ROLLED_BACK). A debit with an unknown result is also cancelled.</li>
 *   <li>The outcome is stored before the credit, so a credit retry or reconciliation pays exactly the stored win.</li>
 *   <li>A credit that still fails after retries leaves the round DEBITED and flagged for reconciliation.</li>
 * </ul>
 */
@Service
public class RoundService {

    private static final Logger log = LoggerFactory.getLogger(RoundService.class);

    private final IdempotencyRepository idempotency;
    private final RoundRepository rounds;
    private final WalletPort wallet;
    private final MathEngine engine;
    private final RoundProblems problems;
    private final RetryPolicy retry;
    private final ResponsibleGamingService responsibleGaming;
    private final OutboxRepository outbox;
    private final RoundMetrics metrics;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final SecureRandom seeds = new SecureRandom();

    public RoundService(IdempotencyRepository idempotency, RoundRepository rounds, WalletPort wallet,
                        MathEngine engine, RoundProblems problems, RetryPolicy retry,
                        ResponsibleGamingService responsibleGaming, OutboxRepository outbox, RoundMetrics metrics,
                        TransactionTemplate tx, ObjectMapper json) {
        this.idempotency = idempotency;
        this.rounds = rounds;
        this.wallet = wallet;
        this.engine = engine;
        this.problems = problems;
        this.retry = retry;
        this.responsibleGaming = responsibleGaming;
        this.outbox = outbox;
        this.metrics = metrics;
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
        // The limit check and the STARTED insert share one transaction and the player's limits row lock.
        RgDecision decision = tx.execute(s -> {
            RgDecision d = responsibleGaming.checkBet(request.playerId(), request.bet());
            if (d.allowed()) {
                rounds.insertStarted(roundId, request, seed, engine.paytableVersion());
            }
            return d;
        });
        if (!decision.allowed()) {
            log.info("bet refused by responsible gaming reason={}", decision.reason());
            metrics.failure("responsible_gaming_" + decision.reason().name().toLowerCase());
            Map<String, Object> extra = new java.util.HashMap<>(decision.facts());
            extra.put("reasonCode", decision.reason().name());
            return problems.problem(HttpStatus.FORBIDDEN, "responsible-gaming-limit", "Bet refused",
                    decision.detail(), extra);
        }
        log.info("round started player={} game={} bet={}", request.playerId(), request.gameId(), request.bet());

        RoundResult debitProblem = debit(roundId, request);
        if (debitProblem != null) {
            return debitProblem;
        }

        SpinOutcome outcome;
        try {
            outcome = engine.spin(seed, request.bet());
        } catch (RuntimeException e) {
            log.error("engine failed after debit, rolling back", e);
            metrics.failure("engine");
            return rollBack(roundId, request);
        }
        tx.executeWithoutResult(s -> rounds.storeOutcome(roundId, outcome.totalWin(), toJson(outcome)));

        if (outcome.totalWin() > 0 && !creditWithRetry(roundId, request.playerId(), outcome.totalWin())) {
            tx.executeWithoutResult(s -> rounds.flagForReconciliation(roundId, ReconciliationReason.CREDIT_FAILED.name()));
            log.error("credit failed after {} attempts, round flagged for reconciliation win={}",
                    retry.maxAttempts(), outcome.totalWin());
            metrics.failure("credit");
            metrics.round("pending_reconciliation");
            Round pending = rounds.findById(roundId).orElseThrow();
            return problems.ok(HttpStatus.ACCEPTED, RoundResponse.from(pending, outcome));
        }

        // SETTLED and its round.settled event commit together, or not at all (transactional outbox).
        tx.executeWithoutResult(s -> {
            rounds.transition(roundId, RoundState.DEBITED, RoundState.SETTLED);
            outbox.addRoundSettled(roundId, request.playerId(), request.gameId(), request.bet(), outcome.totalWin());
        });
        log.info("round settled win={}", outcome.totalWin());
        metrics.round("settled");
        Round settled = rounds.findById(roundId).orElseThrow();
        return problems.ok(HttpStatus.CREATED, RoundResponse.from(settled, outcome));
    }

    /** Returns a problem result if the debit did not happen, or null if the round is now DEBITED. */
    private RoundResult debit(UUID roundId, PlaceBetRequest request) {
        try {
            wallet.debit(request.playerId(), request.bet(), debitRef(roundId));
        } catch (InsufficientFundsException e) {
            // A clean business rejection: no money moved, so the write-ahead STARTED row is removed.
            tx.executeWithoutResult(s -> rounds.deleteStarted(roundId));
            log.info("round rejected: insufficient funds");
            metrics.failure("insufficient_funds");
            return problems.problem(HttpStatus.PAYMENT_REQUIRED, "insufficient-funds", "Insufficient funds",
                    "The player's balance is lower than the bet.",
                    Map.of("balance", e.balanceMinor(), "bet", e.requestedMinor()));
        } catch (RuntimeException e) {
            // Unknown result: the operator may have taken the money. Cancel the debit by reference,
            // which also makes the operator refuse it if it arrives late.
            log.warn("debit result unknown, cancelling it: {}", e.getMessage());
            metrics.failure("debit");
            metrics.round("failed");
            boolean cancelled = retry.run("rollback after failed debit",
                    () -> wallet.rollback(request.playerId(), debitRef(roundId)),
                    err -> log.warn("rollback attempt failed: {}", err.getMessage()));
            tx.executeWithoutResult(s -> {
                rounds.transition(roundId, RoundState.STARTED, RoundState.FAILED);
                if (!cancelled) {
                    rounds.flagForReconciliation(roundId, ReconciliationReason.ROLLBACK_FAILED.name());
                }
            });
            return problems.problem(HttpStatus.SERVICE_UNAVAILABLE, "wallet-unavailable", "Wallet unavailable",
                    "The bet could not be placed. Any amount taken has been returned.", Map.of("roundId", roundId));
        }
        tx.executeWithoutResult(s -> rounds.transition(roundId, RoundState.STARTED, RoundState.DEBITED));
        return null;
    }

    private RoundResult rollBack(UUID roundId, PlaceBetRequest request) {
        boolean rolledBack = retry.run("rollback",
                () -> wallet.rollback(request.playerId(), debitRef(roundId)),
                e -> log.warn("rollback attempt failed: {}", e.getMessage()));
        if (rolledBack) {
            tx.executeWithoutResult(s -> rounds.transition(roundId, RoundState.DEBITED, RoundState.ROLLED_BACK));
            log.info("round rolled back");
            metrics.round("rolled_back");
        } else {
            tx.executeWithoutResult(s -> rounds.flagForReconciliation(roundId, ReconciliationReason.ROLLBACK_FAILED.name()));
            log.error("rollback failed after {} attempts, round flagged for reconciliation", retry.maxAttempts());
            metrics.failure("rollback");
        }
        return problems.problem(HttpStatus.INTERNAL_SERVER_ERROR, "round-rolled-back", "Round cancelled",
                rolledBack ? "The game failed after the bet was taken. The bet has been returned."
                        : "The game failed after the bet was taken. The refund is queued for reconciliation.",
                Map.of("roundId", roundId, "refundConfirmed", rolledBack));
    }

    private boolean creditWithRetry(UUID roundId, String playerId, long win) {
        return retry.run("credit",
                () -> wallet.credit(playerId, win, creditRef(roundId)),
                e -> log.warn("credit attempt failed: {}", e.getMessage()));
    }

    public static String debitRef(UUID roundId) {
        return "debit:" + roundId;
    }

    public static String creditRef(UUID roundId) {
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
