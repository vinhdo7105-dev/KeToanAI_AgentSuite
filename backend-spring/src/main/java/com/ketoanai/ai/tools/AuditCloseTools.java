package com.ketoanai.ai.tools;

import com.ketoanai.ai.AgentTraceContext;
import com.ketoanai.entity.AiProposal;
import com.ketoanai.service.AccountingService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class AuditCloseTools {

    private static final String AGENT_NAME = "Audit & Close Agent (Sage Copilot)";
    private final AccountingService accountingService;

    public AuditCloseTools(AccountingService accountingService) {
        this.accountingService = accountingService;
    }

    @Tool(description = "Chạy Audit Agent (giống Sage Copilot) quét toàn bộ sổ cái & hóa đơn phát hiện 6 nhóm bất thường: trùng hóa đơn, chi tiền mặt >= 20tr rủi ro VAT, chi vượt định mức, công nợ quá hạn >30 ngày, lệch sao kê ngân hàng, thiếu khấu hao.")
    public Map<String, Object> scan_ledger_anomalies(
            @ToolParam(description = "Kỳ kế toán dạng YYYY-MM, mặc định 2026-12", required = false) String period
    ) {
        long t0 = System.currentTimeMillis();
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        Map<String, Object> data = accountingService.runAnomalyScan(p);
        String summary = String.format("Phát hiện %s bất thường (%s mức Cao, %s Trung bình, %s Thấp).",
                data.get("total_count"), data.get("high_count"), data.get("medium_count"), data.get("low_count"));
        AgentTraceContext.record("scan_ledger_anomalies", AGENT_NAME, Map.of("period", p),
                System.currentTimeMillis() - t0, summary, null);
        return data;
    }

    @Tool(description = "Xem tiến độ 6 bước Checklist Khóa sổ cuối kỳ (Month-End Close) để biết còn hạng mục nào cần hoàn thiện trước khi khóa sổ.")
    public Map<String, Object> get_month_end_checklist(
            @ToolParam(description = "Kỳ kế toán YYYY-MM, mặc định 2026-12", required = false) String period
    ) {
        long t0 = System.currentTimeMillis();
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        Map<String, Object> data = accountingService.getMonthEndChecklist(p);
        String summary = String.format("Tiến độ khóa sổ %s: %s/%s bước (%s%%).",
                p, data.get("completed_steps"), data.get("total_steps"), data.get("progress_pct"));
        AgentTraceContext.record("get_month_end_checklist", AGENT_NAME, Map.of("period", p),
                System.currentTimeMillis() - t0, summary, null);
        return data;
    }

    @Tool(description = "Tự động tạo đề xuất bút toán trích khấu hao TSCĐ/phân bổ CCDC và bộ bút toán kết chuyển Doanh thu/Chi phí sang TK 911 -> 4212 cho kỳ kế toán.")
    public Map<String, Object> propose_period_closing_entries(
            @ToolParam(description = "Kỳ kế toán YYYY-MM, mặc định 2026-12", required = false) String period
    ) {
        long t0 = System.currentTimeMillis();
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        List<AiProposal> props = accountingService.buildClosingProposals(p);
        Long firstId = props.isEmpty() ? null : props.get(0).getId();
        Map<String, Object> data = Map.of(
                "created_count", props.size(),
                "proposals", props.stream().map(pr -> Map.of("id", pr.getId(), "title", pr.getTitle())).toList()
        );
        String summary = props.isEmpty()
                ? "Các bút toán khấu hao & kết chuyển kỳ này đã được hạch toán trước đó."
                : "Đã tạo " + props.size() + " đề xuất bút toán khóa sổ (khấu hao/kết chuyển 911 -> 4212).";
        AgentTraceContext.record("propose_period_closing_entries", AGENT_NAME, Map.of("period", p),
                System.currentTimeMillis() - t0, summary, firstId);
        return data;
    }
}
