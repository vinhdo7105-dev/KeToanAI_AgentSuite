package com.ketoanai.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "company_profile")
public class CompanyProfile {
    @Id
    private Long id = 1L;

    @Column(nullable = false)
    private String name;

    @Column(name = "tax_code", nullable = false)
    private String taxCode;

    @Column(nullable = false)
    private String address;

    @Column(name = "accounting_standard", nullable = false)
    private String accountingStandard = "TT200";

    @Column(nullable = false)
    private String currency = "VND";

    @Column(name = "current_period", nullable = false)
    private String currentPeriod = "2026-12";

    @Column(name = "expense_limit_entertainment", nullable = false)
    private double expenseLimitEntertainment = 10_000_000.0;

    @Column(name = "cash_vat_threshold", nullable = false)
    private double cashVatThreshold = 20_000_000.0;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getTaxCode() { return taxCode; }
    public void setTaxCode(String taxCode) { this.taxCode = taxCode; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getAccountingStandard() { return accountingStandard; }
    public void setAccountingStandard(String accountingStandard) { this.accountingStandard = accountingStandard; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public String getCurrentPeriod() { return currentPeriod; }
    public void setCurrentPeriod(String currentPeriod) { this.currentPeriod = currentPeriod; }
    public double getExpenseLimitEntertainment() { return expenseLimitEntertainment; }
    public void setExpenseLimitEntertainment(double expenseLimitEntertainment) { this.expenseLimitEntertainment = expenseLimitEntertainment; }
    public double getCashVatThreshold() { return cashVatThreshold; }
    public void setCashVatThreshold(double cashVatThreshold) { this.cashVatThreshold = cashVatThreshold; }
}
