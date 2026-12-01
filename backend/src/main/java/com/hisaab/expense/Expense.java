package com.hisaab.expense;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Entity
@Table(name = "expenses")
public class Expense {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "group_id", nullable = false)
    private Long groupId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ExpenseKind kind;

    @Column(nullable = false, length = 80)
    private String description;

    @Column(name = "amount_paise", nullable = false)
    private long amountPaise;

    @Column(name = "paid_by_member_id", nullable = false)
    private Long paidByMemberId;

    @Enumerated(EnumType.STRING)
    @Column(name = "split_mode", nullable = false, length = 10)
    private SplitMode splitMode;

    @Column(name = "spent_on", nullable = false)
    private LocalDate spentOn;

    @Column(name = "created_by", nullable = false)
    private Long createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @OneToMany(mappedBy = "expense", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ExpenseSplit> splits = new ArrayList<>();

    protected Expense() {
        // for JPA
    }

    public Expense(Long groupId, Long createdBy, Instant createdAt) {
        this.groupId = groupId;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    /** Sets every editable field and replaces all shares. */
    public void apply(ExpenseKind kind, String description, long amountPaise, Long paidByMemberId,
                      SplitMode splitMode, LocalDate spentOn, Map<Long, Long> shares, Instant now) {
        this.kind = kind;
        this.description = description;
        this.amountPaise = amountPaise;
        this.paidByMemberId = paidByMemberId;
        this.splitMode = splitMode;
        this.spentOn = spentOn;
        this.updatedAt = now;
        splits.clear();
        shares.forEach((memberId, share) -> splits.add(new ExpenseSplit(this, memberId, share)));
    }

    public Map<Long, Long> sharesByMember() {
        Map<Long, Long> shares = new LinkedHashMap<>();
        splits.forEach(s -> shares.merge(s.getMemberId(), s.getSharePaise(), Long::sum));
        return shares;
    }

    public Long getId() {
        return id;
    }

    public Long getGroupId() {
        return groupId;
    }

    public ExpenseKind getKind() {
        return kind;
    }

    public String getDescription() {
        return description;
    }

    public long getAmountPaise() {
        return amountPaise;
    }

    public Long getPaidByMemberId() {
        return paidByMemberId;
    }

    public SplitMode getSplitMode() {
        return splitMode;
    }

    public LocalDate getSpentOn() {
        return spentOn;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
