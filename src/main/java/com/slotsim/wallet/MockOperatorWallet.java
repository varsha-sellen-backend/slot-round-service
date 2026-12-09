package com.slotsim.wallet;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** In-memory stand-in for an operator wallet. Idempotent on the transaction reference. */
@Component
public class MockOperatorWallet implements WalletPort {

    public enum Type { DEBIT }

    public record Transaction(String ref, String playerId, Type type, long amountMinor) {
    }

    private final Map<String, Transaction> transactions = new ConcurrentHashMap<>();

    @Override
    public synchronized void debit(String playerId, long amountMinor, String transactionRef) {
        transactions.putIfAbsent(transactionRef, new Transaction(transactionRef, playerId, Type.DEBIT, amountMinor));
    }

    public List<Transaction> transactionsFor(String playerId) {
        return new ArrayList<>(transactions.values().stream().filter(t -> t.playerId().equals(playerId)).toList());
    }
}
