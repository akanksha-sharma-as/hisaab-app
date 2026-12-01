package com.hisaab.expense;

import com.hisaab.expense.BalanceCalculator.Line;
import com.hisaab.expense.BalanceCalculator.Transfer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class BalanceCalculatorTest {

    @Test
    void equalSplitGivesLeftoverPaiseToFirstMembers() {
        assertThat(BalanceCalculator.splitEqually(10_000, List.of(1L, 2L, 3L)))
                .containsExactly(Map.entry(1L, 3334L), Map.entry(2L, 3333L), Map.entry(3L, 3333L));
    }

    @Test
    void netBalancesAddUpToZeroAndSettleWithFewPayments() {
        // A pays 300 for all three; B pays 60 for A and C; C pays A back 50.
        List<Line> lines = List.of(
                new Line(1L, 30_000, Map.of(1L, 10_000L, 2L, 10_000L, 3L, 10_000L)),
                new Line(2L, 6_000, Map.of(1L, 3_000L, 3L, 3_000L)),
                new Line(3L, 5_000, Map.of(1L, 5_000L)));

        Map<Long, Long> net = BalanceCalculator.net(List.of(1L, 2L, 3L, 4L), lines);

        assertThat(net).containsEntry(1L, 12_000L).containsEntry(2L, -4_000L)
                .containsEntry(3L, -8_000L).containsEntry(4L, 0L);
        assertThat(net.values().stream().mapToLong(Long::longValue).sum()).isZero();
        assertThat(BalanceCalculator.settle(net))
                .containsExactly(new Transfer(3L, 1L, 8_000), new Transfer(2L, 1L, 4_000));
    }

    @Test
    void nothingToSettleWhenEveryoneIsEven() {
        assertThat(BalanceCalculator.settle(Map.of(1L, 0L, 2L, 0L))).isEmpty();
    }
}
