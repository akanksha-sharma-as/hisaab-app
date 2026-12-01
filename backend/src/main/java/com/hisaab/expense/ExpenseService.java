package com.hisaab.expense;

import com.hisaab.common.ApiException;
import com.hisaab.group.GroupDtos.GroupDetail;
import com.hisaab.group.GroupMember;
import com.hisaab.group.GroupMemberRepository;
import com.hisaab.group.GroupService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ExpenseService {

    /** ₹10 crore: a safe upper limit that also stops typos with extra zeros. */
    private static final long MAX_AMOUNT_PAISE = 1_000_000_000L * 10;

    private final ExpenseRepository expenses;
    private final GroupMemberRepository members;
    private final GroupService groupService;
    private final Clock clock;

    public ExpenseService(ExpenseRepository expenses, GroupMemberRepository members, GroupService groupService,
                          Clock clock) {
        this.expenses = expenses;
        this.members = members;
        this.groupService = groupService;
        this.clock = clock;
    }

    /** Creates an expense (expenseId null) or replaces an existing one. Returns the refreshed group. */
    @Transactional
    public GroupDetail save(Long groupId, Long expenseId, Long userId, ExpenseRequest request) {
        groupService.requireMember(groupId, userId);
        Set<Long> memberIds = members.findByGroupIdOrderByIdAsc(groupId).stream()
                .map(GroupMember::getId)
                .collect(Collectors.toSet());

        ExpenseKind kind = parse(ExpenseKind.class, request.kind(), "BAD_KIND", "kind must be EXPENSE or PAYMENT.");
        long amount = request.amountPaise();
        if (amount > MAX_AMOUNT_PAISE) {
            throw ApiException.badRequest("AMOUNT_TOO_BIG", "That amount looks too big. Check for extra zeros.");
        }
        requireIn(memberIds, request.paidBy());
        LocalDate spentOn = request.spentOn() != null ? request.spentOn() : LocalDate.now(clock);

        String description;
        SplitMode mode;
        Map<Long, Long> shares;
        if (kind == ExpenseKind.PAYMENT) {
            Long to = request.toMemberId();
            requireIn(memberIds, to);
            if (to.equals(request.paidBy())) {
                throw ApiException.badRequest("SAME_PERSON", "Pick two different people.");
            }
            description = "Payment";
            mode = SplitMode.EQUAL;
            shares = Map.of(to, amount);
        } else {
            description = request.description() == null ? "" : request.description().trim();
            if (description.isEmpty()) {
                throw ApiException.badRequest("DESCRIPTION_REQUIRED", "Say what the expense was for.");
            }
            mode = parse(SplitMode.class, request.splitMode() == null ? "EQUAL" : request.splitMode(),
                    "BAD_SPLIT", "splitMode must be EQUAL or EXACT.");
            shares = mode == SplitMode.EQUAL ? equalShares(memberIds, amount, request.memberIds())
                    : exactShares(memberIds, amount, request.shares());
        }

        Expense expense = expenseId == null
                ? new Expense(groupId, userId, clock.instant())
                : expenses.findByIdAndGroupId(expenseId, groupId)
                        .orElseThrow(() -> ApiException.notFound("EXPENSE_NOT_FOUND", "That expense was deleted."));
        expense.apply(kind, description, amount, request.paidBy(), mode, spentOn, shares, clock.instant());
        expenses.save(expense);
        expenses.flush();
        return groupService.detail(groupId, userId);
    }

    @Transactional
    public GroupDetail delete(Long groupId, Long expenseId, Long userId) {
        groupService.requireMember(groupId, userId);
        expenses.findByIdAndGroupId(expenseId, groupId).ifPresent(expenses::delete);
        expenses.flush();
        return groupService.detail(groupId, userId);
    }

    private static Map<Long, Long> equalShares(Set<Long> memberIds, long amount, List<Long> chosen) {
        if (chosen == null || chosen.isEmpty()) {
            throw ApiException.badRequest("NO_ONE_PICKED", "Pick at least one person to split with.");
        }
        List<Long> ids = List.copyOf(new LinkedHashSet<>(chosen));
        ids.forEach(id -> requireIn(memberIds, id));
        return BalanceCalculator.splitEqually(amount, ids);
    }

    private static Map<Long, Long> exactShares(Set<Long> memberIds, long amount, Map<Long, Long> given) {
        if (given == null || given.isEmpty()) {
            throw ApiException.badRequest("NO_SHARES", "Enter how much each person owes.");
        }
        Map<Long, Long> shares = new LinkedHashMap<>();
        long sum = 0;
        for (Map.Entry<Long, Long> entry : given.entrySet()) {
            requireIn(memberIds, entry.getKey());
            long share = entry.getValue() == null ? 0 : entry.getValue();
            if (share < 0) {
                throw ApiException.badRequest("NEGATIVE_SHARE", "Shares can't be negative.");
            }
            if (share > 0) {
                shares.put(entry.getKey(), share);
                sum += share;
            }
        }
        if (sum != amount) {
            throw ApiException.badRequest("SHARES_MISMATCH", "The shares must add up to the total amount.");
        }
        return shares;
    }

    private static void requireIn(Set<Long> memberIds, Long id) {
        if (id == null || !memberIds.contains(id)) {
            throw ApiException.badRequest("UNKNOWN_MEMBER", "Everyone in an expense must be in the group.");
        }
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String raw, String code, String message) {
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw ApiException.badRequest(code, message);
        }
    }
}
