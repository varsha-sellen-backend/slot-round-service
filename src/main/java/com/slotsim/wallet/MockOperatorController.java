package com.slotsim.wallet;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lets you look at and set mock balances when trying the service by hand. Simulation only. */
@RestController
@RequestMapping("/mock-operator/players/{playerId}/balance")
public class MockOperatorController {

    private final MockOperatorWallet wallet;

    public MockOperatorController(MockOperatorWallet wallet) {
        this.wallet = wallet;
    }

    @GetMapping
    public Map<String, Object> get(@PathVariable String playerId) {
        return Map.of("playerId", playerId, "balance", wallet.balance(playerId));
    }

    @PutMapping
    public Map<String, Object> set(@PathVariable String playerId, @RequestBody Map<String, Long> body) {
        wallet.setBalance(playerId, body.get("balance"));
        return get(playerId);
    }
}
