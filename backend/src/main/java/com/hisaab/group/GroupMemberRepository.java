package com.hisaab.group;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GroupMemberRepository extends JpaRepository<GroupMember, Long> {

    List<GroupMember> findByGroupIdOrderByIdAsc(Long groupId);

    Optional<GroupMember> findByGroupIdAndUserId(Long groupId, Long userId);

    List<GroupMember> findByUserId(Long userId);

    List<GroupMember> findByInviteEmailAndUserIdIsNull(String inviteEmail);

    Optional<GroupMember> findByClaimToken(String claimToken);
}
