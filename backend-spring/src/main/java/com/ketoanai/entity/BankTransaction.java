package com.ketoanai.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "bank_transactions")
public class BankTransaction {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tx_ref", unique = true, nullable = false)
    private String txRef;

    @Column(name = "tx_date", nullable = false)
    private String txDate;

    @Column(name = "bank_name", nullable = false)
    private String bankName = "Vietcombank";

    @Column(name = "account_no", nullable = false)
    private String accountNo = "0011004567890";

    @Column(nullable = false, length = 500)
    private String description;

    @Column(name = "tx_amount", nullable = false)
    private double amount;

    @Column(name = "balance_after", nullable = false)
    private double balanceAfter = 0.0;

    @Column(name = "match_status", nullable = false)
    private String matchStatus = "UNMATCHED";

    @Column(name = "matched_entry_id")
    private Long matchedEntryId;

    @Column(name = "matched_invoice_id")
    private Long matchedInvoiceId;

    @Column(name = "suggested_action_json", columnDefinition = "TEXT")
    private String suggestedActionJson;

    @Column(name = "confidence_score", nullable = false)
    private double confidenceScore = 0.0;

    @Column(name = "reconciled_at")
    private String reconciledAt;

    @Column(name = "reconciled_by")
    private String reconciledBy;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getTxRef() { return txRef; }
    public void setTxRef(String txRef) { this.txRef = txRef; }
    public String getTxDate() { return txDate; }
    public void setTxDate(String txDate) { this.txDate = txDate; }
    public String getBankName() { return bankName; }
    public void setBankName(String bankName) { this.bankName = bankName; }
    public String getAccountNo() { return accountNo; }
    public void setAccountNo(String accountNo) { this.accountNo = accountNo; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public double getAmount() { return amount; }
    public void setAmount(double amount) { this.amount = amount; }
    public double getBalanceAfter() { return balanceAfter; }
    public void setBalanceAfter(double balanceAfter) { this.balanceAfter = balanceAfter; }
    public String getMatchStatus() { return matchStatus; }
    public void setMatchStatus(String matchStatus) { this.matchStatus = matchStatus; }
    public Long getMatchedEntryId() { return matchedEntryId; }
    public void setMatchedEntryId(Long matchedEntryId) { this.matchedEntryId = matchedEntryId; }
    public Long getMatchedInvoiceId() { return matchedInvoiceId; }
    public void setMatchedInvoiceId(Long matchedInvoiceId) { this.matchedInvoiceId = matchedInvoiceId; }
    public String getSuggestedActionJson() { return suggestedActionJson; }
    public void setSuggestedActionJson(String suggestedActionJson) { this.suggestedActionJson = suggestedActionJson; }
    public double getConfidenceScore() { return confidenceScore; }
    public void setConfidenceScore(double confidenceScore) { this.confidenceScore = confidenceScore; }
    public String getReconciledAt() { return reconciledAt; }
    public void setReconciledAt(String reconciledAt) { this.reconciledAt = reconciledAt; }
    public String getReconciledBy() { return reconciledBy; }
    public void setReconciledBy(String reconciledBy) { this.reconciledBy = reconciledBy; }
}
