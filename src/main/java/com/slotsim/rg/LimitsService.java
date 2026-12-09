package com.slotsim.rg;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LimitsService {

    public record LimitsView(String playerId, Long dailyLossLimit, Integer sessionTimeLimitSeconds) {
    }

    private final LimitsRepository limits;

    public LimitsService(LimitsRepository limits) {
        this.limits = limits;
    }

    @Transactional
    public LimitsView change(String playerId, Long dailyLossLimitMinor, Integer sessionTimeLimitSeconds) {
        if (dailyLossLimitMinor != null) {
            limits.setDailyLossLimit(playerId, dailyLossLimitMinor);
        }
        if (sessionTimeLimitSeconds != null) {
            limits.setSessionTimeLimit(playerId, sessionTimeLimitSeconds);
        }
        return view(playerId);
    }

    @Transactional(readOnly = true)
    public LimitsView view(String playerId) {
        PlayerLimits l = limits.get(playerId);
        return new LimitsView(playerId, l.dailyLossLimitMinor(), l.sessionTimeLimitSeconds());
    }
}
