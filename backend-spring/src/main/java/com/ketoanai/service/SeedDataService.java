package com.ketoanai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ketoanai.entity.*;
import com.ketoanai.repository.*;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class SeedDataService {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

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

    public SeedDataService(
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

    @PostConstruct
    public void ensureSeeded() {
        if (accountRepo.count() == 0) {
            seedDatabase(false);
        }
    }

    @Transactional
    public void seedDatabase(boolean emptyMode) {
        auditRepo.deleteAllInBatch();
        proposalRepo.deleteAllInBatch();
        bankRepo.deleteAllInBatch();
        invoiceRepo.deleteAllInBatch();
        entryRepo.deleteAll();
        entryRepo.flush();
        ruleRepo.deleteAllInBatch();
        partnerRepo.deleteAllInBatch();
        accountRepo.deleteAllInBatch();
        periodRepo.deleteAllInBatch();
        companyRepo.deleteAllInBatch();
        companyRepo.flush();

        String now = LocalDateTime.now().format(TS_FMT);

        CompanyProfile company = new CompanyProfile();
        company.setId(1L);
        company.setName("Công ty TNHH Thương mại & Công nghệ Minh Tâm");
        company.setTaxCode("0108923456");
        company.setAddress("Tầng 12, Tòa nhà Keangnam, Phạm Hùng, Nam Từ Liêm, Hà Nội");
        company.setAccountingStandard("TT200");
        company.setCurrency("VND");
        company.setCurrentPeriod("2026-12");
        company.setExpenseLimitEntertainment(10_000_000.0);
        company.setCashVatThreshold(20_000_000.0);
        companyRepo.save(company);

        FiscalPeriod fp = new FiscalPeriod();
        fp.setPeriod("2026-12");
        fp.setStatus("OPEN");
        periodRepo.save(fp);

        accountRepo.saveAll(List.of(
                new Account("1111", "Tiền Việt Nam (Tiền mặt)", "ASSET", "DEBIT", "111"),
                new Account("1121", "Tiền Việt Nam gửi Ngân hàng (VCB)", "ASSET", "DEBIT", "112"),
                new Account("131", "Phải thu của khách hàng", "ASSET", "DEBIT", null),
                new Account("1331", "Thuế GTGT được khấu trừ của HH, DV", "ASSET", "DEBIT", "133"),
                new Account("141", "Tạm ứng nhân viên", "ASSET", "DEBIT", null),
                new Account("1561", "Giá mua hàng hóa tồn kho", "ASSET", "DEBIT", "156"),
                new Account("211", "Tài sản cố định hữu hình", "ASSET", "DEBIT", null),
                new Account("2141", "Hao mòn TSCĐ hữu hình", "ASSET", "CREDIT", "214"),
                new Account("242", "Chi phí trả trước (CCDC & Phần mềm)", "ASSET", "DEBIT", null),
                new Account("331", "Phải trả cho người bán", "LIABILITY", "CREDIT", null),
                new Account("33311", "Thuế GTGT đầu ra phải nộp", "LIABILITY", "CREDIT", "333"),
                new Account("3334", "Thuế Thu nhập doanh nghiệp", "LIABILITY", "CREDIT", "333"),
                new Account("334", "Phải trả người lao động", "LIABILITY", "CREDIT", null),
                new Account("338", "Phải trả, phải nộp khác (BHXH/BHYT)", "LIABILITY", "CREDIT", null),
                new Account("4111", "Vốn góp của chủ sở hữu", "EQUITY", "CREDIT", "411"),
                new Account("4212", "Lợi nhuận sau thuế chưa phân phối năm nay", "EQUITY", "CREDIT", "421"),
                new Account("5111", "Doanh thu bán hàng hóa", "REVENUE", "CREDIT", "511"),
                new Account("5113", "Doanh thu cung cấp dịch vụ", "REVENUE", "CREDIT", "511"),
                new Account("515", "Doanh thu hoạt động tài chính", "REVENUE", "CREDIT", null),
                new Account("632", "Giá vốn hàng bán", "EXPENSE", "DEBIT", null),
                new Account("635", "Chi phí tài chính", "EXPENSE", "DEBIT", null),
                new Account("641", "Chi phí bán hàng", "EXPENSE", "DEBIT", null),
                new Account("6421", "Chi phí nhân viên quản lý", "EXPENSE", "DEBIT", "642"),
                new Account("6422", "Chi phí vật liệu, VPP quản lý", "EXPENSE", "DEBIT", "642"),
                new Account("6427", "Chi phí dịch vụ mua ngoài", "EXPENSE", "DEBIT", "642"),
                new Account("6428", "Chi phí bằng tiền khác", "EXPENSE", "DEBIT", "642"),
                new Account("811", "Chi phí khác", "EXPENSE", "DEBIT", null),
                new Account("911", "Xác định kết quả kinh doanh", "SUMMARY", "CREDIT", null)
        ));

        ruleRepo.saveAll(List.of(
                new BookkeepingRule("Thuê văn phòng định kỳ", "keangnam|thuê văn phòng|thue vp", "EXPENSE", "6427", "1121", 10.0, 12),
                new BookkeepingRule("Dịch vụ Cloud / Server / Internet", "viettel idc|server|cloud|internet|hosting", "EXPENSE", "6427", "331", 10.0, 9),
                new BookkeepingRule("Tiền điện / nước văn phòng", "điện lực|evn|tiền điện|tiền nước", "EXPENSE", "6427", "1121", 10.0, 11),
                new BookkeepingRule("Văn phòng phẩm & Vật tư nhỏ", "hồng hà|văn phòng phẩm|vpp|giấy in", "EXPENSE", "6422", "1111", 8.0, 8),
                new BookkeepingRule("Quảng cáo & Marketing", "quảng cáo|ads|digital|marketing|facebook|google", "EXPENSE", "641", "331", 10.0, 7),
                new BookkeepingRule("Phí chuyển tiền & quản lý TK ngân hàng", "phí chuyển tiền|phi quan ly|phí ngân hàng|vcb fee", "EXPENSE", "6428", "1121", 0.0, 18),
                new BookkeepingRule("Lãi tiền gửi ngân hàng", "lãi tiền gửi|tra lai tien gui", "INCOME", "1121", "515", 0.0, 11),
                new BookkeepingRule("Nhập kho hàng hóa thương mại", "nhập kho|fpt|laptop|màn hình|thiết bị", "PURCHASE", "1561", "331", 8.0, 14)
        ));

        if (emptyMode) {
            saveAudit(now, "SYSTEM", "SYSTEM", "RESET_EMPTY_LEDGER", "DATABASE", "ketoan_h2", Map.of("mode", "empty"));
            return;
        }

        List<Partner> partners = partnerRepo.saveAll(List.of(
                new Partner("KH-ANPHAT", "Công ty CP Xây dựng An Phát", "CUSTOMER", "0105511223", "ketoan@anphatcons.vn", "024-3821-4455", "18 Phạm Hùng, Nam Từ Liêm, Hà Nội", 15),
                new Partner("KH-SAOMAI", "Công ty CP Công nghệ Sao Mai", "CUSTOMER", "0107722334", "ap@saomaitech.vn", "024-3911-8899", "68 Duy Tân, Cầu Giấy, Hà Nội", 10),
                new Partner("KH-DAIDUONG", "Công ty TNHH Logistics Đại Dương", "CUSTOMER", "0312299441", "finance@daiduonglog.vn", "028-3822-1177", "214 Nguyễn Văn Linh, Q7, TP.HCM", 15),
                new Partner("KH-EDUTECH", "Công ty CP Giáo dục EduTech", "CUSTOMER", "0109182736", "pay@edutech.edu.vn", "024-7300-2211", "45 Láng Hạ, Đống Đa, Hà Nội", 10),
                new Partner("KH-TPXANH", "Công ty TNHH Thực phẩm Xanh", "CUSTOMER", "0108844119", "ketoan@thucphamxanh.vn", "024-3566-9090", "102 Trường Chinh, Thanh Xuân, Hà Nội", 15),
                new Partner("NCC-FPT", "Công ty TNHH Phân phối FPT", "VENDOR", "0101248141", "ar@fptsynnex.vn", "024-7300-6666", "17 Duy Tân, Cầu Giấy, Hà Nội", 30),
                new Partner("NCC-VIETTEL", "Công ty TNHH Viettel IDC", "VENDOR", "0102821999", "billing@viettelidc.com.vn", "1800-8088", "Tòa nhà Viettel, Cầu Giấy, Hà Nội", 15),
                new Partner("NCC-KEANGNAM", "Công ty Quản lý Tòa nhà Keangnam", "VENDOR", "0104556781", "leasing@keangnam.vn", "024-6282-3000", "Phạm Hùng, Nam Từ Liêm, Hà Nội", 5),
                new Partner("NCC-TGDD", "Công ty CP Thế Giới Di Động", "VENDOR", "0303217354", "b2b@thegioididong.com", "1800-1060", "128 Trần Quang Khải, Q1, TP.HCM", 0),
                new Partner("NCC-HONGHA", "Công ty CP Văn phòng phẩm Hồng Hà", "VENDOR", "0100100216", "sales@vpphongha.com.vn", "024-3652-4250", "25 Lý Thường Kiệt, Hoàn Kiếm, Hà Nội", 7),
                new Partner("NCC-PHOCO", "Nhà hàng Ẩm thực Phố Cổ", "VENDOR", "0106677889", "booking@nhahangphoco.vn", "024-3825-7788", "11 Hàng Gai, Hoàn Kiếm, Hà Nội", 0),
                new Partner("NCC-NOVA", "Công ty TNHH Agency Digital Nova", "VENDOR", "0109334455", "invoice@digitalnova.vn", "024-6688-3344", "54 Nguyễn Chí Thanh, Đống Đa, Hà Nội", 15)
        ));
        Map<String, Partner> pMap = new HashMap<>();
        for (Partner p : partners) pMap.put(p.getCode(), p);

        JournalEntry eOpen = addEntry("SDDK-2612", "2026-12-01", "OPENING", "Số dư đầu kỳ tháng 12/2026 chuyển sang", null, null, true, now, pMap, List.of(
                line("1111", 185_000_000, 0, "Tiền mặt tồn quỹ đầu kỳ", null),
                line("1121", 860_000_000, 0, "Số dư TK Vietcombank đầu kỳ", null),
                line("131", 88_000_000, 0, "Công nợ phải thu quá hạn KH An Phát (HĐ MT-000089)", "KH-ANPHAT"),
                line("1561", 420_000_000, 0, "Hàng hóa tồn kho đầu kỳ", null),
                line("211", 240_000_000, 0, "Nguyên giá TSCĐ (Hệ thống máy trạm & thiết bị)", null),
                line("242", 36_000_000, 0, "Chi phí trả trước bản quyền phần mềm & CCDC", null),
                line("2141", 0, 45_000_000, "Hao mòn lũy kế TSCĐ đầu kỳ", null),
                line("331", 0, 124_000_000, "Công nợ phải trả NCC FPT đầu kỳ", "NCC-FPT"),
                line("4111", 0, 1_500_000_000, "Vốn điều lệ đã góp", null),
                line("4212", 0, 160_000_000, "Lợi nhuận lũy kế 11 tháng đầu năm 2026", null)
        ));

        addInvoice("MT-000089", "1C26TMT", "2026-10-20", "2026-11-06", "OUTBOUND", pMap.get("KH-ANPHAT"),
                81_481_481, 8.0, 6_518_519, 88_000_000, "BANK_TRANSFER", "UNPAID", 0,
                List.of(Map.of("name", "Cung cấp & lắp đặt hệ thống mạng văn phòng", "qty", 1, "unit_price", 81_481_481)),
                eOpen.getId(), "SEED", "Công nợ chuyển từ kỳ trước, đã quá hạn thanh toán 42 ngày", now);

        JournalEntry eMh1 = addEntry("MH-2612-01", "2026-12-02", "PURCHASE", "Nhập kho 15 laptop Dell Latitude 5450 từ FPT Distribution", "HD-000811", "NCC-FPT", false, now, pMap, List.of(
                line("1561", 180_000_000, 0, "Nhập kho 15 laptop Dell", "NCC-FPT"),
                line("1331", 14_400_000, 0, "VAT đầu vào 8% HĐ HD-000811", "NCC-FPT"),
                line("331", 0, 194_400_000, "Phải trả FPT Distribution", "NCC-FPT")
        ));
        addInvoice("HD-000811", "1C26TFP", "2026-12-02", "2027-01-01", "INBOUND", pMap.get("NCC-FPT"),
                180_000_000, 8.0, 14_400_000, 194_400_000, "BANK_TRANSFER", "UNPAID", 0,
                List.of(Map.of("name", "Laptop Dell Latitude 5450 i5/16GB/512GB", "qty", 15, "unit_price", 12_000_000)),
                eMh1.getId(), "SEED", "", now);

        JournalEntry eBh1 = addEntry("BH-2612-01", "2026-12-03", "SALES", "Xuất bán 10 laptop Dell cho Công ty CP Công nghệ Sao Mai", "MT-000101", "KH-SAOMAI", false, now, pMap, List.of(
                line("131", 172_800_000, 0, "Phải thu KH Sao Mai HĐ MT-000101", "KH-SAOMAI"),
                line("5111", 0, 160_000_000, "Doanh thu bán 10 laptop", "KH-SAOMAI"),
                line("33311", 0, 12_800_000, "Thuế GTGT đầu ra 8%", "KH-SAOMAI")
        ));
        addEntry("XK-2612-01", "2026-12-03", "COGS", "Ghi nhận giá vốn xuất kho 10 laptop (HĐ MT-000101)", "MT-000101", "KH-SAOMAI", false, now, pMap, List.of(
                line("632", 120_000_000, 0, "Giá vốn 10 laptop Dell", "KH-SAOMAI"),
                line("1561", 0, 120_000_000, "Xuất kho hàng hóa", null)
        ));
        Invoice invBh1 = addInvoice("MT-000101", "1C26TMT", "2026-12-03", "2026-12-13", "OUTBOUND", pMap.get("KH-SAOMAI"),
                160_000_000, 8.0, 12_800_000, 172_800_000, "BANK_TRANSFER", "PAID", 172_800_000,
                List.of(Map.of("name", "Laptop Dell Latitude 5450 kèm cài đặt", "qty", 10, "unit_price", 16_000_000)),
                eBh1.getId(), "SEED", "", now);

        JournalEntry eBc1 = addEntry("BC-2612-01", "2026-12-04", "BANK_RECEIPT", "Thu chuyển khoản KH Sao Mai thanh toán HĐ MT-000101", "MT-000101", "KH-SAOMAI", false, now, pMap, List.of(
                line("1121", 172_800_000, 0, "Báo có Vietcombank", "KH-SAOMAI"),
                line("131", 0, 172_800_000, "Thu hồi công nợ KH Sao Mai", "KH-SAOMAI")
        ));

        JournalEntry eBn1 = addEntry("BN-2612-01", "2026-12-05", "BANK_PAYMENT", "Chuyển khoản trả nợ đầu kỳ cho FPT Distribution", "UNC-0512", "NCC-FPT", false, now, pMap, List.of(
                line("331", 124_000_000, 0, "Thanh toán công nợ kỳ trước FPT", "NCC-FPT"),
                line("1121", 0, 124_000_000, "Báo nợ Vietcombank", "NCC-FPT")
        ));

        JournalEntry eCp1 = addEntry("CP-2612-01", "2026-12-06", "EXPENSE", "Thanh toán tiền thuê văn phòng tháng 12/2026 — Keangnam", "KN-004512", "NCC-KEANGNAM", false, now, pMap, List.of(
                line("6427", 35_000_000, 0, "Chi phí thuê văn phòng T12", "NCC-KEANGNAM"),
                line("1331", 3_500_000, 0, "VAT đầu vào 10% HĐ KN-004512", "NCC-KEANGNAM"),
                line("1121", 0, 38_500_000, "Chuyển khoản Keangnam", "NCC-KEANGNAM")
        ));
        addInvoice("KN-004512", "1C26TKN", "2026-12-06", "2026-12-11", "INBOUND", pMap.get("NCC-KEANGNAM"),
                35_000_000, 10.0, 3_500_000, 38_500_000, "BANK_TRANSFER", "PAID", 38_500_000,
                List.of(Map.of("name", "Thuê mặt bằng văn phòng tầng 12 tháng 12/2026", "qty", 1, "unit_price", 35_000_000)),
                eCp1.getId(), "SEED", "", now);

        // ANOMALY #1: Duplicate invoice HD-000142
        JournalEntry eCp2 = addEntry("CP-2612-02", "2026-12-07", "EXPENSE", "Chi phí thuê Cloud Server tháng 12/2026 — Viettel IDC", "HD-000142", "NCC-VIETTEL", false, now, pMap, List.of(
                line("6427", 12_000_000, 0, "Thuê máy chủ Cloud T12", "NCC-VIETTEL"),
                line("1331", 1_200_000, 0, "VAT đầu vào 10% HĐ HD-000142", "NCC-VIETTEL"),
                line("331", 0, 13_200_000, "Phải trả Viettel IDC", "NCC-VIETTEL")
        ));
        addInvoice("HD-000142", "1C26TVT", "2026-12-07", "2026-12-22", "INBOUND", pMap.get("NCC-VIETTEL"),
                12_000_000, 10.0, 1_200_000, 13_200_000, "BANK_TRANSFER", "UNPAID", 0,
                List.of(Map.of("name", "Gói Cloud Server Enterprise 16vCPU/64GB T12", "qty", 1, "unit_price", 12_000_000)),
                eCp2.getId(), "SEED", "", now);

        JournalEntry eCp2Dup = addEntry("CP-2612-03", "2026-12-07", "EXPENSE", "Hạch toán dịch vụ Cloud Server T12 — Viettel IDC (nhập lặp)", "HD-000142", "NCC-VIETTEL", false, now, pMap, List.of(
                line("6427", 12_000_000, 0, "Thuê máy chủ Cloud T12 (nghi trùng)", "NCC-VIETTEL"),
                line("1331", 1_200_000, 0, "VAT đầu vào 10% HĐ HD-000142", "NCC-VIETTEL"),
                line("331", 0, 13_200_000, "Phải trả Viettel IDC", "NCC-VIETTEL")
        ));
        addInvoice("HD-000142", "1C26TVT", "2026-12-07", "2026-12-22", "INBOUND", pMap.get("NCC-VIETTEL"),
                12_000_000, 10.0, 1_200_000, 13_200_000, "BANK_TRANSFER", "UNPAID", 0,
                List.of(Map.of("name", "Gói Cloud Server Enterprise 16vCPU/64GB T12", "qty", 1, "unit_price", 12_000_000)),
                eCp2Dup.getId(), "SEED", "Bản ghi trùng số hóa đơn cần rà soát", now);

        JournalEntry eBh2 = addEntry("BH-2612-02", "2026-12-09", "SALES", "Xuất hóa đơn dịch vụ triển khai phần mềm ERP cho Logistics Đại Dương", "MT-000102", "KH-DAIDUONG", false, now, pMap, List.of(
                line("131", 145_800_000, 0, "Phải thu KH Logistics Đại Dương", "KH-DAIDUONG"),
                line("5113", 0, 135_000_000, "Doanh thu dịch vụ triển khai ERP", "KH-DAIDUONG"),
                line("33311", 0, 10_800_000, "Thuế GTGT đầu ra 8%", "KH-DAIDUONG")
        ));
        addInvoice("MT-000102", "1C26TMT", "2026-12-09", "2026-12-24", "OUTBOUND", pMap.get("KH-DAIDUONG"),
                135_000_000, 8.0, 10_800_000, 145_800_000, "BANK_TRANSFER", "UNPAID", 0,
                List.of(Map.of("name", "Dịch vụ triển khai & tích hợp ERP giai đoạn 1", "qty", 1, "unit_price", 135_000_000)),
                eBh2.getId(), "SEED", "", now);

        // ANOMALY #2: Cash >= 20M
        JournalEntry ePc1 = addEntry("PC-2612-01", "2026-12-10", "CASH_PAYMENT", "Chi tiền mặt mua máy chiếu hội nghị 4K — Thế Giới Di Động", "TGDD-0921", "NCC-TGDD", false, now, pMap, List.of(
                line("6422", 22_000_000, 0, "Mua máy chiếu hội nghị phòng họp", "NCC-TGDD"),
                line("1331", 2_200_000, 0, "VAT đầu vào 10% HĐ TGDD-0921 (Rủi ro chi TM >= 20tr)", "NCC-TGDD"),
                line("1111", 0, 24_200_000, "Chi tiền mặt tại quỹ", "NCC-TGDD")
        ));
        addInvoice("TGDD-0921", "1C26TTG", "2026-12-10", "2026-12-10", "INBOUND", pMap.get("NCC-TGDD"),
                22_000_000, 10.0, 2_200_000, 24_200_000, "CASH", "PAID", 24_200_000,
                List.of(Map.of("name", "Máy chiếu hội nghị Epson 4K Laser", "qty", 1, "unit_price", 22_000_000)),
                ePc1.getId(), "SEED", "Thanh toán bằng tiền mặt >= 20 triệu đồng", now);

        JournalEntry eBh3 = addEntry("BH-2612-03", "2026-12-11", "SALES", "Xuất bán 12 bộ màn hình & thiết bị phòng lab cho EduTech", "MT-000103", "KH-EDUTECH", false, now, pMap, List.of(
                line("131", 129_600_000, 0, "Phải thu KH EduTech HĐ MT-000103", "KH-EDUTECH"),
                line("5111", 0, 120_000_000, "Doanh thu bán thiết bị tin học", "KH-EDUTECH"),
                line("33311", 0, 9_600_000, "Thuế GTGT đầu ra 8%", "KH-EDUTECH")
        ));
        addEntry("XK-2612-02", "2026-12-11", "COGS", "Ghi nhận giá vốn xuất kho 12 bộ thiết bị EduTech", "MT-000103", "KH-EDUTECH", false, now, pMap, List.of(
                line("632", 82_000_000, 0, "Giá vốn 12 bộ thiết bị", "KH-EDUTECH"),
                line("1561", 0, 82_000_000, "Xuất kho hàng hóa", null)
        ));
        addInvoice("MT-000103", "1C26TMT", "2026-12-11", "2026-12-15", "OUTBOUND", pMap.get("KH-EDUTECH"),
                120_000_000, 8.0, 9_600_000, 129_600_000, "BANK_TRANSFER", "UNPAID", 0,
                List.of(Map.of("name", "Màn hình Dell UltraSharp 27 inch & phụ kiện", "qty", 12, "unit_price", 10_000_000)),
                eBh3.getId(), "SEED", "", now);

        JournalEntry ePc2 = addEntry("PC-2612-02", "2026-12-12", "CASH_PAYMENT", "Chi tiền mặt mua văn phòng phẩm tháng 12 — VPP Hồng Hà", "HH-00319", "NCC-HONGHA", false, now, pMap, List.of(
                line("6422", 3_200_000, 0, "Giấy in A4, mực in & bút văn phòng", "NCC-HONGHA"),
                line("1331", 256_000, 0, "VAT đầu vào 8% HĐ HH-00319", "NCC-HONGHA"),
                line("1111", 0, 3_456_000, "Chi tiền mặt tại quỹ", "NCC-HONGHA")
        ));
        addInvoice("HH-00319", "1C26THH", "2026-12-12", "2026-12-12", "INBOUND", pMap.get("NCC-HONGHA"),
                3_200_000, 8.0, 256_000, 3_456_000, "CASH", "PAID", 3_456_000,
                List.of(Map.of("name", "Văn phòng phẩm tổng hợp tháng 12", "qty", 1, "unit_price", 3_200_000)),
                ePc2.getId(), "SEED", "", now);

        // ANOMALY #3: Entertainment expense exceeding limit (18.5M > 10M)
        JournalEntry eCp4 = addEntry("CP-2612-04", "2026-12-13", "EXPENSE", "Chi phí tiếp khách đối tác cuối năm — Nhà hàng Phố Cổ", "PC-00778", "NCC-PHOCO", false, now, pMap, List.of(
                line("6428", 16_818_182, 0, "Chi phí tiếp khách (vượt định mức 10tr/lần)", "NCC-PHOCO"),
                line("1331", 1_681_818, 0, "VAT đầu vào 10% HĐ PC-00778", "NCC-PHOCO"),
                line("1121", 0, 18_500_000, "Chuyển khoản Nhà hàng Phố Cổ", "NCC-PHOCO")
        ));
        addInvoice("PC-00778", "1C26TPC", "2026-12-13", "2026-12-13", "INBOUND", pMap.get("NCC-PHOCO"),
                16_818_182, 10.0, 1_681_818, 18_500_000, "BANK_TRANSFER", "PAID", 18_500_000,
                List.of(Map.of("name", "Dịch vụ ăn uống tiếp khách đối tác", "qty", 1, "unit_price", 16_818_182)),
                eCp4.getId(), "SEED", "", now);

        JournalEntry eCp5 = addEntry("CP-2612-05", "2026-12-14", "EXPENSE", "Chi phí chiến dịch quảng cáo Google/Meta T12 — Digital Nova", "DN-00215", "NCC-NOVA", false, now, pMap, List.of(
                line("641", 28_000_000, 0, "Dịch vụ quảng cáo trực tuyến T12", "NCC-NOVA"),
                line("1331", 2_800_000, 0, "VAT đầu vào 10% HĐ DN-00215", "NCC-NOVA"),
                line("331", 0, 30_800_000, "Phải trả Agency Digital Nova", "NCC-NOVA")
        ));
        addInvoice("DN-00215", "1C26TDN", "2026-12-14", "2026-12-29", "INBOUND", pMap.get("NCC-NOVA"),
                28_000_000, 10.0, 2_800_000, 30_800_000, "BANK_TRANSFER", "UNPAID", 0,
                List.of(Map.of("name", "Quản trị & ngân sách quảng cáo số tháng 12", "qty", 1, "unit_price", 28_000_000)),
                eCp5.getId(), "SEED", "", now);

        JournalEntry eBh4 = addEntry("BH-2612-04", "2026-12-15", "SALES", "Dịch vụ bảo trì hệ thống Q4/2026 — Công ty TNHH Thực phẩm Xanh", "MT-000104", "KH-TPXANH", false, now, pMap, List.of(
                line("131", 64_800_000, 0, "Phải thu KH Thực phẩm Xanh", "KH-TPXANH"),
                line("5113", 0, 60_000_000, "Doanh thu dịch vụ bảo trì Q4", "KH-TPXANH"),
                line("33311", 0, 4_800_000, "Thuế GTGT đầu ra 8%", "KH-TPXANH")
        ));
        addInvoice("MT-000104", "1C26TMT", "2026-12-15", "2026-12-30", "OUTBOUND", pMap.get("KH-TPXANH"),
                60_000_000, 8.0, 4_800_000, 64_800_000, "BANK_TRANSFER", "UNPAID", 0,
                List.of(Map.of("name", "Gói bảo trì & vận hành hệ thống phần mềm Q4/2026", "qty", 1, "unit_price", 60_000_000)),
                eBh4.getId(), "SEED", "", now);

        addEntry("PL-2612-01", "2026-12-16", "PAYROLL", "Hạch toán bảng lương và trích BHXH tháng 12/2026", "BL-2612", null, false, now, pMap, List.of(
                line("6421", 85_000_000, 0, "Lương bộ phận quản lý T12", null),
                line("641", 32_000_000, 0, "Lương bộ phận kinh doanh T12", null),
                line("334", 0, 104_715_000, "Lương thực lĩnh trả nhân viên", null),
                line("338", 0, 12_285_000, "BHXH, BHYT, BHTN phải nộp", null)
        ));
        JournalEntry eBn2 = addEntry("BN-2612-02", "2026-12-16", "BANK_PAYMENT", "Chuyển khoản thanh toán lương tháng 12/2026 cho nhân viên", "BL-2612", null, false, now, pMap, List.of(
                line("334", 104_715_000, 0, "Chi trả lương T12", null),
                line("1121", 0, 104_715_000, "Báo nợ Vietcombank (chi lương)", null)
        ));

        bankRepo.saveAll(List.of(
                bankTx("VCB-2612-001", "2026-12-04", "CONG TY CP CONG NGHE SAO MAI TT HD MT-000101", 172_800_000, 1_032_800_000, "MATCHED", eBc1.getId(), invBh1.getId(), 1.0, now, "SEED"),
                bankTx("VCB-2612-002", "2026-12-05", "CK TRA NO KY TRUOC CONG TY PHAN PHOI FPT UNC-0512", -124_000_000, 908_800_000, "MATCHED", eBn1.getId(), null, 1.0, now, "SEED"),
                bankTx("VCB-2612-003", "2026-12-06", "THANH TOAN TIEN THUE VP T12 KEANGNAM OFFICE HD KN-004512", -38_500_000, 870_300_000, "UNMATCHED", null, null, 0.0, null, null),
                bankTx("VCB-2612-004", "2026-12-13", "CK NHA HANG AM THUC PHO CO THANH TOAN HD PC-00778", -18_500_000, 851_800_000, "UNMATCHED", null, null, 0.0, null, null),
                bankTx("VCB-2612-005", "2026-12-15", "LOGISTICS DAI DUONG CHUYEN KHOAN TT HD MT-000102 ERP", 145_800_000, 997_600_000, "UNMATCHED", null, null, 0.0, null, null),
                bankTx("VCB-2612-006", "2026-12-16", "CHI LUONG THANG 12/2026 THEO BANG LUONG BL-2612", -104_715_000, 892_885_000, "MATCHED", eBn2.getId(), null, 1.0, now, "SEED"),
                bankTx("VCB-2612-007", "2026-12-16", "PHI QUAN LY TAI KHOAN VA CHUYEN TIEN THANG 12 VCB", -55_000, 892_830_000, "UNMATCHED", null, null, 0.0, null, null),
                bankTx("VCB-2612-008", "2026-12-17", "TRA LAI TIEN GUI KHONG KY HAN THANG 12/2026 VCB", 1_250_000, 894_080_000, "UNMATCHED", null, null, 0.0, null, null),
                bankTx("VCB-2612-009", "2026-12-17", "THANH TOAN VIETTEL IDC HD-000142 CLOUD SERVER T12", -13_200_000, 880_880_000, "UNMATCHED", null, null, 0.0, null, null)
        ));

        Map<String, Object> starterPayload = new LinkedHashMap<>();
        starterPayload.put("entry_date", "2026-12-17");
        starterPayload.put("entry_type", "BANK_PAYMENT");
        starterPayload.put("description", "Hạch toán phí quản lý tài khoản & chuyển tiền tháng 12 Vietcombank (VCB-2612-007)");
        starterPayload.put("reference_no", "VCB-2612-007");
        starterPayload.put("bank_tx_ref", "VCB-2612-007");
        starterPayload.put("lines", List.of(
                Map.of("account_code", "6428", "debit", 55_000, "credit", 0, "memo", "Phí dịch vụ ngân hàng VCB T12"),
                Map.of("account_code", "1121", "debit", 0, "credit", 55_000, "memo", "Trích nợ tự động tài khoản VCB")
        ));

        AiProposal starter = new AiProposal();
        starter.setProposalType("BANK_CREATE_AND_MATCH");
        starter.setAgentName("Bank Reconcile Agent (Xero JAX)");
        starter.setTitle("Hạch toán & khớp phí ngân hàng VCB (55.000đ)");
        starter.setSummary("Phát hiện dòng sao kê VCB-2612-007 chi 55.000đ phí ngân hàng chưa ghi sổ. Đề xuất hạch toán Nợ 6428 / Có 1121 và tự động đối chiếu.");
        starter.setReasoning("Khớp quy tắc định khoản #6 (Phí chuyển tiền & quản lý TK ngân hàng, độ tin cậy 98%). Chờ kế toán duyệt trước khi ghi sổ chính thức.");
        starter.setConfidence(0.98);
        starter.setPayloadJson(toJson(starterPayload));
        starter.setStatus("PENDING");
        starter.setCreatedAt(now);
        proposalRepo.save(starter);

        saveAudit(now, "SYSTEM", "SYSTEM", "INIT_SEED_DATA", "COMPANY", "0108923456",
                Map.of("company", "Công ty TNHH Thương mại & Công nghệ Minh Tâm", "period", "2026-12", "standard", "TT200", "engine", "Spring Boot + H2"));
    }

    private record LineSpec(String accountCode, double debit, double credit, String memo, String partnerCode) {}

    private LineSpec line(String acc, double dr, double cr, String memo, String pCode) {
        return new LineSpec(acc, dr, cr, memo, pCode);
    }

    private JournalEntry addEntry(
            String entryNo, String date, String type, String desc, String refNo, String partnerCode,
            boolean isOpening, String now, Map<String, Partner> pMap, List<LineSpec> specs
    ) {
        double drSum = specs.stream().mapToDouble(LineSpec::debit).sum();
        double crSum = specs.stream().mapToDouble(LineSpec::credit).sum();
        if (Math.abs(drSum - crSum) > 0.01) {
            throw new IllegalStateException("Unbalanced seed entry " + entryNo);
        }
        Long pid = partnerCode != null && pMap.containsKey(partnerCode) ? pMap.get(partnerCode).getId() : null;
        JournalEntry je = new JournalEntry();
        je.setEntryNo(entryNo);
        je.setEntryDate(date);
        je.setPeriod("2026-12");
        je.setEntryType(type);
        je.setDescription(desc);
        je.setReferenceNo(refNo);
        je.setPartnerId(pid);
        je.setStatus("POSTED");
        je.setOpening(isOpening);
        je.setClosing(false);
        je.setSourceAgent("SEED");
        je.setCreatedAt(now);

        for (LineSpec s : specs) {
            JournalLine jl = new JournalLine();
            jl.setEntry(je);
            jl.setAccountCode(s.accountCode());
            jl.setDebit(s.debit());
            jl.setCredit(s.credit());
            jl.setMemo(s.memo());
            Long lpid = s.partnerCode() != null && pMap.containsKey(s.partnerCode()) ? pMap.get(s.partnerCode()).getId() : pid;
            jl.setPartnerId(lpid);
            je.getLines().add(jl);
        }
        return entryRepo.save(je);
    }

    private Invoice addInvoice(
            String no, String series, String date, String due, String dir, Partner partner,
            double subtotal, double vatRate, double vatAmt, double total, String payMethod,
            String payStatus, double paidAmt, List<Map<String, Object>> items, Long jeId,
            String source, String notes, String now
    ) {
        Invoice inv = new Invoice();
        inv.setInvoiceNo(no);
        inv.setInvoiceSeries(series);
        inv.setInvoiceDate(date);
        inv.setDueDate(due);
        inv.setDirection(dir);
        inv.setPartnerId(partner.getId());
        inv.setPartnerName(partner.getName());
        inv.setPartnerTaxCode(partner.getTaxCode());
        inv.setSubtotal(subtotal);
        inv.setVatRate(vatRate);
        inv.setVatAmount(vatAmt);
        inv.setTotalAmount(total);
        inv.setPaymentMethod(payMethod);
        inv.setPaymentStatus(payStatus);
        inv.setPaidAmount(paidAmt);
        inv.setSource(source);
        inv.setItemsJson(toJson(items));
        inv.setJournalEntryId(jeId);
        inv.setNotes(notes);
        inv.setCreatedAt(now);
        return invoiceRepo.save(inv);
    }

    private BankTransaction bankTx(
            String ref, String date, String desc, double amt, double balAfter,
            String status, Long entryId, Long invId, double conf, String recAt, String recBy
    ) {
        BankTransaction tx = new BankTransaction();
        tx.setTxRef(ref);
        tx.setTxDate(date);
        tx.setDescription(desc);
        tx.setAmount(amt);
        tx.setBalanceAfter(balAfter);
        tx.setMatchStatus(status);
        tx.setMatchedEntryId(entryId);
        tx.setMatchedInvoiceId(invId);
        tx.setConfidenceScore(conf);
        tx.setReconciledAt(recAt);
        tx.setReconciledBy(recBy);
        return tx;
    }

    private void saveAudit(String ts, String actor, String actorType, String action, String entityType, String entityId, Map<String, Object> details) {
        AuditLog log = new AuditLog();
        log.setTimestamp(ts);
        log.setActor(actor);
        log.setActorType(actorType);
        log.setAction(action);
        log.setEntityType(entityType);
        log.setEntityId(entityId);
        log.setDetailsJson(toJson(details));
        auditRepo.save(log);
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }
}
