package com.hisaab.group;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** A name in a group. userId is set once that friend joins with their own account. */
@Entity
@Table(name = "group_members")
public class GroupMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Column(name = "display_name", nullable = false, length = 40)
    private String displayName;

    @Column(name = "user_id")
    private Long userId;

    /** Set when added by email: links to whoever signs up with this email. */
    @Column(name = "invite_email", length = 254)
    private String inviteEmail;

    /** Only for sending a WhatsApp invite. */
    @Column(length = 15)
    private String phone;

    /** Secret part of this friend's private invite link. Cleared once someone joins as this friend. */
    @Column(name = "claim_token", length = 40)
    private String claimToken;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected GroupMember() {
        // for JPA
    }

    public GroupMember(Long groupId, String displayName, Long userId, Instant createdAt) {
        this.groupId = groupId;
        this.displayName = displayName;
        this.userId = userId;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public Long getGroupId() {
        return groupId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getInviteEmail() {
        return inviteEmail;
    }

    public void setInviteEmail(String inviteEmail) {
        this.inviteEmail = inviteEmail;
    }

    public String getClaimToken() {
        return claimToken;
    }

    public void setClaimToken(String claimToken) {
        this.claimToken = claimToken;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }
}
