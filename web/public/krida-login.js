// One sign-in for the site. Google or Apple gives a game session (kept for merch); when that
// game account is linked to a tester account, the relay swaps it for a tester session, so the
// Test and Partner pages open too. See "One sign-in for the site" in docs/decisions.md.
(function () {
  "use strict";
  if (window.KridaLogin) return;
  var RELAY = "https://krida-relay.ardeman.com/v1/";
  var GAME = "kridaMerch";
  var TESTER = "kridaUji";
  var NEXT = "kridaNext";
  var en = document.documentElement.lang === "en";
  var t = function (id, enText) { return en ? enText : id; };
  // Sessions outlive the tab, like the apps; the relay ends them after long disuse. Sign-in
  // hand-offs and the staff step-up stay per tab.
  var store = localStorage;
  var tab = sessionStorage;

  function encode(bytes) {
    return btoa(String.fromCharCode.apply(null, new Uint8Array(bytes)))
      .replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  }
  function read(key) { return store.getItem(key) || ""; }

  /** Resolves with the JSON body; rejects with an Error whose message is the relay's code. */
  async function post(path, token, body) {
    var headers = { "content-type": "application/json" };
    if (token) headers.authorization = "Bearer " + token;
    var res = await fetch(RELAY + path, { method: "POST", headers: headers, body: JSON.stringify(body || {}) });
    var data = res.status === 204 ? {} : await res.json().catch(function () { return {}; });
    if (!res.ok) throw new Error(data.error || "failed");
    return data;
  }

  function dropGame() {
    store.removeItem(GAME);
    store.removeItem(GAME + "User");
  }

  /** Leaves for Google or Apple; the relay sends the browser back to `page` with a code. */
  async function start(provider, page) {
    var verifier = encode(crypto.getRandomValues(new Uint8Array(32)));
    tab.setItem(GAME + "Verifier", verifier);
    var challenge = encode(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier)));
    location.assign(RELAY + "auth/" + provider + "/start?" + page + "=" + (en ? "en" : "id") + "&challenge=" + challenge);
  }

  /** Back from Google or Apple: stores the game session. False when this is an ordinary visit. */
  async function finish() {
    var params = new URLSearchParams(location.hash.slice(1));
    if (!params.has("code") && !params.has("error")) return false;
    history.replaceState(null, "", location.pathname + location.search);
    var verifier = tab.getItem(GAME + "Verifier") || "";
    tab.removeItem(GAME + "Verifier");
    if (params.has("error")) throw new Error("signin:" + params.get("error"));
    if (!verifier) throw new Error("signin:expired");
    var session;
    try {
      session = await post("auth/exchange", "", { code: params.get("code"), verifier: verifier });
    } catch (e) {
      throw new Error("signin:failed");
    }
    store.setItem(GAME, session.token);
    store.setItem(GAME + "User", JSON.stringify(session.user));
    return true;
  }

  /** What the relay knows about the game session: `{linked, token?, owner?, name?, provider?, played?}`. */
  async function status() {
    if (!read(GAME)) return null;
    try {
      return await post("testers/social", read(GAME));
    } catch (e) {
      if (e.message !== "login") throw e;
      dropGame();
      return null;
    }
  }

  function saveTester(session) {
    store.setItem(TESTER, session.token);
    store.removeItem("kridaUjiMe");
    var kind = session.owner ? "admin" : "1";
    var secure = location.protocol === "https:" ? "; Secure" : "";
    document.cookie = "uji_ui=" + kind + "; Path=/; Max-Age=" + 60 * 60 * 24 * 30 + "; SameSite=Lax" + secure;
    try { localStorage.setItem("kridaUjiUi", kind); } catch (e) {}
    document.documentElement.dataset.in = kind;
    document.documentElement.dataset.auth = "ready";
  }

  /** Ends every site session in this browser, on the relay too. */
  async function signOut() {
    var tester = read(TESTER);
    var game = read(GAME);
    var step = tab.getItem("kridaUjiStep") || "";
    [TESTER, "kridaUjiMe", "kridaStaff"].forEach(function (key) { store.removeItem(key); });
    ["kridaUjiStep", NEXT].forEach(function (key) { tab.removeItem(key); });
    dropGame();
    var secure = location.protocol === "https:" ? "; Secure" : "";
    document.cookie = "uji_ui=; Path=/; Max-Age=0; SameSite=Lax" + secure;
    try { localStorage.removeItem("kridaUjiUi"); } catch (e) {}
    delete document.documentElement.dataset.in;
    document.documentElement.dataset.auth = "ready";
    await Promise.all([
      tester && fetch(RELAY + "testers/logout", {
        method: "POST", keepalive: true, headers: { authorization: "Bearer " + tester, "x-uji-stepup": step },
      }).catch(function () {}),
      game && fetch(RELAY + "auth/signout", {
        method: "POST", keepalive: true, headers: { authorization: "Bearer " + game },
      }).catch(function () {}),
    ]);
  }

  var LINES = {
    "signin:apple_unavailable": ["Masuk dengan Apple belum tersedia. Coba Google, atau kembali nanti.", "Sign in with Apple is not available yet. Try Google, or come back later."],
    "signin:cancelled": ["Masuk dibatalkan.", "Sign-in was cancelled."],
    "signin:expired": ["Waktu masuk habis. Coba lagi.", "Sign-in timed out. Try again."],
    "signin:failed": ["Gagal masuk. Coba lagi.", "Sign-in failed. Try again."],
    login: ["Sesi berakhir. Masuk lagi.", "Your session ended. Sign in again."],
    game_session: ["Sesi Google atau Apple berakhir. Pilih lagi.", "The Google or Apple session ended. Choose it again."],
    account_taken: ["Akun Krida itu sudah tertaut ke email lain.", "That Krida account is already linked to another email."],
    already_linked: ["Email ini sudah tertaut ke akun Krida lain. Masuk dengan akun Google atau Apple yang itu. Bukan kamu yang menautkan? Ganti kata sandi lewat Lupa kata sandi; tautan yang belum diverifikasi ikut dilepas.", "This email is already linked to another Krida account. Sign in with that Google or Apple account. Was it not you? Use Forgot the password; a link made before the email was verified is removed too."],
    account: ["Email ini tidak bisa dipakai di sini.", "That email cannot be used here."],
    incomplete: ["Isi nama dan email dulu.", "Fill in the name and email first."],
    code: ["Kode salah atau sudah habis waktunya. Periksa lagi atau kirim kode baru.", "The code is wrong or has expired. Check it or send a new one."],
    mail: ["Surat belum terkirim. Coba lagi sebentar lagi.", "The letter was not sent. Try again in a moment."],
    slow_down: ["Terlalu sering. Tunggu sebentar.", "Too many tries. Wait a moment."],
  };
  function message(error) {
    var line = LINES[error && error.message] || ["Jaringan gagal. Coba lagi.", "The network failed. Try again."];
    return t(line[0], line[1]);
  }

  /** "Sari (Google)", for "signed in as" and link questions. */
  function label(user) {
    return (user.name || t("Pemain Krida", "Krida player")) + " (" + (user.provider === "apple" ? "Apple" : "Google") + ")";
  }

  /** Where to go after sign-in: the page that asked for it, else `fallback`. */
  function next(fallback) {
    var path = tab.getItem(NEXT) || "";
    tab.removeItem(NEXT);
    return /^\/(?!\/)[\w\/-]*$/.test(path) ? path : fallback;
  }

  /** Wires the Google and Apple buttons inside `root` to come back to `page`. */
  function buttons(root, page, fail) {
    root.querySelectorAll("[data-provider]").forEach(function (button) {
      button.addEventListener("click", function () {
        button.disabled = true;
        start(button.dataset.provider, page).catch(function (e) {
          button.disabled = false;
          fail(message(e));
        });
      });
    });
  }
  // The browser may restore this page from its cache after Back; free the buttons then.
  addEventListener("pageshow", function () {
    document.querySelectorAll("[data-provider]").forEach(function (button) { button.disabled = false; });
  });

  window.KridaLogin = {
    game: function () { return read(GAME); },
    tester: function () { return read(TESTER); },
    post: post, finish: finish, status: status, saveTester: saveTester, dropGame: dropGame,
    signOut: signOut, message: message, label: label, next: next, buttons: buttons,
    from: function (path) { tab.setItem(NEXT, path); },
  };
})();
