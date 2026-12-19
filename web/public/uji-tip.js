// Shared help tooltip: hover and focus show it, a tap pins it open.
window.bindUjiTips = function (root) {
  (root || document).querySelectorAll(".uji-tip").forEach((tip) => {
    if (tip.dataset.tipBound) return;
    const btn = tip.querySelector(".uji-tip-btn") || tip;
    const text = tip.querySelector(".uji-tip-text");
    if (!text) return;
    tip.dataset.tipBound = "1";
    const place = () => {
      text.style.left = "0px";
      text.style.right = "auto";
      text.style.transform = "";
      const box = text.getBoundingClientRect();
      const pad = 12;
      const view = document.documentElement.clientWidth;
      let shift = 0;
      if (box.right > view - pad) shift = view - pad - box.right;
      if (box.left + shift < pad) shift = pad - box.left;
      if (shift) text.style.transform = "translateX(" + shift + "px)";
    };
    const setOpen = (open) => {
      tip.classList.toggle("is-open", open);
      if (btn !== tip) btn.setAttribute("aria-expanded", open ? "true" : "false");
      if (open) place();
    };
    btn.addEventListener("click", (event) => {
      // A bar inside a partner row must not also open that row.
      if (btn === tip) event.preventDefault();
      event.stopPropagation();
      setOpen(!tip.classList.contains("is-open"));
    });
    tip.addEventListener("pointerenter", place);
    btn.addEventListener("focus", place);
    document.addEventListener("click", (event) => {
      if (!tip.contains(event.target)) setOpen(false);
    });
  });
};
window.bindUjiTips();
