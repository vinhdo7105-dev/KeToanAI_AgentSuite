package com.ketoanai.ai.tools;

import com.ketoanai.ai.AgentTraceContext;
import com.ketoanai.entity.AiProposal;
import com.ketoanai.entity.BankTransaction;
import com.ketoanai.exception.AccountingException;
import com.ketoanai.repository.BankTransactionRepository;
import com.ketoanai.service.AccountingService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
public class BankReconcileTools {

    private static final String AGENT_NAME = "Bank Reconcile Agent (Xero JAX)";
    private final AccountingService accountingService;
    private final BankTransactionRepository bankRepo;

    public BankReconcileTools(AccountingService accountingService, BankTransactionRepository bankRepo) {
        this.accountingService = accountingService;
        this.bankRepo = bankRepo;
    }

    @Tool(description = "Chạy Bank Reconcile Agent (giống Xero JAX) để quét toàn bộ dòng sao kê ngân hàng chưa khớp, tự động tìm chứng từ/hóa đơn/quy tắc tương ứng kèm điểm tin cậy %.")
    public Map<String, Object> run_bank_reconciliation() {
        long t0 = System.currentTimeMillis();
        Map<String, Object> data = accountingService.runBankReconciliationMatch();
        String summary = String.format("Đã quét %s dòng sao kê chưa khớp, đề xuất khớp tự động %s giao dịch.",
                data.get("scanned_count"), data.get("suggested_count"));
        AgentTraceContext.record("run_bank_reconciliation", AGENT_NAME, Map.of(),
                System.currentTimeMillis() - t0, summary, null);
        return data;
    }

    @Tool(description = "Tạo đề xuất duyệt để khớp 1 dòng sao kê ngân hàng cụ thể (theo tx_ref) dựa trên gợi ý đã phân tích.")
    @SuppressWarnings("unchecked")
    public Map<String, Object> propose_bank_match_or_entry(
            @ToolParam(description = "Mã giao dịch sao kê (vd VCB-2612-003, VCB-2612-005)") String tx_ref
    ) {
        long t0 = System.currentTimeMillis();
        BankTransaction tx = bankRepo.findByTxRef(tx_ref)
                .orElseThrow(() -> new AccountingException("Không tìm thấy giao dịch sao kê " + tx_ref + "."));
        if (tx.getSuggestedActionJson() == null || tx.getSuggestedActionJson().isBlank()) {
            accountingService.runBankReconciliationMatch();
            tx = bankRepo.findByTxRef(tx_ref).orElseThrow();
        }
        if (tx.getSuggestedActionJson() == null || tx.getSuggestedActionJson().isBlank()) {
            throw new AccountingException("Chưa có gợi ý khớp tự động cho " + tx_ref + ".");
        }

        Map<String, Object> sug = accountingService.parseJsonMap(tx.getSuggestedActionJson());
        String actionType = String.valueOf(sug.get("action_type"));
        List<String> reasons = (List<String>) sug.getOrDefault("reasons", List.of());
        double conf = ((Number) sug.getOrDefault("confidence", 0.9)).doubleValue();

        AiProposal prop;
        if ("MATCH_EXISTING_ENTRY".equals(actionType)) {
            prop = accountingService.createProposal(
                    "BANK_RECONCILE",
                    AGENT_NAME,
                    "Khớp sao kê " + tx_ref + " với chứng từ " + sug.get("matched_entry_no"),
                    String.format("%s (%,dđ) -> %s", tx.getDescription(), Math.round(Math.abs(tx.getAmount())), sug.get("label")),
                    String.join("; ", reasons),
                    Map.of("bank_tx_ref", tx_ref, "matched_entry_id", sug.get("matched_entry_id")),
                    conf
            );
        } else {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("bank_tx_ref", tx_ref);
            payload.put("entry_date", tx.getTxDate());
            payload.put("entry_type", sug.getOrDefault("entry_type", "BANK_PAYMENT"));
            payload.put("description", sug.get("label") + " (" + tx_ref + ")");
            payload.put("reference_no", sug.get("invoice_no") != null ? sug.get("invoice_no") : tx_ref);
            payload.put("partner_id", sug.get("partner_id"));
            payload.put("partner_name", sug.get("partner_name"));
            payload.put("matched_invoice_id", sug.get("matched_invoice_id"));
            payload.put("lines", sug.get("lines"));

            prop = accountingService.createProposal(
                    "BANK_CREATE_AND_MATCH",
                    AGENT_NAME,
                    String.format("Hạch toán & khớp sao kê %s (%,dđ)", tx_ref, Math.round(Math.abs(tx.getAmount()))),
                    String.valueOf(sug.get("label")),
                    String.join("; ", reasons),
                    payload,
                    conf
            );
        }

        Map<String, Object> res = Map.of("proposal_id", prop.getId(), "tx_ref", tx_ref, "suggestion", sug);
        AgentTraceContext.record("propose_bank_match_or_entry", AGENT_NAME, Map.of("tx_ref", tx_ref),
                System.currentTimeMillis() - t0,
                String.format("Đã tạo đề xuất đối chiếu #%d cho %s (độ tin cậy %d%%).", prop.getId(), tx_ref, Math.round(conf * 100)),
                prop.getId());
        return res;
    }
}
