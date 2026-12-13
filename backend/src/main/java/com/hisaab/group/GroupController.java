package com.hisaab.group;

import com.hisaab.group.GroupDtos.AddMemberRequest;
import com.hisaab.group.GroupDtos.ClaimPreview;
import com.hisaab.group.GroupDtos.CreateGroupRequest;
import com.hisaab.group.GroupDtos.GroupDetail;
import com.hisaab.group.GroupDtos.GroupSummary;
import com.hisaab.group.GroupDtos.InvitePreview;
import com.hisaab.group.GroupDtos.JoinRequest;
import com.hisaab.group.GroupDtos.MemberContactRequest;
import com.hisaab.group.GroupDtos.UpdateGroupRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class GroupController {

    private final GroupService groupService;

    public GroupController(GroupService groupService) {
        this.groupService = groupService;
    }

    @GetMapping("/api/groups")
    public List<GroupSummary> list(@AuthenticationPrincipal Long userId) {
        return groupService.list(userId);
    }

    @PostMapping("/api/groups")
    @ResponseStatus(HttpStatus.CREATED)
    public GroupDetail create(@AuthenticationPrincipal Long userId, @Valid @RequestBody CreateGroupRequest request) {
        return groupService.create(userId, request);
    }

    @GetMapping("/api/groups/{groupId}")
    public GroupDetail detail(@AuthenticationPrincipal Long userId, @PathVariable Long groupId) {
        return groupService.detail(groupId, userId);
    }

    @PatchMapping("/api/groups/{groupId}")
    public GroupDetail update(@AuthenticationPrincipal Long userId, @PathVariable Long groupId,
                              @Valid @RequestBody UpdateGroupRequest request) {
        return groupService.update(groupId, userId, request);
    }

    @DeleteMapping("/api/groups/{groupId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Long userId, @PathVariable Long groupId) {
        groupService.delete(groupId, userId);
    }

    @PostMapping("/api/groups/{groupId}/members")
    public GroupDetail addMember(@AuthenticationPrincipal Long userId, @PathVariable Long groupId,
                                 @Valid @RequestBody AddMemberRequest request) {
        return groupService.addMember(groupId, userId, request);
    }

    @PatchMapping("/api/groups/{groupId}/members/{memberId}")
    public GroupDetail setMemberContact(@AuthenticationPrincipal Long userId, @PathVariable Long groupId,
                                        @PathVariable Long memberId, @Valid @RequestBody MemberContactRequest request) {
        return groupService.setMemberContact(groupId, userId, memberId, request.email(), request.phone());
    }

    @DeleteMapping("/api/groups/{groupId}/members/{memberId}")
    public GroupDetail removeMember(@AuthenticationPrincipal Long userId, @PathVariable Long groupId,
                                    @PathVariable Long memberId) {
        return groupService.removeMember(groupId, userId, memberId);
    }

    @PostMapping("/api/groups/{groupId}/invite/reset")
    public GroupDetail resetInvite(@AuthenticationPrincipal Long userId, @PathVariable Long groupId) {
        return groupService.resetInvite(groupId, userId);
    }

    @GetMapping("/api/claims/{code}")
    public ClaimPreview claimPreview(@AuthenticationPrincipal Long userId, @PathVariable String code) {
        return groupService.claimPreview(code, userId);
    }

    @PostMapping("/api/claims/{code}")
    public GroupDetail claim(@AuthenticationPrincipal Long userId, @PathVariable String code) {
        return groupService.claim(code, userId);
    }

    @GetMapping("/api/invites/{code}")
    public InvitePreview invite(@AuthenticationPrincipal Long userId, @PathVariable String code) {
        return groupService.invitePreview(code, userId);
    }

    @PostMapping("/api/invites/{code}/join")
    public GroupDetail join(@AuthenticationPrincipal Long userId, @PathVariable String code,
                            @RequestBody(required = false) JoinRequest request) {
        return groupService.join(code, userId, request == null ? null : request.memberId());
    }
}
