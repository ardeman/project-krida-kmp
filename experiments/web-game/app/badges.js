// The apps' achievement badges (ProgressUi.kt, AchievementBadge): a ring for the tier, a disc in the
// game's color and its glyph, drawn in a box of 1 by 1. Keep the shapes in step with the apps.
const FACES = {
  congklak: "#8a5a2e", balok: "#8a5a2e", ular_tangga: "#4f8a3b", ludo: "#3d6eb5", perang_kapal: "#1b4f72", gaple: "#7b2d3b",
  werewolf: "#1a2332", penyusup: "#3b2752", kata_berantai: "#1f6b63", urut_angka: "#3a332d",
};
const BRONZE = "#b87333", GOLD = "#f2b84b", SEED = "#f3e3c8";

const rect = (x, y, w, h, r, cut) => `<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${r}"${cut ? ' class="cut"' : ""}/>`;
const dot = (x, y, r, cut) => `<circle cx="${x}" cy="${y}" r="${r}"${cut ? ' class="cut"' : ""}/>`;
const path = (d) => `<path d="${d}"/>`;
const GLYPHS = {
  congklak: dot(0.5, 0.3, 0.19) + dot(0.27, 0.68, 0.19) + dot(0.73, 0.68, 0.19),
  ludo: rect(0.08, 0.08, 0.84, 0.84, 0.2) + dot(0.3, 0.3, 0.09, 1) + dot(0.5, 0.5, 0.09, 1) + dot(0.7, 0.7, 0.09, 1),
  ular_tangga: rect(0.18, 0.02, 0.14, 0.96, 0.07) + rect(0.68, 0.02, 0.14, 0.96, 0.07) + [0.22, 0.45, 0.68].map((y) => rect(0.25, y, 0.5, 0.11, 0.03)).join(""),
  gaple: rect(0.24, 0, 0.52, 1, 0.12) + rect(0.32, 0.475, 0.36, 0.05, 0.02, 1) + dot(0.5, 0.24, 0.08, 1) + dot(0.38, 0.66, 0.07, 1) + dot(0.62, 0.84, 0.07, 1),
  perang_kapal: path("M0 .56H1L.82 .86H.18Z") + rect(0.3, 0.32, 0.4, 0.28, 0.05) + rect(0.44, 0.1, 0.13, 0.26, 0.03),
  balok: rect(0.06, 0.06, 0.42, 0.42, 0.09) + rect(0.06, 0.52, 0.42, 0.42, 0.09) + rect(0.52, 0.52, 0.42, 0.42, 0.09),
  werewolf: dot(0.5, 0.5, 0.46) + dot(0.7, 0.34, 0.38, 1),
  penyusup: rect(0.24, 0.04, 0.52, 0.4, 0.1) + rect(0, 0.36, 1, 0.13, 0.06) + rect(0.1, 0.58, 0.8, 0.34, 0.16) + dot(0.32, 0.75, 0.09, 1) + dot(0.68, 0.75, 0.09, 1),
  kata_berantai: rect(0, 0.1, 0.62, 0.4, 0.12) + rect(0.38, 0.5, 0.62, 0.4, 0.12) + [0.16, 0.31, 0.46].map((x) => dot(x, 0.3, 0.06, 1)).join("") + [0.54, 0.69, 0.84].map((x) => dot(x, 0.7, 0.06, 1)).join(""),
  urut_angka: rect(0.06, 0.06, 0.42, 0.42, 0.09) + rect(0.52, 0.06, 0.42, 0.42, 0.09) + rect(0.06, 0.52, 0.42, 0.42, 0.09) + rect(0.52, 0.52, 0.42, 0.42, 0.09) + rect(0.23, 0.14, 0.09, 0.26, 0.02, 1),
  play_all: path("M.2 .06H.8Q.8 .62 .5 .62Q.2 .62 .2 .06Z") + rect(0.44, 0.58, 0.12, 0.2, 0.02) + rect(0.24, 0.78, 0.52, 0.16, 0.05) + dot(0.12, 0.24, 0.11) + dot(0.88, 0.24, 0.11) + dot(0.12, 0.24, 0.05, 1) + dot(0.88, 0.24, 0.05, 1),
  streak_7: path("M.5 0C.66 .22 .88 .38 .88 .62C.88 .84 .7 1 .5 1C.3 1 .12 .84 .12 .62C.12 .46 .24 .36 .32 .26C.34 .4 .4 .48 .48 .5C.46 .34 .42 .16 .5 0Z") + dot(0.5, 0.76, 0.13, 1),
};

/** The badge of achievement [goal] as an SVG. A locked one is a grey silhouette. */
export function badge(goal) {
  const ring = goal.id.startsWith("first_") ? BRONZE : goal.id.startsWith("wins10_") ? GOLD : "var(--accent)";
  const colors = goal.done ? `--disc:${FACES[goal.gameId] ?? "var(--accent)"};--glyph:${SEED}` : "--disc:var(--track);--glyph:var(--faded)";
  const check = '<circle class="gap" cx="84" cy="84" r="20"/><circle cx="84" cy="84" r="16" fill="var(--accent)"/>'
    + `<path d="M76.5 84 82 89.5 92 78.5" fill="none" stroke="var(--on-accent)" stroke-width="4.5" stroke-linecap="round" stroke-linejoin="round"/>`;
  return `<svg class="badge" viewBox="0 0 104 104" style="${colors}" aria-hidden="true"><circle cx="50" cy="50" r="50" fill="${ring}"${goal.done ? "" : ' opacity=".45"'}/>`
    + `<circle class="gap" cx="50" cy="50" r="42"/><circle class="cut" cx="50" cy="50" r="37"/><g fill="var(--glyph)" transform="translate(28 28) scale(44)">${GLYPHS[goal.gameId ?? goal.id] ?? ""}</g>${goal.done ? check : ""}</svg>`;
}
