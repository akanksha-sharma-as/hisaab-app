package com.hisaab.expense;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    List<Expense> findByGroupIdOrderBySpentOnDescIdDesc(Long groupId);

    Optional<Expense> findByIdAndGroupId(Long id, Long groupId);

    boolean existsByPaidByMemberId(Long memberId);
}
