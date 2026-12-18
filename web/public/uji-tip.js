// Shared "?" help tooltip: hover and focus show it, a tap pins it open.
document.querySelectorAll(".uji-tip").forEach((tip) => {
  const btn = tip.querySelector(".uji-tip-btn");
  const text = tip.querySelector(".uji-tip-text");
  if (!btn || !text) return;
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
    btn.setAttribute("aria-expanded", open ? "true" : "false");
    if (open) place();
  };
  btn.addEventListener("click", () => setOpen(!tip.classList.contains("is-open")));
  tip.addEventListener("pointerenter", place);
  btn.addEventListener("focus", place);
  document.addEventListener("click", (event) => {
    if (!tip.contains(event.target)) setOpen(false);
  });
});
