package com.hisaab.group;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ExpenseGroupRepository extends JpaRepository<ExpenseGroup, Long> {

    Optional<ExpenseGroup> findByInviteCode(String inviteCode);

    boolean existsByInviteCode(String inviteCode);
}
