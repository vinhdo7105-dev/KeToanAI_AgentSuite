package com.ketoanai.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "fiscal_periods")
public class FiscalPeriod {
    @Id
    private String period;

    @Column(name = "period_status", nullable = false)
    private String status = "OPEN";

    @Column(name = "closed_at")
    private String closedAt;

    @Column(name = "closed_by")
    private String closedBy;

    @Column(name = "depreciation_posted", nullable = false)
    private boolean depreciationPosted = false;

    @Column(name = "closing_entries_posted", nullable = false)
    private boolean closingEntriesPosted = false;

    public String getPeriod() { return period; }
    public void setPeriod(String period) { this.period = period; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getClosedAt() { return closedAt; }
    public void setClosedAt(String closedAt) { this.closedAt = closedAt; }
    public String getClosedBy() { return closedBy; }
    public void setClosedBy(String closedBy) { this.closedBy = closedBy; }
    public boolean isDepreciationPosted() { return depreciationPosted; }
    public void setDepreciationPosted(boolean depreciationPosted) { this.depreciationPosted = depreciationPosted; }
    public boolean isClosingEntriesPosted() { return closingEntriesPosted; }
    public void setClosingEntriesPosted(boolean closingEntriesPosted) { this.closingEntriesPosted = closingEntriesPosted; }
}
