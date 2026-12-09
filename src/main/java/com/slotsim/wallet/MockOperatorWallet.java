package com.slotsim.wallet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * In-memory stand-in for an operator wallet: a system we do not own, so it deliberately does not share our
 * database or our transactions. Idempotent on the transaction reference, like real operator APIs.
 */
@Component
public class MockOperatorWallet implements WalletPort {

    public enum Type { DEBIT, CREDIT, ROLLBACK }

    public record Transaction(String ref, String playerId, Type type, long amountMinor) {
    }

    private final long initialBalanceMinor;
    private final Map<String, Long> balances = new HashMap<>();
    private final Map<String, Transaction> transactions = new LinkedHashMap<>();

    public MockOperatorWallet(@Value("${mock-wallet.initial-balance-minor:100000}") long initialBalanceMinor) {
        this.initialBalanceMinor = initialBalanceMinor;
    }

    @Override
    public synchronized void debit(String playerId, long amountMinor, String transactionRef) {
        if (transactions.containsKey(transactionRef)) {
            return;
        }
        if (transactions.containsKey(rollbackRef(transactionRef))) {
            throw new IllegalStateException("Debit " + transactionRef + " was already rolled back");
        }
        long balance = balance(playerId);
        if (balance < amountMinor) {
            throw new InsufficientFundsException(balance, amountMinor);
        }
        balances.put(playerId, balance - amountMinor);
        record(new Transaction(transactionRef, playerId, Type.DEBIT, amountMinor));
    }

    @Override
    public synchronized void credit(String playerId, long amountMinor, String transactionRef) {
        if (transactions.containsKey(transactionRef)) {
            return;
        }
        balances.put(playerId, balance(playerId) + amountMinor);
        record(new Transaction(transactionRef, playerId, Type.CREDIT, amountMinor));
    }

    @Override
    public synchronized void rollback(String playerId, String debitTransactionRef) {
        String ref = rollbackRef(debitTransactionRef);
        if (transactions.containsKey(ref)) {
            return;
        }
        Transaction debit = transactions.get(debitTransactionRef);
        long refund = debit == null ? 0 : debit.amountMinor();
        balances.put(playerId, balance(playerId) + refund);
        record(new Transaction(ref, playerId, Type.ROLLBACK, refund));
    }

    @Override
    public synchronized long balance(String playerId) {
        return balances.getOrDefault(playerId, initialBalanceMinor);
    }

    public synchronized void setBalance(String playerId, long balanceMinor) {
        balances.put(playerId, balanceMinor);
    }

    public synchronized List<Transaction> transactionsFor(String playerId) {
        return new ArrayList<>(transactions.values().stream().filter(t -> t.playerId().equals(playerId)).toList());
    }

    private void record(Transaction t) {
        transactions.put(t.ref(), t);
    }

    private static String rollbackRef(String debitRef) {
        return "rollback:" + debitRef;
    }
}
