/* View renderers for all 9 accounting modules in KeToanAI */
window.KeToanViews = (() => {
  const { get, post, vnd, esc, toast, openModal, closeModal, fileToBase64 } = window.KeToanAPI;

  function renderLinesMiniTable(lines) {
    if (!lines || !lines.length) return "";
    return `
      <div class="table-wrap" style="margin-top:8px;">
        <table>
          <thead><tr><th>TK TT200</th><th>Diễn giải dòng</th><th class="num">Nợ</th><th class="num">Có</th></tr></thead>
          <tbody>
            ${lines.map((l) => `
              <tr>
                <td><strong>${esc(l.account_code)}</strong></td>
                <td>${esc(l.memo || "")}</td>
                <td class="num">${l.debit > 0 ? vnd(l.debit) : ""}</td>
                <td class="num">${l.credit > 0 ? vnd(l.credit) : ""}</td>
              </tr>
            `).join("")}
          </tbody>
        </table>
      </div>
    `;
  }

  function renderProposalCard(p) {
    const payload = p.payload || {};
    const statusMap = {
      PENDING: '<span class="pill pill-amber">⏳ Chờ kế toán duyệt</span>',
      APPROVED: '<span class="pill pill-green">✅ Đã duyệt &amp; ghi sổ</span>',
      REJECTED: '<span class="pill pill-red">✕ Đã từ chối</span>',
    };
    let detailHtml = "";
    if (payload.lines) {
      detailHtml = renderLinesMiniTable(payload.lines);
    } else if (payload.entries && payload.entries.length) {
      detailHtml = payload.entries.map((e) => `<div class="small" style="margin-top:8px;"><strong>${esc(e.description)}</strong>${renderLinesMiniTable(e.lines)}</div>`).join("");
    }
    return `
      <div class="proposal-card ${esc(p.status)}" data-proposal-id="${p.id}">
        <div class="card-header" style="margin-bottom:6px;">
          <div>
            <span class="pill pill-violet">${esc(p.agent_name)}</span>
            <span class="pill pill-gray">Tin cậy ${Math.round((p.confidence || 0.9) * 100)}%</span>
            <strong style="margin-left:6px;">#${p.id} · ${esc(p.title)}</strong>
          </div>
          ${statusMap[p.status] || ""}
        </div>
        <div class="small">${esc(p.summary)}</div>
        <div class="proposal-reason"><strong>Suy luận AI:</strong> ${esc(p.reasoning)}</div>
        ${detailHtml}
        <div class="proposal-actions">
          ${p.status === "PENDING" ? `
            <button class="btn btn-success btn-sm" data-action="approve-proposal" data-id="${p.id}">✓ Duyệt &amp; Ghi sổ chính thức</button>
            <button class="btn btn-secondary btn-sm" data-action="reject-proposal" data-id="${p.id}">✕ Từ chối</button>
          ` : `<span class="small muted">Xử lý lúc ${esc(p.reviewed_at || "")} bởi ${esc(p.reviewed_by || "")}</span>`}
        </div>
      </div>
    `;
  }

  /* 1. CFO DASHBOARD */
  async function renderDashboard(container, ctx) {
    const data = await get("/api/dashboard");
    ctx.updateGlobalBadges(data);
    const k = data.kpis;
    const cb = data.chart_breakdown;
    const maxVal = Math.max(cb.revenue_goods + cb.revenue_services, cb.cogs, cb.admin_expense, 1);

    const bars = [
      { label: "DT Bán hàng (5111)", val: cb.revenue_goods, color: "#2563eb" },
      { label: "DT Dịch vụ (5113)", val: cb.revenue_services, color: "#0ea5e9" },
      { label: "Giá vốn (632)", val: cb.cogs, color: "#f97316" },
      { label: "CP Bán hàng (641)", val: cb.selling_expense, color: "#f59e0b" },
      { label: "CP Quản lý DN (642)", val: cb.admin_expense, color: "#ef4444" },
      { label: "Lợi nhuận sau thuế", val: cb.net_profit, color: "#10b981" },
    ];

    container.innerHTML = `
      <div class="kpi-grid">
        <div class="kpi-card">
          <div class="kpi-label">TIỀN MẶT &amp; NGÂN HÀNG (111+112)</div>
          <div class="kpi-value">${vnd(k.cash_and_bank)}</div>
          <div class="kpi-sub">Tiền mặt: ${vnd(k.cash_1111)} · VCB: ${vnd(k.bank_1121)}</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-label">DOANH THU THUẦN T12/2026</div>
          <div class="kpi-value" style="color:#1d4ed8;">${vnd(k.total_revenue)}</div>
          <div class="kpi-sub">Biên lãi gộp: <strong>${k.gross_margin_pct}%</strong></div>
        </div>
        <div class="kpi-card">
          <div class="kpi-label">LỢI NHUẬN SAU THUẾ (TẠM TÍNH)</div>
          <div class="kpi-value" style="color:#059669;">${vnd(k.net_profit)}</div>
          <div class="kpi-sub">Thuế GTGT dự kiến nộp: ${vnd(k.vat_payable)}</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-label">CÔNG NỢ PHẢI THU (131)</div>
          <div class="kpi-value" style="color:${k.overdue_ar > 0 ? "#dc2626" : "#0f172a"};">${vnd(k.receivables_131)}</div>
          <div class="kpi-sub">Quá hạn: <strong style="color:#dc2626;">${vnd(k.overdue_ar)}</strong> · Phải trả: ${vnd(k.payables_331)}</div>
        </div>
      </div>

      <div class="two-col">
        <div class="card">
          <div class="card-header">
            <h3 class="card-title">📊 Cơ cấu Doanh thu — Chi phí — Lợi nhuận (TT200)</h3>
            <button class="btn btn-secondary btn-xs" data-goto="reports">Xem BCTC →</button>
          </div>
          ${bars.map((b) => `
            <div class="bar-row">
              <div class="bar-row-head">
                <span>${b.label}</span>
                <span class="num"><strong>${vnd(b.val)}</strong></span>
              </div>
              <div class="bar-track"><div class="bar-fill" style="width:${Math.max(4, Math.round(b.val / maxVal * 100))}%;background:${b.color};"></div></div>
            </div>
          `).join("")}
        </div>

        <div class="card">
          <div class="card-header">
            <h3 class="card-title">🛡️ Cảnh báo Bất thường (Sage Copilot Clone)</h3>
            <button class="btn btn-secondary btn-xs" data-goto="audit">Xử lý (${k.anomaly_count}) →</button>
          </div>
          ${data.top_anomalies.length ? data.top_anomalies.map((a) => `
            <div style="padding:8px 0;border-bottom:1px solid #f1f5f9;">
              <div style="display:flex;justify-content:space-between;gap:8px;">
                <strong class="small">${esc(a.title)}</strong>
                <span class="pill ${a.severity === "HIGH" ? "pill-red" : a.severity === "MEDIUM" ? "pill-amber" : "pill-blue"}">${a.severity}</span>
              </div>
              <div class="small muted" style="margin-top:2px;">${esc(a.recommendation)}</div>
            </div>
          `).join("") : '<div class="muted small">Không có cảnh báo bất thường nào!</div>'}
        </div>
      </div>

      <div class="card">
        <div class="card-header">
          <h3 class="card-title">🤖 Hệ sinh thái 5 AI Agent Kế toán Chuyên trách (Powered by Gemini API)</h3>
          <span class="pill pill-violet">Tiến độ khóa sổ T12: ${k.close_progress_pct}%</span>
        </div>
        <div class="agent-grid">
          ${data.agents.filter((a) => a.id !== "auto").map((a) => `
            <div class="agent-card">
              <div class="agent-card-top">
                <span class="agent-card-name">${esc(a.name)}</span>
                <span class="pill pill-blue">${esc(a.inspiration)}</span>
              </div>
              <div class="agent-card-desc">${esc(a.role)}</div>
              <div style="display:flex;gap:6px;margin-top:4px;">
                <button class="btn btn-secondary btn-xs" data-pick-agent="${a.id}">💬 Chat Agent</button>
                <button class="btn btn-primary btn-xs" data-goto="${a.id === "invoice" ? "invoices" : a.id === "bookkeeping" ? "ledger" : a.id === "reconcile" ? "bank" : a.id === "audit" ? "audit" : "reports"}">Mở phân hệ</button>
              </div>
            </div>
          `).join("")}
        </div>
      </div>
    `;
  }

  /* 2. APPROVAL INBOX (HUMAN-IN-THE-LOOP) */
  let proposalFilter = "PENDING";
  async function renderProposals(container, ctx) {
    const q = proposalFilter === "ALL" ? "" : `?status=${proposalFilter}`;
    const data = await get(`/api/proposals${q}`);
    container.innerHTML = `
      <div class="card">
        <div class="card-header">
          <div>
            <h3 class="card-title">✅ Hàng chờ Phê duyệt AI (Human-in-the-Loop Gate)</h3>
            <div class="small muted">Mọi bút toán do AI đề xuất đều đi qua đây để kế toán kiểm tra Nợ/Có và bấm duyệt 1-click trước khi ghi sổ cái.</div>
          </div>
          <div class="tabs" style="margin:0;">
            <button class="tab-btn ${proposalFilter === "PENDING" ? "active" : ""}" data-prop-filter="PENDING">Đang chờ duyệt</button>
            <button class="tab-btn ${proposalFilter === "ALL" ? "active" : ""}" data-prop-filter="ALL">Tất cả lịch sử</button>
          </div>
        </div>
        <div id="proposalList">
          ${data.proposals.length ? data.proposals.map(renderProposalCard).join("") : '<div class="muted" style="padding:20px;text-align:center;">Không có đề xuất nào trong danh sách này. Hãy thử yêu cầu AI Copilot hạch toán, số hóa hóa đơn hoặc đối chiếu sao kê!</div>'}
        </div>
      </div>
    `;
    container.querySelectorAll("[data-prop-filter]").forEach((btn) => {
      btn.onclick = () => {
        proposalFilter = btn.dataset.propFilter;
        ctx.refreshCurrentView();
      };
    });
  }

  /* 3. INVOICES & DIGITIZATION (MISA AVA CLONE) */
  let lastIngestResult = null;
  async function renderInvoices(container, ctx) {
    const data = await get("/api/invoices");
    container.innerHTML = `
      <div class="card">
        <div class="card-header">
          <div>
            <h3 class="card-title">🧾 Số hóa Hóa đơn Điện tử XML TT78 &amp; Ảnh OCR (MISA AVA Clone)</h3>
            <div class="small muted">Tự động bóc tách hóa đơn bằng Parser XML chuẩn Tổng cục Thuế hoặc Gemini Vision OCR, kiểm tra thuế suất 8%/10% và lập đề xuất hạch toán TT200.</div>
          </div>
        </div>

        <div class="dropzone" id="invoiceDropzone">
          <div class="dropzone-icon">📄</div>
          <div><strong>Kéo thả hoặc bấm để chọn Hóa đơn (.XML TT78, .PNG, .JPG, .PDF)</strong></div>
          <div class="small muted" style="margin-top:4px;">Ảnh/PDF sẽ được gửi qua Gemini Vision API (Structured JSON) khi đã nhập API Key</div>
          <input type="file" id="invoiceFileInput" accept=".xml,.png,.jpg,.jpeg,.webp,.pdf" hidden />
        </div>

        <div class="toolbar" style="margin-top:12px;margin-bottom:0;">
          <span class="small muted">Test nhanh bằng Hóa đơn XML mẫu chuẩn TT78:</span>
          <button class="btn btn-violet btn-sm" id="btnSampleXml1">⚡ Nạp HĐ Nhập hàng FPT (140,4tr · VAT 8%)</button>
          <button class="btn btn-violet btn-sm" id="btnSampleXml2">⚡ Nạp HĐ Tiền điện EVN (5,28tr · VAT 10%)</button>
        </div>

        <div id="ingestPreviewArea" style="margin-top:14px;">
          ${lastIngestResult ? renderIngestPreview(lastIngestResult) : ""}
        </div>
      </div>

      <div class="card">
        <div class="card-header">
          <h3 class="card-title">Danh sách Hóa đơn Đầu vào &amp; Đầu ra (${data.invoices.length})</h3>
        </div>
        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Số HĐ</th><th>Ngày</th><th>Loại</th><th>Đối tác</th><th>Nguồn</th>
                <th class="num">Tiền hàng</th><th class="num">VAT</th><th class="num">Tổng tiền</th><th>TT / Sổ</th>
              </tr>
            </thead>
            <tbody>
              ${data.invoices.map((i) => `
                <tr class="${i.journal_status === "VOID" ? "void-row" : ""}">
                  <td><strong>${esc(i.invoice_no)}</strong><div class="small muted">${esc(i.invoice_series)}</div></td>
                  <td>${esc(i.invoice_date)}</td>
                  <td><span class="pill ${i.direction === "OUTBOUND" ? "pill-green" : "pill-blue"}">${i.direction === "OUTBOUND" ? "Bán ra" : "Mua vào"}</span></td>
                  <td>${esc(i.partner_name)}<div class="small muted">MST: ${esc(i.partner_tax_code || "-")}</div></td>
                  <td><span class="pill pill-gray">${esc(i.source)}</span></td>
                  <td class="num">${vnd(i.subtotal)}</td>
                  <td class="num">${vnd(i.vat_amount)} <span class="small muted">(${i.vat_rate}%)</span></td>
                  <td class="num"><strong>${vnd(i.total_amount)}</strong></td>
                  <td>
                    <span class="pill ${i.payment_status === "PAID" ? "pill-green" : "pill-amber"}">${i.payment_status === "PAID" ? "Đã TT" : "Chưa TT"}</span>
                    ${i.payment_method === "CASH" && i.total_amount >= 20000000 ? '<div class="small" style="color:#dc2626;font-weight:700;">⚠️ TM ≥20tr</div>' : ""}
                  </td>
                </tr>
              `).join("")}
            </tbody>
          </table>
        </div>
      </div>
    `;

    const handleIngest = async (payload) => {
      try {
        toast("Invoice Agent (MISA AVA) đang bóc tách hóa đơn...", "info");
        const res = await post("/api/invoices/ingest", payload);
        lastIngestResult = res;
        toast(`Đã số hóa HĐ ${res.extracted.invoice_no} & tạo Đề xuất #${res.proposal.id}!`, "success");
        await ctx.refreshAll();
      } catch (err) {
        toast(err.message, "error");
      }
    };

    const dz = container.querySelector("#invoiceDropzone");
    const fi = container.querySelector("#invoiceFileInput");
    dz.onclick = () => fi.click();
    dz.ondragover = (e) => { e.preventDefault(); dz.classList.add("dragover"); };
    dz.ondragleave = () => dz.classList.remove("dragover");
    dz.ondrop = async (e) => {
      e.preventDefault();
      dz.classList.remove("dragover");
      const file = e.dataTransfer.files[0];
      if (!file) return;
      const b64 = await fileToBase64(file);
      await handleIngest({ filename: file.name, mime_type: file.type || "application/octet-stream", base64: b64 });
    };
    fi.onchange = async () => {
      const file = fi.files[0];
      if (!file) return;
      const b64 = await fileToBase64(file);
      await handleIngest({ filename: file.name, mime_type: file.type || "application/octet-stream", base64: b64 });
    };
    container.querySelector("#btnSampleXml1").onclick = () => handleIngest({ sample_name: "hoa_don_nhap_hang_tt78.xml" });
    container.querySelector("#btnSampleXml2").onclick = () => handleIngest({ sample_name: "hoa_don_dien_van_phong_tt78.xml" });
  }

  function renderIngestPreview(res) {
    const ext = res.extracted;
    return `
      <div style="border:1px solid #bfdbfe;background:#f8fbff;border-radius:10px;padding:12px;">
        <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
          <strong>Kết quả Bóc tách gần nhất: HĐ ${esc(ext.invoice_no)} — ${esc(ext.partner_name)}</strong>
          <span class="pill pill-violet">${esc(res.mode)}</span>
        </div>
        <div class="small">
          Ngày: <strong>${esc(ext.invoice_date)}</strong> · MST: <strong>${esc(ext.partner_tax_code || "-")}</strong> ·
          Tiền hàng: <strong>${vnd(ext.subtotal)}</strong> · VAT (${ext.vat_rate}%): <strong>${vnd(ext.vat_amount)}</strong> ·
          Tổng: <strong>${vnd(ext.total_amount)}</strong>
        </div>
        <div class="small muted" style="margin-top:4px;">
          <strong>Kiểm tra thuế GTGT (MISA AVA):</strong> ${esc(res.vat_policy_check.legal_note)}
        </div>
        ${res.warnings && res.warnings.length ? `<div class="small" style="color:#dc2626;margin-top:6px;font-weight:600;">⚠️ ${esc(res.warnings.join(" | "))}</div>` : ""}
        <div style="margin-top:10px;">${renderProposalCard(res.proposal)}</div>
      </div>
    `;
  }

  /* 4. GENERAL LEDGER & AUTO-BOOKKEEPING RULES (INTUIT ASSIST CLONE) */
  let ledgerTab = "journals";
  let ledgerAccFilter = "";
  let ledgerSearch = "";
  async function renderLedger(container, ctx) {
    const [accData, jData, rData] = await Promise.all([
      get("/api/accounts"),
      get(`/api/journals?account=${encodeURIComponent(ledgerAccFilter)}&q=${encodeURIComponent(ledgerSearch)}`),
      get("/api/rules"),
    ]);

    container.innerHTML = `
      <div class="tabs">
        <button class="tab-btn ${ledgerTab === "journals" ? "active" : ""}" data-ltab="journals">📒 Sổ Cái &amp; Chứng từ (${jData.entries.length})</button>
        <button class="tab-btn ${ledgerTab === "rules" ? "active" : ""}" data-ltab="rules">⚡ Quy tắc Hạch toán Tự động (${rData.rules.length})</button>
        <button class="tab-btn ${ledgerTab === "coa" ? "active" : ""}" data-ltab="coa">🏛️ Hệ thống Tài khoản TT200 (${accData.accounts.length})</button>
        <button class="btn btn-primary btn-sm" style="margin-left:auto;" id="btnNewManualEntry">+ Lập chứng từ thủ công</button>
      </div>

      ${ledgerTab === "journals" ? `
        <div class="card">
          <div class="toolbar">
            <input type="text" id="ledgerSearchInput" placeholder="Tìm số chứng từ, diễn giải, số HĐ..." value="${esc(ledgerSearch)}" style="min-width:250px;" />
            <select id="ledgerAccSelect">
              <option value="">-- Tất cả tài khoản TT200 --</option>
              ${accData.accounts.map((a) => `<option value="${a.code}" ${ledgerAccFilter === a.code ? "selected" : ""}>${a.code} — ${esc(a.name)}</option>`).join("")}
            </select>
            <button class="btn btn-secondary btn-sm" id="btnFilterLedger">Lọc</button>
          </div>
          <div class="table-wrap">
            <table>
              <thead><tr><th>Số CT</th><th>Ngày</th><th>Diễn giải &amp; Chi tiết định khoản Nợ / Có</th><th>Nguồn</th><th class="num">Giá trị</th><th>Trạng thái</th></tr></thead>
              <tbody>
                ${jData.entries.map((e) => `
                  <tr class="${e.status === "VOID" ? "void-row" : ""}">
                    <td><strong>${esc(e.entry_no)}</strong><div class="small muted">${esc(e.reference_no || "")}</div></td>
                    <td>${esc(e.entry_date)}</td>
                    <td>
                      <div><strong>${esc(e.description)}</strong></div>
                      <div class="small muted" style="margin-top:4px;">
                        ${e.lines.map((l) => l.debit > 0
                          ? `<span style="margin-right:10px;color:#1d4ed8;">Nợ <strong>${l.account_code}</strong>: ${vnd(l.debit)}</span>`
                          : `<span style="margin-right:10px;color:#059669;">Có <strong>${l.account_code}</strong>: ${vnd(l.credit)}</span>`
                        ).join("")}
                      </div>
                    </td>
                    <td><span class="pill ${e.source_agent === "USER" || e.source_agent === "SEED" ? "pill-gray" : "pill-violet"}">${esc(e.source_agent)}</span></td>
                    <td class="num"><strong>${vnd(e.total_amount)}</strong></td>
                    <td><span class="pill ${e.status === "POSTED" ? "pill-green" : "pill-red"}">${e.status}</span></td>
                  </tr>
                `).join("")}
              </tbody>
            </table>
          </div>
        </div>
      ` : ledgerTab === "rules" ? `
        <div class="card">
          <div class="card-header"><h3 class="card-title">⚡ Bộ Quy tắc Định khoản Thông minh (Intuit Assist &amp; MISA AVA)</h3></div>
          <div class="table-wrap">
            <table>
              <thead><tr><th>Tên quy tắc</th><th>Từ khóa nhận diện</th><th>TK Nợ</th><th>TK Có</th><th>VAT mặc định</th><th class="num">Số lần áp dụng</th></tr></thead>
              <tbody>
                ${rData.rules.map((r) => `
                  <tr>
                    <td><strong>${esc(r.rule_name)}</strong></td>
                    <td><code>${esc(r.keyword)}</code></td>
                    <td><span class="pill pill-blue">${r.debit_account}</span></td>
                    <td><span class="pill pill-green">${r.credit_account}</span></td>
                    <td>${r.default_vat_rate}%</td>
                    <td class="num"><strong>${r.hit_count}</strong></td>
                  </tr>
                `).join("")}
              </tbody>
            </table>
          </div>
        </div>
      ` : `
        <div class="card">
          <div class="card-header"><h3 class="card-title">🏛️ Danh mục Tài khoản Chuẩn Thông tư 200/TT-BTC</h3></div>
          <div class="table-wrap">
            <table>
              <thead><tr><th>Mã TK</th><th>Tên Tài khoản</th><th>Phân loại</th><th>Số dư bình thường</th></tr></thead>
              <tbody>
                ${accData.accounts.map((a) => `
                  <tr>
                    <td><strong>${a.code}</strong></td>
                    <td>${esc(a.name)}</td>
                    <td><span class="pill pill-gray">${a.category}</span></td>
                    <td><span class="pill ${a.normal_side === "DEBIT" ? "pill-blue" : "pill-green"}">${a.normal_side === "DEBIT" ? "Bên Nợ" : "Bên Có"}</span></td>
                  </tr>
                `).join("")}
              </tbody>
            </table>
          </div>
        </div>
      `}
    `;

    container.querySelectorAll("[data-ltab]").forEach((b) => {
      b.onclick = () => { ledgerTab = b.dataset.ltab; ctx.refreshCurrentView(); };
    });
    const filterBtn = container.querySelector("#btnFilterLedger");
    if (filterBtn) {
      filterBtn.onclick = () => {
        ledgerSearch = container.querySelector("#ledgerSearchInput").value;
        ledgerAccFilter = container.querySelector("#ledgerAccSelect").value;
        ctx.refreshCurrentView();
      };
    }
    container.querySelector("#btnNewManualEntry").onclick = () => openManualEntryModal(accData.accounts, ctx);
  }

  function openManualEntryModal(accounts, ctx) {
    const opts = accounts.map((a) => `<option value="${a.code}">${a.code} - ${esc(a.name)}</option>`).join("");
    openModal("Lập Chứng từ Kế toán Kép (TT200)", `
      <form id="manualEntryForm">
        <div style="display:grid;grid-template-columns:1fr 1fr;gap:10px;margin-bottom:10px;">
          <div><label class="small muted">Ngày chứng từ</label><input type="date" id="meDate" value="2026-12-18" style="width:100%;" required /></div>
          <div><label class="small muted">Số tham chiếu / HĐ</label><input type="text" id="meRef" placeholder="VD: PC-001" style="width:100%;" /></div>
        </div>
        <div style="margin-bottom:12px;">
          <label class="small muted">Diễn giải nghiệp vụ</label>
          <input type="text" id="meDesc" placeholder="VD: Chi tiền mặt mua nước uống tiếp khách" style="width:100%;" required />
        </div>
        <div style="display:grid;grid-template-columns:1.5fr 1fr 1fr;gap:8px;margin-bottom:8px;">
          <select id="meAcc1">${opts}</select>
          <input type="number" id="meDr1" placeholder="Số tiền Nợ" value="2000000" min="0" />
          <input type="number" id="meCr1" placeholder="Số tiền Có" value="0" min="0" />
        </div>
        <div style="display:grid;grid-template-columns:1.5fr 1fr 1fr;gap:8px;margin-bottom:12px;">
          <select id="meAcc2">${opts}</select>
          <input type="number" id="meDr2" placeholder="Số tiền Nợ" value="0" min="0" />
          <input type="number" id="meCr2" placeholder="Số tiền Có" value="2000000" min="0" />
        </div>
        <div style="display:flex;justify-content:flex-end;gap:8px;">
          <button type="button" class="btn btn-secondary" id="meCancel">Hủy</button>
          <button type="submit" class="btn btn-primary">Ghi sổ chính thức</button>
        </div>
      </form>
    `);
    document.getElementById("meAcc1").value = "6422";
    document.getElementById("meAcc2").value = "1111";
    document.getElementById("meCancel").onclick = closeModal;
    document.getElementById("manualEntryForm").onsubmit = async (e) => {
      e.preventDefault();
      try {
        await post("/api/journals", {
          entry_date: document.getElementById("meDate").value,
          reference_no: document.getElementById("meRef").value,
          description: document.getElementById("meDesc").value,
          lines: [
            { account_code: document.getElementById("meAcc1").value, debit: Number(document.getElementById("meDr1").value), credit: Number(document.getElementById("meCr1").value) },
            { account_code: document.getElementById("meAcc2").value, debit: Number(document.getElementById("meDr2").value), credit: Number(document.getElementById("meCr2").value) },
          ],
        });
        toast("Đã ghi sổ chứng từ mới thành công!", "success");
        closeModal();
        await ctx.refreshAll();
      } catch (err) {
        toast(err.message, "error");
      }
    };
  }

  /* 5. BANK RECONCILIATION (XERO JAX CLONE) */
  async function renderBank(container, ctx) {
    const data = await get("/api/bank");
    const unmatched = data.transactions.filter((t) => t.match_status !== "MATCHED");
    const matched = data.transactions.filter((t) => t.match_status === "MATCHED");

    container.innerHTML = `
      <div class="kpi-grid" style="grid-template-columns:repeat(3,1fr);">
        <div class="kpi-card">
          <div class="kpi-label">SỐ DƯ SỔ CÁI TK 1121 (VCB)</div>
          <div class="kpi-value">${vnd(data.gl_1121_balance)}</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-label">SỐ DƯ SAO KÊ NGÂN HÀNG</div>
          <div class="kpi-value" style="color:#1d4ed8;">${vnd(data.bank_statement_balance)}</div>
        </div>
        <div class="kpi-card">
          <div class="kpi-label">CHÊNH LỆCH CHƯA ĐỐI CHIẾU</div>
          <div class="kpi-value" style="color:${Math.abs(data.difference) > 0 ? "#dc2626" : "#059669"};">${vnd(data.difference)}</div>
          <div class="kpi-sub">${unmatched.length} dòng chưa khớp · ${matched.length} dòng đã khớp</div>
        </div>
      </div>

      <div class="card">
        <div class="card-header">
          <div>
            <h3 class="card-title">🏦 Đối chiếu Sao kê Ngân hàng Thông minh (Xero JAX Clone)</h3>
            <div class="small muted">AI tự đối sánh dòng tiền Vietcombank với Sổ cái TK 1121, Hóa đơn công nợ và Quy tắc phí/lãi ngân hàng.</div>
          </div>
          <div style="display:flex;gap:8px;">
            <button class="btn btn-violet btn-sm" id="btnAutoReconcile">✨ AI Đối chiếu Tự động</button>
            <button class="btn btn-secondary btn-sm" id="btnImportSampleCsv">+ Nạp thêm CSV sao kê mẫu</button>
          </div>
        </div>

        ${unmatched.length ? unmatched.map((t) => {
          const sug = t.suggestion;
          const pct = Math.round((t.confidence_score || 0) * 100);
          return `
            <div class="recon-card">
              <div class="recon-left">
                <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:4px;">
                  <strong>${esc(t.tx_ref)}</strong>
                  <span class="small muted">${esc(t.tx_date)} · ${esc(t.bank_name)}</span>
                </div>
                <div class="recon-amount ${t.amount >= 0 ? "inflow" : "outflow"}">${t.amount >= 0 ? "+" : ""}${vnd(t.amount)}</div>
                <div class="small" style="margin-top:6px;">${esc(t.description)}</div>
              </div>
              <div>
                ${sug ? `
                  <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px;">
                    <span class="pill pill-violet">✨ Gợi ý Xero JAX Agent</span>
                    <span class="pill ${pct >= 90 ? "pill-green" : "pill-amber"}">Tin cậy ${pct}%</span>
                  </div>
                  <div style="font-weight:700;font-size:13px;margin-bottom:4px;">${esc(sug.label)}</div>
                  <div class="small muted" style="margin-bottom:10px;">${esc((sug.reasons || []).join(" · "))}</div>
                  <div style="display:flex;gap:8px;flex-wrap:wrap;">
                    <button class="btn btn-success btn-sm" data-match-tx="${esc(t.tx_ref)}" data-immediate="1">✓ Khớp &amp; Ghi sổ 1-Click</button>
                    <button class="btn btn-secondary btn-sm" data-match-tx="${esc(t.tx_ref)}" data-immediate="0">Đưa vào Hàng chờ duyệt</button>
                  </div>
                ` : `
                  <div class="muted small" style="padding:12px 0;">Chưa quét gợi ý AI. Bấm <strong>"AI Đối chiếu Tự động"</strong> ở góc trên để Xero JAX Agent tìm cặp khớp!</div>
                `}
              </div>
            </div>
          `;
        }).join("") : '<div style="padding:20px;text-align:center;color:#059669;font-weight:700;">✅ Tuyệt vời! 100% giao dịch sao kê Vietcombank đã được đối chiếu khớp hoàn toàn!</div>'}
      </div>

      <div class="card">
        <div class="card-header"><h3 class="card-title">Giao dịch Đã đối chiếu (${matched.length})</h3></div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Mã GD</th><th>Ngày</th><th>Nội dung chuyển khoản</th><th class="num">Số tiền</th><th>Chứng từ khớp</th><th>Người/Agent khớp</th></tr></thead>
            <tbody>
              ${matched.map((t) => `
                <tr>
                  <td><strong>${esc(t.tx_ref)}</strong></td>
                  <td>${esc(t.tx_date)}</td>
                  <td>${esc(t.description)}</td>
                  <td class="num" style="color:${t.amount >= 0 ? "#059669" : "#dc2626"};"><strong>${t.amount >= 0 ? "+" : ""}${vnd(t.amount)}</strong></td>
                  <td><span class="pill pill-green">${esc(t.matched_entry_no || "Đã khớp")}</span></td>
                  <td class="small muted">${esc(t.reconciled_by || "")}</td>
                </tr>
              `).join("")}
            </tbody>
          </table>
        </div>
      </div>
    `;

    container.querySelector("#btnAutoReconcile").onclick = async () => {
      try {
        const res = await post("/api/bank/auto-reconcile", {});
        toast(`Xero JAX Agent đã gợi ý khớp ${res.suggested_count}/${res.scanned_count} giao dịch!`, "success");
        await ctx.refreshAll();
      } catch (err) { toast(err.message, "error"); }
    };
    container.querySelector("#btnImportSampleCsv").onclick = async () => {
      try {
        const res = await post("/api/bank/import-csv", { sample_name: "sao_ke_bo_sung.csv" });
        toast(`Đã nhập thêm ${res.inserted} dòng sao kê mới (bỏ qua ${res.skipped} dòng trùng).`, "success");
        await ctx.refreshAll();
      } catch (err) { toast(err.message, "error"); }
    };
    container.querySelectorAll("[data-match-tx]").forEach((btn) => {
      btn.onclick = async () => {
        try {
          const immediate = btn.dataset.immediate === "1";
          await post("/api/bank/match-one", { tx_ref: btn.dataset.matchTx, approve_immediately: immediate });
          toast(immediate ? `Đã khớp & ghi sổ ${btn.dataset.matchTx}!` : `Đã chuyển ${btn.dataset.matchTx} vào Hàng chờ duyệt.`, "success");
          await ctx.refreshAll();
        } catch (err) { toast(err.message, "error"); }
      };
    });
  }

  /* 6. AUDIT ANOMALIES & MONTH-END CLOSE (SAGE COPILOT CLONE) */
  async function renderAudit(container, ctx) {
    const [scan, chk] = await Promise.all([get("/api/anomalies"), get("/api/close-checklist")]);
    container.innerHTML = `
      <div class="card">
        <div class="card-header">
          <div>
            <h3 class="card-title">🛡️ Quét Bất thường Sổ cái &amp; Rủi ro Thuế (Sage Copilot Clone)</h3>
            <div class="small muted">Tự động rà soát 6 nhóm lỗi: Trùng hóa đơn, Chi tiền mặt ≥ 20tr, Vượt định mức, Nợ quá hạn >30 ngày, Lệch sao kê 1121, Thiếu khấu hao.</div>
          </div>
          <div>
            <span class="pill pill-red">Cao: ${scan.high_count}</span>
            <span class="pill pill-amber">TB: ${scan.medium_count}</span>
            <span class="pill pill-blue">Thấp: ${scan.low_count}</span>
          </div>
        </div>
        ${scan.anomalies.length ? scan.anomalies.map((a, idx) => `
          <div class="anomaly-card ${a.severity}">
            <div style="flex:1;">
              <div style="display:flex;align-items:center;gap:8px;margin-bottom:4px;">
                <span class="pill ${a.severity === "HIGH" ? "pill-red" : a.severity === "MEDIUM" ? "pill-amber" : "pill-blue"}">${a.severity}</span>
                <strong>${esc(a.title)}</strong>
              </div>
              <div class="small" style="margin-bottom:4px;">${esc(a.description)}</div>
              <div class="small muted"><strong>Khuyến nghị:</strong> ${esc(a.recommendation)} · Ảnh hưởng: <strong>${vnd(a.amount_impact)}</strong></div>
            </div>
            ${a.fix_action ? `<button class="btn btn-violet btn-sm" data-fix-idx="${idx}">✨ Nhờ AI xử lý</button>` : '<span class="pill pill-gray">Kiểm tra hồ sơ</span>'}
          </div>
        `).join("") : '<div style="padding:18px;text-align:center;color:#059669;font-weight:700;">✅ Không phát hiện bất thường nào trên Sổ cái kỳ 2026-12!</div>'}
      </div>

      <div class="card">
        <div class="card-header">
          <div>
            <h3 class="card-title">🔒 Checklist Khóa sổ Cuối kỳ Tháng 12/2026 (Month-End Close)</h3>
            <div class="small muted">Trạng thái kỳ kế toán: <strong>${chk.status === "CLOSED" ? "ĐÃ KHÓA SỔ" : "ĐANG MỞ"}</strong> · Hoàn thành ${chk.completed_steps}/${chk.total_steps} bước (${chk.progress_pct}%)</div>
          </div>
          <div style="display:flex;gap:8px;flex-wrap:wrap;">
            <button class="btn btn-violet btn-sm" id="btnProposeClosing">✨ AI Lập Khấu hao &amp; Kết chuyển 911</button>
            ${chk.status === "OPEN"
              ? '<button class="btn btn-danger btn-sm" id="btnLockPeriod">🔒 Khóa sổ kỳ 2026-12</button>'
              : '<button class="btn btn-secondary btn-sm" id="btnReopenPeriod">🔓 Mở lại kỳ 2026-12</button>'}
          </div>
        </div>
        <div class="progress-bar"><div class="progress-fill" style="width:${chk.progress_pct}%;"></div></div>
        ${chk.steps.map((s) => `
          <div class="checklist-item ${s.done ? "done" : ""}">
            <div class="check-circle">${s.done ? "✓" : s.step}</div>
            <div style="flex:1;">
              <div><strong>Bước ${s.step}: ${esc(s.title)}</strong></div>
              <div class="small muted">${esc(s.detail)}</div>
            </div>
            <span class="pill pill-gray">${esc(s.agent)}</span>
          </div>
        `).join("")}
      </div>
    `;

    container.querySelectorAll("[data-fix-idx]").forEach((btn) => {
      btn.onclick = async () => {
        const anomaly = scan.anomalies[Number(btn.dataset.fixIdx)];
        try {
          const res = await post("/api/anomalies/propose-fix", { fix_action: anomaly.fix_action });
          if (res.reminder && res.reminder.email_subject) {
            openModal("Thư nhắc nợ đề xuất (Intuit Payments AI)", `
              <div style="margin-bottom:8px;"><strong>Tiêu đề:</strong> ${esc(res.reminder.email_subject)}</div>
              <textarea style="width:100%;height:220px;">${esc(res.reminder.email_body)}</textarea>
            `);
          } else if (res.reconcile) {
            toast(`Đã quét gợi ý khớp ${res.reconcile.suggested_count} dòng sao kê!`, "success");
            ctx.navigate("bank");
          } else {
            toast("Sage Copilot Agent đã tạo Đề xuất xử lý trong Hàng chờ duyệt!", "success");
            await ctx.refreshAll();
          }
        } catch (err) { toast(err.message, "error"); }
      };
    });

    container.querySelector("#btnProposeClosing").onclick = async () => {
      try {
        const res = await post("/api/close/propose-entries", { period: "2026-12" });
        toast(res.created_count ? `Đã tạo ${res.created_count} đề xuất khóa sổ (Khấu hao / Kết chuyển 911). Vào Hàng chờ duyệt để xác nhận!` : "Các bút toán khấu hao & kết chuyển kỳ này đã được hạch toán rồi.", "success");
        await ctx.refreshAll();
      } catch (err) { toast(err.message, "error"); }
    };

    const lockBtn = container.querySelector("#btnLockPeriod");
    if (lockBtn) {
      lockBtn.onclick = async () => {
        await post("/api/close/lock-period", { period: "2026-12" });
        toast("Đã khóa sổ kỳ kế toán 2026-12! Mọi thao tác ghi sổ thêm sẽ bị chặn.", "success");
        await ctx.refreshAll();
      };
    }
    const reopenBtn = container.querySelector("#btnReopenPeriod");
    if (reopenBtn) {
      reopenBtn.onclick = async () => {
        await post("/api/close/reopen-period", { period: "2026-12" });
        toast("Đã mở lại kỳ kế toán 2026-12.", "info");
        await ctx.refreshAll();
      };
    }
  }

  /* 7. REPORTS TT200 & AGING */
  let reportTab = "tb";
  async function renderReports(container, ctx) {
    const [tb, pnl, vat, aging] = await Promise.all([
      get("/api/reports/trial-balance"),
      get("/api/reports/pnl"),
      get("/api/reports/vat"),
      get("/api/reports/aging"),
    ]);

    container.innerHTML = `
      <div class="tabs">
        <button class="tab-btn ${reportTab === "tb" ? "active" : ""}" data-rtab="tb">⚖️ Cân đối Phát sinh (TT200)</button>
        <button class="tab-btn ${reportTab === "pnl" ? "active" : ""}" data-rtab="pnl">📊 Kết quả Kinh doanh (P&amp;L)</button>
        <button class="tab-btn ${reportTab === "vat" ? "active" : ""}" data-rtab="vat">🧾 Tờ khai Thuế GTGT</button>
        <button class="tab-btn ${reportTab === "aging" ? "active" : ""}" data-rtab="aging">⏱️ Tuổi nợ &amp; Nhắc nợ AI</button>
      </div>

      ${reportTab === "tb" ? `
        <div class="card">
          <div class="card-header">
            <h3 class="card-title">Bảng Cân đối Phát sinh Tài khoản — Kỳ ${tb.period}</h3>
            <span class="pill ${tb.is_balanced ? "pill-green" : "pill-red"}">${tb.is_balanced ? "✓ CÂN ĐỐI 100% (TỔNG NỢ = TỔNG CÓ)" : "✕ LỆCH CÂN ĐỐI"}</span>
          </div>
          <div class="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>TK</th><th>Tên Tài khoản</th>
                  <th class="num">Dư Nợ ĐK</th><th class="num">Dư Có ĐK</th>
                  <th class="num">PS Nợ</th><th class="num">PS Có</th>
                  <th class="num">Dư Nợ CK</th><th class="num">Dư Có CK</th>
                </tr>
              </thead>
              <tbody>
                ${tb.items.map((i) => `
                  <tr>
                    <td><strong>${i.code}</strong></td><td>${esc(i.name)}</td>
                    <td class="num">${i.open_debit ? vnd(i.open_debit) : "-"}</td>
                    <td class="num">${i.open_credit ? vnd(i.open_credit) : "-"}</td>
                    <td class="num">${i.period_debit ? vnd(i.period_debit) : "-"}</td>
                    <td class="num">${i.period_credit ? vnd(i.period_credit) : "-"}</td>
                    <td class="num"><strong>${i.close_debit ? vnd(i.close_debit) : "-"}</strong></td>
                    <td class="num"><strong>${i.close_credit ? vnd(i.close_credit) : "-"}</strong></td>
                  </tr>
                `).join("")}
                <tr class="total-row">
                  <td colspan="2">TỔNG CỘNG</td>
                  <td class="num">${vnd(tb.totals.open_debit)}</td><td class="num">${vnd(tb.totals.open_credit)}</td>
                  <td class="num">${vnd(tb.totals.period_debit)}</td><td class="num">${vnd(tb.totals.period_credit)}</td>
                  <td class="num">${vnd(tb.totals.close_debit)}</td><td class="num">${vnd(tb.totals.close_credit)}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>
      ` : reportTab === "pnl" ? `
        <div class="card">
          <div class="card-header"><h3 class="card-title">Báo cáo Kết quả Hoạt động Kinh doanh (Mẫu B02-DN · TT200) — Kỳ ${pnl.period}</h3></div>
          <table>
            <thead><tr><th>Chỉ tiêu</th><th>Mã TK</th><th class="num">Số tiền (VNĐ)</th></tr></thead>
            <tbody>
              <tr><td>1. Doanh thu bán hàng hóa</td><td>5111</td><td class="num">${vnd(pnl.revenue_goods)}</td></tr>
              <tr><td>2. Doanh thu cung cấp dịch vụ</td><td>5113</td><td class="num">${vnd(pnl.revenue_services)}</td></tr>
              <tr class="total-row"><td>3. Tổng Doanh thu thuần</td><td>511</td><td class="num">${vnd(pnl.total_revenue)}</td></tr>
              <tr><td>4. Giá vốn hàng bán</td><td>632</td><td class="num">(${vnd(pnl.cogs)})</td></tr>
              <tr class="total-row"><td>5. Lợi nhuận gộp về bán hàng &amp; CCDV (Biên ${pnl.gross_margin_pct}%)</td><td></td><td class="num">${vnd(pnl.gross_profit)}</td></tr>
              <tr><td>6. Doanh thu hoạt động tài chính</td><td>515</td><td class="num">${vnd(pnl.financial_revenue)}</td></tr>
              <tr><td>7. Chi phí bán hàng</td><td>641</td><td class="num">(${vnd(pnl.selling_expense)})</td></tr>
              <tr><td>8. Chi phí quản lý doanh nghiệp</td><td>642</td><td class="num">(${vnd(pnl.admin_expense)})</td></tr>
              <tr><td>9. Chi phí khác</td><td>811</td><td class="num">(${vnd(pnl.other_expense)})</td></tr>
              <tr class="total-row"><td>10. Tổng Lợi nhuận kế toán trước thuế</td><td></td><td class="num">${vnd(pnl.profit_before_tax)}</td></tr>
              <tr><td>11. Chi phí Thuế TNDN tạm tính (20%)</td><td>3334</td><td class="num">(${vnd(pnl.estimated_cit_20pct)})</td></tr>
              <tr class="total-row" style="color:#059669;"><td>12. LỢI NHUẬN SAU THUẾ TNDN (Biên ròng ${pnl.net_margin_pct}%)</td><td>4212</td><td class="num">${vnd(pnl.net_profit)}</td></tr>
            </tbody>
          </table>
        </div>
      ` : reportTab === "vat" ? `
        <div class="card">
          <div class="card-header"><h3 class="card-title">Tờ khai Tạm tính Thuế GTGT (Khấu trừ) — Kỳ ${vat.period}</h3></div>
          <div class="kpi-grid" style="grid-template-columns:repeat(3,1fr);">
            <div class="kpi-card"><div class="kpi-label">VAT ĐẦU RA (TK 33311)</div><div class="kpi-value">${vnd(vat.output_vat_33311)}</div></div>
            <div class="kpi-card"><div class="kpi-label">VAT ĐẦU VÀO KHẤU TRỪ (TK 1331)</div><div class="kpi-value" style="color:#1d4ed8;">${vnd(vat.input_vat_1331)}</div></div>
            <div class="kpi-card"><div class="kpi-label">THUẾ GTGT DỰ KIẾN PHẢI NỘP</div><div class="kpi-value" style="color:#dc2626;">${vnd(vat.net_vat_payable)}</div><div class="kpi-sub">Chuyển kỳ sau: ${vnd(vat.vat_carried_forward)}</div></div>
          </div>
          ${vat.cash_risk_invoices.length ? `
            <div style="padding:12px;background:#fef2f2;border:1px solid #fecaca;border-radius:10px;color:#991b1b;">
              <strong>⚠️ Cảnh báo Thuế GTGT:</strong> Phát hiện <strong>${vat.cash_risk_invoices.length}</strong> hóa đơn chi tiền mặt ≥ 20 triệu đồng với tổng thuế đầu vào rủi ro <strong>${vnd(vat.at_risk_input_vat)}</strong>:
              ${vat.cash_risk_invoices.map((i) => `<div class="small" style="margin-top:4px;">• HĐ <strong>${esc(i.invoice_no)}</strong> — ${esc(i.partner_name)} (${vnd(i.total_amount)}, VAT ${vnd(i.vat_amount)})</div>`).join("")}
            </div>
          ` : '<div class="pill pill-green">✓ Không có hóa đơn chi tiền mặt rủi ro thuế!</div>'}
        </div>
      ` : `
        <div class="card">
          <div class="card-header"><h3 class="card-title">Báo cáo Tuổi nợ Phải thu Khách hàng (TK 131) — Tính đến ${aging.as_of}</h3></div>
          <div class="kpi-grid">
            <div class="kpi-card"><div class="kpi-label">TRONG HẠN</div><div class="kpi-value" style="color:#059669;">${vnd(aging.receivables.buckets.current)}</div></div>
            <div class="kpi-card"><div class="kpi-label">QUÁ HẠN 1–15 NGÀY</div><div class="kpi-value" style="color:#d97706;">${vnd(aging.receivables.buckets.d1_15)}</div></div>
            <div class="kpi-card"><div class="kpi-label">QUÁ HẠN 16–30 NGÀY</div><div class="kpi-value" style="color:#ea580c;">${vnd(aging.receivables.buckets.d16_30)}</div></div>
            <div class="kpi-card"><div class="kpi-label">QUÁ HẠN &gt; 30 NGÀY</div><div class="kpi-value" style="color:#dc2626;">${vnd(aging.receivables.buckets.over_30)}</div></div>
          </div>
          <div class="table-wrap">
            <table>
              <thead><tr><th>Khách hàng</th><th>Số HĐ</th><th>Hạn TT</th><th>Tình trạng</th><th class="num">Còn phải thu</th><th>Hành động AI</th></tr></thead>
              <tbody>
                ${aging.receivables.items.map((it) => `
                  <tr>
                    <td><strong>${esc(it.partner_name)}</strong><div class="small muted">${esc(it.partner_email)}</div></td>
                    <td>${esc(it.invoice_no)}</td>
                    <td>${esc(it.due_date)}</td>
                    <td><span class="pill ${it.bucket === "over_30" ? "pill-red" : it.bucket === "current" ? "pill-green" : "pill-amber"}">${esc(it.status_label)}</span></td>
                    <td class="num"><strong>${vnd(it.remaining_amount)}</strong></td>
                    <td><button class="btn btn-violet btn-xs" data-remind-inv="${esc(it.invoice_no)}">✉️ AI Soạn nhắc nợ</button></td>
                  </tr>
                `).join("")}
              </tbody>
            </table>
          </div>
        </div>
      `}
    `;

    container.querySelectorAll("[data-rtab]").forEach((b) => {
      b.onclick = () => { reportTab = b.dataset.rtab; ctx.refreshCurrentView(); };
    });
    container.querySelectorAll("[data-remind-inv]").forEach((btn) => {
      btn.onclick = async () => {
        try {
          const rem = await post("/api/reports/draft-reminder", { partner_keyword: btn.dataset.remindInv });
          openModal(`Mẫu Email / Zalo Nhắc nợ — ${rem.target.partner_name}`, `
            <div class="small muted" style="margin-bottom:8px;">Mức độ: <span class="pill ${rem.tone === "URGENT" ? "pill-red" : "pill-blue"}">${rem.tone}</span> · HĐ ${esc(rem.target.invoice_no)} · Còn nợ <strong>${vnd(rem.target.remaining_amount)}</strong></div>
            <div style="margin-bottom:8px;"><strong>Tiêu đề Email:</strong><input type="text" value="${esc(rem.email_subject)}" style="width:100%;margin-top:4px;" readonly /></div>
            <div><strong>Nội dung:</strong><textarea id="remBodyText" style="width:100%;height:210px;margin-top:4px;">${esc(rem.email_body)}</textarea></div>
            <div style="display:flex;justify-content:flex-end;gap:8px;margin-top:10px;">
              <button class="btn btn-primary btn-sm" id="btnCopyRem">📋 Sao chép nội dung</button>
            </div>
          `);
          document.getElementById("btnCopyRem").onclick = () => {
            navigator.clipboard?.writeText(document.getElementById("remBodyText").value);
            toast("Đã sao chép nội dung nhắc nợ!", "success");
          };
        } catch (err) { toast(err.message, "error"); }
      };
    });
  }

  /* 8. AUDIT LOGS */
  async function renderLogs(container) {
    const data = await get("/api/audit-logs");
    container.innerHTML = `
      <div class="card">
        <div class="card-header"><h3 class="card-title">🕵️ Nhật ký Kiểm toán Toàn hệ thống (Audit Trail — Xero JAX &amp; Sage Governance)</h3></div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Thời gian</th><th>Tác nhân</th><th>Loại</th><th>Hành động</th><th>Đối tượng</th><th>Chi tiết</th></tr></thead>
            <tbody>
              ${data.logs.map((l) => `
                <tr>
                  <td class="small" style="white-space:nowrap;">${esc(l.timestamp)}</td>
                  <td><strong>${esc(l.actor)}</strong></td>
                  <td><span class="pill ${l.actor_type === "AGENT" ? "pill-violet" : l.actor_type === "USER" ? "pill-blue" : "pill-gray"}">${l.actor_type}</span></td>
                  <td><code>${esc(l.action)}</code></td>
                  <td class="small">${esc(l.entity_type)} ${esc(l.entity_id || "")}</td>
                  <td class="small muted" style="max-width:340px;word-break:break-word;">${esc(JSON.stringify(l.details))}</td>
                </tr>
              `).join("")}
            </tbody>
          </table>
        </div>
      </div>
    `;
  }

  /* 9. GEMINI API SETTINGS */
  async function renderSettings(container, ctx) {
    const data = await get("/api/settings");
    const g = data.gemini;
    const isCustomModel = !g.supported_models.some((m) => m.id === g.model);
    container.innerHTML = `
      <div class="card">
        <div class="card-header">
          <div>
            <h3 class="card-title">⚙️ Cấu hình Google Gemini API (Function Calling + Vision OCR)</h3>
            <div class="small muted">API Key được lưu cục bộ tại <code>data/local_config.json</code> trên máy của bạn, không bao giờ gửi đi nơi khác ngoài Google Gemini API.</div>
          </div>
          <span class="pill ${g.configured ? "pill-green" : "pill-amber"}">${g.configured ? `● Đã kết nối (${esc(g.api_key_masked)})` : "● Chưa nhập Key (Demo Mode)"}</span>
        </div>

        <form id="geminiSettingsForm" style="max-width:620px;display:flex;flex-direction:column;gap:12px;">
          <div>
            <label class="small" style="font-weight:600;display:block;margin-bottom:4px;">Gemini API Key (lấy tại aistudio.google.com/apikey)</label>
            <div style="display:flex;gap:8px;">
              <input type="password" id="cfgApiKey" placeholder="${g.configured ? `Đã lưu (${esc(g.api_key_masked)}) — nhập mới nếu muốn đổi` : "AIzaSy..."}" style="flex:1;" />
              <button type="button" class="btn btn-secondary btn-sm" id="btnToggleKeyVis">👁️</button>
            </div>
          </div>

          <div>
            <label class="small" style="font-weight:600;display:block;margin-bottom:4px;">Chọn Model Gemini</label>
            <select id="cfgModelSelect" style="width:100%;">
              ${g.supported_models.map((m) => `<option value="${m.id}" ${g.model === m.id ? "selected" : ""}>${esc(m.label)}</option>`).join("")}
              <option value="__custom__" ${isCustomModel ? "selected" : ""}>Nhập tên model tùy chỉnh (vd: gemini-3-flash-preview)...</option>
            </select>
            <input type="text" id="cfgCustomModel" class="${isCustomModel ? "" : "hidden"}" value="${isCustomModel ? esc(g.model) : ""}" placeholder="gemini-3-flash-preview" style="width:100%;margin-top:6px;" />
          </div>

          <div>
            <label class="small" style="font-weight:600;display:block;margin-bottom:4px;">Temperature (độ chính xác kế toán nên giữ thấp: 0.1 – 0.3): <strong id="tempValLabel">${g.temperature}</strong></label>
            <input type="range" id="cfgTemp" min="0" max="1" step="0.05" value="${g.temperature}" style="width:100%;" />
          </div>

          <div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:4px;">
            <button type="submit" class="btn btn-primary">💾 Lưu cấu hình Gemini</button>
            <button type="button" class="btn btn-success" id="btnTestGemini">🔌 Kiểm tra kết nối API</button>
            ${g.configured ? '<button type="button" class="btn btn-secondary" id="btnClearKey">Xóa Key (Về Demo Mode)</button>' : ""}
          </div>
          <div id="geminiTestOutput" class="small"></div>
        </form>
      </div>

      <div class="card">
        <div class="card-header"><h3 class="card-title">🗄️ Quản trị Dữ liệu Demo (Công ty Minh Tâm · TT200)</h3></div>
        <p class="small muted">Dùng để khôi phục nhanh toàn bộ chứng từ mẫu, 5 lỗi bất thường và 6 dòng sao kê chưa khớp để trải nghiệm lại các AI Agent từ đầu.</p>
        <div style="display:flex;gap:10px;flex-wrap:wrap;">
          <button class="btn btn-secondary" id="btnResetDemo">↻ Khôi phục Dữ liệu mẫu đầy đủ</button>
          <button class="btn btn-danger" id="btnClearDb">🗑️ Xóa trắng chứng từ (Sổ trắng)</button>
        </div>
      </div>
    `;

    const modelSel = container.querySelector("#cfgModelSelect");
    const customInp = container.querySelector("#cfgCustomModel");
    modelSel.onchange = () => customInp.classList.toggle("hidden", modelSel.value !== "__custom__");
    container.querySelector("#cfgTemp").oninput = (e) => {
      container.querySelector("#tempValLabel").textContent = e.target.value;
    };
    container.querySelector("#btnToggleKeyVis").onclick = () => {
      const inp = container.querySelector("#cfgApiKey");
      inp.type = inp.type === "password" ? "text" : "password";
    };

    const selectedModel = () => (modelSel.value === "__custom__" ? customInp.value.trim() : modelSel.value);

    container.querySelector("#geminiSettingsForm").onsubmit = async (e) => {
      e.preventDefault();
      try {
        const keyVal = container.querySelector("#cfgApiKey").value.trim();
        const payload = { model: selectedModel(), temperature: Number(container.querySelector("#cfgTemp").value) };
        if (keyVal) payload.api_key = keyVal;
        await post("/api/settings/gemini", payload);
        toast("Đã lưu cấu hình Gemini API!", "success");
        await ctx.refreshAll();
      } catch (err) { toast(err.message, "error"); }
    };

    container.querySelector("#btnTestGemini").onclick = async () => {
      const out = container.querySelector("#geminiTestOutput");
      out.textContent = "Đang gửi tín hiệu kiểm tra tới Google Gemini API...";
      try {
        const res = await post("/api/settings/test-gemini", {
          api_key: container.querySelector("#cfgApiKey").value.trim(),
          model: selectedModel(),
        });
        out.innerHTML = `<span style="color:#059669;font-weight:700;">✅ Thành công (${esc(res.model)}): ${esc(res.message)}</span>`;
        toast("Kết nối Gemini API thành công!", "success");
      } catch (err) {
        out.innerHTML = `<span style="color:#dc2626;font-weight:700;">✕ ${esc(err.message)}</span>`;
      }
    };

    const clearBtn = container.querySelector("#btnClearKey");
    if (clearBtn) {
      clearBtn.onclick = async () => {
        await post("/api/settings/gemini", { api_key: "" });
        toast("Đã gỡ API Key và chuyển về Chế độ Demo Fallback.", "info");
        await ctx.refreshAll();
      };
    }

    container.querySelector("#btnResetDemo").onclick = async () => {
      lastIngestResult = null;
      await post("/api/admin/reset-demo", {});
      toast("Đã khôi phục toàn bộ dữ liệu mẫu công ty Minh Tâm!", "success");
      await ctx.refreshAll();
    };
    container.querySelector("#btnClearDb").onclick = async () => {
      lastIngestResult = null;
      await post("/api/admin/clear-db", {});
      toast("Đã đưa sổ sách về trạng thái trắng (giữ Hệ thống TK TT200).", "info");
      await ctx.refreshAll();
    };
  }

  return {
    renderDashboard,
    renderProposals,
    renderInvoices,
    renderLedger,
    renderBank,
    renderAudit,
    renderReports,
    renderLogs,
    renderSettings,
    renderProposalCard,
  };
})();
