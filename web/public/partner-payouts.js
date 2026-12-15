// Headline amount plus a grid of small stat tiles, shared by the payout and results cards.
window.partnerHeadline = function (parent, value, label) {
  const line = document.createElement("div");
  line.className = "uji-balance";
  const num = document.createElement("span");
  num.className = "uji-balance-num";
  num.textContent = value;
  const unit = document.createElement("span");
  unit.className = "uji-balance-unit";
  unit.textContent = label;
  line.append(num, unit);
  parent.appendChild(line);
  return line;
};
window.partnerStats = function (parent, items) {
  const grid = document.createElement("dl");
  grid.className = "uji-stats";
  items.forEach(([label, value]) => {
    const tile = document.createElement("div");
    tile.className = "uji-stat";
    const dt = document.createElement("dt");
    dt.textContent = label;
    const dd = document.createElement("dd");
    dd.textContent = String(value);
    tile.append(dt, dd);
    grid.appendChild(tile);
  });
  parent.appendChild(grid);
  return grid;
};
// The transfer happens outside the website. Only the owner can record its outcome.
window.renderPartnerPayouts = function (me, { relay, t, money, headers, loadMe, en }) {
  const root = document.getElementById("partner-payouts");
  const owner = Array.isArray(me.payouts);
  const data = me.payout;
  root.replaceChildren();
  root.hidden = !owner && !data;
  if (root.hidden) return;
  const url = relay + "/v1/testers/payout";
  const add = (parent, tag, text, css) => {
    const node = document.createElement(tag);
    if (text) node.textContent = text;
    if (css) node.className = css;
    parent.appendChild(node);
    return node;
  };
  const field = (parent, label, type, props = {}) => {
    const wrap = add(parent, "label", label);
    const input = add(wrap, type === "select" ? "select" : "input", "", "uji-field");
    if (type !== "select") input.type = type;
    return Object.assign(input, { required: true, ...props });
  };
  const errors = {
    password: t("Periksa kata sandimu.", "Check your password."),
    slow_down: t("Tunggu beberapa menit.", "Wait a few minutes."),
    conflict: t("Periksa saldo, status, dan nomor referensi. Muat ulang sebelum mencoba lagi.",
      "Check the balance, status and reference. Reload before retrying."),
    invalid: t("Periksa data dan format bukti.", "Check the details and receipt format."),
    disabled: t("Pencairan belum aktif.", "Withdrawals are not enabled."),
    proof: t("Gunakan JPG, PNG, atau WebP hingga 750 KB.", "Use JPG, PNG or WebP up to 750 KB."),
    login: t("Masuk lagi.", "Sign in again."),
  };
  async function post(input) {
    let out;
    if (owner) out = await window.UjiStepUp.staffPost(url, input);
    else {
      const res = await fetch(url, { method: "POST", headers: headers({ "content-type": "application/json" }),
        body: JSON.stringify(input) });
      out = { ok: res.ok, body: await res.json() };
    }
    if (!out.ok) throw new Error(out.body.error);
    return out.body;
  }
  function button(parent, text, task) {
    const btn = add(parent, "button", text, "install-link");
    btn.type = "button";
    const note = add(parent, "p", "", "uji-result");
    btn.onclick = async () => {
      btn.disabled = true;
      note.textContent = "";
      try {
        await task(btn);
      } catch (e) {
        note.textContent = errors[e.message] || t("Periksa status sebelum mencoba lagi.", "Check the status before retrying.");
      } finally { btn.disabled = false; }
    };
    return btn;
  }
  const bank = t("Rekening bank", "Bank account");
  const wallet = "E-wallet";
  const statuses = {
    pending: t("Menunggu pemeriksaan", "Pending review"),
    processing: t("Sedang diproses", "Processing"),
    paid: t("Dibayar", "Paid"),
    rejected: t("Ditolak", "Rejected"),
    cancelled: t("Dibatalkan", "Cancelled"),
  };
  add(root, "h2", owner ? t("Pencairan komisi", "Commission withdrawals") : t("Komisimu", "Your commission"));
  if (!owner) {
    const b = data.balance;
    window.partnerHeadline(root, money(b.available), t("saldo tersedia", "available balance"));
    // Only what there is, so a new partner sees one amount and not three zeros.
    const stats = [];
    if (b.held) stats.push([t("Sedang dicairkan", "Being withdrawn"), money(b.held)]);
    if (b.paid) stats.push([t("Sudah dibayar", "Paid out"), money(b.paid)]);
    if (b.shortfall) stats.push([t("Koreksi refund", "Refund adjustment"), money(b.shortfall)]);
    if (stats.length) window.partnerStats(root, stats);
    if (!data.enabled) add(root, "p", errors.disabled);
    else if (b.held) add(root, "p", t("Tunggu pengajuan ini selesai sebelum mengajukan lagi.", "Wait for this request to finish before requesting another."));
    else if (b.available < data.minimum) add(root, "p", t("Bisa dicairkan setelah saldo mencapai ", "You can withdraw once the balance reaches ") + money(data.minimum) + ".", "uji-muted");
    else requestForm(b.available);
  }
  function requestForm(available) {
    const panel = add(root, "details");
    add(panel, "summary", t("Ajukan pencairan", "Request withdrawal"), "install-link");
    const form = add(panel, "form", "", "uji-form");
    form.autocomplete = "off";
    form.onsubmit = e => e.preventDefault();
    add(form, "p", t("Gunakan tujuan atas namamu sendiri. Jangan masukkan PIN atau OTP.",
      "Use an account in your own name. Never enter your PIN or OTP."));
    const grid = add(form, "div", "", "uji-grid");
    const amount = field(grid, t("Jumlah (Rp)", "Amount (IDR)"), "number",
      { min: data.minimum, max: available, step: 1, value: available });
    const method = field(grid, t("Metode", "Method"), "select");
    add(method, "option", bank).value = "bank";
    add(method, "option", wallet).value = "wallet";
    const provider = field(grid, t("Nama bank atau e-wallet", "Bank or wallet provider"), "text", { minLength: 2, maxLength: 40 });
    const number = field(grid, t("Nomor rekening atau HP", "Account or mobile number"), "tel", { inputMode: "numeric" });
    const holder = field(grid, t("Nama pemilik", "Account holder"), "text", { maxLength: 80 });
    const password = field(grid, t("Kata sandi situs Krida", "Krida website password"), "password", { autocomplete: "current-password" });
    method.onchange = () => {
      const phone = method.value === "wallet";
      number.pattern = phone ? "(08|628)[0-9]{8,12}" : "[0-9]{6,24}";
      number.placeholder = phone ? "08… / 628…" : t("6–24 digit", "6–24 digits");
    };
    method.onchange();
    const adult = field(form, t("Saya berusia 18 tahun atau lebih dan bersedia menjalani verifikasi identitas.",
      "I am at least 18 and agree to identity verification."), "checkbox");
    adult.className = "";
    const id = crypto.randomUUID();
    button(form, t("Konfirmasi pengajuan", "Confirm request"), async () => {
      if (!form.reportValidity()) return;
      const input = { id, action: "request", amount: amount.valueAsNumber, method: method.value, provider: provider.value.trim(),
        number: number.value, holder: holder.value.trim(), adult: adult.checked, password: password.value };
      if (!confirm([money(input.amount), input.provider, input.number, input.holder].join("\n"))) return;
      password.value = "";
      await post(input);
      form.reset();
      panel.remove();
      loadMe();
    });
  }
  const rows = owner ? me.payouts : data.history;
  // The relay sends at most 100, open requests first (PARTNER_ROWS).
  if (rows?.length >= 100) add(root, "p", t("Hanya 100 pencairan terbaru yang tampil. Yang belum selesai didahulukan.", "Only the 100 latest withdrawals are shown, open ones first."), "uji-muted");
  if (!rows.length && owner) add(root, "p", t("Belum ada pengajuan.", "No requests yet."));
  for (const row of rows) {
    const card = add(root, "div", "", "uji-report uji-form");
    const id = row.id;
    add(card, "strong", [owner ? row.code : "", money(row.amount), statuses[row.status]].filter(Boolean).join(" · "));
    add(card, "p", [new Date(row.created).toLocaleDateString(en ? "en-US" : "id-ID"),
      row.method === "wallet" ? wallet : bank, row.provider, "••••" + row.last4].join(" · "));
    if (row.reason) add(card, "p", row.reason);
    if (row.reference) add(card, "p", t("Referensi · ", "Reference · ") + row.reference);
    if (row.hasProof) button(card, t("Lihat bukti", "View receipt"), async btn => {
      const { proof } = await post({ id, action: "proof" });
      const img = add(card, "img");
      img.alt = t("Bukti transfer", "Transfer receipt");
      img.style.maxWidth = "100%";
      img.src = proof;
      btn.remove();
    });
    if (!owner && row.status === "pending") button(card, t("Batalkan", "Cancel"), async () => {
      if (!confirm(t("Batalkan pengajuan?", "Cancel this request?"))) return;
      await post({ id, action: "cancel" });
      loadMe();
    });
    if (!owner || !["pending", "processing"].includes(row.status)) continue;
    const pending = row.status === "pending";
    const actions = add(card, "div");
    if (pending) {
      button(actions, t("Mulai proses", "Start processing"), async () => {
        if (!confirm(t("Sudah memeriksa identitas, usia 18+, dan kelayakan partner?", "Verified identity, age 18+ and partner eligibility?"))) return;
        const details = await post({ id, action: "start", verified: true });
        actions.replaceChildren();
        card.querySelector("strong").textContent = [row.code, money(row.amount), statuses.processing].join(" · ");
        transfer(actions, row, details);
      });
    } else {
      add(actions, "p", t("Sudah diproses. Periksa mutasi sebelum transfer agar tidak membayar dua kali.",
        "Already processing. Check your payment history to avoid paying twice."));
      button(actions, t("Buka detail", "Open details"), async () => {
        const details = await post({ id, action: "details" });
        actions.replaceChildren();
        transfer(actions, row, details);
      });
    }
    if (pending) reject(actions, row);
  }
  function reject(parent, row) {
    button(parent, t("Tolak dan kembalikan saldo", "Reject and release funds"), async () => {
      const reason = prompt(t("Pastikan belum ditransfer. Alasan untuk partner (maks. 200 karakter)?",
        "Confirm no transfer was made. Reason for the partner (up to 200 characters)?"));
      if (!reason?.trim()) return;
      await post({ id: row.id, action: "reject", reason, confirmed: true });
      loadMe();
    });
  }
  function transfer(parent, row, details) {
    add(parent, "p", [details.contact, details.holder, row.provider, details.number].join(" · "), "uji-code");
    add(parent, "p", t("Cocokkan nama penerima. Transfer secara manual, lalu catat bukti setelah berhasil.",
      "Check the recipient name. Transfer manually, then record the receipt after success."));
    const ref = field(parent, t("Nomor referensi transfer", "Transfer reference"), "text", { minLength: 4, maxLength: 80 });
    const file = field(parent, t("Bukti opsional · tutupi data pribadi (maks. 750 KB)",
      "Optional receipt · mask private data (max 750 KB)"), "file", { required: false, accept: "image/png,image/jpeg,image/webp" });
    button(parent, t("Tandai dibayar", "Mark paid"), async () => {
      if (!ref.reportValidity()) return;
      const image = file.files[0];
      if (image?.size > 750000) throw Error("proof");
      const proof = image && await new Promise((resolve, reject) => {
        const reader = new FileReader();
        reader.onload = () => resolve(reader.result);
        reader.onerror = () => reject(Error("proof"));
        reader.readAsDataURL(image);
      });
      if (!confirm(t("Transfer sudah berhasil? ", "Transfer completed? ") + money(row.amount) + " · " + ref.value)) return;
      await post({ id: row.id, action: "paid", reference: ref.value, proof, confirmed: true });
      parent.replaceChildren();
      loadMe();
    });
    reject(parent, row);
  }
};
