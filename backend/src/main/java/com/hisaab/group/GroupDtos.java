package com.hisaab.group;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class GroupDtos {

    private GroupDtos() {
    }

    /** Friends are added afterwards, each with their email, so every spot belongs to a real person. */
    public record CreateGroupRequest(@NotBlank @Size(max = 60) String name, String currency) {
    }

    public record UpdateGroupRequest(@NotBlank @Size(max = 60) String name, String currency) {
    }

    /** email is required: it is how the right person gets this spot. phone is optional, for WhatsApp only. */
    public record AddMemberRequest(@NotBlank @Size(max = 40) String name,
                                   @NotBlank @Size(max = 254) String email,
                                   @Size(max = 20) String phone) {
    }

    /** Gives an older name-only spot an email (and optionally a phone). */
    public record MemberContactRequest(@NotBlank @Size(max = 254) String email, @Size(max = 20) String phone) {
    }

    /** memberId: a spot reserved for your own (Google-checked) email, or null to be added as yourself. */
    public record JoinRequest(Long memberId) {
    }

    /** invitedEmail: waiting for this email to sign up. phone: for the WhatsApp invite button. */
    public record MemberView(Long id, String name, boolean joined, boolean me, String invitedEmail, String phone) {
    }

    /** splits maps member id to that member's share. A payment has one split: the person paid. */
    public record ExpenseView(Long id, String kind, String description, long amountPaise, Long paidBy,
                              String splitMode, LocalDate spentOn, Map<Long, Long> splits) {
    }

    public record TransferView(Long from, Long to, long amountPaise) {
    }

    public record GroupDetail(Long id, String name, String currency, String inviteCode, Long myMemberId,
                              boolean canDelete, List<MemberView> members, List<ExpenseView> expenses,
                              Map<Long, Long> balances, List<TransferView> settlements, long totalSpentPaise) {
    }

    public record GroupSummary(Long id, String name, String currency, int memberCount, long myBalancePaise) {
    }

    public record InvitePreview(Long groupId, String name, boolean alreadyMember, List<MemberView> openSpots) {
    }
}
