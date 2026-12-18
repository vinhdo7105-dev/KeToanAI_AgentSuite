package com.ketoanai.ai.tools;

import com.ketoanai.ai.AgentTraceContext;
import com.ketoanai.entity.AiProposal;
import com.ketoanai.repository.InvoiceRepository;
import com.ketoanai.service.AccountingService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
public class InvoiceTaxTools {

    private static final String AGENT_NAME = "Invoice & Tax Agent (MISA AVA)";
    private final AccountingService accountingService;
    private final InvoiceRepository invoiceRepo;

    public InvoiceTaxTools(AccountingService accountingService, InvoiceRepository invoiceRepo) {
        this.accountingService = accountingService;
        this.invoiceRepo = invoiceRepo;
    }

    @Tool(description = "Tra cứu nhanh mặt hàng/dịch vụ có thuộc diện giảm thuế GTGT xuống 8% hay giữ nguyên 10% theo chính sách thuế Việt Nam (MISA AVA).")
    public Map<String, Object> check_vat_reduction_policy(
            @ToolParam(description = "Tên hàng hóa hoặc dịch vụ cần tra cứu thuế suất") String item_description
    ) {
        long t0 = System.currentTimeMillis();
        Map<String, Object> data = accountingService.checkVatReductionPolicy(item_description);
        String summary = String.format("Đề xuất thuế suất %.0f%% (%s)",
                ((Number) data.get("recommended_vat_rate")).doubleValue(),
                Boolean.TRUE.equals(data.get("eligible_for_8pct")) ? "Giảm 8%" : "Giữ 10%");
        AgentTraceContext.record("check_vat_reduction_policy", AGENT_NAME,
                Map.of("item_description", item_description == null ? "" : item_description),
                System.currentTimeMillis() - t0, summary, null);
        return data;
    }

    @Tool(description = "Lấy tổng hợp Thuế GTGT đầu vào được khấu trừ (TK 1331) so với Thuế GTGT đầu ra (TK 33311) và hóa đơn chi tiền mặt >= 20tr rủi ro thuế.")
    public Map<String, Object> get_vat_report(
            @ToolParam(description = "Kỳ kế toán dạng YYYY-MM, mặc định 2026-12", required = false) String period
    ) {
        long t0 = System.currentTimeMillis();
        String p = (period == null || period.isBlank()) ? "2026-12" : period;
        Map<String, Object> data = accountingService.getVatReport(p);
        String summary = String.format("VAT đầu vào (1331): %,dđ | Đầu ra (33311): %,dđ | Phải nộp: %,dđ",
                AccountingService.toLong(data.get("input_vat_1331")),
                AccountingService.toLong(data.get("output_vat_33311")),
                AccountingService.toLong(data.get("net_vat_payable")));
        AgentTraceContext.record("get_vat_report", AGENT_NAME, Map.of("period", p),
                System.currentTimeMillis() - t0, summary, null);
        return data;
    }

    @Tool(description = "Lập ĐỀ XUẤT ghi nhận hóa đơn (INBOUND hoặc OUTBOUND) kèm bút toán hạch toán TT200 tự động đưa vào hàng chờ duyệt.")
    public Map<String, Object> propose_invoice_booking(
            @ToolParam(description = "Số hóa đơn") String invoice_no,
            @ToolParam(description = "Ngày hóa đơn YYYY-MM-DD", required = false) String invoice_date,
            @ToolParam(description = "INBOUND (mua vào) hoặc OUTBOUND (bán ra)", required = false) String direction,
            @ToolParam(description = "Tên đối tác") String partner_name,
            @ToolParam(description = "Mã số thuế đối tác", required = false) String partner_tax_code,
            @ToolParam(description = "Tiền hàng chưa thuế GTGT (VNĐ)") double subtotal,
            @ToolParam(description = "Thuế suất GTGT (0, 5, 8 hoặc 10)") double vat_rate,
            @ToolParam(description = "BANK_TRANSFER hoặc CASH", required = false) String payment_method,
            @ToolParam(description = "Mã TK hạch toán chính (vd 1561, 6427, 6422, 641, 5111, 5113)") String expense_or_asset_account,
            @ToolParam(description = "Diễn giải nghiệp vụ", required = false) String description
    ) {
        long t0 = System.currentTimeMillis();
        String dir = (direction == null || direction.isBlank()) ? "INBOUND" : direction.toUpperCase();
        long sub = Math.round(subtotal);
        long vatAmt = Math.round(sub * vat_rate / 100.0);
        long total = sub + vatAmt;
        String payMethod = (payment_method == null || payment_method.isBlank()) ? "BANK_TRANSFER" : payment_method.toUpperCase();
        String mainAcc = (expense_or_asset_account == null || expense_or_asset_account.isBlank())
                ? ("OUTBOUND".equals(dir) ? "5111" : "6427") : expense_or_asset_account.trim();
        String desc = (description == null || description.isBlank())
                ? "Hạch toán hóa đơn " + invoice_no + " - " + partner_name : description;

        List<Map<String, Object>> lines = new ArrayList<>();
        if ("INBOUND".equals(dir)) {
            String creditAcc = "CASH".equals(payMethod) ? "1111" : "331";
            lines.add(Map.of("account_code", mainAcc, "debit", sub, "credit", 0, "memo", desc));
            if (vatAmt > 0) {
                lines.add(Map.of("account_code", "1331", "debit", vatAmt, "credit", 0,
                        "memo", String.format("Thuế GTGT đầu vào %.0f%% HĐ %s", vat_rate, invoice_no)));
            }
            lines.add(Map.of("account_code", creditAcc, "debit", 0, "credit", total, "memo", "Thanh toán / Phải trả " + partner_name));
        } else {
            String debitAcc = "CASH".equals(payMethod) ? "1111" : "131";
            lines.add(Map.of("account_code", debitAcc, "debit", total, "credit", 0, "memo", "Phải thu / Thu tiền " + partner_name));
            lines.add(Map.of("account_code", mainAcc, "debit", 0, "credit", sub, "memo", desc));
            if (vatAmt > 0) {
                lines.add(Map.of("account_code", "33311", "debit", 0, "credit", vatAmt,
                        "memo", String.format("Thuế GTGT đầu ra %.0f%% HĐ %s", vat_rate, invoice_no)));
            }
        }

        List<String> warnings = new ArrayList<>();
        if ("INBOUND".equals(dir) && "CASH".equals(payMethod) && total >= 20_000_000L) {
            warnings.add("CẢNH BÁO THUẾ: Hóa đơn thanh toán tiền mặt >= 20 triệu đồng, có nguy cơ không được khấu trừ VAT đầu vào!");
        }
        if (!invoiceRepo.findByInvoiceNoAndPartnerName(invoice_no, partner_name).isEmpty()) {
            warnings.add("CẢNH BÁO TRÙNG LẶP: Số hóa đơn " + invoice_no + " của " + partner_name + " đã tồn tại trong hệ thống!");
        }

        Map<String, Object> invObj = new LinkedHashMap<>();
        invObj.put("invoice_no", invoice_no);
        invObj.put("invoice_date", (invoice_date == null || invoice_date.isBlank()) ? AccountingService.REFERENCE_DATE_STR : invoice_date);
        invObj.put("direction", dir);
        invObj.put("partner_name", partner_name);
        invObj.put("partner_tax_code", partner_tax_code == null ? "" : partner_tax_code);
        invObj.put("subtotal", sub);
        invObj.put("vat_rate", vat_rate);
        invObj.put("vat_amount", vatAmt);
        invObj.put("total_amount", total);
        invObj.put("payment_method", payMethod);
        invObj.put("source", "MANUAL");

        AiProposal prop = accountingService.createProposal(
                "INVOICE_BOOKING",
                AGENT_NAME,
                String.format("Hạch toán hóa đơn %s — %s (%,dđ)", invoice_no, partner_name, total),
                String.format("Đề xuất ghi nhận hóa đơn %s %s (Tiền hàng %,dđ + VAT %.0f%% %,dđ = %,dđ).", dir, invoice_no, sub, vat_rate, vatAmt, total),
                warnings.isEmpty() ? ("Định khoản chuẩn TT200 tự động vào TK " + mainAcc + ", kiểm tra không trùng lặp.") : String.join(" ", warnings),
                Map.of("description", desc, "invoice", invObj, "lines", lines),
                warnings.isEmpty() ? 0.94 : 0.72
        );

        Map<String, Object> res = Map.of("proposal_id", prop.getId(), "warnings", warnings, "total_amount", total, "lines", lines);
        AgentTraceContext.record("propose_invoice_booking", AGENT_NAME,
                Map.of("invoice_no", invoice_no, "total_amount", total),
                System.currentTimeMillis() - t0,
                String.format("Đã lập đề xuất hóa đơn #%d (%,dđ).", prop.getId(), total), prop.getId());
        return res;
    }
}
