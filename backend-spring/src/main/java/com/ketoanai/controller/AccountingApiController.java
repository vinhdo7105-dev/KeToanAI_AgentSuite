package com.ketoanai.controller;

import com.ketoanai.ai.AvaOrchestratorService;
import com.ketoanai.ai.GeminiConfigService;
import com.ketoanai.ai.tools.BankReconcileTools;
import com.ketoanai.entity.*;
import com.ketoanai.exception.AccountingException;
import com.ketoanai.repository.*;
import com.ketoanai.service.AccountingService;
import com.ketoanai.service.SeedDataService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@RestController
@RequestMapping("/api")
public class AccountingApiController {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Value("${ketoan.samples-dir:../samples}")
    private String samplesDir;

    private final AccountingService accountingService;
    private final SeedDataService seedDataService;
    private final AvaOrchestratorService orchestrator;
    private final GeminiConfigService geminiConfig;
    private final BankReconcileTools bankReconcileTools;

    private final AccountRepository accountRepo;
    private final PartnerRepository partnerRepo;
    private final BookkeepingRuleRepository ruleRepo;
    private final JournalEntryRepository entryRepo;
    private final InvoiceRepository invoiceRepo;
    private final BankTransactionRepository bankRepo;
    private final AiProposalRepository proposalRepo;
    private final AuditLogRepository auditRepo;
    private final CompanyProfileRepository companyRepo;
    private final FiscalPeriodRepository periodRepo;

    public AccountingApiController(
            AccountingService accountingService,
            SeedDataService seedDataService,
            AvaOrchestratorService orchestrator,
            GeminiConfigService geminiConfig,
            BankReconcileTools bankReconcileTools,
            AccountRepository accountRepo,
            PartnerRepository partnerRepo,
            BookkeepingRuleRepository ruleRepo,
            JournalEntryRepository entryRepo,
            InvoiceRepository invoiceRepo,
            BankTransactionRepository bankRepo,
            AiProposalRepository proposalRepo,
            AuditLogRepository auditRepo,
            CompanyProfileRepository companyRepo,
            FiscalPeriodRepository periodRepo
    ) {
        this.accountingService = accountingService;
        this.seedDataService = seedDataService;
        this.orchestrator = orchestrator;
        this.geminiConfig = geminiConfig;
        this.bankReconcileTools = bankReconcileTools;
        this.accountRepo = accountRepo;
        this.partnerRepo = partnerRepo;
        this.ruleRepo = ruleRepo;
        this.entryRepo = entryRepo;
        this.invoiceRepo = invoiceRepo;
        this.bankRepo = bankRepo;
        this.proposalRepo = proposalRepo;
        this.auditRepo = auditRepo;
        this.companyRepo = companyRepo;
        this.periodRepo = periodRepo;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of(
                "ok", true,
                "service", "KeToanAI",
                "engine", "Java 21 · Spring Boot 3.5 · Spring AI 1.1.4 (Google GenAI)",
                "gemini", geminiConfig.getPublicConfig()
        );
    }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard(@RequestParam(defaultValue = "2026-12") String period) {
        Map<String, Object> data = accountingService.getDashboardSummary(period);
        data.put("agents", AvaOrchestratorService.AGENT_PROFILES);
        data.put("gemini", geminiConfig.getPublicConfig());
        data.put("engine", "Java Spring Boot + Spring AI");
        return data;
    }

    @GetMapping("/accounts")
    public Map<String, Object> accounts() {
        List<Map<String, Object>> list = accountRepo.findAllByOrderByCodeAsc().stream().map(a -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", a.getCode());
            m.put("name", a.getName());
            m.put("category", a.getCategory());
            m.put("normal_side", a.getNormalSide());
            m.put("parent_code", a.getParentCode());
            m.put("is_active", a.isActive() ? 1 : 0);
            return m;
        }).toList();
        return Map.of("accounts", list);
    }

    @GetMapping("/partners")
    public Map<String, Object> partners() {
        List<Map<String, Object>> list = partnerRepo.findAllByOrderByPartnerTypeAscNameAsc().stream().map(p -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId());
            m.put("code", p.getCode());
            m.put("name", p.getName());
            m.put("partner_type", p.getPartnerType());
            m.put("tax_code", p.getTaxCode());
            m.put("email", p.getEmail());
            m.put("phone", p.getPhone());
            m.put("address", p.getAddress());
            m.put("payment_terms_days", p.getPaymentTermsDays());
            return m;
        }).toList();
        return Map.of("partners", list);
    }

    @GetMapping("/rules")
    public Map<String, Object> rules() {
        List<Map<String, Object>> list = ruleRepo.findAllByOrderByHitCountDesc().stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.getId());
            m.put("rule_name", r.getRuleName());
            m.put("keyword", r.getKeyword());
            m.put("direction", r.getDirection());
            m.put("debit_account", r.getDebitAccount());
            m.put("credit_account", r.getCreditAccount());
            m.put("default_vat_rate", r.getDefaultVatRate());
            m.put("hit_count", r.getHitCount());
            m.put("is_active", r.isActive() ? 1 : 0);
            return m;
        }).toList();
        return Map.of("rules", list);
    }

    @GetMapping("/journals")
    public Map<String, Object> journals(
            @RequestParam(defaultValue = "") String account,
            @RequestParam(defaultValue = "") String q
    ) {
        String accFilter = account.trim();
        String kw = q.trim().toLowerCase();
        Map<Long, String> pNames = partnerRepo.findAll().stream()
                .collect(Collectors.toMap(Partner::getId, Partner::getName));
        Map<String, String> accNames = accountRepo.findAll().stream()
                .collect(Collectors.toMap(Account::getCode, Account::getName));

        List<Map<String, Object>> out = new ArrayList<>();
        for (JournalEntry je : entryRepo.findAllByOrderByEntryDateDescIdDesc()) {
            if (!accFilter.isEmpty() && je.getLines().stream().noneMatch(l -> accFilter.equals(l.getAccountCode()))) {
                continue;
            }
            if (!kw.isEmpty()) {
                String hay = (je.getDescription() + " " + je.getEntryNo() + " "
                        + (je.getReferenceNo() == null ? "" : je.getReferenceNo())).toLowerCase();
                if (!hay.contains(kw)) continue;
            }
            List<Map<String, Object>> lines = je.getLines().stream()
                    .sorted(Comparator.comparingDouble(JournalLine::getDebit).reversed().thenComparingLong(JournalLine::getId))
                    .map(l -> {
                        Map<String, Object> lm = new LinkedHashMap<>();
                        lm.put("id", l.getId());
                        lm.put("account_code", l.getAccountCode());
                        lm.put("account_name", accNames.getOrDefault(l.getAccountCode(), ""));
                        lm.put("debit", l.getDebit());
                        lm.put("credit", l.getCredit());
                        lm.put("memo", l.getMemo());
                        return lm;
                    }).toList();

            long totalAmt = Math.round(je.getLines().stream().mapToDouble(JournalLine::getDebit).sum());
            Map<String, Object> em = new LinkedHashMap<>();
            em.put("id", je.getId());
            em.put("entry_no", je.getEntryNo());
            em.put("entry_date", je.getEntryDate());
            em.put("period", je.getPeriod());
            em.put("entry_type", je.getEntryType());
            em.put("description", je.getDescription());
            em.put("reference_no", je.getReferenceNo());
            em.put("partner_id", je.getPartnerId());
            em.put("partner_name", je.getPartnerId() != null ? pNames.getOrDefault(je.getPartnerId(), "") : "");
            em.put("status", je.getStatus());
            em.put("source_agent", je.getSourceAgent());
            em.put("created_at", je.getCreatedAt());
            em.put("lines", lines);
            em.put("total_amount", totalAmt);
            out.add(em);
        }
        return Map.of("entries", out);
    }

    @GetMapping("/invoices")
    public Map<String, Object> invoices() {
        Map<Long, JournalEntry> jeById = entryRepo.findAll().stream()
                .collect(Collectors.toMap(JournalEntry::getId, e -> e));

        List<Map<String, Object>> list = invoiceRepo.findAllByOrderByInvoiceDateDescIdDesc().stream().map(inv -> {
            JournalEntry je = inv.getJournalEntryId() != null ? jeById.get(inv.getJournalEntryId()) : null;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", inv.getId());
            m.put("invoice_no", inv.getInvoiceNo());
            m.put("invoice_series", inv.getInvoiceSeries());
            m.put("invoice_date", inv.getInvoiceDate());
            m.put("due_date", inv.getDueDate());
            m.put("direction", inv.getDirection());
            m.put("partner_id", inv.getPartnerId());
            m.put("partner_name", inv.getPartnerName());
            m.put("partner_tax_code", inv.getPartnerTaxCode());
            m.put("subtotal", inv.getSubtotal());
            m.put("vat_rate", inv.getVatRate());
            m.put("vat_amount", inv.getVatAmount());
            m.put("total_amount", inv.getTotalAmount());
            m.put("payment_method", inv.getPaymentMethod());
            m.put("payment_status", inv.getPaymentStatus());
            m.put("paid_amount", inv.getPaidAmount());
            m.put("source", inv.getSource());
            m.put("items", accountingService.parseJsonList(inv.getItemsJson()));
            m.put("journal_entry_id", inv.getJournalEntryId());
            m.put("entry_no", je != null ? je.getEntryNo() : null);
            m.put("journal_status", je != null ? je.getStatus() : null);
            m.put("notes", inv.getNotes());
            return m;
        }).toList();
        return Map.of("invoices", list);
    }

    @GetMapping("/bank")
    public Map<String, Object> bank(@RequestParam(defaultValue = "2026-12") String period) {
        Map<Long, JournalEntry> jeById = entryRepo.findAll().stream()
                .collect(Collectors.toMap(JournalEntry::getId, e -> e));
        Map<Long, Invoice> invById = invoiceRepo.findAll().stream()
                .collect(Collectors.toMap(Invoice::getId, i -> i));

        List<BankTransaction> all = bankRepo.findAllByOrderByTxDateDescIdDesc();
        List<Map<String, Object>> txs = all.stream().map(b -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", b.getId());
            m.put("tx_ref", b.getTxRef());
            m.put("tx_date", b.getTxDate());
            m.put("bank_name", b.getBankName());
            m.put("account_no", b.getAccountNo());
            m.put("description", b.getDescription());
            m.put("amount", b.getAmount());
            m.put("balance_after", b.getBalanceAfter());
            m.put("match_status", b.getMatchStatus());
            m.put("matched_entry_id", b.getMatchedEntryId());
            m.put("matched_entry_no", b.getMatchedEntryId() != null && jeById.containsKey(b.getMatchedEntryId())
                    ? jeById.get(b.getMatchedEntryId()).getEntryNo() : null);
            m.put("matched_invoice_id", b.getMatchedInvoiceId());
            m.put("matched_invoice_no", b.getMatchedInvoiceId() != null && invById.containsKey(b.getMatchedInvoiceId())
                    ? invById.get(b.getMatchedInvoiceId()).getInvoiceNo() : null);
            m.put("suggestion", b.getSuggestedActionJson() != null ? accountingService.parseJsonMap(b.getSuggestedActionJson()) : null);
            m.put("confidence_score", b.getConfidenceScore());
            m.put("reconciled_at", b.getReconciledAt());
            m.put("reconciled_by", b.getReconciledBy());
            return m;
        }).toList();

        long gl1121 = accountingService.getAccountDebitClosing(period, "1121");
        long bankBal = all.isEmpty() ? gl1121 : Math.round(all.get(0).getBalanceAfter());
        return Map.of(
                "transactions", txs,
                "gl_1121_balance", gl1121,
                "bank_statement_balance", bankBal,
                "difference", gl1121 - bankBal
        );
    }

    @GetMapping("/reports/trial-balance")
    public Map<String, Object> trialBalance(@RequestParam(defaultValue = "2026-12") String period) {
        return accountingService.getTrialBalance(period);
    }

    @GetMapping("/reports/pnl")
    public Map<String, Object> pnl(@RequestParam(defaultValue = "2026-12") String period) {
        return accountingService.getIncomeStatement(period);
    }

    @GetMapping("/reports/vat")
    public Map<String, Object> vat(@RequestParam(defaultValue = "2026-12") String period) {
        return accountingService.getVatReport(period);
    }

    @GetMapping("/reports/aging")
    public Map<String, Object> aging() {
        return accountingService.getAgingReport(AccountingService.REFERENCE_DATE_STR);
    }

    @GetMapping("/anomalies")
    public Map<String, Object> anomalies(@RequestParam(defaultValue = "2026-12") String period) {
        return accountingService.runAnomalyScan(period);
    }

    @GetMapping("/close-checklist")
    public Map<String, Object> closeChecklist(@RequestParam(defaultValue = "2026-12") String period) {
        return accountingService.getMonthEndChecklist(period);
    }

    @GetMapping("/proposals")
    public Map<String, Object> proposals(@RequestParam(defaultValue = "") String status) {
        String st = status.trim().toUpperCase();
        List<AiProposal> rows = st.isEmpty()
                ? proposalRepo.findAllByOrderByIdDesc().stream()
                        .sorted(Comparator.comparingInt((AiProposal p) -> "PENDING".equals(p.getStatus()) ? 0 : 1)
                                .thenComparing(Comparator.comparingLong(AiProposal::getId).reversed()))
                        .toList()
                : proposalRepo.findByStatusOrderByIdDesc(st);
        return Map.of("proposals", rows.stream().map(accountingService::toProposalDto).toList());
    }

    @GetMapping("/audit-logs")
    public Map<String, Object> auditLogs() {
        List<Map<String, Object>> logs = auditRepo.findTop120ByOrderByIdDesc().stream().map(l -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", l.getId());
            m.put("timestamp", l.getTimestamp());
            m.put("actor", l.getActor());
            m.put("actor_type", l.getActorType());
            m.put("action", l.getAction());
            m.put("entity_type", l.getEntityType());
            m.put("entity_id", l.getEntityId());
            m.put("details", accountingService.parseJsonMap(l.getDetailsJson()));
            return m;
        }).toList();
        return Map.of("logs", logs);
    }

    @GetMapping("/settings")
    public Map<String, Object> settings() {
        CompanyProfile cp = companyRepo.findById(1L).orElseThrow();
        return Map.of(
                "gemini", geminiConfig.getPublicConfig(),
                "company", accountingService.toCompanyMap(cp),
                "agents", AvaOrchestratorService.AGENT_PROFILES,
                "engine", "Java 21 · Spring Boot 3.5 · Spring AI 1.1.4"
        );
    }

    @GetMapping("/samples")
    public Map<String, Object> samples() throws IOException {
        Path dir = Paths.get(samplesDir).toAbsolutePath().normalize();
        List<Map<String, Object>> list = new ArrayList<>();
        if (Files.isDirectory(dir)) {
            try (Stream<Path> s = Files.list(dir)) {
                for (Path p : s.filter(Files::isRegularFile).sorted().toList()) {
                    String name = p.getFileName().toString();
                    int dot = name.lastIndexOf('.');
                    String ext = dot >= 0 ? name.substring(dot).toLowerCase() : "";
                    list.add(Map.of("name", name, "size", Files.size(p), "ext", ext));
                }
            }
        }
        return Map.of("samples", list);
    }

    /* ================= POST ENDPOINTS ================= */

    @PostMapping("/chat")
    @SuppressWarnings("unchecked")
    public Map<String, Object> chat(@RequestBody Map<String, Object> body) {
        String msg = body.get("message") != null ? String.valueOf(body.get("message")).trim() : "";
        Map<String, Object> attachment = (Map<String, Object>) body.get("attachment");
        if (msg.isEmpty() && attachment == null) {
            throw new AccountingException("Vui lòng nhập câu hỏi hoặc đính kèm hóa đơn.");
        }
        String agentMode = body.get("agent_mode") != null ? String.valueOf(body.get("agent_mode")) : "auto";
        List<Map<String, Object>> history = (List<Map<String, Object>>) body.getOrDefault("history", List.of());
        return orchestrator.chat(msg.isEmpty() ? "Hãy đọc và hạch toán tệp hóa đơn đính kèm này." : msg, agentMode, history, attachment);
    }

    @PostMapping("/invoices/ingest")
    public Map<String, Object> ingestInvoice(@RequestBody Map<String, Object> body) throws IOException {
        byte[] rawBytes;
        String fname;
        String mime;
        if (body.get("sample_name") != null && !String.valueOf(body.get("sample_name")).isBlank()) {
            Path dir = Paths.get(samplesDir).toAbsolutePath().normalize();
            String safeName = Paths.get(String.valueOf(body.get("sample_name"))).getFileName().toString();
            Path sampleFile = dir.resolve(safeName).normalize();
            if (!sampleFile.startsWith(dir) || !Files.isRegularFile(sampleFile)) {
                throw new AccountingException("Không tìm thấy tệp mẫu yêu cầu.");
            }
            rawBytes = Files.readAllBytes(sampleFile);
            fname = safeName;
            mime = fname.endsWith(".xml") ? "application/xml" : "application/octet-stream";
        } else {
            fname = body.get("filename") != null ? String.valueOf(body.get("filename")) : "invoice.xml";
            mime = body.get("mime_type") != null ? String.valueOf(body.get("mime_type")) : "application/octet-stream";
            String b64 = body.get("base64") != null ? String.valueOf(body.get("base64")) : "";
            if (b64.isBlank()) throw new AccountingException("Thiếu dữ liệu tệp hóa đơn.");
            rawBytes = Base64.getDecoder().decode(b64);
        }
        return orchestrator.ingestInvoiceFile(fname, mime, rawBytes);
    }

    @PostMapping("/journals")
    @SuppressWarnings("unchecked")
    public Map<String, Object> createJournal(@RequestBody Map<String, Object> body) {
        Map<String, Object> res = accountingService.postJournalEntry(
                body.get("entry_date") != null ? String.valueOf(body.get("entry_date")) : AccountingService.REFERENCE_DATE_STR,
                body.get("description") != null ? String.valueOf(body.get("description")) : "",
                (List<Map<String, Object>>) body.get("lines"),
                body.get("entry_type") != null ? String.valueOf(body.get("entry_type")) : "GENERAL",
                body.get("reference_no") != null ? String.valueOf(body.get("reference_no")) : null,
                null,
                body.get("partner_name") != null ? String.valueOf(body.get("partner_name")) : null,
                "USER",
                false
        );
        return Map.of("ok", true, "entry", res);
    }

    @PostMapping("/bank/auto-reconcile")
    public Map<String, Object> autoReconcile() {
        return accountingService.runBankReconciliationMatch();
    }

    @PostMapping("/bank/match-one")
    public Map<String, Object> matchOne(@RequestBody Map<String, Object> body) {
        String txRef = body.get("tx_ref") != null ? String.valueOf(body.get("tx_ref")) : "";
        if (txRef.isBlank()) throw new AccountingException("Thiếu mã giao dịch sao kê tx_ref.");
        Map<String, Object> propRes = bankReconcileTools.propose_bank_match_or_entry(txRef);
        Long pid = AccountingService.toLong(propRes.get("proposal_id"));
        if (Boolean.TRUE.equals(body.get("approve_immediately"))) {
            Map<String, Object> approved = accountingService.approveProposal(pid, "Kế toán (1-Click Match)");
            return Map.of("ok", true, "approved", approved);
        }
        return Map.of("ok", true, "proposal_id", pid, "data", propRes);
    }

    @PostMapping("/bank/import-csv")
    public Map<String, Object> importBankCsv(@RequestBody Map<String, Object> body) throws IOException {
        String csvText;
        if (body.get("sample_name") != null && !String.valueOf(body.get("sample_name")).isBlank()) {
            Path dir = Paths.get(samplesDir).toAbsolutePath().normalize();
            String safeName = Paths.get(String.valueOf(body.get("sample_name"))).getFileName().toString();
            csvText = Files.readString(dir.resolve(safeName).normalize(), StandardCharsets.UTF_8);
        } else {
            csvText = body.get("csv_text") != null ? String.valueOf(body.get("csv_text")) : "";
        }
        if (csvText.isBlank()) throw new AccountingException("Nội dung CSV sao kê trống.");
        return accountingService.importBankCsv(csvText);
    }

    @PostMapping("/anomalies/propose-fix")
    @SuppressWarnings("unchecked")
    public Map<String, Object> proposeAnomalyFix(@RequestBody Map<String, Object> body) {
        Map<String, Object> fix = (Map<String, Object>) body.getOrDefault("fix_action", Map.of());
        String ftype = String.valueOf(fix.getOrDefault("type", ""));
        switch (ftype) {
            case "VOID_DUPLICATE_ENTRY" -> {
                if (fix.get("entry_id") == null) throw new AccountingException("Thiếu entry_id trùng lặp.");
                AiProposal p = accountingService.createProposal(
                        "ANOMALY_FIX",
                        "Audit & Close Agent (Sage Copilot)",
                        "Hủy (Void) bút toán trùng lặp HĐ " + fix.get("invoice_no"),
                        "Chuyển bút toán lặp #" + fix.get("entry_id") + " sang trạng thái VOID để loại bỏ chi phí & công nợ trùng, vẫn giữ nguyên lịch sử Audit Trail.",
                        "Sage Copilot phát hiện trùng số hóa đơn đầu vào cùng nhà cung cấp và số tiền.",
                        Map.of("fix_type", "VOID_DUPLICATE_ENTRY", "entry_id", fix.get("entry_id"), "invoice_no", fix.get("invoice_no")),
                        0.99
                );
                return Map.of("ok", true, "proposal_id", p.getId());
            }
            case "RECLASSIFY_NON_DEDUCTIBLE_VAT" -> {
                long vatAmt = AccountingService.toLong(fix.get("vat_amount"));
                AiProposal p = accountingService.createProposal(
                        "ANOMALY_FIX",
                        "Audit & Close Agent (Sage Copilot)",
                        String.format("Điều chỉnh giảm VAT không đủ ĐK khấu trừ — HĐ %s (%,dđ)", fix.get("invoice_no"), vatAmt),
                        String.format("Kết chuyển %,dđ thuế GTGT đầu vào của hóa đơn chi tiền mặt ≥ 20tr từ TK 1331 sang chi phí khác (TK 811).", vatAmt),
                        "Theo quy định thuế GTGT VN, hóa đơn >= 20 triệu thanh toán bằng tiền mặt không đủ điều kiện khấu trừ VAT đầu vào.",
                        Map.of(
                                "fix_type", "POST_ADJUSTMENT",
                                "entry_date", AccountingService.REFERENCE_DATE_STR,
                                "reference_no", fix.get("invoice_no"),
                                "description", "Điều chỉnh giảm VAT đầu vào không đủ ĐK khấu trừ (chi TM >= 20tr) HĐ " + fix.get("invoice_no"),
                                "lines", List.of(
                                        Map.of("account_code", "811", "debit", vatAmt, "credit", 0, "memo", "Thuế GTGT đầu vào không được khấu trừ"),
                                        Map.of("account_code", "1331", "debit", 0, "credit", vatAmt, "memo", "Giảm thuế GTGT khấu trừ HĐ " + fix.get("invoice_no"))
                                )
                        ),
                        0.95
                );
                return Map.of("ok", true, "proposal_id", p.getId());
            }
            case "PROPOSE_DEPRECIATION" -> {
                List<AiProposal> props = accountingService.buildClosingProposals("2026-12");
                return Map.of("ok", true, "created_count", props.size());
            }
            case "RUN_BANK_RECONCILE" -> {
                return Map.of("ok", true, "reconcile", accountingService.runBankReconciliationMatch());
            }
            case "DRAFT_REMINDER" -> {
                return Map.of("ok", true, "reminder",
                        accountingService.draftCollectionReminder(String.valueOf(fix.getOrDefault("invoice_no", "")), null));
            }
            default -> throw new AccountingException("Không có hành động xử lý tự động cho cảnh báo này.");
        }
    }

    @PostMapping("/close/propose-entries")
    public Map<String, Object> proposeClosingEntries(@RequestBody(required = false) Map<String, Object> body) {
        String p = (body != null && body.get("period") != null) ? String.valueOf(body.get("period")) : "2026-12";
        List<AiProposal> props = accountingService.buildClosingProposals(p);
        return Map.of(
                "ok", true,
                "created_count", props.size(),
                "proposals", props.stream().map(pr -> Map.of("id", pr.getId(), "title", pr.getTitle())).toList()
        );
    }

    @PostMapping("/close/lock-period")
    public Map<String, Object> lockPeriod(@RequestBody(required = false) Map<String, Object> body) {
        String p = (body != null && body.get("period") != null) ? String.valueOf(body.get("period")) : "2026-12";
        String now = LocalDateTime.now().format(TS_FMT);
        FiscalPeriod fp = periodRepo.findById(p).orElseThrow();
        fp.setStatus("CLOSED");
        fp.setClosedAt(now);
        fp.setClosedBy("Kế toán trưởng");
        periodRepo.save(fp);
        accountingService.logAudit("Kế toán trưởng", "USER", "LOCK_FISCAL_PERIOD", "FISCAL_PERIOD", p, Map.of("closed_at", now));
        return Map.of("ok", true, "period", p, "status", "CLOSED");
    }

    @PostMapping("/close/reopen-period")
    public Map<String, Object> reopenPeriod(@RequestBody(required = false) Map<String, Object> body) {
        String p = (body != null && body.get("period") != null) ? String.valueOf(body.get("period")) : "2026-12";
        FiscalPeriod fp = periodRepo.findById(p).orElseThrow();
        fp.setStatus("OPEN");
        fp.setClosedAt(null);
        periodRepo.save(fp);
        accountingService.logAudit("Kế toán trưởng", "USER", "REOPEN_FISCAL_PERIOD", "FISCAL_PERIOD", p, Map.of());
        return Map.of("ok", true, "period", p, "status", "OPEN");
    }

    @PostMapping("/reports/draft-reminder")
    public Map<String, Object> draftReminder(@RequestBody(required = false) Map<String, Object> body) {
        String kw = (body != null && body.get("partner_keyword") != null) ? String.valueOf(body.get("partner_keyword")) : "";
        String tone = (body != null && body.get("tone") != null) ? String.valueOf(body.get("tone")) : "";
        return accountingService.draftCollectionReminder(kw, tone);
    }

    @PostMapping("/proposals/{id}/approve")
    public Map<String, Object> approveProposal(@PathVariable Long id) {
        return accountingService.approveProposal(id, "Kế toán trưởng");
    }

    @PostMapping("/proposals/{id}/reject")
    public Map<String, Object> rejectProposal(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        String reason = (body != null && body.get("reason") != null) ? String.valueOf(body.get("reason")) : "";
        return accountingService.rejectProposal(id, reason, "Kế toán trưởng");
    }

    @PostMapping("/settings/gemini")
    public Map<String, Object> saveGemini(@RequestBody Map<String, Object> body) {
        String apiKey = body.containsKey("api_key") ? (body.get("api_key") == null ? "" : String.valueOf(body.get("api_key"))) : null;
        String model = body.get("model") != null ? String.valueOf(body.get("model")) : null;
        Double temp = body.get("temperature") instanceof Number n ? n.doubleValue() : null;
        Map<String, Object> pub = geminiConfig.saveConfig(apiKey, model, temp);
        accountingService.logAudit("USER", "USER", "UPDATE_GEMINI_CONFIG", "SETTINGS", String.valueOf(pub.get("model")),
                Map.of("configured", pub.get("configured")));
        return Map.of("ok", true, "gemini", pub);
    }

    @PostMapping("/settings/test-gemini")
    public Map<String, Object> testGemini(@RequestBody(required = false) Map<String, Object> body) {
        String key = body != null && body.get("api_key") != null ? String.valueOf(body.get("api_key")) : null;
        String model = body != null && body.get("model") != null ? String.valueOf(body.get("model")) : null;
        return geminiConfig.testConnection(key, model);
    }

    @PostMapping("/admin/reset-demo")
    public Map<String, Object> resetDemo() {
        seedDataService.seedDatabase(false);
        return Map.of("ok", true, "message", "Đã khôi phục toàn bộ dữ liệu mẫu công ty Minh Tâm!");
    }

    @PostMapping("/admin/clear-db")
    public Map<String, Object> clearDb() {
        seedDataService.seedDatabase(true);
        return Map.of("ok", true, "message", "Đã xóa trắng chứng từ (giữ lại Hệ thống TK TT200 & quy tắc mẫu).");
    }
}
