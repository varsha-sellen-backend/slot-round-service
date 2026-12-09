package com.slotsim.rg;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class ResponsibleGamingService {

    private final LimitsRepository limits;
    private final SessionRepository sessions;
    private final LimitsService limitsService;
    private final Clock clock;
    private final Duration idleTimeout;

    public ResponsibleGamingService(LimitsRepository limits, SessionRepository sessions, LimitsService limitsService,
                                    Clock clock,
                                    @Value("${slot.responsible-gaming.session-idle-timeout:30m}") Duration idleTimeout) {
        this.limits = limits;
        this.sessions = sessions;
        this.limitsService = limitsService;
        this.clock = clock;
        this.idleTimeout = idleTimeout;
    }

    /**
     * Decides whether this bet may be placed and, if so, records it against the session.
     * Must run in the same transaction that inserts the round, so the row lock covers both.
     */
    public RgDecision checkBet(String playerId, long betMinor) {
        Instant now = clock.instant();
        limits.lockForBet(playerId);
        limitsService.applyDueChanges(playerId);
        PlayerLimits current = limits.get(playerId);

        if (current.selfExcludedUntil() != null && current.selfExcludedUntil().isAfter(now)) {
            return RgDecision.refuse(RgReason.SELF_EXCLUDED, "The player is self-excluded.",
                    Map.of("until", current.selfExcludedUntil().toString()));
        }

        if (current.dailyLossLimitMinor() != null) {
            Instant startOfDay = LocalDate.ofInstant(now, ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC);
            long lossToday = limits.netLossSince(playerId, startOfDay);
            if (lossToday + betMinor > current.dailyLossLimitMinor()) {
                return RgDecision.refuse(RgReason.DAILY_LOSS_LIMIT_REACHED,
                        "This bet could take today's net loss over the daily loss limit.",
                        Map.of("limit", current.dailyLossLimitMinor(), "lossToday", lossToday, "bet", betMinor));
            }
        }

        Instant sessionStart = sessions.currentSessionStart(playerId, now, idleTimeout);
        if (current.sessionTimeLimitSeconds() != null) {
            long elapsed = Duration.between(sessionStart, now).toSeconds();
            if (elapsed >= current.sessionTimeLimitSeconds()) {
                return RgDecision.refuse(RgReason.SESSION_TIME_LIMIT_REACHED,
                        "The session time limit has been reached. Take a break of at least "
                                + idleTimeout.toMinutes() + " minutes to start a new session.",
                        Map.of("limitSeconds", current.sessionTimeLimitSeconds(), "sessionSeconds", elapsed));
            }
        }
        sessions.recordBet(playerId, sessionStart, now);
        return RgDecision.allow();
    }
}
