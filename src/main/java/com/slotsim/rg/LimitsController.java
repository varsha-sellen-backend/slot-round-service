package com.slotsim.rg;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Duration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LimitsController {

    /** Null leaves that limit as it is. Lower takes effect now, higher after the cooling period. */
    public record LimitsRequest(@PositiveOrZero Long dailyLossLimit, @Positive Integer sessionTimeLimitMinutes) {
    }

    public record SelfExclusionRequest(@Min(1) @Max(3650) int days) {
    }

    private final LimitsService limits;

    public LimitsController(LimitsService limits) {
        this.limits = limits;
    }

    @GetMapping("/players/{playerId}/limits")
    public LimitsService.LimitsView get(@PathVariable String playerId) {
        return limits.view(playerId);
    }

    @PutMapping("/players/{playerId}/limits")
    public LimitsService.LimitsView set(@PathVariable String playerId, @Valid @RequestBody LimitsRequest request) {
        return limits.change(playerId, request.dailyLossLimit(),
                request.sessionTimeLimitMinutes() == null ? null : request.sessionTimeLimitMinutes() * 60);
    }

    @PostMapping("/players/{playerId}/self-exclusion")
    public LimitsService.LimitsView selfExclude(@PathVariable String playerId,
                                                @Valid @RequestBody SelfExclusionRequest request) {
        return limits.selfExclude(playerId, Duration.ofDays(request.days()));
    }
}
