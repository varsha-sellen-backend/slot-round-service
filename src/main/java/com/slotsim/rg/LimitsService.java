package com.slotsim.rg;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Limit changes follow the usual responsible gaming rule: a stricter limit applies at once, a looser one
 * only after a cooling period, so a player cannot raise a limit in the heat of a losing streak.
 */
@Service
public class LimitsService {

    public record LimitsView(String playerId, Long dailyLossLimit, Integer sessionTimeLimitSeconds,
                             Instant selfExcludedUntil, List<PendingChangeRepository.PendingChange> pending) {
    }

    private final LimitsRepository limits;
    private final PendingChangeRepository pending;
    private final Clock clock;
    private final Duration coolingPeriod;

    public LimitsService(LimitsRepository limits, PendingChangeRepository pending, Clock clock,
                         @Value("${slot.responsible-gaming.limit-increase-cooling-period:24h}") Duration coolingPeriod) {
        this.limits = limits;
        this.pending = pending;
        this.clock = clock;
        this.coolingPeriod = coolingPeriod;
    }

    @Transactional
    public LimitsView change(String playerId, Long dailyLossLimitMinor, Integer sessionTimeLimitSeconds) {
        PlayerLimits current = limits.lockForBet(playerId);
        applyDueChanges(playerId);
        current = limits.get(playerId);
        if (dailyLossLimitMinor != null) {
            changeOne(playerId, LimitType.DAILY_LOSS, current.dailyLossLimitMinor(), dailyLossLimitMinor);
        }
        if (sessionTimeLimitSeconds != null) {
            Long now = current.sessionTimeLimitSeconds() == null ? null : current.sessionTimeLimitSeconds().longValue();
            changeOne(playerId, LimitType.SESSION_TIME, now, sessionTimeLimitSeconds.longValue());
        }
        return view(playerId);
    }

    @Transactional
    public LimitsView selfExclude(String playerId, Duration period) {
        PlayerLimits current = limits.lockForBet(playerId);
        Instant requestedUntil = clock.instant().plus(period);
        // Self-exclusion can be extended but never shortened.
        if (current.selfExcludedUntil() == null || requestedUntil.isAfter(current.selfExcludedUntil())) {
            limits.setSelfExcludedUntil(playerId, requestedUntil);
        }
        return view(playerId);
    }

    @Transactional
    public LimitsView view(String playerId) {
        applyDueChanges(playerId);
        PlayerLimits l = limits.get(playerId);
        return new LimitsView(playerId, l.dailyLossLimitMinor(), l.sessionTimeLimitSeconds(), l.selfExcludedUntil(),
                pending.forPlayer(playerId));
    }

    /** Moves pending changes whose cooling period has passed into the live limits. Call inside a transaction. */
    public void applyDueChanges(String playerId) {
        Instant now = clock.instant();
        for (PendingChangeRepository.PendingChange change : pending.forPlayer(playerId)) {
            if (!change.effectiveAt().isAfter(now)) {
                apply(playerId, change.type(), change.newValue());
                pending.delete(playerId, change.type());
            }
        }
    }

    private void changeOne(String playerId, LimitType type, Long current, long requested) {
        boolean stricterOrFirst = current == null || requested <= current;
        if (stricterOrFirst) {
            apply(playerId, type, requested);
            pending.delete(playerId, type);   // a stricter request also cancels any pending raise
        } else {
            Instant now = clock.instant();
            pending.upsert(playerId, type, requested, now, now.plus(coolingPeriod));
        }
    }

    private void apply(String playerId, LimitType type, long value) {
        switch (type) {
            case DAILY_LOSS -> limits.setDailyLossLimit(playerId, value);
            case SESSION_TIME -> limits.setSessionTimeLimit(playerId, Math.toIntExact(value));
        }
    }
}
