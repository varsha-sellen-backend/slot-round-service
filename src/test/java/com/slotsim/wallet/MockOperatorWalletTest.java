package com.slotsim.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MockOperatorWalletTest {

    private final MockOperatorWallet wallet = new MockOperatorWallet(1_000);

    @Test
    void debitCreditAndRollbackMoveTheBalance() {
        wallet.debit("p", 300, "d1");
        assertThat(wallet.balance("p")).isEqualTo(700);
        wallet.credit("p", 50, "c1");
        assertThat(wallet.balance("p")).isEqualTo(750);
        wallet.rollback("p", "d1");
        assertThat(wallet.balance("p")).isEqualTo(1_050);
    }

    @Test
    void everyOperationIsIdempotentOnItsReference() {
        wallet.debit("p", 300, "d1");
        wallet.debit("p", 300, "d1");
        wallet.credit("p", 100, "c1");
        wallet.credit("p", 100, "c1");
        wallet.rollback("p", "d1");
        wallet.rollback("p", "d1");
        assertThat(wallet.balance("p")).isEqualTo(1_100);
    }

    @Test
    void insufficientFundsLeavesTheBalanceUntouched() {
        assertThatThrownBy(() -> wallet.debit("p", 1_001, "d1")).isInstanceOf(InsufficientFundsException.class);
        assertThat(wallet.balance("p")).isEqualTo(1_000);
        assertThat(wallet.transactionsFor("p")).isEmpty();
    }

    @Test
    void rollbackBeforeDebitIsANoOpAndBlocksTheLateDebit() {
        wallet.rollback("p", "d1");
        assertThat(wallet.balance("p")).isEqualTo(1_000);
        assertThatThrownBy(() -> wallet.debit("p", 100, "d1")).isInstanceOf(IllegalStateException.class);
        assertThat(wallet.balance("p")).isEqualTo(1_000);
    }
}
