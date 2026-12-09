package com.slotsim.settlement;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.engine.SpinOutcome;
import com.slotsim.outbox.OutboxRepository;
import com.slotsim.round.Round;
import com.slotsim.round.RoundRepository;
import com.slotsim.round.RoundService;
import com.slotsim.round.RoundState;
import com.slotsim.wallet.WalletPort;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Re-drives rounds whose money movement was never confirmed. Uses the same wallet references as the
 * original attempt, so running it any number of times pays or refunds at most once.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    public enum Outcome { RESOLVED, STILL_FAILING, NOTHING_TO_DO }

    private final RoundRepository rounds;
    private final WalletPort wallet;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final OutboxRepository outbox;

    public ReconciliationService(RoundRepository rounds, WalletPort wallet, TransactionTemplate tx, ObjectMapper json,
                                 OutboxRepository outbox) {
        this.outbox = outbox;
        this.rounds = rounds;
        this.wallet = wallet;
        this.tx = tx;
        this.json = json;
    }

    public List<Round> pending() {
        return rounds.findNeedingReconciliation(100);
    }

    public int reconcileAll() {
        int resolved = 0;
        for (Round round : pending()) {
            if (reconcile(round.id()) == Outcome.RESOLVED) {
                resolved++;
            }
        }
        return resolved;
    }

    public Outcome reconcile(UUID roundId) {
        Round round = rounds.findById(roundId).orElseThrow();
        if (!round.needsReconciliation()) {
            return Outcome.NOTHING_TO_DO;
        }
        MDC.put("roundId", roundId.toString());
        try {
            ReconciliationReason reason = ReconciliationReason.valueOf(round.reconciliationReason());
            switch (reason) {
                case CREDIT_FAILED -> {
                    long win = storedWin(round);
                    wallet.credit(round.playerId(), win, RoundService.creditRef(roundId));
                    tx.executeWithoutResult(s -> {
                        rounds.transition(roundId, RoundState.DEBITED, RoundState.SETTLED);
                        rounds.clearReconciliation(roundId);
                        outbox.addRoundSettled(roundId, round.playerId(), round.gameId(), round.betMinor(), win);
                    });
                    log.info("reconciled: credit confirmed win={}", win);
                }
                case ROLLBACK_FAILED -> {
                    wallet.rollback(round.playerId(), RoundService.debitRef(roundId));
                    tx.executeWithoutResult(s -> {
                        if (round.state() == RoundState.DEBITED) {
                            rounds.transition(roundId, RoundState.DEBITED, RoundState.ROLLED_BACK);
                        }
                        rounds.clearReconciliation(roundId);
                    });
                    log.info("reconciled: rollback confirmed");
                }
            }
            return Outcome.RESOLVED;
        } catch (RuntimeException e) {
            log.warn("reconciliation still failing: {}", e.getMessage());
            return Outcome.STILL_FAILING;
        } finally {
            MDC.remove("roundId");
        }
    }

    /** Pays the win that was stored with the outcome, never a recomputed or client-supplied amount. */
    private long storedWin(Round round) {
        try {
            return json.readValue(round.outcomeJson(), SpinOutcome.class).totalWin();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored outcome unreadable for round " + round.id(), e);
        }
    }
}
