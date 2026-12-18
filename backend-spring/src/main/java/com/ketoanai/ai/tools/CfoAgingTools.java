package com.ketoanai.ai.tools;

import com.ketoanai.ai.AgentTraceContext;
import com.ketoanai.service.AccountingService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class CfoAgingTools {

    private static final String CFO_AGENT = "CFO & AR/AP Agent (Intuit Finance AI)";
    private static final String AR_AGENT = "CFO & AR/AP Agent (Intuit Payments AI)";
    private final AccountingService accountingService;

    public CfoAgingTools(AccountingService accountingService) {
        this.accountingService = accountingService;
    }

    @Tool(description = "Lấy tổng quan tài chính & KPI tháng hiện tại: tiền mặt (1111), ngân hàng (1121), doanh thu, lợi nhuận thuần, công nợ phải thu/phải trả, thuế GTGT, số đề xuất chờ duyệt và số cảnh báo bất thường.")
    @SuppressWarnings("unchecked")
    public Map<String, Object> get_financial_overview(
            @ToolParam(description = "Kỳ kế toán dạng YYYY-MM, mặc định 2026-12", required = false) String period
    ) {
        long t0 = System.currentTimeMillis();
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        Map<String, Object> data = accountingService.getDashboardSummary(p);
        Map<String, Object> k = (Map<String, Object>) data.get("kpis");
        String summary = String.format("Tiền & NH: %,dđ | Doanh thu: %,dđ | LNST: %,dđ | %s cảnh báo",
                AccountingService.toLong(k.get("cash_and_bank")),
                AccountingService.toLong(k.get("total_revenue")),
                AccountingService.toLong(k.get("net_profit")),
                k.get("anomaly_count"));
        AgentTraceContext.record("get_financial_overview", CFO_AGENT, Map.of("period", p),
                System.currentTimeMillis() - t0, summary, null);
        return data;
    }

    @Tool(description = "Lấy Báo cáo Kết quả Kinh doanh (P&L) chuẩn TT200: doanh thu bán hàng & dịch vụ, giá vốn, lãi gộp, chi phí bán hàng/QLDN, lợi nhuận trước thuế, thuế TNDN tạm tính 20%, lợi nhuận sau thuế.")
    public Map<String, Object> get_income_statement(
            @ToolParam(description = "Kỳ kế toán dạng YYYY-MM, mặc định 2026-12", required = false) String period
    ) {
        long t0 = System.currentTimeMillis();
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        Map<String, Object> data = accountingService.getIncomeStatement(p);
        String summary = String.format("KQKD %s: DT %,dđ, Lãi gộp %,dđ (%s%%), LNST %,dđ",
                p,
                AccountingService.toLong(data.get("total_revenue")),
                AccountingService.toLong(data.get("gross_profit")),
                data.get("gross_margin_pct"),
                AccountingService.toLong(data.get("net_profit")));
        AgentTraceContext.record("get_income_statement", CFO_AGENT, Map.of("period", p),
                System.currentTimeMillis() - t0, summary, null);
        return data;
    }

    @Tool(description = "Lấy Báo cáo Tuổi nợ Phải thu khách hàng (131) và Phải trả nhà cung cấp (331), chia nhóm Trong hạn, Quá hạn 1-15 ngày, 16-30 ngày và >30 ngày.")
    @SuppressWarnings("unchecked")
    public Map<String, Object> get_aging_report() {
        long t0 = System.currentTimeMillis();
        Map<String, Object> data = accountingService.getAgingReport(AccountingService.REFERENCE_DATE_STR);
        Map<String, Object> rec = (Map<String, Object>) data.get("receivables");
        Map<String, Object> buckets = (Map<String, Object>) rec.get("buckets");
        int itemCount = ((java.util.List<?>) rec.get("items")).size();
        String summary = String.format("Phải thu: %,dđ (%d HĐ) | Quá hạn >30 ngày: %,dđ",
                AccountingService.toLong(rec.get("total")), itemCount, AccountingService.toLong(buckets.get("over_30")));
        AgentTraceContext.record("get_aging_report", AR_AGENT, Map.of(),
                System.currentTimeMillis() - t0, summary, null);
        return data;
    }

    @Tool(description = "Soạn sẵn mẫu Email & tin nhắn Zalo nhắc công nợ cá nhân hóa theo mức độ quá hạn của khách hàng (giống Intuit Payments AI).")
    @SuppressWarnings("unchecked")
    public Map<String, Object> draft_collection_reminder(
            @ToolParam(description = "Tên hoặc một phần tên khách hàng cần nhắc nợ (bỏ trống để lấy khách quá hạn lâu nhất)", required = false) String partner_keyword,
            @ToolParam(description = "POLITE (nhẹ nhàng), FIRM (nhấn mạnh), hoặc URGENT (cảnh báo nghiêm trọng)", required = false) String tone
    ) {
        long t0 = System.currentTimeMillis();
        Map<String, Object> data = accountingService.draftCollectionReminder(partner_keyword, tone);
        String summary = "Không có công nợ quá hạn.";
        if (data.containsKey("target")) {
            Map<String, Object> t = (Map<String, Object>) data.get("target");
            summary = String.format("Đã soạn mẫu nhắc nợ (%s) cho %s (%,dđ).",
                    data.get("tone"), t.get("partner_name"), AccountingService.toLong(t.get("remaining_amount")));
        }
        AgentTraceContext.record("draft_collection_reminder", AR_AGENT,
                Map.of("partner_keyword", partner_keyword == null ? "" : partner_keyword),
                System.currentTimeMillis() - t0, summary, null);
        return data;
    }
}
