// Spinner for every button that starts a request: the button clicked (or the form's
// submit button) shows aria-busy until the fetch it triggered settles. Pages keep their
// own disabling and messages; this only adds the visual cue, so no page wires it by hand.
(function () {
  "use strict";
  if (!window.fetch || window.__kridaBusy) return;
  window.__kridaBusy = true;

  var WINDOW_MS = 1500;
  var last = null;
  var lastAt = 0;
  var counts = new WeakMap();

  function mark(el) {
    if (!el) return;
    last = el;
    lastAt = Date.now();
    // Measure from the end of this task too, so a confirm() prompt in the handler
    // does not use up the window before its fetch starts.
    setTimeout(function () {
      if (last === el) lastAt = Date.now();
    }, 0);
  }

  document.addEventListener(
    "click",
    function (event) {
      var target = event.target;
      var button = target && target.closest ? target.closest("button") : null;
      // A submit button inside a form is marked by the submit event (after validation).
      if (button && !(button.type === "submit" && button.form)) mark(button);
    },
    true,
  );
  document.addEventListener(
    "submit",
    function (event) {
      var form = event.target;
      var button = event.submitter || (form.querySelector && form.querySelector('button[type="submit"], button:not([type])'));
      mark(button);
    },
    true,
  );

  var original = window.fetch;
  window.fetch = function () {
    var promise = original.apply(this, arguments);
    var el = last && Date.now() - lastAt < WINDOW_MS ? last : null;
    if (!el || !el.isConnected) return promise;
    counts.set(el, (counts.get(el) || 0) + 1);
    el.setAttribute("aria-busy", "true");
    var done = function () {
      var left = (counts.get(el) || 1) - 1;
      counts.set(el, left);
      if (left <= 0) el.removeAttribute("aria-busy");
    };
    promise.then(done, done);
    return promise;
  };
})();
