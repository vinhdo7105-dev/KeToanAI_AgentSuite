package com.ketoanai.ai.tools;

import com.ketoanai.ai.AgentTraceContext;
import com.ketoanai.entity.AiProposal;
import com.ketoanai.entity.JournalEntry;
import com.ketoanai.entity.Partner;
import com.ketoanai.exception.AccountingException;
import com.ketoanai.repository.JournalEntryRepository;
import com.ketoanai.repository.PartnerRepository;
import com.ketoanai.service.AccountingService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

@Component
public class BookkeepingTools {

    private static final String AGENT_NAME = "Bookkeeping Agent (Intuit Assist)";
    private final AccountingService accountingService;
    private final JournalEntryRepository entryRepo;
    private final PartnerRepository partnerRepo;

    public BookkeepingTools(AccountingService accountingService, JournalEntryRepository entryRepo, PartnerRepository partnerRepo) {
        this.accountingService = accountingService;
        this.entryRepo = entryRepo;
        this.partnerRepo = partnerRepo;
    }

    public record JournalLineInput(
            @ToolParam(description = "Mã TK TT200 hợp lệ (vd 6427, 1331, 1111, 1121, 1561, 331, 131, 5111, 33311)") String account_code,
            @ToolParam(description = "Số tiền phát sinh Nợ (0 nếu là dòng Có)") double debit,
            @ToolParam(description = "Số tiền phát sinh Có (0 nếu là dòng Nợ)") double credit,
            @ToolParam(description = "Diễn giải dòng định khoản", required = false) String memo
    ) {}

    @Tool(description = "Lấy Bảng Cân đối phát sinh tài khoản chuẩn Thông tư 200 (số dư đầu kỳ, phát sinh Nợ/Có, số dư cuối kỳ và trạng thái cân đối).")
    public Map<String, Object> get_trial_balance(
            @ToolParam(description = "Kỳ kế toán dạng YYYY-MM, mặc định 2026-12", required = false) String period
    ) {
        long t0 = System.currentTimeMillis();
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        Map<String, Object> data = accountingService.getTrialBalance(p);
        @SuppressWarnings("unchecked")
        int cnt = ((List<?>) data.get("items")).size();
        String summary = String.format("Cân đối phát sinh %s: %d TK, Cân bằng=%s", p, cnt, data.get("is_balanced"));
        AgentTraceContext.record("get_trial_balance", AGENT_NAME, Map.of("period", p),
                System.currentTimeMillis() - t0, summary, null);
        return data;
    }

    @Tool(description = "Tra cứu danh sách chứng từ & bút toán trên Sổ cái theo từ khóa diễn giải, số hóa đơn, hoặc mã tài khoản TT200.")
    public Map<String, Object> search_journal_entries(
            @ToolParam(description = "Từ khóa tìm kiếm trong diễn giải, số chứng từ hoặc tên đối tác", required = false) String keyword,
            @ToolParam(description = "Lọc theo mã tài khoản TT200 (vd 1111, 1121, 6427, 131)", required = false) String account_code,
            @ToolParam(description = "Số lượng bản ghi tối đa (mặc định 15)", required = false) Integer limit
    ) {
        long t0 = System.currentTimeMillis();
        String kw = keyword == null ? "" : keyword.trim().toLowerCase();
        String acc = account_code == null ? "" : account_code.trim();
        int lim = (limit != null && limit > 0) ? limit : 15;

        Map<Long, String> partnerNames = partnerRepo.findAll().stream()
                .collect(Collectors.toMap(Partner::getId, Partner::getName));

        List<Map<String, Object>> matched = new ArrayList<>();
        for (JournalEntry je : entryRepo.findByStatusOrderByEntryDateDescIdDesc("POSTED")) {
            String pName = je.getPartnerId() != null ? partnerNames.getOrDefault(je.getPartnerId(), "") : "";
            if (!kw.isEmpty()) {
                String hay = (je.getDescription() + " " + je.getEntryNo() + " "
                        + (je.getReferenceNo() == null ? "" : je.getReferenceNo()) + " " + pName).toLowerCase();
                if (!hay.contains(kw)) continue;
            }
            if (!acc.isEmpty() && je.getLines().stream().noneMatch(l -> acc.equals(l.getAccountCode()))) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", je.getId());
            m.put("entry_no", je.getEntryNo());
            m.put("entry_date", je.getEntryDate());
            m.put("entry_type", je.getEntryType());
            m.put("description", je.getDescription());
            m.put("reference_no", je.getReferenceNo());
            m.put("partner_name", pName);
            m.put("lines", je.getLines().stream().map(l -> Map.of(
                    "account_code", l.getAccountCode(),
                    "debit", l.getDebit(),
                    "credit", l.getCredit(),
                    "memo", l.getMemo() == null ? "" : l.getMemo()
            )).toList());
            matched.add(m);
            if (matched.size() >= lim) break;
        }
        Map<String, Object> res = Map.of("count", matched.size(), "entries", matched);
        AgentTraceContext.record("search_journal_entries", AGENT_NAME,
                Map.of("keyword", kw, "account_code", acc),
                System.currentTimeMillis() - t0, "Tìm thấy " + matched.size() + " chứng từ khớp điều kiện.", null);
        return res;
    }

    @Tool(description = "Tạo ĐỀ XUẤT bút toán kế toán kép (Nợ/Có cân đối) đưa vào Hàng chờ Duyệt (Human-in-the-Loop) để kế toán xem và duyệt 1-click trước khi ghi sổ chính thức.")
    public Map<String, Object> propose_journal_entry(
            @ToolParam(description = "Tiêu đề ngắn gọn của đề xuất") String title,
            @ToolParam(description = "Ngày chứng từ YYYY-MM-DD (mặc định 2026-12-18)", required = false) String entry_date,
            @ToolParam(description = "GENERAL, EXPENSE, CASH_PAYMENT, BANK_PAYMENT, BANK_RECEIPT, PURCHASE, SALES, PAYROLL", required = false) String entry_type,
            @ToolParam(description = "Diễn giải nghiệp vụ kế toán đầy đủ") String description,
            @ToolParam(description = "Số hóa đơn hoặc số chứng từ tham chiếu", required = false) String reference_no,
            @ToolParam(description = "Tên khách hàng hoặc nhà cung cấp", required = false) String partner_name,
            @ToolParam(description = "Giải thích ngắn vì sao chọn các tài khoản TT200 này", required = false) String reasoning,
            @ToolParam(description = "Các dòng định khoản Nợ/Có sao cho Tổng Nợ == Tổng Có") List<JournalLineInput> lines
    ) {
        long t0 = System.currentTimeMillis();
        if (lines == null || lines.isEmpty()) {
            throw new AccountingException("Đề xuất bút toán phải có danh sách các dòng Nợ/Có.");
        }
        double drSum = lines.stream().mapToDouble(JournalLineInput::debit).sum();
        double crSum = lines.stream().mapToDouble(JournalLineInput::credit).sum();
        if (Math.abs(drSum - crSum) > 1.0) {
            throw new AccountingException(String.format("Đề xuất bút toán chưa cân đối: Nợ=%,.0f ≠ Có=%,.0f", drSum, crSum));
        }

        List<Map<String, Object>> lineMaps = lines.stream().map(l -> {
            Map<String, Object> lm = new LinkedHashMap<>();
            lm.put("account_code", l.account_code());
            lm.put("debit", l.debit());
            lm.put("credit", l.credit());
            lm.put("memo", l.memo() != null ? l.memo() : description);
            return lm;
        }).toList();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("entry_date", (entry_date == null || entry_date.isBlank()) ? AccountingService.REFERENCE_DATE_STR : entry_date);
        payload.put("entry_type", (entry_type == null || entry_type.isBlank()) ? "GENERAL" : entry_type);
        payload.put("description", description != null ? description : title);
        payload.put("reference_no", reference_no);
        payload.put("partner_name", partner_name);
        payload.put("lines", lineMaps);

        AiProposal prop = accountingService.createProposal(
                "JOURNAL_ENTRY",
                "Bookkeeping Agent (MISA AVA)",
                (title == null || title.isBlank()) ? "Đề xuất hạch toán mới" : title,
                String.format("%s — Tổng giá trị %,dđ (%d dòng Nợ/Có).", payload.get("description"), Math.round(drSum), lineMaps.size()),
                (reasoning == null || reasoning.isBlank()) ? "Đề xuất định khoản tự động chuẩn TT200 bởi Bookkeeping Agent." : reasoning,
                payload,
                0.95
        );

        Map<String, Object> res = Map.of("proposal_id", prop.getId(), "status", "PENDING", "total_amount", Math.round(drSum), "lines", lineMaps);
        AgentTraceContext.record("propose_journal_entry", "Bookkeeping Agent (MISA AVA)",
                Map.of("title", prop.getTitle(), "total_amount", Math.round(drSum)),
                System.currentTimeMillis() - t0,
                String.format("Đã tạo Đề xuất duyệt #%d (%,dđ) — chờ kế toán duyệt 1-click.", prop.getId(), Math.round(drSum)),
                prop.getId());
        return res;
    }
}
