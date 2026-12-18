# KeToanAI — Multi-Agent Accounting Suite (TT200 · Spring Boot + Spring AI)

Hệ thống kế toán chuẩn **Thông tư 200/TT-BTC** tích hợp **5 AI Agent chuyên trách** theo mô hình **Human-in-the-Loop** (mọi thay đổi sổ cái đều tạo đề xuất để kế toán duyệt 1-click trước khi ghi sổ chính thức).

## Công nghệ chính
- **Backend:** Java 21, Spring Boot 3.5.6, Spring Data JPA, Spring AI 1.1.4 (`spring-ai-starter-model-google-genai`)
- **AI Engine:** Google Gemini (`Tool Calling` + `Vision OCR` cho ảnh/PDF hóa đơn) + chế độ Demo Fallback khi chưa cấu hình API key
- **Database:** H2 file database (mặc định) hoặc PostgreSQL (`--spring.profiles.active=postgres`)
- **Frontend:** Vanilla HTML/CSS/JS SPA phục vụ trực tiếp trên cổng `8788`

## 5 AI Agents & Phân hệ
1. **Invoice & Tax Agent (MISA AVA):** Đọc XML Hóa đơn điện tử TT78, OCR ảnh/PDF hóa đơn, kiểm tra thuế GTGT 8%/10% và cảnh báo rủi ro chi tiền mặt ≥ 20 triệu.
2. **Bookkeeping Agent (Intuit Assist):** Hạch toán kế toán kép chuẩn TT200, kiểm tra cân đối Nợ = Có, áp dụng quy tắc định khoản theo từ khóa.
3. **Bank Reconcile Agent (Xero JAX):** Đối chiếu sao kê ngân hàng tự động với chấm điểm tin cậy %, tất toán hóa đơn hoặc hạch toán phí/lãi ngân hàng.
4. **Audit & Close Agent (Sage Copilot):** Quét 6 nhóm bất thường sổ cái/thuế và điều phối 6 bước khóa sổ cuối kỳ (trích khấu hao, kết chuyển `911 → 4212`, khóa kỳ).
5. **CFO & AR/AP Agent:** Tổng quan KPI, Báo cáo KQKD (P&L), Cân đối phát sinh, Tờ khai GTGT, Tuổi nợ phải thu/phải trả và soạn email nhắc nợ.

## Yêu cầu môi trường
- **Java 21** (`JDK 21`)
- **Maven 3.9+**

## Build & Chạy ứng dụng

### 1. Build file JAR
```bash
cd backend-spring
mvn clean package
```

### 2. Chạy ứng dụng
```bash
java -Dfile.encoding=UTF-8 -jar backend-spring/target/ketoan-ai-spring-1.0.0.jar \
  --ketoan.data-dir=./data \
  --ketoan.samples-dir=./samples \
  --ketoan.frontend-dir=./frontend
```

Hoặc trên Windows (khi có sẵn Portable JDK 21 trong `tools/jdk-21`):
```cmd
launch_ketoan_spring.bat
```

Truy cập giao diện tại: `http://127.0.0.1:8788`

### 3. Cấu hình Gemini API Key
Bạn có thể chọn 1 trong 2 cách:
- Đặt biến môi trường trước khi chạy:
  ```bash
  export GEMINI_API_KEY="your-api-key"
  ```
- Hoặc vào mục **Cài đặt Gemini API** trên giao diện web để nhập và lưu key (lưu cục bộ tại `data/local_config.json`, đã được loại trừ trong `.gitignore`).

### 4. Chạy với PostgreSQL (tùy chọn)
```bash
java -jar backend-spring/target/ketoan-ai-spring-1.0.0.jar --spring.profiles.active=postgres
```
Cấu hình biến môi trường: `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASS`.

## Chạy Unit / Integration Tests
```bash
cd backend-spring
mvn test
```
