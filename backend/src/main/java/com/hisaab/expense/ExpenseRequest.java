package com.hisaab.expense;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * kind EXPENSE: description, amountPaise, paidBy, splitMode EQUAL (memberIds) or EXACT (shares).
 * kind PAYMENT: paidBy paid toMemberId the amountPaise.
 */
public record ExpenseRequest(
        @NotBlank String kind,
        @Size(max = 80) String description,
        @NotNull @Positive Long amountPaise,
        @NotNull Long paidBy,
        String splitMode,
        List<Long> memberIds,
        Map<Long, Long> shares,
        Long toMemberId,
        LocalDate spentOn) {
}
