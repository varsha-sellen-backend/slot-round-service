package com.slotsim.rg;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LimitsController {

    /** Null leaves that limit as it is. */
    public record LimitsRequest(@PositiveOrZero Long dailyLossLimit, @Positive Integer sessionTimeLimitMinutes) {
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
}
