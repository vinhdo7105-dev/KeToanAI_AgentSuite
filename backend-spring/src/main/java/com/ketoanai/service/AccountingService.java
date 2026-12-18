package com.ketoanai.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ketoanai.entity.*;
import com.ketoanai.exception.AccountingException;
import com.ketoanai.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.StringReader;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class AccountingService {

    public static final String REFERENCE_DATE_STR = "2026-12-18";
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final CompanyProfileRepository companyRepo;
    private final FiscalPeriodRepository periodRepo;
    private final AccountRepository accountRepo;
    private final PartnerRepository partnerRepo;
    private final JournalEntryRepository entryRepo;
    private final InvoiceRepository invoiceRepo;
    private final BankTransactionRepository bankRepo;
    private final BookkeepingRuleRepository ruleRepo;
    private final AiProposalRepository proposalRepo;
    private final AuditLogRepository auditRepo;
    private final ObjectMapper objectMapper;

    public AccountingService(
            CompanyProfileRepository companyRepo,
            FiscalPeriodRepository periodRepo,
            AccountRepository accountRepo,
            PartnerRepository partnerRepo,
            JournalEntryRepository entryRepo,
            InvoiceRepository invoiceRepo,
            BankTransactionRepository bankRepo,
            BookkeepingRuleRepository ruleRepo,
            AiProposalRepository proposalRepo,
            AuditLogRepository auditRepo,
            ObjectMapper objectMapper
    ) {
        this.companyRepo = companyRepo;
        this.periodRepo = periodRepo;
        this.accountRepo = accountRepo;
        this.partnerRepo = partnerRepo;
        this.entryRepo = entryRepo;
        this.invoiceRepo = invoiceRepo;
        this.bankRepo = bankRepo;
        this.ruleRepo = ruleRepo;
        this.proposalRepo = proposalRepo;
        this.auditRepo = auditRepo;
        this.objectMapper = objectMapper;
    }

    public String normalizeText(String text) {
        if (text == null) return "";
        String nfd = Normalizer.normalize(text.toLowerCase().replace("đ", "d"), Normalizer.Form.NFD);
        return nfd.replaceAll("\\p{InCombiningDiacriticalMarks}+", "").replaceAll("\\s+", " ").trim();
    }

    public void logAudit(String actor, String actorType, String action, String entityType, String entityId, Map<String, Object> details) {
        AuditLog log = new AuditLog();
        log.setTimestamp(LocalDateTime.now().format(TS_FMT));
        log.setActor(actor);
        log.setActorType(actorType);
        log.setAction(action);
        log.setEntityType(entityType);
        log.setEntityId(entityId);
        log.setDetailsJson(toJson(details != null ? details : Map.of()));
        auditRepo.save(log);
    }

    private void ensurePeriodOpen(String period) {
        periodRepo.findById(period).ifPresent(fp -> {
            if ("CLOSED".equals(fp.getStatus())) {
                throw new AccountingException("Kỳ kế toán " + period + " đã khóa sổ. Không thể hạch toán thêm chứng từ.");
            }
        });
    }

    private String nextEntryNo(String entryType, String period) {
        Map<String, String> prefixMap = Map.ofEntries(
                Map.entry("GENERAL", "PKT"),
                Map.entry("PURCHASE", "MH"),
                Map.entry("SALES", "BH"),
                Map.entry("COGS", "XK"),
                Map.entry("EXPENSE", "CP"),
                Map.entry("CASH_RECEIPT", "PT"),
                Map.entry("CASH_PAYMENT", "PC"),
                Map.entry("BANK_RECEIPT", "BC"),
                Map.entry("BANK_PAYMENT", "BN"),
                Map.entry("PAYROLL", "PL"),
                Map.entry("DEPRECIATION", "KH"),
                Map.entry("CLOSING", "KC")
        );
        String prefix = prefixMap.getOrDefault(entryType == null ? "GENERAL" : entryType.toUpperCase(), "PKT");
        String ym = period.length() >= 7 ? period.replace("-", "").substring(2) : "2612";
        String base = prefix + "-" + ym + "-";
        long seq = entryRepo.countByEntryNoStartingWith(base) + 1;
        while (true) {
            String candidate = String.format("%s%02d", base, seq);
            if (!entryRepo.existsByEntryNo(candidate)) {
                return candidate;
            }
            seq++;
        }
    }

    private Long resolveOrCreatePartner(String partnerName, String partnerType, String taxCode) {
        if ((partnerName == null || partnerName.isBlank()) && (taxCode == null || taxCode.isBlank())) {
            return null;
        }
        if (taxCode != null && !taxCode.isBlank()) {
            Optional<Partner> byTax = partnerRepo.findFirstByTaxCode(taxCode.trim());
            if (byTax.isPresent()) return byTax.get().getId();
        }
        if (partnerName != null && !partnerName.isBlank()) {
            String norm = normalizeText(partnerName);
            for (Partner p : partnerRepo.findAll()) {
                String pn = normalizeText(p.getName());
                if (pn.equals(norm) || pn.contains(norm) || norm.contains(pn)) {
                    return p.getId();
                }
            }
            String prefix = "CUSTOMER".equals(partnerType) ? "KH" : "NCC";
            long cnt = partnerRepo.count() + 1;
            Partner np = new Partner(
                    String.format("%s-%03d", prefix, cnt),
                    partnerName.trim(),
                    partnerType,
                    taxCode != null ? taxCode.trim() : null,
                    null, null, null, 15
            );
            return partnerRepo.save(np).getId();
        }
        return null;
    }

    @Transactional
    public Map<String, Object> postJournalEntry(
            String entryDate,
            String description,
            List<Map<String, Object>> lines,
            String entryType,
            String referenceNo,
            Long partnerId,
            String partnerName,
            String sourceAgent,
            boolean isClosing
    ) {
        if (lines == null || lines.size() < 2) {
            throw new AccountingException("Chứng từ kế toán kép phải có ít nhất 2 dòng định khoản (Nợ và Có).");
        }
        String effDate = (entryDate == null || entryDate.isBlank()) ? REFERENCE_DATE_STR : entryDate.trim();
        String period = effDate.length() >= 7 ? effDate.substring(0, 7) : "2026-12";
        ensurePeriodOpen(period);

        Set<String> validAccounts = accountRepo.findByActiveTrueOrderByCodeAsc().stream()
                .map(Account::getCode).collect(Collectors.toSet());

        double totalDebit = 0.0;
        double totalCredit = 0.0;
        List<Map<String, Object>> cleaned = new ArrayList<>();

        for (int idx = 0; idx < lines.size(); idx++) {
            Map<String, Object> l = lines.get(idx);
            String acc = String.valueOf(l.getOrDefault("account_code", "")).trim();
            if (!validAccounts.contains(acc)) {
                throw new AccountingException("Dòng #" + (idx + 1) + ": Tài khoản '" + acc + "' không tồn tại trong Hệ thống TK TT200.");
            }
            double dr = Math.round(toDouble(l.get("debit")) * 100.0) / 100.0;
            double cr = Math.round(toDouble(l.get("credit")) * 100.0) / 100.0;
            if (dr < 0 || cr < 0) {
                throw new AccountingException("Dòng #" + (idx + 1) + ": Số tiền Nợ/Có không được âm.");
            }
            if (dr == 0 && cr == 0) {
                throw new AccountingException("Dòng #" + (idx + 1) + ": Phải có phát sinh Nợ hoặc Có > 0.");
            }
            if (dr > 0 && cr > 0) {
                throw new AccountingException("Dòng #" + (idx + 1) + ": Một dòng định khoản không được đồng thời ghi cả Nợ và Có.");
            }
            totalDebit += dr;
            totalCredit += cr;
            Map<String, Object> cl = new LinkedHashMap<>();
            cl.put("account_code", acc);
            cl.put("debit", dr);
            cl.put("credit", cr);
            cl.put("memo", l.get("memo") != null && !String.valueOf(l.get("memo")).isBlank() ? String.valueOf(l.get("memo")) : description);
            cl.put("partner_id", l.get("partner_id") != null ? toLong(l.get("partner_id")) : null);
            cleaned.add(cl);
        }

        if (Math.abs(totalDebit - totalCredit) > 1.0) {
            throw new AccountingException(String.format(
                    "Bút toán mất cân đối! Tổng Nợ (%,.0fđ) ≠ Tổng Có (%,.0fđ).", totalDebit, totalCredit));
        }

        Long effPartnerId = partnerId;
        if (effPartnerId == null && partnerName != null && !partnerName.isBlank()) {
            String ptype = Set.of("SALES", "BANK_RECEIPT", "CASH_RECEIPT").contains(entryType == null ? "" : entryType.toUpperCase())
                    ? "CUSTOMER" : "VENDOR";
            effPartnerId = resolveOrCreatePartner(partnerName, ptype, null);
        }

        String effType = (entryType == null || entryType.isBlank()) ? "GENERAL" : entryType.toUpperCase();
        String entryNo = nextEntryNo(effType, period);
        String effAgent = (sourceAgent == null || sourceAgent.isBlank()) ? "USER" : sourceAgent;

        JournalEntry je = new JournalEntry();
        je.setEntryNo(entryNo);
        je.setEntryDate(effDate);
        je.setPeriod(period);
        je.setEntryType(effType);
        je.setDescription(description != null ? description.trim() : "");
        je.setReferenceNo(referenceNo);
        je.setPartnerId(effPartnerId);
        je.setStatus("POSTED");
        je.setOpening(false);
        je.setClosing(isClosing);
        je.setSourceAgent(effAgent);
        je.setCreatedAt(LocalDateTime.now().format(TS_FMT));

        for (Map<String, Object> cl : cleaned) {
            JournalLine jl = new JournalLine();
            jl.setEntry(je);
            jl.setAccountCode((String) cl.get("account_code"));
            jl.setDebit((Double) cl.get("debit"));
            jl.setCredit((Double) cl.get("credit"));
            jl.setMemo((String) cl.get("memo"));
            Long lp = (Long) cl.get("partner_id");
            jl.setPartnerId(lp != null ? lp : effPartnerId);
            je.getLines().add(jl);
        }

        JournalEntry saved = entryRepo.save(je);
        String actorType = "USER".equals(effAgent) ? "USER" : "AGENT";
        logAudit(effAgent, actorType, "POST_JOURNAL_ENTRY", "JOURNAL_ENTRY", entryNo,
                Map.of("entry_id", saved.getId(), "total_amount", totalDebit, "description", je.getDescription(), "lines_count", cleaned.size()));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", saved.getId());
        out.put("entry_no", entryNo);
        out.put("entry_date", effDate);
        out.put("period", period);
        out.put("total_debit", totalDebit);
        out.put("total_credit", totalCredit);
        out.put("lines", cleaned);
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getTrialBalance(String period) {
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        List<Account> accounts = accountRepo.findAllByOrderByCodeAsc();
        List<JournalEntry> posted = entryRepo.findByPeriodAndStatus(p, "POSTED");

        Map<String, double[]> openMap = new HashMap<>();
        Map<String, double[]> periodMap = new HashMap<>();

        for (JournalEntry je : posted) {
            Map<String, double[]> target = je.isOpening() ? openMap : periodMap;
            for (JournalLine jl : je.getLines()) {
                double[] pair = target.computeIfAbsent(jl.getAccountCode(), k -> new double[2]);
                pair[0] += jl.getDebit();
                pair[1] += jl.getCredit();
            }
        }

        List<Map<String, Object>> items = new ArrayList<>();
        double totOpenDr = 0, totOpenCr = 0, totPerDr = 0, totPerCr = 0, totCloseDr = 0, totCloseCr = 0;

        for (Account acc : accounts) {
            double[] o = openMap.getOrDefault(acc.getCode(), new double[2]);
            double[] per = periodMap.getOrDefault(acc.getCode(), new double[2]);
            if (o[0] == 0 && o[1] == 0 && per[0] == 0 && per[1] == 0) continue;

            double openNet = o[0] - o[1];
            double openDr = Math.max(openNet, 0.0);
            double openCr = Math.max(-openNet, 0.0);

            double closeNet = (openDr + per[0]) - (openCr + per[1]);
            double closeDr = Math.max(closeNet, 0.0);
            double closeCr = Math.max(-closeNet, 0.0);

            totOpenDr += openDr;
            totOpenCr += openCr;
            totPerDr += per[0];
            totPerCr += per[1];
            totCloseDr += closeDr;
            totCloseCr += closeCr;

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", acc.getCode());
            item.put("name", acc.getName());
            item.put("category", acc.getCategory());
            item.put("normal_side", acc.getNormalSide());
            item.put("open_debit", Math.round(openDr));
            item.put("open_credit", Math.round(openCr));
            item.put("period_debit", Math.round(per[0]));
            item.put("period_credit", Math.round(per[1]));
            item.put("close_debit", Math.round(closeDr));
            item.put("close_credit", Math.round(closeCr));
            items.add(item);
        }

        boolean balanced = Math.abs(totOpenDr - totOpenCr) <= 1.0
                && Math.abs(totPerDr - totPerCr) <= 1.0
                && Math.abs(totCloseDr - totCloseCr) <= 1.0;

        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("open_debit", Math.round(totOpenDr));
        totals.put("open_credit", Math.round(totOpenCr));
        totals.put("period_debit", Math.round(totPerDr));
        totals.put("period_credit", Math.round(totPerCr));
        totals.put("close_debit", Math.round(totCloseDr));
        totals.put("close_credit", Math.round(totCloseCr));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", p);
        out.put("is_balanced", balanced);
        out.put("totals", totals);
        out.put("items", items);
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getIncomeStatement(String period) {
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        List<JournalEntry> posted = entryRepo.findByPeriodAndStatus(p, "POSTED");
        Map<String, double[]> net = new HashMap<>();
        for (JournalEntry je : posted) {
            if (je.isOpening() || je.isClosing()) continue;
            for (JournalLine jl : je.getLines()) {
                double[] pair = net.computeIfAbsent(jl.getAccountCode(), k -> new double[2]);
                pair[0] += jl.getDebit();
                pair[1] += jl.getCredit();
            }
        }

        double revGoods = sumRev(net, "5111");
        double revServices = sumRev(net, "5113");
        double totalRev = revGoods + revServices;
        double cogs = sumExp(net, "632");
        double grossProfit = totalRev - cogs;
        double finRev = sumRev(net, "515");
        double finExp = sumExp(net, "635");
        double sellExp = sumExp(net, "641");
        double adminExp = sumExp(net, "642");
        double opProfit = grossProfit + finRev - finExp - sellExp - adminExp;
        double otherExp = sumExp(net, "811");
        double ebt = opProfit - otherExp;
        double citTax = Math.round(Math.max(ebt, 0.0) * 0.20);
        double netProfit = ebt - citTax;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", p);
        out.put("revenue_goods", Math.round(revGoods));
        out.put("revenue_services", Math.round(revServices));
        out.put("total_revenue", Math.round(totalRev));
        out.put("cogs", Math.round(cogs));
        out.put("gross_profit", Math.round(grossProfit));
        out.put("gross_margin_pct", totalRev > 0 ? Math.round(grossProfit / totalRev * 1000.0) / 10.0 : 0.0);
        out.put("financial_revenue", Math.round(finRev));
        out.put("financial_expense", Math.round(finExp));
        out.put("selling_expense", Math.round(sellExp));
        out.put("admin_expense", Math.round(adminExp));
        out.put("operating_profit", Math.round(opProfit));
        out.put("other_expense", Math.round(otherExp));
        out.put("profit_before_tax", Math.round(ebt));
        out.put("estimated_cit_20pct", Math.round(citTax));
        out.put("net_profit", Math.round(netProfit));
        out.put("net_margin_pct", totalRev > 0 ? Math.round(netProfit / totalRev * 1000.0) / 10.0 : 0.0);
        return out;
    }

    private double sumRev(Map<String, double[]> net, String prefix) {
        return net.entrySet().stream()
                .filter(e -> e.getKey().startsWith(prefix))
                .mapToDouble(e -> e.getValue()[1] - e.getValue()[0]).sum();
    }

    private double sumExp(Map<String, double[]> net, String prefix) {
        return net.entrySet().stream()
                .filter(e -> e.getKey().startsWith(prefix))
                .mapToDouble(e -> e.getValue()[0] - e.getValue()[1]).sum();
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Map<String, Object> getVatReport(String period) {
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        Map<String, Object> tb = getTrialBalance(p);
        List<Map<String, Object>> items = (List<Map<String, Object>>) tb.get("items");
        long inputVat = items.stream().filter(i -> "1331".equals(i.get("code"))).mapToLong(i -> toLong(i.get("close_debit"))).findFirst().orElse(0L);
        long outputVat = items.stream().filter(i -> "33311".equals(i.get("code"))).mapToLong(i -> toLong(i.get("close_credit"))).findFirst().orElse(0L);

        Set<Long> postedJeIds = entryRepo.findByStatusOrderByEntryDateDescIdDesc("POSTED").stream()
                .map(JournalEntry::getId).collect(Collectors.toSet());

        List<Map<String, Object>> cashRisks = new ArrayList<>();
        double riskVatTotal = 0.0;
        for (Invoice inv : invoiceRepo.findAllByOrderByInvoiceDateDescIdDesc()) {
            boolean active = inv.getJournalEntryId() == null || postedJeIds.contains(inv.getJournalEntryId());
            if (active && "INBOUND".equals(inv.getDirection()) && "CASH".equals(inv.getPaymentMethod()) && inv.getTotalAmount() >= 20_000_000.0) {
                riskVatTotal += inv.getVatAmount();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", inv.getId());
                m.put("invoice_no", inv.getInvoiceNo());
                m.put("invoice_date", inv.getInvoiceDate());
                m.put("partner_name", inv.getPartnerName());
                m.put("total_amount", Math.round(inv.getTotalAmount()));
                m.put("vat_amount", Math.round(inv.getVatAmount()));
                m.put("payment_method", inv.getPaymentMethod());
                cashRisks.add(m);
            }
        }
        long netPayable = outputVat - inputVat;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", p);
        out.put("input_vat_1331", inputVat);
        out.put("output_vat_33311", outputVat);
        out.put("net_vat_payable", Math.max(netPayable, 0L));
        out.put("vat_carried_forward", Math.max(-netPayable, 0L));
        out.put("cash_risk_invoices", cashRisks);
        out.put("at_risk_input_vat", Math.round(riskVatTotal));
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAgingReport(String asOf) {
        String effAsOf = (asOf == null || asOf.isBlank()) ? REFERENCE_DATE_STR : asOf;
        LocalDate refDt = LocalDate.parse(effAsOf, DATE_FMT);

        Set<Long> postedJeIds = entryRepo.findByStatusOrderByEntryDateDescIdDesc("POSTED").stream()
                .map(JournalEntry::getId).collect(Collectors.toSet());
        Map<Long, Partner> partnerById = partnerRepo.findAll().stream()
                .collect(Collectors.toMap(Partner::getId, p -> p));

        List<Invoice> openInvs = invoiceRepo.findByPaymentStatusNotOrderByDueDateAsc("PAID").stream()
                .filter(i -> i.getJournalEntryId() == null || postedJeIds.contains(i.getJournalEntryId()))
                .toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("as_of", effAsOf);
        out.put("receivables", buildAgingSide("OUTBOUND", openInvs, refDt, partnerById));
        out.put("payables", buildAgingSide("INBOUND", openInvs, refDt, partnerById));
        return out;
    }

    private Map<String, Object> buildAgingSide(String direction, List<Invoice> invs, LocalDate refDt, Map<Long, Partner> partnerById) {
        double bCurr = 0, b1_15 = 0, b16_30 = 0, bOver30 = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Invoice inv : invs) {
            if (!direction.equals(inv.getDirection())) continue;
            double remaining = Math.max(inv.getTotalAmount() - inv.getPaidAmount(), 0.0);
            if (remaining <= 0) continue;
            LocalDate dueDt = LocalDate.parse(inv.getDueDate(), DATE_FMT);
            long daysOverdue = ChronoUnit.DAYS.between(dueDt, refDt);
            String bucket;
            String label;
            if (daysOverdue <= 0) {
                bucket = "current";
                label = "Trong hạn";
                bCurr += remaining;
            } else if (daysOverdue <= 15) {
                bucket = "d1_15";
                label = "Quá hạn " + daysOverdue + " ngày";
                b1_15 += remaining;
            } else if (daysOverdue <= 30) {
                bucket = "d16_30";
                label = "Quá hạn " + daysOverdue + " ngày";
                b16_30 += remaining;
            } else {
                bucket = "over_30";
                label = "Quá hạn nghiêm trọng (" + daysOverdue + " ngày)";
                bOver30 += remaining;
            }
            Partner p = inv.getPartnerId() != null ? partnerById.get(inv.getPartnerId()) : null;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("invoice_id", inv.getId());
            row.put("invoice_no", inv.getInvoiceNo());
            row.put("invoice_date", inv.getInvoiceDate());
            row.put("due_date", inv.getDueDate());
            row.put("partner_name", inv.getPartnerName());
            row.put("partner_email", p != null && p.getEmail() != null ? p.getEmail() : "");
            row.put("total_amount", Math.round(inv.getTotalAmount()));
            row.put("remaining_amount", Math.round(remaining));
            row.put("days_overdue", Math.max(daysOverdue, 0L));
            row.put("bucket", bucket);
            row.put("status_label", label);
            rows.add(row);
        }
        Map<String, Object> buckets = new LinkedHashMap<>();
        buckets.put("current", Math.round(bCurr));
        buckets.put("d1_15", Math.round(b1_15));
        buckets.put("d16_30", Math.round(b16_30));
        buckets.put("over_30", Math.round(bOver30));

        Map<String, Object> side = new LinkedHashMap<>();
        side.put("total", Math.round(bCurr + b1_15 + b16_30 + bOver30));
        side.put("buckets", buckets);
        side.put("items", rows);
        return side;
    }

    public Map<String, Object> checkVatReductionPolicy(String itemDescription) {
        String norm = normalizeText(itemDescription);
        List<Map.Entry<String, List<String>>> tenPctGroups = List.of(
                Map.entry("viễn thông / internet / cloud / server", List.of("cloud", "server", "hosting", "vien thong", "internet", "data center", "sim", "cuoc")),
                Map.entry("bất động sản / cho thuê mặt bằng", List.of("thue van phong", "thue mat bang", "bat dong san", "keangnam", "cho thue nha")),
                Map.entry("tài chính / ngân hàng / bảo hiểm", List.of("ngan hang", "bao hiem", "chung khoan", "tai chinh")),
                Map.entry("quảng cáo / dịch vụ CNTT đặc thù", List.of("quang cao", "google", "facebook", "meta", "ads", "marketing")),
                Map.entry("hàng hóa chịu thuế TTĐB (rượu/bia/tiếp khách có đồ uống cồn)", List.of("ruou", "bia", "nha hang", "tiep khach", "karaoke")),
                Map.entry("sản phẩm điện / năng lượng", List.of("dien luc", "evn", "tien dien"))
        );
        for (var g : tenPctGroups) {
            if (g.getValue().stream().anyMatch(norm::contains)) {
                return Map.of(
                        "item", itemDescription == null ? "" : itemDescription,
                        "recommended_vat_rate", 10.0,
                        "eligible_for_8pct", false,
                        "category", g.getKey(),
                        "legal_note", "Nhóm '" + g.getKey() + "' thuộc phụ lục không giảm thuế hoặc áp dụng thuế suất phổ thông 10% theo quy định hiện hành."
                );
            }
        }
        List<Map.Entry<String, List<String>>> eightPctGroups = List.of(
                Map.entry("thiết bị tin học / máy tính thương mại", List.of("laptop", "man hinh", "may tinh", "chuot", "ban phim", "linh kien", "may in")),
                Map.entry("văn phòng phẩm & vật tư tiêu hao", List.of("van phong pham", "vpp", "giay in", "but", "so tay", "muc in")),
                Map.entry("dịch vụ triển khai / bảo trì / lắp đặt / logistics", List.of("trien khai", "bao tri", "lap dat", "van chuyen", "logistics", "tu van"))
        );
        for (var g : eightPctGroups) {
            if (g.getValue().stream().anyMatch(norm::contains)) {
                return Map.of(
                        "item", itemDescription == null ? "" : itemDescription,
                        "recommended_vat_rate", 8.0,
                        "eligible_for_8pct", true,
                        "category", g.getKey(),
                        "legal_note", "Nhóm '" + g.getKey() + "' đủ điều kiện áp dụng mức thuế suất GTGT ưu đãi 8% theo Nghị định giảm thuế GTGT."
                );
            }
        }
        return Map.of(
                "item", itemDescription == null ? "" : itemDescription,
                "recommended_vat_rate", 8.0,
                "eligible_for_8pct", true,
                "category", "Hàng hóa / dịch vụ phổ thông",
                "legal_note", "Không nằm trong danh mục loại trừ (Phụ lục I, II, III). Đề xuất kiểm tra mã ngành sản phẩm; mặc định tham khảo 8%."
        );
    }

    @Transactional(readOnly = true)
    public Map<String, Object> suggestAccountsFromRules(String text, String direction) {
        String norm = normalizeText(text);
        for (BookkeepingRule r : ruleRepo.findByActiveTrueOrderByHitCountDesc()) {
            String[] kws = r.getKeyword().split("\\|");
            for (String kw : kws) {
                String k = normalizeText(kw);
                if (!k.isEmpty() && norm.contains(k)) {
                    return Map.of(
                            "matched_rule", r.getRuleName(),
                            "debit_account", r.getDebitAccount(),
                            "credit_account", r.getCreditAccount(),
                            "vat_rate", r.getDefaultVatRate(),
                            "confidence", 0.94
                    );
                }
            }
        }
        if ("OUTBOUND".equalsIgnoreCase(direction)) {
            return Map.of("matched_rule", "Mặc định Doanh thu bán hàng", "debit_account", "131", "credit_account", "5111", "vat_rate", 8.0, "confidence", 0.82);
        }
        return Map.of("matched_rule", "Mặc định Chi phí dịch vụ mua ngoài", "debit_account", "6427", "credit_account", "331", "vat_rate", 8.0, "confidence", 0.80);
    }

    @Transactional
    public Map<String, Object> runBankReconciliationMatch() {
        List<BankTransaction> unmatched = bankRepo.findByMatchStatusNotOrderByTxDateAscIdAsc("MATCHED");
        Set<Long> linkedJeIds = bankRepo.findAll().stream()
                .filter(b -> "MATCHED".equals(b.getMatchStatus()) && b.getMatchedEntryId() != null)
                .map(BankTransaction::getMatchedEntryId).collect(Collectors.toSet());

        Map<Long, Partner> partnerById = partnerRepo.findAll().stream()
                .collect(Collectors.toMap(Partner::getId, p -> p));

        List<JournalEntry> postedEntries = entryRepo.findByStatusOrderByEntryDateDescIdDesc("POSTED");
        Set<Long> postedIds = postedEntries.stream().map(JournalEntry::getId).collect(Collectors.toSet());

        List<Invoice> unpaidInvoices = invoiceRepo.findByPaymentStatusNotOrderByDueDateAsc("PAID").stream()
                .filter(i -> i.getJournalEntryId() == null || postedIds.contains(i.getJournalEntryId()))
                .toList();

        List<Map<String, Object>> suggestions = new ArrayList<>();

        for (BankTransaction tx : unmatched) {
            double amt = tx.getAmount();
            double absAmt = Math.abs(amt);
            String descNorm = normalizeText(tx.getDescription());
            LocalDate txDt = LocalDate.parse(tx.getTxDate(), DATE_FMT);

            Map<String, Object> best = null;

            // Strategy 1: Match existing posted 1121 entry
            for (JournalEntry je : postedEntries) {
                if (je.isOpening() || linkedJeIds.contains(je.getId())) continue;
                for (JournalLine jl : je.getLines()) {
                    if (!"1121".equals(jl.getAccountCode())) continue;
                    double jeAmt = amt > 0 ? jl.getDebit() : jl.getCredit();
                    if (Math.abs(jeAmt - absAmt) > 1.0) continue;

                    LocalDate jeDt = LocalDate.parse(je.getEntryDate(), DATE_FMT);
                    long dayDiff = Math.abs(ChronoUnit.DAYS.between(txDt, jeDt));
                    double score = 0.78;
                    List<String> reasons = new ArrayList<>();
                    reasons.add(String.format("Khớp chính xác số tiền %,.0fđ", absAmt));
                    if (dayDiff <= 2) {
                        score += 0.08;
                        reasons.add("Ngày giao dịch trùng khớp (chênh " + dayDiff + " ngày)");
                    }
                    String pName = je.getPartnerId() != null && partnerById.containsKey(je.getPartnerId())
                            ? partnerById.get(je.getPartnerId()).getName() : null;
                    if (je.getReferenceNo() != null && descNorm.contains(normalizeText(je.getReferenceNo()))) {
                        score += 0.13;
                        reasons.add("Trùng mã hóa đơn/tham chiếu " + je.getReferenceNo());
                    } else if (pName != null && matchesPartnerTokens(pName, descNorm)) {
                        score += 0.09;
                        reasons.add("Nhận diện đối tác " + pName);
                    }
                    score = Math.min(Math.round(score * 100.0) / 100.0, 0.99);
                    if (best == null || score > ((Number) best.get("confidence")).doubleValue()) {
                        best = new LinkedHashMap<>();
                        best.put("action_type", "MATCH_EXISTING_ENTRY");
                        best.put("confidence", score);
                        best.put("matched_entry_id", je.getId());
                        best.put("matched_entry_no", je.getEntryNo());
                        String shortDesc = je.getDescription().length() > 48 ? je.getDescription().substring(0, 48) : je.getDescription();
                        best.put("label", "Khớp chứng từ " + je.getEntryNo() + " (" + shortDesc + ")");
                        best.put("reasons", reasons);
                    }
                }
            }

            // Strategy 2: Match UNPAID invoice
            if (best == null || ((Number) best.get("confidence")).doubleValue() < 0.85) {
                for (Invoice inv : unpaidInvoices) {
                    int expectedSign = "OUTBOUND".equals(inv.getDirection()) ? 1 : -1;
                    if ((amt > 0 && expectedSign < 0) || (amt < 0 && expectedSign > 0)) continue;
                    double remaining = inv.getTotalAmount() - inv.getPaidAmount();
                    if (Math.abs(remaining - absAmt) > 1.0) continue;

                    double score = 0.80;
                    List<String> reasons = new ArrayList<>();
                    reasons.add(String.format("Khớp số tiền công nợ HĐ %s (%,.0fđ)", inv.getInvoiceNo(), absAmt));
                    if (descNorm.contains(normalizeText(inv.getInvoiceNo()))) {
                        score += 0.16;
                        reasons.add("Tìm thấy số hóa đơn " + inv.getInvoiceNo() + " trong nội dung CK");
                    } else if (matchesPartnerTokens(inv.getPartnerName(), descNorm)) {
                        score += 0.10;
                        reasons.add("Khớp tên đối tác " + inv.getPartnerName());
                    }
                    score = Math.min(Math.round(score * 100.0) / 100.0, 0.98);
                    if (best == null || score > ((Number) best.get("confidence")).doubleValue()) {
                        boolean isOutbound = "OUTBOUND".equals(inv.getDirection());
                        List<Map<String, Object>> lines = isOutbound
                                ? List.of(
                                        Map.of("account_code", "1121", "debit", absAmt, "credit", 0, "memo", "Thu tiền KH " + inv.getPartnerName() + " HĐ " + inv.getInvoiceNo()),
                                        Map.of("account_code", "131", "debit", 0, "credit", absAmt, "memo", "Giảm công nợ phải thu HĐ " + inv.getInvoiceNo())
                                )
                                : List.of(
                                        Map.of("account_code", "331", "debit", absAmt, "credit", 0, "memo", "Trả nợ NCC " + inv.getPartnerName() + " HĐ " + inv.getInvoiceNo()),
                                        Map.of("account_code", "1121", "debit", 0, "credit", absAmt, "memo", "Chi chuyển khoản thanh toán HĐ " + inv.getInvoiceNo())
                                );
                        best = new LinkedHashMap<>();
                        best.put("action_type", "CREATE_AND_MATCH_INVOICE");
                        best.put("confidence", score);
                        best.put("matched_invoice_id", inv.getId());
                        best.put("invoice_no", inv.getInvoiceNo());
                        best.put("partner_id", inv.getPartnerId());
                        best.put("partner_name", inv.getPartnerName());
                        best.put("entry_type", isOutbound ? "BANK_RECEIPT" : "BANK_PAYMENT");
                        best.put("lines", lines);
                        best.put("label", (isOutbound ? "Tạo Báo Có (Nợ 1121 / Có 131)" : "Tạo Báo Nợ (Nợ 331 / Có 1121)") + " & tất toán HĐ " + inv.getInvoiceNo());
                        best.put("reasons", reasons);
                    }
                }
            }

            // Strategy 3: Learned rules (Bank Fee / Bank Interest)
            if (best == null) {
                Map<String, Object> ruleMatch = suggestAccountsFromRules(tx.getDescription(), amt > 0 ? "OUTBOUND" : "INBOUND");
                double conf = ((Number) ruleMatch.get("confidence")).doubleValue();
                if (conf >= 0.90) {
                    List<Map<String, Object>> lines;
                    String etype;
                    if (amt < 0) {
                        lines = List.of(
                                Map.of("account_code", ruleMatch.get("debit_account"), "debit", absAmt, "credit", 0, "memo", tx.getDescription()),
                                Map.of("account_code", "1121", "debit", 0, "credit", absAmt, "memo", "Chi tự động sao kê " + tx.getTxRef())
                        );
                        etype = "BANK_PAYMENT";
                    } else {
                        lines = List.of(
                                Map.of("account_code", "1121", "debit", absAmt, "credit", 0, "memo", "Thu tự động sao kê " + tx.getTxRef()),
                                Map.of("account_code", ruleMatch.get("credit_account"), "debit", 0, "credit", absAmt, "memo", tx.getDescription())
                        );
                        etype = "BANK_RECEIPT";
                    }
                    String a0 = String.valueOf(lines.get(0).get("account_code"));
                    String a1 = String.valueOf(lines.get(1).get("account_code"));
                    best = new LinkedHashMap<>();
                    best.put("action_type", "CREATE_FROM_RULE");
                    best.put("confidence", conf);
                    best.put("rule_name", ruleMatch.get("matched_rule"));
                    best.put("entry_type", etype);
                    best.put("lines", lines);
                    best.put("label", "Áp quy tắc '" + ruleMatch.get("matched_rule") + "' (" + a0 + " / " + a1 + ")");
                    best.put("reasons", List.of("Nhận diện tự động theo quy tắc '" + ruleMatch.get("matched_rule") + "'"));
                }
            }

            if (best != null) {
                tx.setMatchStatus("SUGGESTED");
                tx.setConfidenceScore(((Number) best.get("confidence")).doubleValue());
                tx.setSuggestedActionJson(toJson(best));
                bankRepo.save(tx);

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("tx_id", tx.getId());
                item.put("tx_ref", tx.getTxRef());
                item.put("tx_date", tx.getTxDate());
                item.put("description", tx.getDescription());
                item.put("amount", Math.round(amt));
                item.put("suggestion", best);
                suggestions.add(item);
            }
        }

        return Map.of(
                "scanned_count", unmatched.size(),
                "suggested_count", suggestions.size(),
                "suggestions", suggestions
        );
    }

    private boolean matchesPartnerTokens(String partnerName, String descNorm) {
        String[] tokens = normalizeText(partnerName).split("\\s+");
        int start = Math.max(0, tokens.length - 3);
        for (int i = start; i < tokens.length; i++) {
            if (tokens[i].length() >= 4 && descNorm.contains(tokens[i])) {
                return true;
            }
        }
        return false;
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Map<String, Object> runAnomalyScan(String period) {
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        CompanyProfile profile = companyRepo.findById(1L).orElseThrow();
        List<Map<String, Object>> anomalies = new ArrayList<>();

        List<JournalEntry> postedEntries = entryRepo.findByPeriodAndStatus(p, "POSTED");
        Map<Long, JournalEntry> postedById = entryRepo.findByStatusOrderByEntryDateDescIdDesc("POSTED").stream()
                .collect(Collectors.toMap(JournalEntry::getId, e -> e));
        List<Invoice> activeInvoices = invoiceRepo.findAllByOrderByInvoiceDateDescIdDesc().stream()
                .filter(i -> i.getJournalEntryId() == null || postedById.containsKey(i.getJournalEntryId()))
                .toList();

        // 1. Duplicate invoices
        Map<String, List<Invoice>> byInvKey = activeInvoices.stream()
                .collect(Collectors.groupingBy(i -> i.getInvoiceNo() + "||" + i.getPartnerName()));
        for (List<Invoice> group : byInvKey.values()) {
            if (group.size() > 1) {
                Invoice first = group.get(0);
                Long dupJeId = group.stream().map(Invoice::getJournalEntryId).filter(Objects::nonNull)
                        .max(Long::compareTo).orElse(null);
                Map<String, Object> a = new LinkedHashMap<>();
                a.put("id", "DUP-" + first.getInvoiceNo());
                a.put("category", "DUPLICATE_INVOICE");
                a.put("severity", "HIGH");
                a.put("title", "Trùng hóa đơn đầu vào " + first.getInvoiceNo() + " (" + first.getPartnerName() + ")");
                a.put("description", String.format("Phát hiện %d bản ghi trùng số hóa đơn %s cùng giá trị %,.0fđ, làm tăng khống chi phí và công nợ phải trả.",
                        group.size(), first.getInvoiceNo(), first.getTotalAmount()));
                a.put("amount_impact", Math.round(first.getTotalAmount()));
                a.put("recommendation", "Hủy (Void) bút toán hạch toán lặp thứ 2 để làm sạch sổ cái và tờ khai GTGT.");
                Map<String, Object> fix = new LinkedHashMap<>();
                fix.put("type", "VOID_DUPLICATE_ENTRY");
                fix.put("entry_id", dupJeId);
                fix.put("invoice_no", first.getInvoiceNo());
                a.put("fix_action", fix);
                anomalies.add(a);
            }
        }

        // 2. Cash payment >= 20M
        double cashLimit = profile.getCashVatThreshold();
        for (Invoice c : activeInvoices) {
            if ("INBOUND".equals(c.getDirection()) && "CASH".equals(c.getPaymentMethod()) && c.getTotalAmount() >= cashLimit) {
                JournalEntry je = c.getJournalEntryId() != null ? postedById.get(c.getJournalEntryId()) : null;
                Map<String, Object> a = new LinkedHashMap<>();
                a.put("id", "CASH20-" + c.getInvoiceNo());
                a.put("category", "CASH_TAX_COMPLIANCE");
                a.put("severity", "HIGH");
                a.put("title", String.format("Chi tiền mặt ≥ 20 triệu đồng — HĐ %s (%,.0fđ)", c.getInvoiceNo(), c.getTotalAmount()));
                a.put("description", String.format("Chứng từ %s thanh toán tiền mặt cho %s vượt ngưỡng 20 triệu đồng. Nguy cơ KHÔNG được khấu trừ thuế GTGT đầu vào (%,.0fđ) và bị loại chi phí được trừ khi quyết toán thuế TNDN.",
                        je != null ? je.getEntryNo() : c.getInvoiceNo(), c.getPartnerName(), c.getVatAmount()));
                a.put("amount_impact", Math.round(c.getVatAmount()));
                a.put("recommendation", "Điều chỉnh giảm thuế GTGT khấu trừ (Nợ 811/6422 / Có 1331) hoặc bổ sung chứng từ thanh toán không dùng tiền mặt hợp lệ.");
                a.put("fix_action", Map.of("type", "RECLASSIFY_NON_DEDUCTIBLE_VAT", "invoice_no", c.getInvoiceNo(), "vat_amount", Math.round(c.getVatAmount())));
                anomalies.add(a);
            }
        }

        // 3. Entertainment limit breach (6428 > limit)
        double entLimit = profile.getExpenseLimitEntertainment();
        for (JournalEntry je : postedEntries) {
            for (JournalLine jl : je.getLines()) {
                if ("6428".equals(jl.getAccountCode()) && jl.getDebit() > entLimit) {
                    Map<String, Object> a = new LinkedHashMap<>();
                    a.put("id", "OUTLIER-" + je.getEntryNo());
                    a.put("category", "EXPENSE_LIMIT_BREACH");
                    a.put("severity", "MEDIUM");
                    a.put("title", String.format("Chi phí tiếp khách vượt định mức — %s (%,.0fđ)", je.getEntryNo(), jl.getDebit()));
                    a.put("description", String.format("%s vượt định mức nội bộ (%,.0fđ/lần). Cần kiểm tra tờ trình phê duyệt của Ban Giám đốc và bảng kê hóa đơn kèm theo.",
                            je.getDescription(), entLimit));
                    a.put("amount_impact", Math.round(jl.getDebit() - entLimit));
                    a.put("recommendation", "Yêu cầu bổ sung hồ sơ phê duyệt chi phí tiếp khách hoặc tách phần chi vượt định mức theo quy chế tài chính.");
                    a.put("fix_action", null);
                    anomalies.add(a);
                }
            }
        }

        // 4. Severely overdue AR (> 30 days)
        Map<String, Object> aging = getAgingReport(REFERENCE_DATE_STR);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> arItems = (List<Map<String, Object>>) ((Map<String, Object>) aging.get("receivables")).get("items");
        for (Map<String, Object> it : arItems) {
            long days = toLong(it.get("days_overdue"));
            if (days > 30) {
                Map<String, Object> a = new LinkedHashMap<>();
                a.put("id", "AR-" + it.get("invoice_no"));
                a.put("category", "OVERDUE_RECEIVABLE");
                a.put("severity", "HIGH");
                a.put("title", "Công nợ phải thu quá hạn " + days + " ngày — " + it.get("partner_name"));
                a.put("description", String.format("Hóa đơn %s trị giá %,dđ đã quá hạn từ %s. Ảnh hưởng trực tiếp dòng tiền hoạt động.",
                        it.get("invoice_no"), toLong(it.get("remaining_amount")), it.get("due_date")));
                a.put("amount_impact", toLong(it.get("remaining_amount")));
                a.put("recommendation", "Kích hoạt AR/CFO Agent soạn thư/email nhắc nợ chính thức và đối chiếu công nợ ngay.");
                a.put("fix_action", Map.of("type", "DRAFT_REMINDER", "invoice_id", it.get("invoice_id"), "invoice_no", it.get("invoice_no")));
                anomalies.add(a);
            }
        }

        // 5. Unreconciled bank feed & GL 1121 variance
        long unmatchedCnt = bankRepo.countByMatchStatusNot("MATCHED");
        if (unmatchedCnt > 0) {
            long gl1121 = getAccountDebitClosing(p, "1121");
            long bankBal = bankRepo.findAllByOrderByTxDateDescIdDesc().stream()
                    .findFirst().map(b -> Math.round(b.getBalanceAfter())).orElse(gl1121);
            long diff = Math.abs(gl1121 - bankBal);
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("id", "BANK-UNRECONCILED");
            a.put("category", "BANK_VARIANCE");
            a.put("severity", "MEDIUM");
            a.put("title", String.format("Còn %d dòng sao kê ngân hàng chưa đối chiếu (Lệch sổ TK 1121: %,dđ)", unmatchedCnt, diff));
            a.put("description", String.format("Số dư Sổ cái TK 1121 hiện là %,dđ trong khi Số dư Sao kê Vietcombank là %,dđ. Có khoản thu khách hàng, phí NH và lãi tiền gửi chưa ghi sổ.", gl1121, bankBal));
            a.put("amount_impact", diff);
            a.put("recommendation", "Mở mục Đối chiếu Ngân hàng (Xero JAX Agent) để khớp tự động 1-click và hạch toán phí/lãi ngân hàng.");
            a.put("fix_action", Map.of("type", "RUN_BANK_RECONCILE"));
            anomalies.add(a);
        }

        // 6. Missing depreciation
        FiscalPeriod fp = periodRepo.findById(p).orElse(null);
        if (fp != null && !fp.isDepreciationPosted()) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("id", "DEPR-" + p);
            a.put("category", "MISSING_PERIOD_ACCRUAL");
            a.put("severity", "LOW");
            a.put("title", "Chưa trích khấu hao TSCĐ & phân bổ CCDC kỳ " + p);
            a.put("description", "Kỳ kế toán tháng 12/2026 chưa ghi nhận bút toán khấu hao TSCĐ định kỳ (TK 2141: 5.000.000đ) và phân bổ chi phí trả trước (TK 242: 3.000.000đ).");
            a.put("amount_impact", 8_000_000L);
            a.put("recommendation", "Sử dụng Checklist Khóa sổ cuối kỳ để AI tự lập đề xuất bút toán khấu hao & phân bổ.");
            a.put("fix_action", Map.of("type", "PROPOSE_DEPRECIATION"));
            anomalies.add(a);
        }

        Map<String, Integer> rank = Map.of("HIGH", 0, "MEDIUM", 1, "LOW", 2);
        anomalies.sort(Comparator.comparingInt(a -> rank.getOrDefault(String.valueOf(a.get("severity")), 9)));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", p);
        out.put("total_count", anomalies.size());
        out.put("high_count", anomalies.stream().filter(a -> "HIGH".equals(a.get("severity"))).count());
        out.put("medium_count", anomalies.stream().filter(a -> "MEDIUM".equals(a.get("severity"))).count());
        out.put("low_count", anomalies.stream().filter(a -> "LOW".equals(a.get("severity"))).count());
        out.put("anomalies", anomalies);
        return out;
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Map<String, Object> getMonthEndChecklist(String period) {
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        FiscalPeriod fp = periodRepo.findById(p).orElseThrow();
        long unmatchedBank = bankRepo.countByMatchStatusNot("MATCHED");
        long pendingProps = proposalRepo.countByStatus("PENDING");
        Map<String, Object> anomalies = runAnomalyScan(p);
        long dupCount = ((List<Map<String, Object>>) anomalies.get("anomalies")).stream()
                .filter(a -> "DUPLICATE_INVOICE".equals(a.get("category"))).count();
        Map<String, Object> tb = getTrialBalance(p);
        boolean isBal = Boolean.TRUE.equals(tb.get("is_balanced"));
        Map<String, Object> vat = getVatReport(p);

        List<Map<String, Object>> steps = List.of(
                step(1, "bank_reconcile", "Đối chiếu 100% sao kê ngân hàng (TK 1121)", unmatchedBank == 0,
                        unmatchedBank == 0 ? "Hoàn tất đối chiếu tất cả giao dịch Vietcombank." : "Còn " + unmatchedBank + " dòng sao kê chưa khớp.",
                        "Bank Reconcile Agent (Xero JAX)"),
                step(2, "proposals_and_dups", "Duyệt hết hàng chờ AI & xử lý hóa đơn trùng lặp", pendingProps == 0 && dupCount == 0,
                        (pendingProps == 0 && dupCount == 0) ? "Sạch hàng chờ duyệt và không còn hóa đơn trùng." : "Còn " + pendingProps + " đề xuất chờ duyệt, " + dupCount + " hóa đơn trùng.",
                        "Audit Agent (Sage Copilot)"),
                step(3, "depreciation", "Trích khấu hao TSCĐ (2141) & phân bổ CCDC (242)", fp.isDepreciationPosted(),
                        fp.isDepreciationPosted() ? "Đã hạch toán khấu hao & phân bổ kỳ " + p + "." : "Chưa trích khấu hao 5.000.000đ & phân bổ CCDC 3.000.000đ.",
                        "Bookkeeping Agent (MISA AVA)"),
                step(4, "vat_check", "Kiểm tra cân đối Sổ cái & Tờ khai Thuế GTGT (1331/33311)", isBal,
                        String.format("Sổ cái cân đối 100%%. Thuế GTGT đầu ra: %,dđ | Đầu vào: %,dđ.", toLong(vat.get("output_vat_33311")), toLong(vat.get("input_vat_1331"))),
                        "Tax & Invoice Agent (MISA AVA)"),
                step(5, "closing_entries", "Chạy bút toán kết chuyển Doanh thu / Chi phí (911 → 4212)", fp.isClosingEntriesPosted(),
                        fp.isClosingEntriesPosted() ? "Đã kết chuyển xác định kết quả kinh doanh sang TK 4212." : "Chờ lập bút toán kết chuyển cuối tháng sang TK 911.",
                        "Close Orchestrator (Sage Copilot)"),
                step(6, "lock_period", "Khóa sổ kỳ kế toán tháng 12/2026", "CLOSED".equals(fp.getStatus()),
                        "CLOSED".equals(fp.getStatus()) ? "Đã khóa sổ lúc " + fp.getClosedAt() + "." : "Sẵn sàng khóa kỳ sau khi hoàn thành các bước trên.",
                        "Close Orchestrator (Sage Copilot)")
        );
        long completed = steps.stream().filter(s -> Boolean.TRUE.equals(s.get("done"))).count();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", p);
        out.put("status", fp.getStatus());
        out.put("progress_pct", Math.round(completed * 100.0 / steps.size()));
        out.put("completed_steps", completed);
        out.put("total_steps", steps.size());
        out.put("steps", steps);
        return out;
    }

    private Map<String, Object> step(int num, String key, String title, boolean done, String detail, String agent) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("step", num);
        m.put("key", key);
        m.put("title", title);
        m.put("done", done);
        m.put("detail", detail);
        m.put("agent", agent);
        return m;
    }

    @Transactional
    public AiProposal createProposal(
            String proposalType, String agentName, String title, String summary, String reasoning,
            Map<String, Object> payload, double confidence
    ) {
        AiProposal p = new AiProposal();
        p.setProposalType(proposalType);
        p.setAgentName(agentName);
        p.setTitle(title);
        p.setSummary(summary);
        p.setReasoning(reasoning);
        p.setConfidence(confidence);
        p.setPayloadJson(toJson(payload));
        p.setStatus("PENDING");
        p.setCreatedAt(LocalDateTime.now().format(TS_FMT));
        AiProposal saved = proposalRepo.save(p);
        logAudit(agentName, "AGENT", "CREATE_PROPOSAL", "AI_PROPOSAL", String.valueOf(saved.getId()),
                Map.of("type", proposalType, "title", title));
        return saved;
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> approveProposal(Long proposalId, String reviewer) {
        AiProposal row = proposalRepo.findById(proposalId)
                .orElseThrow(() -> new AccountingException("Không tìm thấy đề xuất #" + proposalId + "."));
        if (!"PENDING".equals(row.getStatus())) {
            throw new AccountingException("Đề xuất #" + proposalId + " đã ở trạng thái " + row.getStatus() + ".");
        }
        Map<String, Object> payload = parseJsonMap(row.getPayloadJson());
        String ptype = row.getProposalType();
        String agentName = row.getAgentName();
        Map<String, Object> result = new LinkedHashMap<>();

        switch (ptype) {
            case "JOURNAL_ENTRY" -> result = postJournalEntry(
                    strOr(payload.get("entry_date"), REFERENCE_DATE_STR),
                    strOr(payload.get("description"), row.getTitle()),
                    (List<Map<String, Object>>) payload.get("lines"),
                    strOr(payload.get("entry_type"), "GENERAL"),
                    (String) payload.get("reference_no"),
                    null,
                    (String) payload.get("partner_name"),
                    agentName,
                    false
            );
            case "INVOICE_BOOKING" -> {
                Map<String, Object> invMap = (Map<String, Object>) payload.get("invoice");
                String dir = strOr(invMap.get("direction"), "INBOUND");
                String invDate = strOr(invMap.get("invoice_date"), REFERENCE_DATE_STR);
                String invNo = strOr(invMap.get("invoice_no"), "INV-001");
                String partnerName = strOr(invMap.get("partner_name"), "Đối tác");
                Map<String, Object> jeRes = postJournalEntry(
                        invDate,
                        strOr(payload.get("description"), "Hạch toán HĐ " + invNo + " - " + partnerName),
                        (List<Map<String, Object>>) payload.get("lines"),
                        "OUTBOUND".equals(dir) ? "SALES" : "PURCHASE",
                        invNo,
                        null,
                        partnerName,
                        agentName,
                        false
                );
                String pType = "OUTBOUND".equals(dir) ? "CUSTOMER" : "VENDOR";
                Long pid = resolveOrCreatePartner(partnerName, pType, (String) invMap.get("partner_tax_code"));
                String dueDate = invMap.get("due_date") != null ? String.valueOf(invMap.get("due_date"))
                        : LocalDate.parse(invDate, DATE_FMT).plusDays(15).format(DATE_FMT);
                String payMethod = strOr(invMap.get("payment_method"), "BANK_TRANSFER");
                String payStatus = "CASH".equals(payMethod) ? "PAID" : "UNPAID";
                double totalAmt = toDouble(invMap.get("total_amount"));

                Invoice inv = new Invoice();
                inv.setInvoiceNo(invNo);
                inv.setInvoiceSeries(strOr(invMap.get("invoice_series"), "1C26TXX"));
                inv.setInvoiceDate(invDate);
                inv.setDueDate(dueDate);
                inv.setDirection(dir);
                inv.setPartnerId(pid);
                inv.setPartnerName(partnerName);
                inv.setPartnerTaxCode(strOr(invMap.get("partner_tax_code"), ""));
                inv.setSubtotal(toDouble(invMap.get("subtotal")));
                inv.setVatRate(invMap.get("vat_rate") != null ? toDouble(invMap.get("vat_rate")) : 8.0);
                inv.setVatAmount(toDouble(invMap.get("vat_amount")));
                inv.setTotalAmount(totalAmt);
                inv.setPaymentMethod(payMethod);
                inv.setPaymentStatus(payStatus);
                inv.setPaidAmount("PAID".equals(payStatus) ? totalAmt : 0.0);
                inv.setSource(strOr(invMap.get("source"), "OCR"));
                inv.setItemsJson(toJson(invMap.getOrDefault("items", List.of())));
                inv.setJournalEntryId(toLong(jeRes.get("id")));
                inv.setNotes("Số hóa & hạch toán bởi " + agentName);
                inv.setCreatedAt(LocalDateTime.now().format(TS_FMT));
                Invoice savedInv = invoiceRepo.save(inv);
                result.put("journal_entry", jeRes);
                result.put("invoice_id", savedInv.getId());
            }
            case "BANK_RECONCILE" -> {
                String txRef = String.valueOf(payload.get("bank_tx_ref"));
                Long jeId = toLong(payload.get("matched_entry_id"));
                BankTransaction tx = bankRepo.findByTxRef(txRef)
                        .orElseThrow(() -> new AccountingException("Không tìm thấy giao dịch " + txRef));
                tx.setMatchStatus("MATCHED");
                tx.setMatchedEntryId(jeId);
                tx.setConfidenceScore(row.getConfidence());
                tx.setReconciledAt(LocalDateTime.now().format(TS_FMT));
                tx.setReconciledBy(agentName);
                bankRepo.save(tx);
                result.put("bank_tx_ref", txRef);
                result.put("matched_entry_id", jeId);
            }
            case "BANK_CREATE_AND_MATCH" -> {
                String txRef = String.valueOf(payload.get("bank_tx_ref"));
                Long invId = payload.get("matched_invoice_id") != null ? toLong(payload.get("matched_invoice_id")) : null;
                Long pid = payload.get("partner_id") != null ? toLong(payload.get("partner_id")) : null;
                Map<String, Object> jeRes = postJournalEntry(
                        strOr(payload.get("entry_date"), REFERENCE_DATE_STR),
                        String.valueOf(payload.get("description")),
                        (List<Map<String, Object>>) payload.get("lines"),
                        strOr(payload.get("entry_type"), "BANK_PAYMENT"),
                        strOr(payload.get("reference_no"), txRef),
                        pid,
                        (String) payload.get("partner_name"),
                        agentName,
                        false
                );
                BankTransaction tx = bankRepo.findByTxRef(txRef)
                        .orElseThrow(() -> new AccountingException("Không tìm thấy giao dịch " + txRef));
                tx.setMatchStatus("MATCHED");
                tx.setMatchedEntryId(toLong(jeRes.get("id")));
                tx.setMatchedInvoiceId(invId);
                tx.setConfidenceScore(row.getConfidence());
                tx.setReconciledAt(LocalDateTime.now().format(TS_FMT));
                tx.setReconciledBy(agentName);
                bankRepo.save(tx);
                if (invId != null) {
                    invoiceRepo.findById(invId).ifPresent(inv -> {
                        inv.setPaymentStatus("PAID");
                        inv.setPaidAmount(inv.getTotalAmount());
                        invoiceRepo.save(inv);
                    });
                }
                result.put("bank_tx_ref", txRef);
                result.put("journal_entry", jeRes);
                result.put("matched_invoice_id", invId);
            }
            case "DEPRECIATION" -> {
                String period = strOr(payload.get("period"), "2026-12");
                Map<String, Object> jeRes = postJournalEntry(
                        strOr(payload.get("entry_date"), "2026-12-31"),
                        String.valueOf(payload.get("description")),
                        (List<Map<String, Object>>) payload.get("lines"),
                        "DEPRECIATION",
                        "KH-" + period,
                        null,
                        null,
                        agentName,
                        false
                );
                periodRepo.findById(period).ifPresent(fp -> {
                    fp.setDepreciationPosted(true);
                    periodRepo.save(fp);
                });
                result.put("journal_entry", jeRes);
                result.put("period", period);
            }
            case "CLOSING_ENTRIES" -> {
                String period = strOr(payload.get("period"), "2026-12");
                List<Map<String, Object>> posted = new ArrayList<>();
                for (Map<String, Object> spec : (List<Map<String, Object>>) payload.get("entries")) {
                    posted.add(postJournalEntry(
                            strOr(spec.get("entry_date"), "2026-12-31"),
                            String.valueOf(spec.get("description")),
                            (List<Map<String, Object>>) spec.get("lines"),
                            "CLOSING",
                            "KC-" + period,
                            null,
                            null,
                            agentName,
                            true
                    ));
                }
                periodRepo.findById(period).ifPresent(fp -> {
                    fp.setClosingEntriesPosted(true);
                    periodRepo.save(fp);
                });
                result.put("posted_entries", posted);
                result.put("period", period);
            }
            case "ANOMALY_FIX" -> {
                String fixType = String.valueOf(payload.get("fix_type"));
                if ("VOID_DUPLICATE_ENTRY".equals(fixType)) {
                    Long eid = toLong(payload.get("entry_id"));
                    JournalEntry je = entryRepo.findById(eid)
                            .orElseThrow(() -> new AccountingException("Không tìm thấy chứng từ #" + eid));
                    je.setStatus("VOID");
                    entryRepo.save(je);
                    logAudit(reviewer, "USER", "VOID_DUPLICATE_ENTRY", "JOURNAL_ENTRY", String.valueOf(eid), payload);
                    result.put("voided_entry_id", eid);
                } else if ("POST_ADJUSTMENT".equals(fixType)) {
                    result = postJournalEntry(
                            strOr(payload.get("entry_date"), REFERENCE_DATE_STR),
                            String.valueOf(payload.get("description")),
                            (List<Map<String, Object>>) payload.get("lines"),
                            "GENERAL",
                            (String) payload.get("reference_no"),
                            null,
                            null,
                            agentName,
                            false
                    );
                } else {
                    throw new AccountingException("Không hỗ trợ loại xử lý bất thường: " + fixType);
                }
            }
            default -> throw new AccountingException("Loại đề xuất không hợp lệ: " + ptype);
        }

        row.setStatus("APPROVED");
        row.setReviewedAt(LocalDateTime.now().format(TS_FMT));
        row.setReviewedBy(reviewer);
        row.setResultJson(toJson(result));
        proposalRepo.save(row);
        logAudit(reviewer, "USER", "APPROVE_PROPOSAL", "AI_PROPOSAL", String.valueOf(proposalId),
                Map.of("type", ptype, "title", row.getTitle()));

        return Map.of("proposal_id", proposalId, "status", "APPROVED", "result", result);
    }

    @Transactional
    public Map<String, Object> rejectProposal(Long proposalId, String reason, String reviewer) {
        AiProposal row = proposalRepo.findById(proposalId)
                .orElseThrow(() -> new AccountingException("Không tìm thấy đề xuất #" + proposalId + "."));
        if (!"PENDING".equals(row.getStatus())) {
            throw new AccountingException("Đề xuất #" + proposalId + " đã ở trạng thái " + row.getStatus() + ".");
        }
        row.setStatus("REJECTED");
        row.setReviewedAt(LocalDateTime.now().format(TS_FMT));
        row.setReviewedBy(reviewer);
        row.setResultJson(toJson(Map.of("reason", reason == null ? "" : reason)));
        proposalRepo.save(row);
        logAudit(reviewer, "USER", "REJECT_PROPOSAL", "AI_PROPOSAL", String.valueOf(proposalId),
                Map.of("reason", reason == null ? "" : reason));
        return Map.of("proposal_id", proposalId, "status", "REJECTED");
    }

    @Transactional
    public List<AiProposal> buildClosingProposals(String period) {
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        FiscalPeriod fp = periodRepo.findById(p).orElseThrow();
        List<AiProposal> created = new ArrayList<>();

        if (!fp.isDepreciationPosted()) {
            Map<String, Object> deprPayload = new LinkedHashMap<>();
            deprPayload.put("period", p);
            deprPayload.put("entry_date", "2026-12-31");
            deprPayload.put("description", "Trích khấu hao TSCĐ hữu hình & phân bổ CCDC/phần mềm kỳ " + p);
            deprPayload.put("lines", List.of(
                    Map.of("account_code", "6427", "debit", 5_000_000, "credit", 0, "memo", "Khấu hao hệ thống máy trạm & thiết bị T12 (240tr / 48 tháng)"),
                    Map.of("account_code", "2141", "debit", 0, "credit", 5_000_000, "memo", "Tăng hao mòn lũy kế TSCĐ"),
                    Map.of("account_code", "6422", "debit", 3_000_000, "credit", 0, "memo", "Phân bổ bản quyền phần mềm & CCDC T12 (36tr / 12 tháng)"),
                    Map.of("account_code", "242", "debit", 0, "credit", 3_000_000, "memo", "Giảm chi phí trả trước")
            ));
            created.add(createProposal(
                    "DEPRECIATION",
                    "Close Orchestrator (Sage Copilot)",
                    "Trích khấu hao TSCĐ & phân bổ CCDC kỳ " + p + " (8.000.000đ)",
                    "Tự động tính khấu hao tháng 12: 5.000.000đ TSCĐ (TK 2141) + 3.000.000đ phân bổ CCDC (TK 242).",
                    "Căn cứ số dư đầu kỳ TK 211 = 240tr (48 tháng) và TK 242 = 36tr (12 tháng) theo TT200.",
                    deprPayload, 0.97
            ));
        }

        if (!fp.isClosingEntriesPosted()) {
            Map<String, Object> pnl = getIncomeStatement(p);
            List<JournalEntry> posted = entryRepo.findByPeriodAndStatus(p, "POSTED");
            Map<String, double[]> net = new HashMap<>();
            for (JournalEntry je : posted) {
                if (je.isOpening() || je.isClosing()) continue;
                for (JournalLine jl : je.getLines()) {
                    double[] pair = net.computeIfAbsent(jl.getAccountCode(), k -> new double[2]);
                    pair[0] += jl.getDebit();
                    pair[1] += jl.getCredit();
                }
            }

            List<Map<String, Object>> revLines = new ArrayList<>();
            long totalRev = 0;
            List<Map<String, Object>> expLines = new ArrayList<>();
            long totalExp = 0;

            for (var e : net.entrySet()) {
                String code = e.getKey();
                double dr = e.getValue()[0];
                double cr = e.getValue()[1];
                if ((code.startsWith("511") || code.startsWith("515")) && (cr - dr) > 0) {
                    long amt = Math.round(cr - dr);
                    totalRev += amt;
                    revLines.add(Map.of("account_code", code, "debit", amt, "credit", 0, "memo", "Kết chuyển doanh thu TK " + code + " sang 911"));
                } else if ((code.startsWith("632") || code.startsWith("635") || code.startsWith("641") || code.startsWith("642") || code.startsWith("811")) && (dr - cr) > 0) {
                    long amt = Math.round(dr - cr);
                    totalExp += amt;
                    expLines.add(Map.of("account_code", code, "debit", 0, "credit", amt, "memo", "Kết chuyển chi phí TK " + code + " sang 911"));
                }
            }

            List<Map<String, Object>> entriesSpec = new ArrayList<>();
            if (totalRev > 0) {
                revLines.add(Map.of("account_code", "911", "debit", 0, "credit", totalRev, "memo", "Tổng doanh thu kết chuyển sang 911"));
                entriesSpec.add(Map.of("entry_date", "2026-12-31", "description", "Kết chuyển doanh thu sang 911 kỳ " + p, "lines", revLines));
            }
            if (totalExp > 0) {
                expLines.add(0, Map.of("account_code", "911", "debit", totalExp, "credit", 0, "memo", "Tổng chi phí kết chuyển sang 911"));
                entriesSpec.add(Map.of("entry_date", "2026-12-31", "description", "Kết chuyển chi phí sang 911 kỳ " + p, "lines", expLines));
            }

            long ebt = totalRev - totalExp;
            long cit = Math.round(Math.max(ebt, 0L) * 0.20);
            if (cit > 0) {
                entriesSpec.add(Map.of(
                        "entry_date", "2026-12-31",
                        "description", "Ghi nhận thuế TNDN tạm tính 20% kỳ " + p,
                        "lines", List.of(
                                Map.of("account_code", "911", "debit", cit, "credit", 0, "memo", "Chi phí thuế TNDN tạm tính 20%"),
                                Map.of("account_code", "3334", "debit", 0, "credit", cit, "memo", "Thuế TNDN phải nộp")
                        )
                ));
            }
            long netAfterTax = ebt - cit;
            if (Math.abs(netAfterTax) > 0) {
                List<Map<String, Object>> plLines = netAfterTax > 0
                        ? List.of(
                                Map.of("account_code", "911", "debit", netAfterTax, "credit", 0, "memo", "Kết chuyển lãi sau thuế kỳ " + p),
                                Map.of("account_code", "4212", "debit", 0, "credit", netAfterTax, "memo", "Tăng lợi nhuận chưa phân phối năm nay"))
                        : List.of(
                                Map.of("account_code", "4212", "debit", Math.abs(netAfterTax), "credit", 0, "memo", "Kết chuyển lỗ kỳ " + p),
                                Map.of("account_code", "911", "debit", 0, "credit", Math.abs(netAfterTax), "memo", "Kết chuyển lỗ từ 911"));
                entriesSpec.add(Map.of("entry_date", "2026-12-31", "description", "Kết chuyển lãi/lỗ sau thuế sang 4212 kỳ " + p, "lines", plLines));
            }

            if (!entriesSpec.isEmpty()) {
                created.add(createProposal(
                        "CLOSING_ENTRIES",
                        "Close Orchestrator (Sage Copilot)",
                        String.format("Bộ bút toán kết chuyển cuối kỳ %s (LNST: %,dđ)", p, netAfterTax),
                        String.format("Kết chuyển %,dđ doanh thu, %,dđ chi phí, thuế TNDN %,dđ và lợi nhuận sau thuế %,dđ sang TK 4212.",
                                totalRev, totalExp, cit, netAfterTax),
                        "Sinh tự động từ số dư phát sinh thực tế các tài khoản loại 5, 6, 8 trên Sổ cái TT200.",
                        Map.of("period", p, "entries", entriesSpec, "pnl_snapshot", pnl),
                        0.98
                ));
            }
        }
        return created;
    }

    @Transactional
    public Map<String, Object> importBankCsv(String csvText) {
        int inserted = 0;
        int skipped = 0;
        try (BufferedReader br = new BufferedReader(new StringReader(csvText.trim()))) {
            String header = br.readLine();
            if (header == null) return Map.of("inserted", 0, "skipped", 0);
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isBlank()) continue;
                String[] cols = line.split(",", 5);
                if (cols.length < 4) continue;
                String ref = cols[0].trim();
                if (ref.isEmpty()) continue;
                if (bankRepo.existsByTxRef(ref)) {
                    skipped++;
                    continue;
                }
                BankTransaction tx = new BankTransaction();
                tx.setTxRef(ref);
                tx.setTxDate(cols[1].trim().isEmpty() ? REFERENCE_DATE_STR : cols[1].trim());
                tx.setDescription(cols[2].trim());
                tx.setAmount(parseDoubleSafe(cols[3], 0.0));
                tx.setBalanceAfter(cols.length >= 5 ? parseDoubleSafe(cols[4], 0.0) : 0.0);
                tx.setMatchStatus("UNMATCHED");
                bankRepo.save(tx);
                inserted++;
            }
        } catch (Exception e) {
            throw new AccountingException("Lỗi đọc CSV sao kê: " + e.getMessage());
        }
        logAudit("USER", "USER", "IMPORT_BANK_CSV", "BANK_STATEMENT", null, Map.of("inserted", inserted, "skipped", skipped));
        return Map.of("inserted", inserted, "skipped", skipped);
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Map<String, Object> getDashboardSummary(String period) {
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        Map<String, Object> tb = getTrialBalance(p);
        List<Map<String, Object>> items = (List<Map<String, Object>>) tb.get("items");
        Map<String, Map<String, Object>> byCode = items.stream()
                .collect(Collectors.toMap(i -> String.valueOf(i.get("code")), i -> i));

        Map<String, Object> pnl = getIncomeStatement(p);
        Map<String, Object> vat = getVatReport(p);
        Map<String, Object> aging = getAgingReport(REFERENCE_DATE_STR);
        Map<String, Object> anomalies = runAnomalyScan(p);
        Map<String, Object> checklist = getMonthEndChecklist(p);

        long cash111 = byCode.containsKey("1111") ? toLong(byCode.get("1111").get("close_debit")) : 0L;
        long bank112 = byCode.containsKey("1121") ? toLong(byCode.get("1121").get("close_debit")) : 0L;
        long ar131 = byCode.containsKey("131") ? toLong(byCode.get("131").get("close_debit")) : 0L;
        long ap331 = byCode.containsKey("331") ? toLong(byCode.get("331").get("close_credit")) : 0L;

        Map<String, Object> arBuckets = (Map<String, Object>) ((Map<String, Object>) aging.get("receivables")).get("buckets");
        long overdueAr = toLong(arBuckets.get("over_30")) + toLong(arBuckets.get("d16_30")) + toLong(arBuckets.get("d1_15"));

        long pendingProposals = proposalRepo.countByStatus("PENDING");
        long unmatchedBank = bankRepo.countByMatchStatusNot("MATCHED");
        CompanyProfile cp = companyRepo.findById(1L).orElseThrow();

        Map<String, Object> kpis = new LinkedHashMap<>();
        kpis.put("cash_and_bank", cash111 + bank112);
        kpis.put("cash_1111", cash111);
        kpis.put("bank_1121", bank112);
        kpis.put("total_revenue", pnl.get("total_revenue"));
        kpis.put("net_profit", pnl.get("net_profit"));
        kpis.put("gross_margin_pct", pnl.get("gross_margin_pct"));
        kpis.put("receivables_131", ar131);
        kpis.put("payables_331", ap331);
        kpis.put("overdue_ar", overdueAr);
        kpis.put("vat_payable", vat.get("net_vat_payable"));
        kpis.put("pending_proposals", pendingProposals);
        kpis.put("unmatched_bank", unmatchedBank);
        kpis.put("anomaly_count", anomalies.get("total_count"));
        kpis.put("high_anomaly_count", anomalies.get("high_count"));
        kpis.put("close_progress_pct", checklist.get("progress_pct"));
        kpis.put("is_balanced", tb.get("is_balanced"));

        Map<String, Object> chart = new LinkedHashMap<>();
        chart.put("revenue_goods", pnl.get("revenue_goods"));
        chart.put("revenue_services", pnl.get("revenue_services"));
        chart.put("cogs", pnl.get("cogs"));
        chart.put("selling_expense", pnl.get("selling_expense"));
        chart.put("admin_expense", pnl.get("admin_expense"));
        chart.put("net_profit", Math.max(toLong(pnl.get("net_profit")), 0L));

        List<Map<String, Object>> topAnomalies = ((List<Map<String, Object>>) anomalies.get("anomalies"))
                .stream().limit(4).toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("company", toCompanyMap(cp));
        out.put("period", p);
        out.put("kpis", kpis);
        out.put("chart_breakdown", chart);
        out.put("top_anomalies", topAnomalies);
        out.put("checklist", checklist);
        return out;
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Map<String, Object> draftCollectionReminder(String partnerKeyword, String toneArg) {
        Map<String, Object> aging = getAgingReport(REFERENCE_DATE_STR);
        List<Map<String, Object>> items = (List<Map<String, Object>>) ((Map<String, Object>) aging.get("receivables")).get("items");
        String kw = partnerKeyword == null ? "" : partnerKeyword.trim().toLowerCase();
        Map<String, Object> target = null;
        if (!kw.isEmpty()) {
            for (Map<String, Object> it : items) {
                if (String.valueOf(it.get("partner_name")).toLowerCase().contains(kw)
                        || String.valueOf(it.get("invoice_no")).toLowerCase().contains(kw)) {
                    target = it;
                    break;
                }
            }
        }
        if (target == null && !items.isEmpty()) {
            target = items.stream().max(Comparator.comparingLong(x -> toLong(x.get("days_overdue")))).orElse(null);
        }
        if (target == null) {
            return Map.of("message", "Hiện không có công nợ phải thu quá hạn cần nhắc.");
        }
        long days = toLong(target.get("days_overdue"));
        String tone = (toneArg != null && !toneArg.isBlank()) ? toneArg.toUpperCase() : (days > 30 ? "URGENT" : "POLITE");
        String subject;
        String body;
        if ("URGENT".equals(tone)) {
            subject = String.format("[KHẨN] Thông báo đối chiếu & thanh toán công nợ quá hạn %d ngày - HĐ %s", days, target.get("invoice_no"));
            body = String.format(
                    "Kính gửi Phòng Kế toán — %s,\n\n"
                    + "Công ty TNHH Thương mại & Công nghệ Minh Tâm xin trân trọng thông báo khoản công nợ theo Hóa đơn số %s "
                    + "(ngày %s, hạn thanh toán %s) với số tiền còn lại %,d VNĐ hiện đã quá hạn %d ngày.\n\n"
                    + "Kính đề nghị Quý Công ty sắp xếp thanh toán trước ngày 22/12/2026 vào tài khoản Vietcombank 0011004567890 "
                    + "(Công ty TNHH TM & CN Minh Tâm) hoặc phản hồi xác nhận lịch thanh toán để hai bên hoàn tất đối chiếu khóa sổ cuối năm.\n\n"
                    + "Trân trọng,\nPhòng Kế toán — Công ty TNHH TM & CN Minh Tâm.",
                    target.get("partner_name"), target.get("invoice_no"), target.get("invoice_date"),
                    target.get("due_date"), toLong(target.get("remaining_amount")), days
            );
        } else {
            subject = String.format("Nhắc nhẹ thanh toán Hóa đơn %s — Công ty Minh Tâm", target.get("invoice_no"));
            body = String.format(
                    "Chào anh/chị Phòng Kế toán %s,\n\n"
                    + "Bên em xin gửi thông báo nhắc nhẹ về Hóa đơn %s trị giá %,d VNĐ (hạn thanh toán %s). "
                    + "Rất mong anh/chị kiểm tra và sắp xếp chuyển khoản giúp bên em trong tuần này ạ.\n\n"
                    + "Nếu bên mình đã thanh toán rồi, vui lòng gửi giúp em ủy nhiệm chi để hệ thống tự động đối chiếu.\nCảm ơn anh/chị nhiều!",
                    target.get("partner_name"), target.get("invoice_no"), toLong(target.get("remaining_amount")), target.get("due_date")
            );
        }
        return Map.of("target", target, "tone", tone, "email_subject", subject, "email_body", body);
    }

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public long getAccountDebitClosing(String period, String accountCode) {
        Map<String, Object> tb = getTrialBalance(period);
        return ((List<Map<String, Object>>) tb.get("items")).stream()
                .filter(i -> accountCode.equals(i.get("code")))
                .mapToLong(i -> toLong(i.get("close_debit"))).findFirst().orElse(0L);
    }

    public Map<String, Object> toCompanyMap(CompanyProfile cp) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", cp.getId());
        m.put("name", cp.getName());
        m.put("tax_code", cp.getTaxCode());
        m.put("address", cp.getAddress());
        m.put("accounting_standard", cp.getAccountingStandard());
        m.put("currency", cp.getCurrency());
        m.put("current_period", cp.getCurrentPeriod());
        m.put("expense_limit_entertainment", cp.getExpenseLimitEntertainment());
        m.put("cash_vat_threshold", cp.getCashVatThreshold());
        return m;
    }

    public Map<String, Object> toProposalDto(AiProposal p) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("id", p.getId());
        d.put("proposal_type", p.getProposalType());
        d.put("agent_name", p.getAgentName());
        d.put("title", p.getTitle());
        d.put("summary", p.getSummary());
        d.put("reasoning", p.getReasoning());
        d.put("confidence", p.getConfidence());
        d.put("payload_json", p.getPayloadJson());
        d.put("payload", parseJsonMap(p.getPayloadJson()));
        d.put("status", p.getStatus());
        d.put("created_at", p.getCreatedAt());
        d.put("reviewed_at", p.getReviewedAt());
        d.put("reviewed_by", p.getReviewedBy());
        d.put("result", p.getResultJson() != null ? parseJsonMap(p.getResultJson()) : null);
        return d;
    }

    public String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    public Map<String, Object> parseJsonMap(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }

    public List<Map<String, Object>> parseJsonList(String json) {
        if (json == null || json.isBlank()) return new ArrayList<>();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    public static double toDouble(Object v) {
        if (v == null) return 0.0;
        if (v instanceof Number n) return n.doubleValue();
        try { return Double.parseDouble(String.valueOf(v)); } catch (Exception e) { return 0.0; }
    }

    public static long toLong(Object v) {
        if (v == null) return 0L;
        if (v instanceof Number n) return Math.round(n.doubleValue());
        try { return Math.round(Double.parseDouble(String.valueOf(v))); } catch (Exception e) { return 0L; }
    }

    private static String strOr(Object v, String def) {
        if (v == null) return def;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? def : s;
    }

    private static double parseDoubleSafe(String s, double def) {
        try { return Double.parseDouble(s.trim()); } catch (Exception e) { return def; }
    }
}
