package com.ketoanai;

import com.ketoanai.ai.AvaOrchestratorService;
import com.ketoanai.ai.tools.*;
import com.ketoanai.entity.AiProposal;
import com.ketoanai.exception.AccountingException;
import com.ketoanai.repository.BankTransactionRepository;
import com.ketoanai.repository.InvoiceRepository;
import com.ketoanai.service.AccountingService;
import com.ketoanai.service.SeedDataService;
import com.ketoanai.service.XmlEinvoiceParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:ketoantest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "ketoan.samples-dir=../samples",
        "ketoan.data-dir=target/test-data",
        "ketoan.frontend-dir=../frontend"
})
@AutoConfigureMockMvc
class KeToanAiSpringTests {

    @Autowired private AccountingService accountingService;
    @Autowired private SeedDataService seedDataService;
    @Autowired private XmlEinvoiceParser xmlParser;
    @Autowired private AvaOrchestratorService orchestrator;
    @Autowired private BankTransactionRepository bankRepo;
    @Autowired private InvoiceRepository invoiceRepo;
    @Autowired private BankReconcileTools bankTools;
    @Autowired private InvoiceTaxTools invoiceTools;
    @Autowired private BookkeepingTools bookkeepingTools;
    @Autowired private AuditCloseTools auditTools;
    @Autowired private CfoAgingTools cfoTools;
    @Autowired private MockMvc mockMvc;

    @BeforeEach
    void resetSeed() {
        seedDataService.seedDatabase(false);
    }

    @Test
    @SuppressWarnings("unchecked")
    void test01_doubleEntryTrialBalanceAndGuards() {
        Map<String, Object> tb = accountingService.getTrialBalance("2026-12");
        assertEquals(Boolean.TRUE, tb.get("is_balanced"));
        Map<String, Object> totals = (Map<String, Object>) tb.get("totals");
        assertEquals(totals.get("open_debit"), totals.get("open_credit"));
        assertEquals(totals.get("period_debit"), totals.get("period_credit"));
        assertEquals(totals.get("close_debit"), totals.get("close_credit"));

        assertThrows(AccountingException.class, () -> accountingService.postJournalEntry(
                "2026-12-18", "Bút toán lệch",
                List.of(
                        Map.of("account_code", "6422", "debit", 1_000_000, "credit", 0),
                        Map.of("account_code", "1111", "debit", 0, "credit", 900_000)
                ), "GENERAL", null, null, null, "USER", false
        ));

        assertThrows(AccountingException.class, () -> accountingService.postJournalEntry(
                "2026-12-18", "TK sai",
                List.of(
                        Map.of("account_code", "9999", "debit", 100_000, "credit", 0),
                        Map.of("account_code", "1111", "debit", 0, "credit", 100_000)
                ), "GENERAL", null, null, null, "USER", false
        ));
    }

    @Test
    @SuppressWarnings("unchecked")
    void test02_xmlTt78ParserAndIngestAndApprove() throws Exception {
        Path p1 = Paths.get("../samples/hoa_don_nhap_hang_tt78.xml").toAbsolutePath().normalize();
        Map<String, Object> parsed1 = xmlParser.parse(Files.readString(p1));
        assertEquals("HD-000955", parsed1.get("invoice_no"));
        assertEquals("0101248141", parsed1.get("partner_tax_code"));
        assertEquals(130_000_000L, parsed1.get("subtotal"));
        assertEquals(140_400_000L, parsed1.get("total_amount"));

        Path p2 = Paths.get("../samples/hoa_don_dien_van_phong_tt78.xml").toAbsolutePath().normalize();
        Map<String, Object> ing = orchestrator.ingestInvoiceFile("hoa_don_dien_van_phong_tt78.xml", "application/xml", Files.readAllBytes(p2));
        assertEquals("XML_PARSER", ing.get("mode"));
        Map<String, Object> prop = (Map<String, Object>) ing.get("proposal");
        assertEquals("PENDING", prop.get("status"));

        Map<String, Object> approved = accountingService.approveProposal(AccountingService.toLong(prop.get("id")), "Tester");
        assertEquals("APPROVED", approved.get("status"));
        assertEquals(Boolean.TRUE, accountingService.getTrialBalance("2026-12").get("is_balanced"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void test03_bankReconciliationXeroJax() {
        Map<String, Object> res = accountingService.runBankReconciliationMatch();
        assertEquals(6, res.get("scanned_count"));
        assertEquals(6, res.get("suggested_count"));

        Map<String, Object> propRes = bankTools.propose_bank_match_or_entry("VCB-2612-005");
        Long pid = AccountingService.toLong(propRes.get("proposal_id"));
        accountingService.approveProposal(pid, "Tester");

        assertEquals("MATCHED", bankRepo.findByTxRef("VCB-2612-005").orElseThrow().getMatchStatus());
        assertTrue(invoiceRepo.findAll().stream()
                .anyMatch(i -> "MT-000102".equals(i.getInvoiceNo()) && "PAID".equals(i.getPaymentStatus())));
    }

    @Test
    void test04_anomalyScannerAndClosing911Zeroed() {
        Map<String, Object> scan = accountingService.runAnomalyScan("2026-12");
        assertEquals(6, scan.get("total_count"));

        List<AiProposal> closing = accountingService.buildClosingProposals("2026-12");
        assertEquals(2, closing.size());
        for (AiProposal p : closing) {
            accountingService.approveProposal(p.getId(), "Tester");
        }

        Map<String, Object> tb = accountingService.getTrialBalance("2026-12");
        assertEquals(Boolean.TRUE, tb.get("is_balanced"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) tb.get("items");
        Map<String, Object> acc911 = items.stream().filter(i -> "911".equals(i.get("code"))).findFirst().orElse(null);
        assertNotNull(acc911);
        assertEquals(0L, acc911.get("close_debit"));
        assertEquals(0L, acc911.get("close_credit"));
    }

    @Test
    void test05_springAiToolsAndRestApiSmoke() throws Exception {
        assertNotNull(invoiceTools);
        assertNotNull(bookkeepingTools);
        assertNotNull(bankTools);
        assertNotNull(auditTools);
        assertNotNull(cfoTools);

        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.engine", containsString("Spring Boot")));

        mockMvc.perform(get("/api/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis.is_balanced").value(true));

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hạch toán chi tiền mặt 4.500.000đ thanh toán tiền điện văn phòng tháng 12, VAT 10%\",\"agent_mode\":\"auto\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.proposals[0].status").value("PENDING"))
                .andExpect(jsonPath("$.trace[0].tool").exists());
    }
}
