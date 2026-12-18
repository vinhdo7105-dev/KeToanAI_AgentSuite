package com.ketoanai.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "bookkeeping_rules")
public class BookkeepingRule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "rule_name", nullable = false)
    private String ruleName;

    @Column(nullable = false, length = 500)
    private String keyword;

    @Column(nullable = false)
    private String direction = "EXPENSE";

    @Column(name = "debit_account", nullable = false)
    private String debitAccount;

    @Column(name = "credit_account", nullable = false)
    private String creditAccount;

    @Column(name = "default_vat_rate", nullable = false)
    private double defaultVatRate = 8.0;

    @Column(name = "hit_count", nullable = false)
    private int hitCount = 0;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    public BookkeepingRule() {}

    public BookkeepingRule(String ruleName, String keyword, String direction, String debitAccount, String creditAccount, double defaultVatRate, int hitCount) {
        this.ruleName = ruleName;
        this.keyword = keyword;
        this.direction = direction;
        this.debitAccount = debitAccount;
        this.creditAccount = creditAccount;
        this.defaultVatRate = defaultVatRate;
        this.hitCount = hitCount;
        this.active = true;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRuleName() { return ruleName; }
    public void setRuleName(String ruleName) { this.ruleName = ruleName; }
    public String getKeyword() { return keyword; }
    public void setKeyword(String keyword) { this.keyword = keyword; }
    public String getDirection() { return direction; }
    public void setDirection(String direction) { this.direction = direction; }
    public String getDebitAccount() { return debitAccount; }
    public void setDebitAccount(String debitAccount) { this.debitAccount = debitAccount; }
    public String getCreditAccount() { return creditAccount; }
    public void setCreditAccount(String creditAccount) { this.creditAccount = creditAccount; }
    public double getDefaultVatRate() { return defaultVatRate; }
    public void setDefaultVatRate(double defaultVatRate) { this.defaultVatRate = defaultVatRate; }
    public int getHitCount() { return hitCount; }
    public void setHitCount(int hitCount) { this.hitCount = hitCount; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
