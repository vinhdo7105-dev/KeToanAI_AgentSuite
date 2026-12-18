package com.ketoanai.ai;

import com.ketoanai.ai.tools.*;
import com.ketoanai.entity.AiProposal;
import com.ketoanai.repository.AccountRepository;
import com.ketoanai.repository.AiProposalRepository;
import com.ketoanai.repository.InvoiceRepository;
import com.ketoanai.service.AccountingService;
import com.ketoanai.service.XmlEinvoiceParser;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.content.Media;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MimeTypeUtils;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class AvaOrchestratorService {

    public static final List<Map<String, Object>> AGENT_PROFILES = List.of(
            Map.of("id", "auto", "name", "AVA-Core Orchestrator", "inspiration", "Xero JAX + MISA AVA",
                    "role", "Superagent điều phối tự động 5 Agent chuyên trách trên Spring AI"),
            Map.of("id", "invoice", "name", "Invoice & Tax Agent", "inspiration", "MISA AVA",
                    "role", "Số hóa hóa đơn XML/Ảnh OCR, kiểm tra thuế GTGT 8%/10%, đề xuất định khoản"),
            Map.of("id", "bookkeeping", "name", "Bookkeeping Agent", "inspiration", "QuickBooks Intuit Assist",
                    "role", "Hạch toán tự động chuẩn TT200, áp quy tắc định khoản kép Nợ/Có"),
            Map.of("id", "reconcile", "name", "Bank Reconcile Agent", "inspiration", "Xero JAX",
                    "role", "Đối chiếu sao kê ngân hàng tự động, chấm điểm tin cậy & hạch toán phí/lãi NH"),
            Map.of("id", "audit", "name", "Audit & Close Agent", "inspiration", "Sage Copilot",
                    "role", "Phát hiện 6 nhóm bất thường sổ cái/thuế & điều phối 6 bước khóa sổ cuối kỳ"),
            Map.of("id", "cfo", "name", "CFO & AR/AP Agent", "inspiration", "Intuit Finance & Payments AI",
                    "role", "Phân tích KQKD/dòng tiền, theo dõi tuổi nợ & soạn thư nhắc công nợ")
    );

    private final AccountingService accountingService;
    private final XmlEinvoiceParser xmlParser;
    private final GeminiConfigService geminiConfigService;
    private final AiProposalRepository proposalRepo;
    private final InvoiceRepository invoiceRepo;
    private final AccountRepository accountRepo;

    private final InvoiceTaxTools invoiceTaxTools;
    private final BookkeepingTools bookkeepingTools;
    private final BankReconcileTools bankReconcileTools;
    private final AuditCloseTools auditCloseTools;
    private final CfoAgingTools cfoAgingTools;

    public AvaOrchestratorService(
            AccountingService accountingService,
            XmlEinvoiceParser xmlParser,
            GeminiConfigService geminiConfigService,
            AiProposalRepository proposalRepo,
            InvoiceRepository invoiceRepo,
            AccountRepository accountRepo,
            InvoiceTaxTools invoiceTaxTools,
            BookkeepingTools bookkeepingTools,
            BankReconcileTools bankReconcileTools,
            AuditCloseTools auditCloseTools,
            CfoAgingTools cfoAgingTools
    ) {
        this.accountingService = accountingService;
        this.xmlParser = xmlParser;
        this.geminiConfigService = geminiConfigService;
        this.proposalRepo = proposalRepo;
        this.invoiceRepo = invoiceRepo;
        this.accountRepo = accountRepo;
        this.invoiceTaxTools = invoiceTaxTools;
        this.bookkeepingTools = bookkeepingTools;
        this.bankReconcileTools = bankReconcileTools;
        this.auditCloseTools = auditCloseTools;
        this.cfoAgingTools = cfoAgingTools;
    }

    private Map<String, Object> profileFor(String agentMode) {
        return AGENT_PROFILES.stream()
                .filter(p -> Objects.equals(p.get("id"), agentMode))
                .findFirst()
                .orElse(AGENT_PROFILES.get(0));
    }

    private Object[] selectTools(String agentMode) {
        return switch (agentMode == null ? "auto" : agentMode) {
            case "invoice" -> new Object[]{invoiceTaxTools};
            case "bookkeeping" -> new Object[]{bookkeepingTools, invoiceTaxTools};
            case "reconcile" -> new Object[]{bankReconcileTools, cfoAgingTools};
            case "audit" -> new Object[]{auditCloseTools, bookkeepingTools};
            case "cfo" -> new Object[]{cfoAgingTools, bookkeepingTools};
            default -> new Object[]{invoiceTaxTools, bookkeepingTools, bankReconcileTools, auditCloseTools, cfoAgingTools};
        };
    }

    private String systemPrompt(String agentMode) {
        Map<String, Object> profile = profileFor(agentMode);
        return String.format(
                "Bạn là %s (lấy cảm hứng từ %s) chạy trên Spring AI + Java Spring Boot thuộc hệ thống KeToanAI (FinAgent Suite) "
                + "phục vụ Công ty TNHH Thương mại & Công nghệ Minh Tâm (MST: 0108923456, chuẩn Thông tư 200/TT-BTC, kỳ kế toán 2026-12).\n"
                + "NGUYÊN TẮC BẮT BUỘC:\n"
                + "1. LUÔN gọi @Tool để lấy số liệu thật từ cơ sở dữ liệu — tuyệt đối không bịa số liệu.\n"
                + "2. Mọi nghiệp vụ làm thay đổi sổ cái (hạch toán mới, lập hóa đơn, khớp sao kê, khấu hao, kết chuyển) ĐỀU đi qua hàm propose_* để tạo Đề xuất duyệt (Human-in-the-Loop) — kế toán sẽ bấm Duyệt 1-click trên giao diện.\n"
                + "3. Luôn kiểm tra Tổng Nợ == Tổng Có trước khi gọi propose_journal_entry. Mã TK TT200 hợp lệ: "
                + "1111, 1121, 131, 1331, 141, 1561, 211, 2141, 242, 331, 33311, 3334, 334, 338, 4111, 4212, 5111, 5113, 515, 632, 635, 641, 6421, 6422, 6427, 6428, 811, 911.\n"
                + "4. Trả lời bằng tiếng Việt súc tích, rõ ràng, chuyên nghiệp như Kế toán trưởng & CFO, định dạng số tiền dễ đọc (VD: 12.500.000đ) và nêu rõ cảnh báo thuế VN nếu phát hiện.",
                profile.get("name"), profile.get("inspiration")
        );
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> chat(String message, String agentMode, List<Map<String, Object>> history, Map<String, Object> attachment) {
        Map<String, Object> cfg = geminiConfigService.loadConfig();
        String apiKey = String.valueOf(cfg.get("api_key")).trim();
        String model = String.valueOf(cfg.get("model"));
        double temp = ((Number) cfg.get("temperature")).doubleValue();

        if (apiKey.isEmpty()) {
            return runDemoFallback(message, agentMode, attachment);
        }

        AgentTraceContext.start();
        try {
            ChatClient chatClient = geminiConfigService.buildLiveChatClient(apiKey, model, temp);

            List<Message> messages = new ArrayList<>();
            if (history != null) {
                int start = Math.max(0, history.size() - 8);
                for (int i = start; i < history.size(); i++) {
                    Map<String, Object> h = history.get(i);
                    String txt = h.get("text") != null ? String.valueOf(h.get("text")).trim() : "";
                    if (txt.isEmpty()) continue;
                    if ("assistant".equals(h.get("role"))) {
                        messages.add(new AssistantMessage(txt));
                    } else {
                        messages.add(new UserMessage(txt));
                    }
                }
            }

            StringBuilder userText = new StringBuilder(message == null ? "" : message);
            List<Media> mediaList = new ArrayList<>();

            if (attachment != null && attachment.get("base64") != null) {
                String fname = String.valueOf(attachment.getOrDefault("filename", "upload"));
                String mime = String.valueOf(attachment.getOrDefault("mime_type", "application/octet-stream"));
                byte[] rawBytes = Base64.getDecoder().decode(String.valueOf(attachment.get("base64")));
                if (fname.toLowerCase().endsWith(".xml") || mime.contains("xml")) {
                    String xmlText = new String(rawBytes, StandardCharsets.UTF_8);
                    try {
                        Map<String, Object> parsed = xmlParser.parse(xmlText);
                        userText.append("\n[Dữ liệu XML Hóa đơn điện tử TT78 đã parse từ tệp ").append(fname).append("]:\n")
                                .append(accountingService.toJson(parsed))
                                .append("\nHãy kiểm tra thuế suất GTGT, kiểm tra trùng lặp và gọi propose_invoice_booking để tạo đề xuất hạch toán.");
                    } catch (Exception ex) {
                        userText.append("\n[Nội dung XML ").append(fname).append("]:\n")
                                .append(xmlText, 0, Math.min(xmlText.length(), 4000));
                    }
                } else if (mime.startsWith("image/") || "application/pdf".equals(mime)) {
                    mediaList.add(Media.builder()
                            .mimeType(MimeTypeUtils.parseMimeType(mime))
                            .data(new ByteArrayResource(rawBytes))
                            .build());
                    userText.append("\n[Tệp đính kèm ").append(fname).append("]: Hãy đọc kỹ hóa đơn bằng Vision và gọi propose_invoice_booking hoặc propose_journal_entry phù hợp.");
                }
            }

            UserMessage currentMsg = mediaList.isEmpty()
                    ? UserMessage.builder().text(userText.toString()).build()
                    : UserMessage.builder().text(userText.toString()).media(mediaList).build();
            messages.add(currentMsg);

            String reply;
            try {
                reply = chatClient.prompt()
                        .system(systemPrompt(agentMode))
                        .messages(messages)
                        .tools(selectTools(agentMode))
                        .call()
                        .content();
            } catch (Exception e) {
                throw new com.ketoanai.exception.GeminiApiException(
                        "Gemini API lỗi (" + model + "): " + geminiConfigService.rootCauseMessage(e), e);
            }

            List<AgentTraceContext.TraceItem> trace = AgentTraceContext.getTrace();
            List<Map<String, Object>> proposals = fetchProposals(AgentTraceContext.getProposalIds());

            Map<String, Object> profile = profileFor(agentMode);
            accountingService.logAudit(
                    String.valueOf(profile.get("name")), "AGENT", "SPRING_AI_GEMINI_TURN", "CHAT", model,
                    Map.of("tools_called", trace.stream().map(AgentTraceContext.TraceItem::tool).toList(),
                            "proposals", AgentTraceContext.getProposalIds())
            );

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("reply", reply != null ? reply : "Đã hoàn tất xử lý qua Spring AI.");
            out.put("trace", trace);
            out.put("proposals", proposals);
            out.put("mode", "GEMINI_LIVE");
            out.put("model", model);
            return out;
        } finally {
            AgentTraceContext.clear();
        }
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> runDemoFallback(String message, String agentMode, Map<String, Object> attachment) {
        AgentTraceContext.start();
        try {
            String norm = accountingService.normalizeText(message);
            String reply;

            if (attachment != null && attachment.get("filename") != null && attachment.get("base64") != null) {
                String fname = String.valueOf(attachment.get("filename"));
                String mime = String.valueOf(attachment.getOrDefault("mime_type", "application/octet-stream"));
                byte[] bytes = Base64.getDecoder().decode(String.valueOf(attachment.get("base64")));
                Map<String, Object> ing = ingestInvoiceFile(fname, mime, bytes);
                Map<String, Object> prop = (Map<String, Object>) ing.get("proposal");
                Map<String, Object> ext = (Map<String, Object>) ing.get("extracted");
                Long pid = AccountingService.toLong(prop.get("id"));
                AgentTraceContext.record("ingest_invoice_file", "Invoice & Tax Agent (MISA AVA)",
                        Map.of("filename", fname), 25,
                        "Bóc tách " + fname + " (" + ext.get("invoice_no") + ") & tạo đề xuất #" + pid, pid);
                reply = String.format(
                        "Đã số hóa hóa đơn **%s** từ **%s** (%s):\n"
                        + "- Tiền hàng chưa thuế: **%,dđ**\n"
                        + "- Thuế GTGT (%.0f%%): **%,dđ**\n"
                        + "- Tổng thanh toán: **%,dđ**\n"
                        + "- Đã tự động kiểm tra thuế suất & tạo **Đề xuất hạch toán #%d** ngay bên dưới để bạn duyệt 1-click.",
                        ext.get("invoice_no"), ext.get("partner_name"), ext.get("source"),
                        AccountingService.toLong(ext.get("subtotal")),
                        ((Number) ext.get("vat_rate")).doubleValue(),
                        AccountingService.toLong(ext.get("vat_amount")),
                        AccountingService.toLong(ext.get("total_amount")),
                        pid
                );
            } else if (containsAny(norm, "bat thuong", "loi", "kiem toan", "ra soat", "gian lan", "trung hoa don", "canh bao")
                    || ("audit".equals(agentMode) && !norm.contains("khoa so") && !norm.contains("khau hao"))) {
                Map<String, Object> scan = auditCloseTools.scan_ledger_anomalies("2026-12");
                List<Map<String, Object>> list = (List<Map<String, Object>>) scan.get("anomalies");
                StringBuilder sb = new StringBuilder();
                sb.append(String.format("**Audit Agent (Sage Copilot · Spring AI)** vừa quét Sổ cái kỳ 2026-12 và phát hiện **%s bất thường** (%s mức Cao, %s Trung bình, %s Thấp):\n\n",
                        scan.get("total_count"), scan.get("high_count"), scan.get("medium_count"), scan.get("low_count")));
                for (int i = 0; i < list.size(); i++) {
                    Map<String, Object> a = list.get(i);
                    sb.append(String.format("%d. **[%s] %s**\n   - %s\n   - *Khuyến nghị:* %s\n",
                            i + 1, a.get("severity"), a.get("title"), a.get("description"), a.get("recommendation")));
                }
                sb.append("\nBạn có thể vào tab **Kiểm toán & Khóa sổ** để bấm **Nhờ AI xử lý** từng cảnh báo.");
                reply = sb.toString();
            } else if (containsAny(norm, "khoa so", "ket chuyen", "khau hao", "911", "cuoi ky", "checklist")) {
                Map<String, Object> chk = auditCloseTools.get_month_end_checklist("2026-12");
                if (containsAny(norm, "tao", "lap", "chay", "khau hao", "ket chuyen", "de xuat")) {
                    Map<String, Object> props = auditCloseTools.propose_period_closing_entries("2026-12");
                    reply = String.format(
                            "**Close Orchestrator (Sage Copilot · Spring AI)** — Tiến độ khóa sổ kỳ 2026-12 hiện đạt **%s/%s bước (%s%%)**.\n"
                            + "Đã tạo **%s đề xuất** khấu hao TSCĐ/CCDC & kết chuyển 911 → 4212 trong hàng chờ duyệt bên dưới!",
                            chk.get("completed_steps"), chk.get("total_steps"), chk.get("progress_pct"), props.get("created_count")
                    );
                } else {
                    StringBuilder sb = new StringBuilder(String.format("**Checklist Khóa sổ Tháng 12/2026 (%s%%)**:\n", chk.get("progress_pct")));
                    for (Map<String, Object> s : (List<Map<String, Object>>) chk.get("steps")) {
                        sb.append(String.format("- %s Bước %s: **%s** — %s\n",
                                Boolean.TRUE.equals(s.get("done")) ? "[X]" : "[ ]", s.get("step"), s.get("title"), s.get("detail")));
                    }
                    sb.append("\nNhắn *'Lập bút toán khấu hao và kết chuyển cuối kỳ'* để AI tự động sinh đề xuất duyệt.");
                    reply = sb.toString();
                }
            } else if (containsAny(norm, "sao ke", "doi chieu", "ngan hang", "khop", "vcb", "bank") || "reconcile".equals(agentMode)) {
                Map<String, Object> rec = bankReconcileTools.run_bank_reconciliation();
                List<Map<String, Object>> sugs = (List<Map<String, Object>>) rec.get("suggestions");
                if (!sugs.isEmpty()) {
                    String firstTx = String.valueOf(sugs.get(0).get("tx_ref"));
                    bankReconcileTools.propose_bank_match_or_entry(firstTx);
                    StringBuilder sb = new StringBuilder(String.format(
                            "**Bank Reconcile Agent (Xero JAX · Spring AI)** đã quét **%s giao dịch** chưa khớp và đề xuất tự động **%s cặp khớp**:\n\n",
                            rec.get("scanned_count"), rec.get("suggested_count")));
                    for (Map<String, Object> s : sugs) {
                        Map<String, Object> sug = (Map<String, Object>) s.get("suggestion");
                        long pct = Math.round(((Number) sug.get("confidence")).doubleValue() * 100);
                        sb.append(String.format("- `%s` (%+,dđ): **%s** *(Tin cậy %d%%)*\n",
                                s.get("tx_ref"), AccountingService.toLong(s.get("amount")), sug.get("label"), pct));
                    }
                    sb.append(String.format("\nĐã tạo sẵn thẻ duyệt nhanh cho giao dịch đầu tiên (`%s`) ngay bên dưới.", firstTx));
                    reply = sb.toString();
                } else {
                    reply = "Tuyệt vời! Toàn bộ giao dịch sao kê ngân hàng Vietcombank hiện đã được đối chiếu 100%.";
                }
            } else if (containsAny(norm, "hach toan", "lap chung tu", "chi tien", "thu tien", "thanh toan", "mua ", "ban ")) {
                long amount = extractVndAmount(message);
                Double vatRate = extractVatRate(norm);
                Map<String, Object> vatPol = invoiceTaxTools.check_vat_reduction_policy(message);
                if (vatRate == null) {
                    vatRate = ((Number) vatPol.get("recommended_vat_rate")).doubleValue();
                }
                Map<String, Object> rule = accountingService.suggestAccountsFromRules(message, "INBOUND");
                String debitAcc = String.valueOf(rule.get("debit_account"));
                if (containsAny(norm, "dien", "nuoc", "thue", "internet")) debitAcc = "6427";
                else if (containsAny(norm, "van phong pham", "vpp", "giay")) debitAcc = "6422";
                else if (containsAny(norm, "tiep khach", "nha hang")) debitAcc = "6428";
                else if (containsAny(norm, "quang cao", "marketing")) debitAcc = "641";
                else if (containsAny(norm, "nhap kho", "hang hoa", "laptop")) debitAcc = "1561";

                boolean isCash = norm.contains("tien mat") || norm.contains("quy");
                String creditAcc = isCash ? "1111" : (containsAny(norm, "chuyen khoan", "ngan hang", "ck", "thanh toan") ? "1121" : "331");
                String entryType = "1111".equals(creditAcc) ? "CASH_PAYMENT" : ("1121".equals(creditAcc) ? "BANK_PAYMENT" : "EXPENSE");

                long vatAmt = Math.round(amount * vatRate / 100.0);
                long total = amount + vatAmt;
                List<BookkeepingTools.JournalLineInput> lines = new ArrayList<>();
                lines.add(new BookkeepingTools.JournalLineInput(debitAcc, amount, 0, message.trim()));
                if (vatAmt > 0) {
                    lines.add(new BookkeepingTools.JournalLineInput("1331", vatAmt, 0, String.format("Thuế GTGT đầu vào %.0f%%", vatRate)));
                }
                lines.add(new BookkeepingTools.JournalLineInput(creditAcc, 0, total, "Thanh toán qua TK " + creditAcc));

                String warn = ("1111".equals(creditAcc) && total >= 20_000_000L)
                        ? " CẢNH BÁO: Chi tiền mặt >= 20tr có rủi ro không được khấu trừ VAT!" : "";
                String shortTitle = message.trim().length() > 52 ? message.trim().substring(0, 52) : message.trim();
                Map<String, Object> res = bookkeepingTools.propose_journal_entry(
                        String.format("Hạch toán: %s (%,dđ)", shortTitle, total),
                        AccountingService.REFERENCE_DATE_STR,
                        entryType,
                        message.trim(),
                        null, null,
                        String.format("Áp dụng quy tắc '%s' (TK %s/1331/%s) & kiểm tra thuế GTGT %.0f%%.%s",
                                rule.get("matched_rule"), debitAcc, creditAcc, vatRate, warn),
                        lines
                );
                String vatLine = vatAmt > 0
                        ? String.format("- **Nợ 1331 (VAT %.0f%%):** %,dđ\n", vatRate, vatAmt)
                        : "";
                reply = String.format(
                        "**Bookkeeping Agent (MISA AVA / Intuit Assist · Spring AI)** đã phân tích nghiệp vụ và lập **Đề xuất bút toán #%s** (Chờ duyệt):\n"
                        + "- **Nợ %s:** %,dđ\n",
                        res.get("proposal_id"), debitAcc, amount
                ) + vatLine + String.format(
                        "- **Có %s:** %,dđ\n"
                        + "%s"
                        + "\nBấm **Duyệt & Ghi sổ** ngay trên thẻ bên dưới để cập nhật vào Sổ cái TT200.",
                        creditAcc, total, warn.isEmpty() ? "" : ("\n> " + warn)
                );
            } else if (containsAny(norm, "nhac no", "qua han", "cong no", "email", "zalo", "phai thu", "an phat")) {
                Map<String, Object> aging = cfoAgingTools.get_aging_report();
                Map<String, Object> rem = cfoAgingTools.draft_collection_reminder(norm.contains("an phat") ? "an phat" : "", null);
                Map<String, Object> rec = (Map<String, Object>) aging.get("receivables");
                Map<String, Object> buckets = (Map<String, Object>) rec.get("buckets");
                if (rem.containsKey("email_subject")) {
                    Map<String, Object> t = (Map<String, Object>) rem.get("target");
                    reply = String.format(
                            "**CFO & AR Agent (Intuit Payments AI · Spring AI)** — Tổng phải thu hiện tại: **%,dđ**, quá hạn >30 ngày: **%,dđ**.\n\n"
                            + "**Mẫu thư nhắc nợ đề xuất cho %s** (HĐ `%s`, quá hạn %s ngày):\n"
                            + "- **Tiêu đề:** %s\n\n```\n%s\n```",
                            AccountingService.toLong(rec.get("total")),
                            AccountingService.toLong(buckets.get("over_30")),
                            t.get("partner_name"), t.get("invoice_no"), t.get("days_overdue"),
                            rem.get("email_subject"), rem.get("email_body")
                    );
                } else {
                    reply = "Hiện tất cả công nợ khách hàng đều trong hạn thanh toán.";
                }
            } else if (containsAny(norm, "thue", "vat", "gtgt", "8%", "10%", "1331", "33311")) {
                if (containsAny(norm, "bao nhieu", "to khai", "dau ra", "dau vao", "phai nop")) {
                    Map<String, Object> vat = invoiceTaxTools.get_vat_report("2026-12");
                    reply = String.format(
                            "**Invoice & Tax Agent (MISA AVA · Spring AI)** — Tờ khai tạm tính Thuế GTGT kỳ 2026-12:\n"
                            + "- Thuế GTGT đầu ra (`33311`): **%,dđ**\n"
                            + "- Thuế GTGT đầu vào được khấu trừ (`1331`): **%,dđ**\n"
                            + "- **Thuế GTGT dự kiến phải nộp:** **%,dđ** (Khấu trừ chuyển kỳ sau: %,dđ)",
                            AccountingService.toLong(vat.get("output_vat_33311")),
                            AccountingService.toLong(vat.get("input_vat_1331")),
                            AccountingService.toLong(vat.get("net_vat_payable")),
                            AccountingService.toLong(vat.get("vat_carried_forward"))
                    );
                } else {
                    Map<String, Object> pol = invoiceTaxTools.check_vat_reduction_policy(message);
                    reply = String.format(
                            "**Tra cứu Thuế suất GTGT (MISA AVA · Spring AI):**\n- Nhóm ngành: **%s**\n- Thuế suất đề xuất: **%.0f%%**\n- Cơ sở: %s",
                            pol.get("category"), ((Number) pol.get("recommended_vat_rate")).doubleValue(), pol.get("legal_note")
                    );
                }
            } else {
                Map<String, Object> ov = cfoAgingTools.get_financial_overview("2026-12");
                Map<String, Object> pnl = cfoAgingTools.get_income_statement("2026-12");
                Map<String, Object> k = (Map<String, Object>) ov.get("kpis");
                reply = String.format(
                        "**Báo cáo nhanh CFO — Công ty Minh Tâm (Tháng 12/2026 · Spring Boot + Spring AI):**\n"
                        + "- **Tổng Tiền mặt & Ngân hàng:** **%,dđ** (TM: %,dđ | VCB: %,dđ)\n"
                        + "- **Doanh thu thuần:** **%,dđ** (Lãi gộp %,dđ — biên %s%%)\n"
                        + "- **Lợi nhuận sau thuế tạm tính:** **%,dđ** (biên ròng %s%%)\n"
                        + "- **Công nợ phải thu:** **%,dđ** (Quá hạn: %,dđ)\n"
                        + "- **Tình trạng:** %s đề xuất chờ duyệt · %s dòng sao kê chưa khớp · **%s cảnh báo bất thường**.\n\n"
                        + "Thử lệnh: *'Quét bất thường tháng này'*, *'Đối chiếu sao kê ngân hàng'*, *'Hạch toán chi tiền điện 4,5 triệu VAT 10%'*.",
                        AccountingService.toLong(k.get("cash_and_bank")),
                        AccountingService.toLong(k.get("cash_1111")),
                        AccountingService.toLong(k.get("bank_1121")),
                        AccountingService.toLong(pnl.get("total_revenue")),
                        AccountingService.toLong(pnl.get("gross_profit")), pnl.get("gross_margin_pct"),
                        AccountingService.toLong(pnl.get("net_profit")), pnl.get("net_margin_pct"),
                        AccountingService.toLong(k.get("receivables_131")),
                        AccountingService.toLong(k.get("overdue_ar")),
                        k.get("pending_proposals"), k.get("unmatched_bank"), k.get("anomaly_count")
                );
            }

            reply += "\n\n*(Đang chạy trên **Java Spring Boot + Spring AI** ở **Chế độ Demo Fallback** dùng H2/JPA thật. Vào **Cài đặt Gemini API** dán API Key để bật Spring AI Gemini Live!)*";
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("reply", reply);
            out.put("trace", AgentTraceContext.getTrace());
            out.put("proposals", fetchProposals(AgentTraceContext.getProposalIds()));
            out.put("mode", "DEMO_FALLBACK");
            out.put("model", "spring-ai-demo-engine");
            return out;
        } finally {
            AgentTraceContext.clear();
        }
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> ingestInvoiceFile(String filename, String mimeType, byte[] fileBytes) {
        Map<String, Object> cfg = geminiConfigService.loadConfig();
        String apiKey = String.valueOf(cfg.get("api_key")).trim();
        String model = String.valueOf(cfg.get("model"));
        String lower = filename.toLowerCase();
        String modeUsed = "XML_PARSER";

        Map<String, Object> extracted;
        if (lower.endsWith(".xml") || (mimeType != null && mimeType.contains("xml"))) {
            extracted = xmlParser.parse(new String(fileBytes, StandardCharsets.UTF_8));
        } else if (!apiKey.isEmpty()) {
            modeUsed = "GEMINI_VISION_OCR";
            extracted = geminiConfigService.extractInvoiceWithVision(apiKey, model, fileBytes, mimeType, filename);
        } else {
            modeUsed = "DEMO_OCR_SIMULATION";
            extracted = new LinkedHashMap<>();
            extracted.put("invoice_no", "OCR-2612-88");
            extracted.put("invoice_series", "1C26TOC");
            extracted.put("invoice_date", AccountingService.REFERENCE_DATE_STR);
            extracted.put("direction", "INBOUND");
            extracted.put("partner_name", "Công ty TNHH Cung ứng Thiết bị Văn phòng Thành Đạt");
            extracted.put("partner_tax_code", "0107654321");
            extracted.put("payment_method", "BANK_TRANSFER");
            extracted.put("subtotal", 8_500_000L);
            extracted.put("vat_rate", 8.0);
            extracted.put("vat_amount", 680_000L);
            extracted.put("total_amount", 9_180_000L);
            extracted.put("items", List.of(Map.of(
                    "name", "Hàng hóa/dịch vụ từ tệp ảnh " + filename + " (Demo OCR — dán Gemini API Key để đọc ảnh thật)",
                    "qty", 1, "unit_price", 8_500_000L, "amount", 8_500_000L
            )));
            extracted.put("source", "OCR");
        }

        List<Map<String, Object>> items = (List<Map<String, Object>>) extracted.getOrDefault("items", List.of());
        String itemsDesc = items.stream()
                .map(i -> String.valueOf(i.getOrDefault("name", "")))
                .filter(s -> !s.isBlank())
                .reduce((a, b) -> a + " " + b)
                .orElse(String.valueOf(extracted.getOrDefault("partner_name", "")));

        Map<String, Object> vatCheck = accountingService.checkVatReductionPolicy(itemsDesc);
        String direction = String.valueOf(extracted.getOrDefault("direction", "INBOUND"));
        Map<String, Object> ruleMatch = accountingService.suggestAccountsFromRules(
                extracted.getOrDefault("partner_name", "") + " " + itemsDesc, direction);

        long subtotal = AccountingService.toLong(extracted.get("subtotal"));
        long vatAmount = AccountingService.toLong(extracted.get("vat_amount"));
        long total = extracted.get("total_amount") != null ? AccountingService.toLong(extracted.get("total_amount")) : (subtotal + vatAmount);
        String payMethod = String.valueOf(extracted.getOrDefault("payment_method", "BANK_TRANSFER"));
        double vatRate = extracted.get("vat_rate") != null ? ((Number) extracted.get("vat_rate")).doubleValue() : 8.0;

        String mainAcc = "INBOUND".equals(direction)
                ? (String) extracted.get("suggested_debit_account")
                : (String) extracted.get("suggested_credit_account");
        if (mainAcc == null || mainAcc.isBlank()) {
            mainAcc = "INBOUND".equals(direction) ? String.valueOf(ruleMatch.get("debit_account")) : String.valueOf(ruleMatch.get("credit_account"));
        }
        if (!accountRepo.existsById(mainAcc)) {
            mainAcc = "INBOUND".equals(direction) ? "6427" : "5111";
        }

        String invNo = String.valueOf(extracted.get("invoice_no"));
        String partnerName = String.valueOf(extracted.get("partner_name"));
        String desc = "Hạch toán HĐ " + invNo + " - " + partnerName;
        String memoItem = itemsDesc.length() > 120 ? itemsDesc.substring(0, 120) : (itemsDesc.isBlank() ? desc : itemsDesc);

        List<Map<String, Object>> lines = new ArrayList<>();
        if ("INBOUND".equals(direction)) {
            String crAcc = "CASH".equals(payMethod) ? "1111" : "331";
            lines.add(Map.of("account_code", mainAcc, "debit", subtotal, "credit", 0, "memo", memoItem));
            if (vatAmount > 0) {
                lines.add(Map.of("account_code", "1331", "debit", vatAmount, "credit", 0,
                        "memo", String.format("Thuế GTGT đầu vào %.0f%% HĐ %s", vatRate, invNo)));
            }
            lines.add(Map.of("account_code", crAcc, "debit", 0, "credit", total, "memo", "Thanh toán / Phải trả " + partnerName));
        } else {
            String drAcc = "CASH".equals(payMethod) ? "1111" : "131";
            lines.add(Map.of("account_code", drAcc, "debit", total, "credit", 0, "memo", "Phải thu " + partnerName));
            lines.add(Map.of("account_code", mainAcc, "debit", 0, "credit", subtotal, "memo", memoItem));
            if (vatAmount > 0) {
                lines.add(Map.of("account_code", "33311", "debit", 0, "credit", vatAmount,
                        "memo", String.format("Thuế GTGT đầu ra %.0f%% HĐ %s", vatRate, invNo)));
            }
        }

        List<String> warnings = new ArrayList<>();
        if (!invoiceRepo.findByInvoiceNoAndPartnerName(invNo, partnerName).isEmpty()) {
            warnings.add("CẢNH BÁO TRÙNG HÓA ĐƠN: HĐ " + invNo + " của " + partnerName + " đã tồn tại!");
        }
        if ("INBOUND".equals(direction) && "CASH".equals(payMethod) && total >= 20_000_000L) {
            warnings.add("CẢNH BÁO THUẾ: Hóa đơn thanh toán tiền mặt ≥ 20 triệu đồng — không đủ điều kiện khấu trừ VAT!");
        }
        double recRate = ((Number) vatCheck.get("recommended_vat_rate")).doubleValue();
        if (Math.abs(vatRate - recRate) >= 1.0) {
            warnings.add(String.format("LƯU Ý THUẾ SUẤT: HĐ ghi %.0f%%, đối chiếu chính sách nhóm '%s' gợi ý %.0f%%.",
                    vatRate, vatCheck.get("category"), recRate));
        }

        String reasoning = String.format("Nguồn: %s | Quy tắc: %s | %s",
                modeUsed, ruleMatch.get("matched_rule"), vatCheck.get("legal_note"));
        if (!warnings.isEmpty()) {
            reasoning += " | " + String.join(" ", warnings);
        }

        AiProposal prop = accountingService.createProposal(
                "INVOICE_BOOKING",
                "Invoice & Tax Agent (MISA AVA)",
                String.format("Số hóa HĐ %s — %s (%,dđ)", invNo, partnerName, total),
                String.format("Đã bóc tách từ %s: Tiền hàng %,dđ + VAT %.0f%% (%,dđ) = %,dđ. Đề xuất hạch toán TK %s.",
                        filename, subtotal, vatRate, vatAmount, total, mainAcc),
                reasoning,
                Map.of("description", desc, "invoice", extracted, "lines", lines),
                warnings.isEmpty() ? 0.96 : 0.74
        );

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mode", modeUsed);
        out.put("extracted", extracted);
        out.put("vat_policy_check", vatCheck);
        out.put("rule_match", ruleMatch);
        out.put("warnings", warnings);
        out.put("proposal", accountingService.toProposalDto(prop));
        return out;
    }

    private List<Map<String, Object>> fetchProposals(List<Long> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        return proposalRepo.findAllById(ids).stream()
                .map(accountingService::toProposalDto)
                .toList();
    }

    private boolean containsAny(String hay, String... keys) {
        for (String k : keys) {
            if (hay.contains(k)) return true;
        }
        return false;
    }

    private long extractVndAmount(String message) {
        if (message == null) return 4_500_000L;
        String text = message.toLowerCase();
        Matcher mTr = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(?:triệu|trieu|tr)\\b").matcher(text);
        if (mTr.find()) {
            return Math.round(Double.parseDouble(mTr.group(1).replace(",", ".")) * 1_000_000.0);
        }
        Matcher mK = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(?:nghìn|nghin|ngàn|ngan|k)\\b").matcher(text);
        if (mK.find()) {
            return Math.round(Double.parseDouble(mK.group(1).replace(",", ".")) * 1_000.0);
        }
        Matcher mFull = Pattern.compile("\\b(\\d{1,3}(?:[.,]\\d{3})+)\\s*(?:đ|d|vnd|vnđ)?\\b").matcher(text);
        if (mFull.find()) {
            return Long.parseLong(mFull.group(1).replaceAll("[.,]", ""));
        }
        Matcher mRaw = Pattern.compile("\\b(\\d{5,11})\\b").matcher(text);
        if (mRaw.find()) {
            return Long.parseLong(mRaw.group(1));
        }
        return 4_500_000L;
    }

    private Double extractVatRate(String norm) {
        Matcher m = Pattern.compile("vat\\s*(\\d{1,2})|thue\\s*(\\d{1,2})|(\\d{1,2})\\s*%").matcher(norm);
        if (m.find()) {
            for (int g = 1; g <= 3; g++) {
                if (m.group(g) != null) return Double.parseDouble(m.group(g));
            }
        }
        return null;
    }
}
