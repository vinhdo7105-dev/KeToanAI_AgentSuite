/* Main SPA controller & AVA-Core AI Copilot chat engine */
(() => {
  const { get, post, esc, renderMarkdownLite, fileToBase64, toast, closeModal } = window.KeToanAPI;
  const Views = window.KeToanViews;

  const VIEW_META = {
    dashboard: ["Tổng quan Tài chính & Hệ sinh thái AI Agent", "Chuẩn Thông tư 200 · Kết hợp tinh hoa MISA AVA, Intuit Assist, Xero JAX & Sage Copilot", Views.renderDashboard],
    proposals: ["Hàng chờ Phê duyệt AI (Human-in-the-Loop)", "Kiểm tra định khoản Nợ/Có và duyệt 1-click trước khi ghi Sổ cái chính thức", Views.renderProposals],
    invoices: ["Hóa đơn & Số hóa Tự động (MISA AVA Clone)", "Đọc XML Hóa đơn điện tử TT78 & OCR ảnh/PDF bằng Gemini Vision", Views.renderInvoices],
    ledger: ["Sổ Cái Kế toán Kép & Quy tắc Tự động (Intuit Assist)", "Hệ thống 28 tài khoản TT200 kiểm soát Nợ = Có chặt chẽ", Views.renderLedger],
    bank: ["Đối chiếu Sao kê Ngân hàng (Xero JAX Clone)", "Tự động ghép cặp giao dịch Vietcombank với điểm tin cậy %", Views.renderBank],
    audit: ["Kiểm toán Bất thường & Khóa sổ Cuối kỳ (Sage Copilot)", "Phát hiện 6 nhóm rủi ro kế toán/thuế và checklist 6 bước khóa sổ", Views.renderAudit],
    reports: ["Báo cáo Tài chính TT200 & Quản trị Công nợ", "Bảng Cân đối phát sinh · Báo cáo KQKD · Tờ khai GTGT · Tuổi nợ", Views.renderReports],
    logs: ["Nhật ký Kiểm toán Toàn hệ thống (Audit Trail)", "Minh bạch hóa 100% thao tác của Kế toán và 5 AI Agent", Views.renderLogs],
    settings: ["Cài đặt Google Gemini API & Quản trị Dữ liệu", "Nhập Gemini API Key, chọn model 2.5 Flash/Pro hoặc reset dữ liệu mẫu", Views.renderSettings],
  };

  let currentView = "dashboard";
  let currentAgent = "auto";
  let chatHistory = [];
  let pendingAttachment = null;

  const ctx = {
    navigate(viewName) {
      if (!VIEW_META[viewName]) return;
      currentView = viewName;
      document.querySelectorAll(".nav-item").forEach((b) => {
        b.classList.toggle("active", b.dataset.view === viewName);
      });
      const [title, sub] = VIEW_META[viewName];
      document.getElementById("pageTitle").textContent = title;
      document.getElementById("pageSubtitle").textContent = sub;
      ctx.refreshCurrentView();
    },

    updateGlobalBadges(dash) {
      const k = dash.kpis;
      document.getElementById("badgeProposals").textContent = k.pending_proposals;
      document.getElementById("badgeBank").textContent = k.unmatched_bank;
      document.getElementById("badgeAnomalies").textContent = k.anomaly_count;

      const balChip = document.getElementById("balanceStatusChip");
      balChip.textContent = k.is_balanced ? "● Sổ cái cân đối (Nợ = Có)" : "✕ Sổ cái lệch cân đối";
      balChip.classList.toggle("unbalanced", !k.is_balanced);

      if (dash.gemini) {
        const pill = document.getElementById("geminiStatusPill");
        const txt = document.getElementById("geminiStatusText");
        pill.classList.toggle("live", !!dash.gemini.configured);
        txt.textContent = dash.gemini.configured ? `Gemini Live · ${dash.gemini.model}` : "Demo Fallback · Dán Key";
      }
    },

    async refreshCurrentView() {
      const container = document.getElementById("workspaceContent");
      const [, , renderFn] = VIEW_META[currentView];
      try {
        await renderFn(container, ctx);
        bindWorkspaceDelegates(container);
      } catch (err) {
        container.innerHTML = `<div class="card" style="color:#dc2626;"><strong>Lỗi tải dữ liệu:</strong> ${esc(err.message)}</div>`;
      }
    },

    async refreshAll() {
      try {
        const dash = await get("/api/dashboard");
        ctx.updateGlobalBadges(dash);
      } catch (_) {}
      await ctx.refreshCurrentView();
    },

    selectAgent(agentId) {
      currentAgent = agentId;
      document.querySelectorAll(".agent-chip").forEach((c) => {
        c.classList.toggle("active", c.dataset.agent === agentId);
      });
      const labels = {
        auto: "Auto Orchestrator (5 Agents · Gemini Tools)",
        invoice: "Invoice & Tax Agent (MISA AVA Clone)",
        bookkeeping: "Bookkeeping Agent (Intuit Assist Clone)",
        reconcile: "Bank Reconcile Agent (Xero JAX Clone)",
        audit: "Audit & Close Agent (Sage Copilot Clone)",
        cfo: "CFO & AR/AP Agent (Intuit Finance AI)",
      };
      document.getElementById("copilotModeSub").textContent = labels[agentId] || labels.auto;
      document.querySelector(".app-shell").classList.remove("copilot-collapsed");
      document.getElementById("chatInput").focus();
    },
  };

  async function handleProposalAction(action, id) {
    try {
      if (action === "approve-proposal") {
        await post(`/api/proposals/${id}/approve`, {});
        toast(`✅ Đã duyệt & ghi sổ Đề xuất #${id}! Sổ cái & BCTC đã cập nhật.`, "success");
      } else {
        await post(`/api/proposals/${id}/reject`, { reason: "Kế toán từ chối" });
        toast(`Đã từ chối Đề xuất #${id}.`, "info");
      }
      // Update any inline approval card inside chat
      document.querySelectorAll(`[data-inline-proposal="${id}"]`).forEach((box) => {
        const btns = box.querySelector(".inline-prop-actions");
        if (btns) {
          btns.innerHTML = action === "approve-proposal"
            ? '<span class="pill pill-green">✅ Đã duyệt &amp; ghi sổ</span>'
            : '<span class="pill pill-red">✕ Đã từ chối</span>';
        }
      });
      await ctx.refreshAll();
    } catch (err) {
      toast(err.message, "error");
    }
  }

  function bindWorkspaceDelegates(container) {
    container.querySelectorAll("[data-goto]").forEach((el) => {
      el.onclick = () => ctx.navigate(el.dataset.goto);
    });
    container.querySelectorAll("[data-pick-agent]").forEach((el) => {
      el.onclick = () => ctx.selectAgent(el.dataset.pickAgent);
    });
    container.querySelectorAll("[data-action='approve-proposal'], [data-action='reject-proposal']").forEach((btn) => {
      btn.onclick = () => handleProposalAction(btn.dataset.action, btn.dataset.id);
    });
  }

  function appendChatMessage(role, text, meta = {}) {
    const stream = document.getElementById("chatMessages");
    const div = document.createElement("div");
    div.className = `msg msg-${role}`;

    const modeBadge = meta.mode === "GEMINI_LIVE"
      ? `<span class="pill pill-green">Gemini Live · ${esc(meta.model || "")}</span>`
      : meta.mode === "DEMO_FALLBACK"
        ? '<span class="pill pill-amber">Demo Tools</span>'
        : "";

    let traceHtml = "";
    if (meta.trace && meta.trace.length) {
      traceHtml = `
        <details class="trace-box" open>
          <summary>🔎 Agent Trace (${meta.trace.length} Tool Call)</summary>
          <div class="trace-list">
            ${meta.trace.map((t) => `
              <div class="trace-item">
                <div><strong>${esc(t.agent)}</strong> · <code>${esc(t.tool)}</code> <span class="muted">(${t.duration_ms}ms)</span></div>
                <div class="muted">${esc(t.summary)}</div>
              </div>
            `).join("")}
          </div>
        </details>
      `;
    }

    let proposalsHtml = "";
    if (meta.proposals && meta.proposals.length) {
      proposalsHtml = meta.proposals.map((p) => `
        <div class="inline-proposal" data-inline-proposal="${p.id}">
          <div class="inline-proposal-title">📋 Đề xuất #${p.id}: ${esc(p.title)}</div>
          <div style="margin-bottom:6px;">${esc(p.summary)}</div>
          <div class="inline-prop-actions" style="display:flex;gap:6px;">
            ${p.status === "PENDING" ? `
              <button class="btn btn-success btn-xs" data-chat-approve="${p.id}">✓ Duyệt &amp; Ghi sổ</button>
              <button class="btn btn-secondary btn-xs" data-chat-reject="${p.id}">✕ Từ chối</button>
            ` : `<span class="pill pill-green">${esc(p.status)}</span>`}
          </div>
        </div>
      `).join("");
    }

    div.innerHTML = `
      <div class="msg-meta">
        <span>${role === "user" ? "Bạn (Kế toán)" : esc(meta.sender || "AVA-Core Orchestrator")}</span>
        ${modeBadge}
      </div>
      <div class="msg-body">${renderMarkdownLite(text)}</div>
      ${traceHtml}
      ${proposalsHtml}
    `;

    div.querySelectorAll("[data-chat-approve]").forEach((b) => {
      b.onclick = () => handleProposalAction("approve-proposal", b.dataset.chatApprove);
    });
    div.querySelectorAll("[data-chat-reject]").forEach((b) => {
      b.onclick = () => handleProposalAction("reject-proposal", b.dataset.chatReject);
    });

    stream.appendChild(div);
    stream.scrollTop = stream.scrollHeight;
  }

  async function sendChatMessage(rawText) {
    const text = (rawText || "").trim();
    if (!text && !pendingAttachment) return;

    const displayUser = pendingAttachment ? `${text || "Phân tích tệp hóa đơn đính kèm"}\n[📎 ${pendingAttachment.filename}]` : text;
    appendChatMessage("user", displayUser);

    const inputEl = document.getElementById("chatInput");
    const sendBtn = document.getElementById("btnSendChat");
    inputEl.value = "";
    sendBtn.disabled = true;
    sendBtn.textContent = "...";

    const payload = {
      message: text || "Hãy đọc và hạch toán tệp hóa đơn đính kèm này.",
      agent_mode: currentAgent,
      history: chatHistory.slice(-8),
      attachment: pendingAttachment,
    };
    clearAttachment();

    try {
      const res = await post("/api/chat", payload);
      chatHistory.push({ role: "user", text: payload.message });
      chatHistory.push({ role: "assistant", text: res.reply });
      appendChatMessage("assistant", res.reply, {
        sender: currentAgent === "auto" ? "AVA-Core Orchestrator" : document.getElementById("copilotModeSub").textContent,
        mode: res.mode,
        model: res.model,
        trace: res.trace,
        proposals: res.proposals,
      });
      await ctx.refreshAll();
    } catch (err) {
      appendChatMessage("assistant", `⚠️ Không thể xử lý yêu cầu: ${err.message}`);
      toast(err.message, "error");
    } finally {
      sendBtn.disabled = false;
      sendBtn.textContent = "Gửi";
    }
  }

  function clearAttachment() {
    pendingAttachment = null;
    document.getElementById("chatAttachmentPreview").classList.add("hidden");
    document.getElementById("chatFileInput").value = "";
  }

  /* Wire global UI events */
  document.querySelectorAll(".nav-item").forEach((btn) => {
    btn.onclick = () => ctx.navigate(btn.dataset.view);
  });
  document.getElementById("geminiStatusPill").onclick = () => ctx.navigate("settings");
  document.getElementById("btnRefreshAll").onclick = () => ctx.refreshAll();
  document.getElementById("btnToggleCopilot").onclick = () => {
    document.querySelector(".app-shell").classList.toggle("copilot-collapsed");
  };
  document.getElementById("btnCloseModal").onclick = closeModal;
  document.getElementById("modalBackdrop").onclick = (e) => {
    if (e.target.id === "modalBackdrop") closeModal();
  };

  document.querySelectorAll(".agent-chip").forEach((chip) => {
    chip.onclick = () => ctx.selectAgent(chip.dataset.agent);
  });
  document.querySelectorAll(".prompt-chip").forEach((chip) => {
    chip.onclick = () => sendChatMessage(chip.dataset.prompt);
  });
  document.getElementById("btnClearChat").onclick = () => {
    chatHistory = [];
    document.getElementById("chatMessages").innerHTML = "";
    appendChatMessage("assistant", "Đã làm mới phiên hội thoại. Bạn cần 5 AI Agent hỗ trợ nghiệp vụ nào?");
  };

  document.getElementById("chatFileInput").onchange = async (e) => {
    const file = e.target.files[0];
    if (!file) return;
    const b64 = await fileToBase64(file);
    pendingAttachment = { filename: file.name, mime_type: file.type || "application/octet-stream", base64: b64 };
    document.getElementById("chatAttachmentName").textContent = `📎 ${file.name} (${Math.round(file.size / 1024)} KB)`;
    document.getElementById("chatAttachmentPreview").classList.remove("hidden");
  };
  document.getElementById("btnRemoveAttachment").onclick = clearAttachment;

  document.getElementById("chatForm").onsubmit = (e) => {
    e.preventDefault();
    sendChatMessage(document.getElementById("chatInput").value);
  };
  document.getElementById("chatInput").addEventListener("keydown", (e) => {
    if (e.key === "Enter" && !e.shiftKey) {
      e.preventDefault();
      sendChatMessage(e.target.value);
    }
  });

  /* Initial boot */
  ctx.refreshAll();
})();
