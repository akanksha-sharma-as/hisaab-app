package com.hisaab.expense;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One member's share of one expense. */
@Entity
@Table(name = "expense_splits")
public class ExpenseSplit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "expense_id", nullable = false)
    private Expense expense;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "share_paise", nullable = false)
    private long sharePaise;

    protected ExpenseSplit() {
        // for JPA
    }

    ExpenseSplit(Expense expense, Long memberId, long sharePaise) {
        this.expense = expense;
        this.memberId = memberId;
        this.sharePaise = sharePaise;
    }

    public Long getMemberId() {
        return memberId;
    }

    public long getSharePaise() {
        return sharePaise;
    }
}
