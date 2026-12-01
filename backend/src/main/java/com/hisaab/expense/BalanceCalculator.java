package com.hisaab.expense;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure money maths, no database. All amounts are in paise (whole numbers), so nothing is lost to rounding.
 * <p>
 * Net balance of a member = what they paid - what they owe.
 * Positive means the group owes them; negative means they owe the group.
 */
public final class BalanceCalculator {

    /** One expense or payment: who paid, how much, and each member's share of it. */
    public record Line(Long paidBy, long amountPaise, Map<Long, Long> shares) {
    }

    /** "from pays to this much". */
    public record Transfer(Long from, Long to, long amountPaise) {
    }

    private BalanceCalculator() {
    }

    public static Map<Long, Long> net(Collection<Long> memberIds, List<Line> lines) {
        Map<Long, Long> net = new LinkedHashMap<>();
        memberIds.forEach(id -> net.put(id, 0L));
        for (Line line : lines) {
            net.merge(line.paidBy(), line.amountPaise(), Long::sum);
            line.shares().forEach((member, share) -> net.merge(member, -share, Long::sum));
        }
        return net;
    }

    /**
     * Fewest-ish payments to settle everyone: repeatedly match the person who owes the most
     * with the person who is owed the most. Ties are broken by member id so the answer is stable.
     */
    public static List<Transfer> settle(Map<Long, Long> net) {
        Comparator<long[]> biggestFirst = (a, b) -> a[1] != b[1] ? Long.compare(b[1], a[1]) : Long.compare(a[0], b[0]);
        List<long[]> creditors = new ArrayList<>();
        List<long[]> debtors = new ArrayList<>();
        net.forEach((id, value) -> {
            if (value > 0) {
                creditors.add(new long[]{id, value});
            } else if (value < 0) {
                debtors.add(new long[]{id, -value});
            }
        });
        creditors.sort(biggestFirst);
        debtors.sort(biggestFirst);

        List<Transfer> transfers = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < debtors.size() && j < creditors.size()) {
            long[] debtor = debtors.get(i);
            long[] creditor = creditors.get(j);
            long amount = Math.min(debtor[1], creditor[1]);
            transfers.add(new Transfer(debtor[0], creditor[0], amount));
            debtor[1] -= amount;
            creditor[1] -= amount;
            if (debtor[1] == 0) {
                i++;
            }
            if (creditor[1] == 0) {
                j++;
            }
        }
        return transfers;
    }

    /** Splits an amount equally. Leftover paise go one each to the first members, so shares always add up. */
    public static Map<Long, Long> splitEqually(long amountPaise, List<Long> memberIds) {
        if (memberIds.isEmpty()) {
            throw new IllegalArgumentException("No members to split between");
        }
        long base = amountPaise / memberIds.size();
        long remainder = amountPaise % memberIds.size();
        Map<Long, Long> shares = new LinkedHashMap<>();
        for (Long id : memberIds) {
            shares.put(id, base + (remainder-- > 0 ? 1 : 0));
        }
        return shares;
    }
}
