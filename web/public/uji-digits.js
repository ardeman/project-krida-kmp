// Six separate boxes for a 6-digit email code. The original input keeps the id, name and
// value, so the page script still reads and focuses it the same way.
(function (global) {
  "use strict";

  var LEN = 6;
  var nativeValue = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, "value");

  function en() {
    return document.documentElement.lang === "en" || document.documentElement.dataset.lang === "en";
  }

  function digits(text) {
    return String(text || "").replace(/\D/g, "").slice(0, LEN);
  }

  function bind(source) {
    if (!source || source.dataset.digitsBound) return;
    source.dataset.digitsBound = "1";

    var wrap = document.createElement("div");
    wrap.className = "uji-digits";
    wrap.setAttribute("role", "group");
    var label = source.id ? document.querySelector('label[for="' + source.id + '"]') : null;
    if (label) {
      if (!label.id) label.id = source.id + "-label";
      wrap.setAttribute("aria-labelledby", label.id);
    } else {
      wrap.setAttribute("aria-label", en() ? "6-digit code" : "Kode 6 digit");
    }

    var boxes = [];
    for (var i = 0; i < LEN; i++) {
      var box = document.createElement("input");
      box.className = "uji-field uji-digits__box";
      box.type = "text";
      box.inputMode = "numeric";
      box.autocomplete = i === 0 ? "one-time-code" : "off";
      box.autocapitalize = "off";
      box.spellcheck = false;
      box.maxLength = i === 0 ? LEN : 1;
      box.setAttribute("aria-label", (en() ? "Digit " : "Angka ") + (i + 1));
      wrap.appendChild(box);
      boxes.push(box);
    }

    source.classList.add("uji-digits__src");
    source.setAttribute("aria-hidden", "true");
    source.tabIndex = -1;
    source.autocomplete = "off";
    source.parentNode.insertBefore(wrap, source);
    wrap.appendChild(source);

    function read() {
      return boxes.map(function (box) { return box.value; }).join("");
    }

    function paint(code) {
      var clean = digits(code);
      for (var n = 0; n < LEN; n++) boxes[n].value = clean.charAt(n) || "";
      nativeValue.set.call(source, clean);
    }

    function focusAt(index) {
      var at = Math.max(0, Math.min(LEN - 1, index));
      boxes[at].focus();
      boxes[at].select();
    }

    function firstEmpty() {
      var at = boxes.findIndex(function (box) { return !box.value; });
      return at === -1 ? LEN - 1 : at;
    }

    // Digits always sit from the left, so the stored code has no holes.
    function put(text, from) {
      var next = digits(text);
      if (!next) {
        paint(read().slice(0, from));
        return;
      }
      var start = next.length === LEN ? 0 : Math.min(from, read().length);
      paint(read().slice(0, start) + next);
      focusAt(Math.min(LEN - 1, start + next.length));
    }

    Object.defineProperty(source, "value", {
      configurable: true,
      get: function () { return read(); },
      set: function (value) { paint(value); },
    });

    source.addEventListener("focus", function () { focusAt(firstEmpty()); });

    boxes.forEach(function (box, index) {
      box.addEventListener("focus", function () {
        if (index > read().length) focusAt(firstEmpty());
        else box.select();
      });
      box.addEventListener("input", function () {
        put(box.value, index);
      });
      box.addEventListener("keydown", function (event) {
        if (event.key === "Backspace") {
          event.preventDefault();
          if (box.value) {
            paint(read().slice(0, index));
            focusAt(index);
          } else if (index > 0) {
            paint(read().slice(0, index - 1));
            focusAt(index - 1);
          }
          return;
        }
        if (event.key === "ArrowLeft" && index > 0) {
          event.preventDefault();
          focusAt(index - 1);
        } else if (event.key === "ArrowRight" && index < LEN - 1) {
          event.preventDefault();
          focusAt(Math.min(index + 1, read().length));
        } else if (event.key === "Delete") {
          event.preventDefault();
          paint(read().slice(0, index));
        }
      });
      box.addEventListener("paste", function (event) {
        event.preventDefault();
        var text = (event.clipboardData || global.clipboardData).getData("text");
        put(text, digits(text).length === LEN ? 0 : index);
      });
    });

    if (source.form) {
      source.form.addEventListener("reset", function () {
        setTimeout(function () { paint(""); }, 0);
      });
    }

    paint(nativeValue.get.call(source));
  }

  function bindAll(root) {
    (root || document).querySelectorAll("input[data-digits]").forEach(bind);
  }

  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", function () { bindAll(); });
  else bindAll();

  global.UjiDigits = { bind: bind, bindAll: bindAll };
})(window);
