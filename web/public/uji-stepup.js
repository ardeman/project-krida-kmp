// Email step-up for staff tester actions (review, role). Cross-origin: token in sessionStorage.
(function (global) {
  "use strict";

  var STEP_KEY = "kridaUjiStep";
  var pending = null;
  var dialog = null;
  var relayBase = "";

  function en() {
    return document.documentElement.lang === "en" || document.documentElement.dataset.lang === "en";
  }

  function say(id, english) {
    return en() ? english : id;
  }

  function stepToken() {
    return sessionStorage.getItem(STEP_KEY) || "";
  }

  function setStepToken(token) {
    if (token) sessionStorage.setItem(STEP_KEY, token);
    else sessionStorage.removeItem(STEP_KEY);
  }

  function ensureDialog() {
    if (dialog) return dialog;
    dialog = document.createElement("dialog");
    dialog.className = "uji-stepup";
    dialog.setAttribute("aria-labelledby", "uji-stepup-title");
    dialog.innerHTML =
      '<form class="uji-stepup__panel uji-form" data-step-form method="dialog" novalidate>' +
      '<button type="button" class="uji-stepup__close" data-step-close aria-label="Close">×</button>' +
      '<h2 id="uji-stepup-title" class="uji-stepup__title"></h2>' +
      '<p class="uji-stepup__lead" data-step-lead></p>' +
      '<label for="uji-stepup-code"></label>' +
      '<div class="uji-stepup__row">' +
      '<input class="uji-field" id="uji-stepup-code" name="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" required pattern="\\d{6}" />' +
      '<button class="install-link" type="submit" data-step-ok></button>' +
      "</div>" +
      '<p class="uji-result" data-step-err hidden></p>' +
      '<div class="uji-actions">' +
      '<button type="button" class="install-link" data-step-resend></button>' +
      "</div>" +
      "</form>";
    document.body.appendChild(dialog);
    dialog.querySelector("[data-step-close]").addEventListener("click", function () {
      failOpen();
    });
    dialog.querySelector("[data-step-resend]").addEventListener("click", function () {
      sendCode(true);
    });
    dialog.querySelector("[data-step-form]").addEventListener("submit", function (event) {
      event.preventDefault();
      confirmCode();
    });
    dialog.addEventListener("cancel", function (event) {
      event.preventDefault();
      failOpen();
    });
    return dialog;
  }

  function paint() {
    var box = ensureDialog();
    box.querySelector("#uji-stepup-title").textContent = say("Konfirmasi admin", "Admin confirmation");
    box.querySelector("[data-step-lead]").textContent = say(
      "Kami mengirim kode 6 digit ke email admin. Kode berlaku 10 menit; sesudah itu aksi staff bebas 15 menit.",
      "We sent a 6-digit code to the admin email. It lasts 10 minutes; then staff actions stay open for 15 minutes.",
    );
    box.querySelector('label[for="uji-stepup-code"]').textContent = say("Kode", "Code");
    box.querySelector("[data-step-ok]").textContent = say("Lanjut", "Continue");
    box.querySelector("[data-step-resend]").textContent = say("Kirim ulang", "Resend");
    box.querySelector("[data-step-err]").hidden = true;
    box.querySelector("#uji-stepup-code").value = "";
  }

  function note(msg) {
    var err = ensureDialog().querySelector("[data-step-err]");
    err.hidden = !msg;
    err.textContent = msg || "";
  }

  function failOpen() {
    var job = pending;
    pending = null;
    if (dialog && dialog.open) dialog.close();
    if (job && job.resolve) {
      job.resolve({ ok: false, status: 403, body: { error: "step_up" } });
    }
  }

  function authHeaders(extra) {
    var out = Object.assign({ "content-type": "application/json" }, extra || {});
    var session = sessionStorage.getItem("kridaUji") || "";
    if (session) out.authorization = "Bearer " + session;
    var step = stepToken();
    if (step) out["x-uji-stepup"] = step;
    return out;
  }

  function sendCode(resend) {
    note(resend ? say("Mengirim ulang…", "Resending…") : say("Mengirim kode…", "Sending code…"));
    return fetch(relayBase + "/v1/testers/admin/stepup", {
      method: "POST",
      headers: authHeaders(),
      body: "{}",
    })
      .then(function (res) {
        return res.json().then(function (body) {
          return { ok: res.ok, body: body };
        });
      })
      .then(function (out) {
        if (out.ok && out.body && out.body.sent) {
          note(say("Kode terkirim. Cek email admin.", "Code sent. Check the admin email."));
          return;
        }
        if (out.ok && out.body && out.body.via === "token") {
          note(say("Token admin aktif.", "Admin token is active."));
          return;
        }
        if (out.body && out.body.error === "slow_down") {
          note(say("Terlalu sering. Tunggu sebentar.", "Too many tries. Wait a moment."));
          return;
        }
        if (out.body && out.body.error === "mail") {
          note(say("Surat gagal dikirim.", "The email could not be sent."));
          return;
        }
        note(say("Kode belum terkirim.", "Could not send the code."));
      })
      .catch(function () {
        note(say("Jaringan gagal.", "The network failed."));
      });
  }

  function confirmCode() {
    var input = ensureDialog().querySelector("#uji-stepup-code");
    var code = String(input.value || "").replace(/\s+/g, "");
    if (!/^\d{6}$/.test(code)) {
      note(say("Isi 6 digit.", "Enter 6 digits."));
      return;
    }
    note(say("Memeriksa…", "Checking…"));
    fetch(relayBase + "/v1/testers/admin/stepup", {
      method: "POST",
      headers: authHeaders(),
      body: JSON.stringify({ code: code }),
    })
      .then(function (res) {
        return res.json().then(function (body) {
          return { ok: res.ok, body: body };
        });
      })
      .then(function (out) {
        if (!out.ok) {
          if (out.body && out.body.error === "code") {
            note(say("Kode salah atau sudah habis.", "Wrong or expired code."));
            return;
          }
          if (out.body && out.body.error === "slow_down") {
            note(say("Terlalu sering. Tunggu sebentar.", "Too many tries. Wait a moment."));
            return;
          }
          note(say("Kode belum diterima.", "Could not accept the code."));
          return;
        }
        if (out.body && out.body.token) setStepToken(out.body.token);
        var job = pending;
        pending = null;
        if (dialog && dialog.open) dialog.close();
        if (job && job.retry) job.retry();
      })
      .catch(function () {
        note(say("Jaringan gagal.", "The network failed."));
      });
  }

  function openThen(retry) {
    if (pending) failOpen();
    return new Promise(function (resolve, reject) {
      pending = {
        resolve: resolve,
        retry: function () {
          Promise.resolve()
            .then(retry)
            .then(resolve)
            .catch(reject);
        },
      };
      paint();
      ensureDialog().showModal();
      sendCode(false).then(function () {
        ensureDialog().querySelector("#uji-stepup-code").focus();
      });
    });
  }

  function staffPost(url, body) {
    function once() {
      return fetch(url, {
        method: "POST",
        headers: authHeaders(),
        body: JSON.stringify(body || {}),
      }).then(function (res) {
        return res.json().then(function (data) {
          return { ok: res.ok, status: res.status, body: data };
        });
      });
    }
    return once().then(function (out) {
      if (out.status === 403 && out.body && out.body.error === "step_up") {
        return openThen(once);
      }
      return out;
    });
  }

  global.UjiStepUp = {
    staffPost: staffPost,
    setRelay: function (url) {
      relayBase = String(url || "").replace(/\/$/, "");
    },
    clear: function () {
      setStepToken("");
    },
  };
})(window);
