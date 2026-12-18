package com.ketoanai.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "journal_lines")
public class JournalLine {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "entry_id", nullable = false)
    private JournalEntry entry;

    @Column(name = "account_code", nullable = false)
    private String accountCode;

    @Column(name = "debit_amount", nullable = false)
    private double debit = 0.0;

    @Column(name = "credit_amount", nullable = false)
    private double credit = 0.0;

    @Column(length = 500)
    private String memo;

    @Column(name = "partner_id")
    private Long partnerId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public JournalEntry getEntry() { return entry; }
    public void setEntry(JournalEntry entry) { this.entry = entry; }
    public String getAccountCode() { return accountCode; }
    public void setAccountCode(String accountCode) { this.accountCode = accountCode; }
    public double getDebit() { return debit; }
    public void setDebit(double debit) { this.debit = debit; }
    public double getCredit() { return credit; }
    public void setCredit(double credit) { this.credit = credit; }
    public String getMemo() { return memo; }
    public void setMemo(String memo) { this.memo = memo; }
    public Long getPartnerId() { return partnerId; }
    public void setPartnerId(Long partnerId) { this.partnerId = partnerId; }
}
