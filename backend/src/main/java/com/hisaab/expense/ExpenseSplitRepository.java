package com.hisaab.expense;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ExpenseSplitRepository extends JpaRepository<ExpenseSplit, Long> {

    boolean existsByMemberId(Long memberId);
}
