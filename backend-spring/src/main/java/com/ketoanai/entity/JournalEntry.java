package com.ketoanai.entity;

import jakarta.persistence.*;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "journal_entries")
public class JournalEntry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "entry_no", unique = true, nullable = false)
    private String entryNo;

    @Column(name = "entry_date", nullable = false)
    private String entryDate;

    @Column(nullable = false)
    private String period;

    @Column(name = "entry_type", nullable = false)
    private String entryType = "GENERAL";

    @Column(nullable = false, length = 1000)
    private String description;

    @Column(name = "reference_no")
    private String referenceNo;

    @Column(name = "partner_id")
    private Long partnerId;

    @Column(name = "entry_status", nullable = false)
    private String status = "POSTED";

    @Column(name = "is_opening", nullable = false)
    private boolean opening = false;

    @Column(name = "is_closing", nullable = false)
    private boolean closing = false;

    @Column(name = "source_agent", nullable = false)
    private String sourceAgent = "USER";

    @Column(name = "created_at", nullable = false)
    private String createdAt;

    @OneToMany(mappedBy = "entry", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<JournalLine> lines = new ArrayList<>();

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getEntryNo() { return entryNo; }
    public void setEntryNo(String entryNo) { this.entryNo = entryNo; }
    public String getEntryDate() { return entryDate; }
    public void setEntryDate(String entryDate) { this.entryDate = entryDate; }
    public String getPeriod() { return period; }
    public void setPeriod(String period) { this.period = period; }
    public String getEntryType() { return entryType; }
    public void setEntryType(String entryType) { this.entryType = entryType; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getReferenceNo() { return referenceNo; }
    public void setReferenceNo(String referenceNo) { this.referenceNo = referenceNo; }
    public Long getPartnerId() { return partnerId; }
    public void setPartnerId(Long partnerId) { this.partnerId = partnerId; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public boolean isOpening() { return opening; }
    public void setOpening(boolean opening) { this.opening = opening; }
    public boolean isClosing() { return closing; }
    public void setClosing(boolean closing) { this.closing = closing; }
    public String getSourceAgent() { return sourceAgent; }
    public void setSourceAgent(String sourceAgent) { this.sourceAgent = sourceAgent; }
    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
    public List<JournalLine> getLines() { return lines; }
    public void setLines(List<JournalLine> lines) { this.lines = lines; }
}
