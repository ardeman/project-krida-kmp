// Form checks in the site language. The browser bubble follows the machine language.
(function () {
  "use strict";

  function en() {
    var root = document.documentElement;
    return root.lang === "en" || root.dataset.lang === "en";
  }

  function say(id, english) {
    return en() ? english : id;
  }

  function anchor(input) {
    if (input.type === "file") return input.closest(".uji-file") || input;
    return input.closest(".uji-inline") || input;
  }

  function errEl(input) {
    var node = anchor(input).nextElementSibling;
    if (node && node.classList.contains("uji-field-err")) return node;
    return null;
  }

  function show(input, msg) {
    var place = anchor(input);
    var err = errEl(input);
    if (!err) {
      err = document.createElement("p");
      err.className = "uji-field-err";
      if (input.id) err.id = input.id + "-err";
      place.after(err);
    }
    err.hidden = !msg;
    err.textContent = msg || "";
    input.classList.toggle("is-bad", !!msg);
    if (msg) input.setAttribute("aria-invalid", "true");
    else input.removeAttribute("aria-invalid");
    if (input.id) input.setAttribute("aria-describedby", err.id);
    if (input.type === "file") {
      var face = input.parentElement && input.parentElement.querySelector(".uji-file__face");
      if (face) face.classList.toggle("is-bad", !!msg);
    }
  }

  function barred(input) {
    return input.disabled || !!input.closest("[hidden]");
  }

  function problem(input) {
    if (barred(input)) return "";
    if (input.type === "file") {
      var files = input.files ? Array.prototype.slice.call(input.files) : [];
      var compress = input.hasAttribute("data-compress");
      var max = compress ? 4 : 1;
      if (files.length > max) return say("Paling banyak " + max + " gambar.", "At most " + max + " pictures.");
      for (var f = 0; f < files.length; f++) {
        var file = files[f];
        if (compress) {
          if (file.size > 20000000) return say("Gambar itu terlalu besar untuk diperkecil.", "That picture is too large to shrink.");
          if (file.type && file.type.indexOf("image/") !== 0) {
            return say("Gambar harus PNG, JPEG, atau WebP.", "Use a PNG, JPEG, or WebP picture.");
          }
        } else {
          if (file.size > 1500000) return say("Gambar paling besar 1,5 MB.", "Images must be 1.5 MB or smaller.");
          if (!/^image\/(png|jpeg|webp)$/.test(file.type)) {
            return say("Gambar harus PNG, JPEG, atau WebP.", "Use a PNG, JPEG, or WebP picture.");
          }
        }
      }
      return "";
    }
    var value = input.value || "";
    if (input.required && !String(value).trim()) return say("Isi bagian ini.", "Fill this in.");
    if (input.type === "email" && String(value).trim()) {
      var mail = String(value).trim();
      if (mail.length > 80 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(mail)) {
        return say("Email belum benar.", "That email is not valid.");
      }
    }
    if (input.name === "password_confirm" || input.name === "confirm") {
      var otherName = input.name === "confirm" ? "next" : "password";
      var other = input.form && input.form.elements[otherName];
      if (other && !barred(other) && value && other.value !== value) {
        return say("Kata sandi tidak sama.", "The passwords do not match.");
      }
    }
    if (input.minLength > 0 && value && value.length < input.minLength) {
      return say("Minimal " + input.minLength + " huruf.", "Use " + input.minLength + " or more characters.");
    }
    if (input.maxLength > 0 && value.length > input.maxLength) {
      return say("Terlalu panjang.", "That is too long.");
    }
    return "";
  }

  function check(form) {
    var ok = true;
    var first = null;
    var fields = form.querySelectorAll("input, select, textarea");
    for (var i = 0; i < fields.length; i++) {
      var input = fields[i];
      if (input.type === "hidden" || input.type === "submit" || input.type === "button") continue;
      var msg = problem(input);
      show(input, msg);
      if (msg && ok) {
        ok = false;
        first = input;
      }
    }
    if (first && first.focus) first.focus();
    return ok;
  }

  function refresh(input) {
    if (!errEl(input) || errEl(input).hidden) return;
    show(input, problem(input));
    var form = input.form;
    if (!form) return;
    ["password_confirm", "confirm"].forEach(function (name) {
      var again = form.elements[name];
      if (again && again !== input && errEl(again) && !errEl(again).hidden) show(again, problem(again));
    });
  }

  document.addEventListener(
    "submit",
    function (event) {
      var form = event.target;
      if (!form || !form.classList || !form.classList.contains("uji-form")) return;
      form.noValidate = true;
      if (!check(form)) {
        event.preventDefault();
        event.stopImmediatePropagation();
      }
    },
    true,
  );

  document.addEventListener("input", function (event) {
    var input = event.target;
    if (!input || !input.form || !input.form.classList.contains("uji-form")) return;
    refresh(input);
  });

  document.addEventListener("change", function (event) {
    var input = event.target;
    if (!input || input.type !== "file" || !input.form || !input.form.classList.contains("uji-form")) return;
    show(input, problem(input));
  });
})();
