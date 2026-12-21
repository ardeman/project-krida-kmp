// Email step-up for staff tester actions (review, role). Cross-origin: the step-up token stays in
// sessionStorage (per tab) while the sign-in token is in localStorage.
(function (global) {
  "use strict";

  var STEP_KEY = "kridaUjiStep";
  // When the last code went out, so reopening the dialog shows its countdown instead of
  // mailing (and rate-limiting) a new code each time.
  var SENT_KEY = "kridaUjiStepSent";
  var CODE_MS = 10 * 60 * 1000;
  var RESEND_MS = 60 * 1000;
  var ticker = null;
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

  function sentAt() {
    return Number(sessionStorage.getItem(SENT_KEY)) || 0;
  }

  function clock(ms) {
    var total = Math.max(0, Math.ceil(ms / 1000));
    var minutes = Math.floor(total / 60);
    var seconds = total % 60;
    return minutes + ":" + (seconds < 10 ? "0" : "") + seconds;
  }

  // Code lifetime and resend wait, redrawn every second while the dialog is open.
  function tick() {
    if (!dialog) return;
    var timer = dialog.querySelector("[data-step-timer]");
    var resend = dialog.querySelector("[data-step-resend]");
    var at = sentAt();
    var age = at ? Date.now() - at : Infinity;
    if (age < CODE_MS) {
      timer.hidden = false;
      timer.classList.remove("is-over");
      timer.textContent = say("Kode berlaku " + clock(CODE_MS - age) + " lagi", "Code expires in " + clock(CODE_MS - age));
    } else if (at) {
      timer.hidden = false;
      timer.classList.add("is-over");
      timer.textContent = say("Kode sudah habis. Kirim ulang untuk kode baru.", "The code expired. Resend for a new one.");
    } else {
      timer.hidden = true;
    }
    var wait = RESEND_MS - age;
    if (wait > 0) {
      resend.disabled = true;
      resend.textContent = say("Kirim ulang (" + clock(wait) + ")", "Resend (" + clock(wait) + ")");
    } else {
      resend.disabled = false;
      resend.textContent = say("Kirim ulang", "Resend");
    }
  }

  function startTicker() {
    stopTicker();
    tick();
    ticker = setInterval(tick, 1000);
  }

  function stopTicker() {
    if (ticker) clearInterval(ticker);
    ticker = null;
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
      '<input class="uji-field" id="uji-stepup-code" name="code" data-digits inputmode="numeric" autocomplete="one-time-code" maxlength="6" required pattern="\\d{6}" />' +
      '<button class="install-link" type="submit" data-step-ok></button>' +
      "</div>" +
      '<p class="uji-stepup__timer" data-step-timer aria-live="polite" hidden></p>' +
      '<p class="uji-result" data-step-err hidden></p>' +
      '<div class="uji-actions">' +
      '<button type="button" class="install-link" data-step-resend></button>' +
      "</div>" +
      "</form>";
    document.body.appendChild(dialog);
    if (global.UjiDigits) global.UjiDigits.bind(dialog.querySelector("#uji-stepup-code"));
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
    dialog.addEventListener("close", stopTicker);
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
      "Kami mengirim kode 6 digit ke email admin. Setelah kode diterima, aksi admin terbuka 15 menit.",
      "We sent a 6-digit code to the admin email. Once it is accepted, admin actions stay open for 15 minutes.",
    );
    box.querySelector('label[for="uji-stepup-code"]').textContent = say("Kode", "Code");
    box.querySelector("[data-step-ok]").textContent = say("Lanjut", "Continue");
    box.querySelector("[data-step-resend]").textContent = say("Kirim ulang", "Resend");
    box.querySelector("[data-step-err]").hidden = true;
    box.querySelector("#uji-stepup-code").value = "";
  }

  function note(msg, busy) {
    var err = ensureDialog().querySelector("[data-step-err]");
    err.hidden = !msg;
    err.textContent = msg || "";
    err.classList.toggle("is-busy", !!busy);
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
    var session = localStorage.getItem("kridaUji") || "";
    if (session) out.authorization = "Bearer " + session;
    var step = stepToken();
    if (step) out["x-uji-stepup"] = step;
    return out;
  }

  function sendCode(resend) {
    note(resend ? say("Mengirim ulang…", "Resending…") : say("Mengirim kode…", "Sending code…"), true);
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
          sessionStorage.setItem(SENT_KEY, String(Date.now()));
          tick();
          note(say("Kode terkirim. Cek email admin, termasuk folder Spam.", "Code sent. Check the admin email, including Spam."));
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
    note(say("Memeriksa…", "Checking…"), true);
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
        sessionStorage.removeItem(SENT_KEY);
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
      startTicker();
      var input = ensureDialog().querySelector("#uji-stepup-code");
      // A code from the last ten minutes is still good: ask for it instead of a new one.
      if (Date.now() - sentAt() < CODE_MS) {
        note(say("Kode tadi masih berlaku. Cek email admin.", "The last code still works. Check the admin email."));
        input.focus();
        return;
      }
      sendCode(false).then(function () {
        input.focus();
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
