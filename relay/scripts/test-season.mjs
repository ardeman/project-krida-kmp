import { test } from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import ts from "typescript";

const source = await readFile(new URL("../src/season.ts", import.meta.url), "utf8");
const compiled = ts.transpileModule(source, {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ES2022 },
}).outputText;
const season = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}`);

const DAY = 86_400_000;
const JAN_2026 = 1_767_225_600_000;

test("quarters follow the UTC calendar", () => {
  assert.equal(season.seasonKey(0), "1970-Q1");
  assert.equal(season.seasonDaysLeft(0), 90);
  assert.equal(season.seasonEndsAt(0), 90 * DAY);
  assert.equal(season.seasonKey(JAN_2026), "2026-Q1");
  assert.equal(season.seasonKey(JAN_2026 + 89 * DAY), "2026-Q1");
  assert.equal(season.seasonKey(JAN_2026 + 90 * DAY), "2026-Q2");
  assert.equal(season.seasonKey(JAN_2026 + 345 * DAY), "2026-Q4");
  assert.equal(season.seasonDaysLeft(JAN_2026 + 345 * DAY), 20);
  assert.equal(season.seasonEndsAt(JAN_2026 + 345 * DAY), JAN_2026 + 365 * DAY);
  const end = season.seasonEndsAt(JAN_2026);
  assert.equal(end, JAN_2026 + 90 * DAY);
  assert.equal(season.seasonDaysLeft(end - 1), 1);
  assert.equal(season.seasonKey(end), "2026-Q2");
  assert.equal(season.seasonDaysLeft(end), 91);
});

test("a leap day stays in the first quarter", () => {
  const jan2024 = 1_704_067_200_000;
  assert.equal(season.seasonKey(jan2024 + 59 * DAY), "2024-Q1");
  assert.equal(season.seasonKey(jan2024 + 91 * DAY), "2024-Q2");
});

/** In-memory D1 for the season-close queries only. */
function memoryDb() {
  const db = {
    clock: null,
    ratings: [],
    rewards: [],
    cosmetics: new Map(),
  };
  db.prepare = (sql) => ({
    bind(...args) {
      const run = () => {
        if (sql.startsWith("SELECT season_key FROM ranked_clock")) {
          return { first: db.clock ? { season_key: db.clock } : null };
        }
        if (sql.startsWith("INSERT INTO ranked_clock")) {
          if (db.clock == null) db.clock = args[0];
          return { changes: db.clock === args[0] ? 1 : 0 };
        }
        if (sql.startsWith("SELECT user_id FROM ranked_rating")) {
          const [game, top] = args;
          const rows = db.ratings
            .filter((row) => row.game === game)
            .sort((a, b) => b.rating - a.rating || (a.user_id < b.user_id ? -1 : 1))
            .slice(0, top)
            .map((row) => ({ user_id: row.user_id }));
          return { all: rows };
        }
        if (sql.startsWith("SELECT user_id FROM ranked_reward")) {
          return { all: db.rewards.filter((row) => row.season_key === args[0]) };
        }
        if (sql.startsWith("SELECT snapshot FROM cosmetics")) {
          const snapshot = db.cosmetics.get(args[0]);
          return { first: snapshot == null ? null : { snapshot } };
        }
        if (sql.startsWith("INSERT INTO cosmetics")) {
          db.cosmetics.set(args[0], args[1]);
          return { changes: 1 };
        }
        if (sql.startsWith("INSERT OR IGNORE INTO ranked_reward")) {
          const key = `${args[0]}:${args[1]}`;
          const exists = db.rewards.some((row) => `${row.season_key}:${row.user_id}` === key);
          if (!exists) db.rewards.push({ season_key: args[0], user_id: args[1] });
          return { changes: exists ? 0 : 1 };
        }
        if (sql.startsWith("UPDATE ranked_clock")) {
          const [next, prev] = args;
          if (db.clock !== prev) return { changes: 0 };
          db.clock = next;
          return { changes: 1 };
        }
        throw new Error(`unexpected sql: ${sql}`);
      };
      const result = run();
      return {
        async first() { return result.first ?? null; },
        async all() { return { results: result.all ?? [] }; },
        async run() { return { meta: { changes: result.changes ?? 0 } }; },
      };
    },
  });
  return db;
}

test("the first request opens the quarter and grants nothing", async () => {
  const db = memoryDb();
  db.ratings.push({ user_id: "ayu", game: "congklak", rating: 1400 });
  await season.settleSeason(db, JAN_2026 + 345 * DAY, ["congklak"], 100);
  assert.equal(db.clock, "2026-Q4");
  assert.equal(db.rewards.length, 0);
  assert.equal(db.cosmetics.size, 0);
});

test("closing a quarter grants the top of each game once", async () => {
  const db = memoryDb();
  db.clock = "2026-Q4";
  db.ratings.push(
    { user_id: "ayu", game: "congklak", rating: 1400 },
    { user_id: "budi", game: "congklak", rating: 1400 },
    { user_id: "citra", game: "ludo", rating: 1600 },
  );
  db.cosmetics.set("ayu", JSON.stringify({ owned: ["dice_gold"], equipped: { dice: "dice_gold" } }));
  const next = JAN_2026 + 365 * DAY;
  await season.settleSeason(db, next, ["congklak", "ludo"], 1);
  assert.equal(db.clock, "2027-Q1");
  assert.deepEqual(db.rewards.map((row) => row.user_id).sort(), ["ayu", "citra"]);
  const ayu = JSON.parse(db.cosmetics.get("ayu"));
  assert.ok(ayu.owned.includes("frame_season"));
  assert.ok(ayu.owned.includes("title_top100"));
  assert.ok(ayu.owned.includes("dice_gold"));
  assert.equal(ayu.equipped.dice, "dice_gold");
  const citra = JSON.parse(db.cosmetics.get("citra"));
  assert.ok(citra.owned.includes("title_top100"));
  assert.equal(db.cosmetics.has("budi"), false);

  await season.settleSeason(db, next + DAY, ["congklak", "ludo"], 1);
  assert.equal(db.rewards.length, 2);
});

test("a broken snapshot does not close the quarter", async () => {
  const db = memoryDb();
  db.clock = "2026-Q4";
  db.ratings.push({ user_id: "ayu", game: "congklak", rating: 1400 });
  db.cosmetics.set("ayu", "{");
  const next = JAN_2026 + 365 * DAY;
  await season.settleSeason(db, next, ["congklak"], 100);
  assert.equal(db.clock, "2026-Q4");
  assert.equal(db.rewards.length, 0);
  db.cosmetics.set("ayu", JSON.stringify({ owned: [], equipped: {} }));
  await season.settleSeason(db, next, ["congklak"], 100);
  assert.equal(db.clock, "2027-Q1");
  assert.equal(db.rewards.length, 1);
});

test("equipped season title is read from the snapshot", () => {
  assert.equal(season.equippedSeasonTitle(null), "");
  assert.equal(season.equippedSeasonTitle("{"), "");
  assert.equal(season.equippedSeasonTitle(JSON.stringify({ equipped: { title: "title_none" } })), "");
  assert.equal(
    season.equippedSeasonTitle(JSON.stringify({ equipped: { title: "title_top100" } })),
    "title_top100",
  );
});
