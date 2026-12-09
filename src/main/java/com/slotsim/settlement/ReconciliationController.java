package com.slotsim.settlement;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Operations view of rounds whose money movement is unconfirmed. No auth: simulation only. */
@RestController
@RequestMapping("/admin/reconciliation")
public class ReconciliationController {

    private final ReconciliationService reconciliation;

    public ReconciliationController(ReconciliationService reconciliation) {
        this.reconciliation = reconciliation;
    }

    @GetMapping
    public List<Map<String, Object>> pending() {
        return reconciliation.pending().stream()
                .map(r -> Map.<String, Object>of("roundId", r.id(), "playerId", r.playerId(), "state", r.state(),
                        "reason", r.reconciliationReason(), "since", r.updatedAt()))
                .toList();
    }

    @PostMapping("/{roundId}")
    public Map<String, Object> reconcile(@PathVariable UUID roundId) {
        return Map.of("roundId", roundId, "outcome", reconciliation.reconcile(roundId));
    }
}
