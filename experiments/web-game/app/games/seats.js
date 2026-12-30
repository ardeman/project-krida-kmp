// The row of players of games for more than two: face, name, a line, link dots and reactions.
import { make } from "../dom.js";
import { paintFace } from "../people.js";

// PARTY in ui/SeatColors.kt.
export const COLORS = ["#3f76bc", "#b0473c", "#3f8a55", "#7b55b4", "#b98218", "#2e8c97", "#b85c86", "#737b86"];

export class Seats {
  /** [colorOf](seat): when the pieces on the board have the players' colors. */
  constructor(ui, colorOf = (seat) => COLORS[seat]) {
    this.ui = ui;
    this.pills = [...Array(ui.table.seats).keys()].map((seat) => {
      const face = make("span", { className: "face" }), name = make("b"), line = make("small");
      const bars = make("span", { className: "link", innerHTML: "<u></u><u></u><u></u><u></u>" }), bubble = make("p", { className: "bubble", hidden: true });
      const el = make("li", { className: "pill" }, face, make("span", { className: "who" }, name, line), bars, bubble);
      el.style.setProperty("--seat", colorOf(seat));
      return { el, face, name, line, bars, bubble };
    });
    this.el = make("ul", { className: `seats${ui.table.seats > 4 ? " many" : ""}` }, ...this.pills.map(({ el }) => el));
  }

  /** [line] puts the text of a seat in its element. */
  paint(line) {
    const { ui } = this, { link, table } = ui;
    this.pills.forEach((pill, seat) => {
      pill.el.classList.toggle("active", seat === table.turn && !table.finished);
      paintFace(pill.face, ui.avatar(seat), link.frameOf(seat));
      pill.name.textContent = ui.name(seat);
      line(pill.line, seat, pill.el);
      ui.paintLink(pill.bars, seat);
    });
  }

  bubble(seat) { return this.pills[seat].bubble; }
}
