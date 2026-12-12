// Same-origin document prefetch so tab / menu clicks feel nearer to instant.
// Chromium: Speculation Rules on hover (moderate). Others: <link rel=prefetch> on hover/focus.
(function () {
  try {
    var supports =
      typeof HTMLScriptElement !== "undefined" &&
      typeof HTMLScriptElement.supports === "function" &&
      HTMLScriptElement.supports("speculationrules");
    if (supports) {
      var rules = document.createElement("script");
      rules.type = "speculationrules";
      rules.textContent = JSON.stringify({
        prefetch: [
          {
            where: {
              and: [
                { href_matches: "/*" },
                { not: { href_matches: "/.well-known/*" } },
              ],
            },
            eagerness: "moderate",
          },
        ],
      });
      document.head.appendChild(rules);
      return;
    }
    var done = Object.create(null);
    function prefetch(href) {
      var u = new URL(href, location.href);
      if (u.origin !== location.origin) return;
      if (u.pathname.indexOf("/.well-known/") === 0) return;
      var key = u.pathname + u.search;
      if (done[key]) return;
      if (key === location.pathname + location.search) return;
      done[key] = true;
      var link = document.createElement("link");
      link.rel = "prefetch";
      link.as = "document";
      link.href = u.pathname + u.search;
      document.head.appendChild(link);
    }
    function fromEvent(e) {
      var t = e.target;
      if (!t || !t.closest) return;
      var a = t.closest("a[href]");
      if (a) prefetch(a.href);
    }
    document.addEventListener("pointerenter", fromEvent, true);
    document.addEventListener("focusin", fromEvent, true);
    // Warm every same-origin in-page link once the DOM is ready (Safari / Firefox).
    function warmListed() {
      var links = document.querySelectorAll('a[href^="/"], a[href^="' + location.origin + '"]');
      for (var i = 0; i < links.length; i++) prefetch(links[i].href);
    }
    if (document.readyState === "loading") {
      document.addEventListener("DOMContentLoaded", warmListed);
    } else {
      warmListed();
    }
  } catch (e) {
    /* leave navigation alone */
  }
})();
