/** Players online with thousands of rooms (src/stats.ts). */
import assert from "node:assert/strict";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { build } from "esbuild";

const source = (await build({
  entryPoints: [fileURLToPath(new URL("../src/stats.ts", import.meta.url))], bundle: true, write: false, format: "esm",
})).outputFiles[0].text;
const { Stats } = await import(`data:text/javascript;base64,${Buffer.from(source).toString("base64")}`);

/** Storage that counts the keys it reads by listing rooms, and answers a little later, as the real one. */
function storage(map = new Map()) {
  const later = () => new Promise(r => setImmediate(r));
  const s = {
    map, roomReads: 0,
    get: async key => map.get(key),
    put: async (key, value) => { map.set(key, structuredClone(value)); await later(); },
    delete: async keys => {
      assert.ok([keys].flat().length <= 128, "at most 128 keys at once");
      for (const k of [keys].flat()) map.delete(k);
      await later();
    },
    list: async ({ prefix }) => {
      const found = [...map].filter(([k]) => k.startsWith(prefix));
      if (prefix === "room:") s.roomReads += found.length;
      await later();
      return new Map(found);
    },
  };
  return s;
}
const report = (stats, code, players, game = "ludo") => stats.fetch(new Request("https://internal/room", {
  method: "POST", body: JSON.stringify({ code, game, players }),
}));
const online = async stats => (await (await stats.fetch(new Request("https://internal/"))).json()).games;

test("5000 rooms are counted, and only read from storage after a sleep", async () => {
  const s = storage();
  let stats = new Stats({ storage: s });
  await Promise.all(Array.from({ length: 5000 }, (_, i) => report(stats, `R${i}`, 2, i % 2 ? "ludo" : "congklak")));
  for (let i = 0; i < 100; i++) assert.deepEqual(await online(stats), { ludo: 5000, congklak: 5000 });
  assert.equal(s.roomReads, 0);

  await report(stats, "R1", 0);
  await report(stats, "R3", 1);
  assert.equal((await online(stats)).ludo, 4997);

  stats = new Stats({ storage: s }); // The object slept and woke.
  assert.deepEqual(await Promise.all([online(stats), report(stats, "NEW", 4).then(() => 0), online(stats)])
    .then(a => a[0].congklak), 5000);
  const reads = s.roomReads;
  for (let i = 0; i < 100; i++) assert.deepEqual(await online(stats), { ludo: 5001, congklak: 5000 });
  assert.equal(s.roomReads, reads);
});

test("rooms that stopped reporting drop out, unless they report again", async t => {
  t.mock.timers.enable({ apis: ["Date"], now: 1_000_000 });
  const s = storage(), stats = new Stats({ storage: s });
  await Promise.all(Array.from({ length: 300 }, (_, i) => report(stats, `R${i}`, 2)));
  t.mock.timers.tick(11 * 60_000);
  await report(stats, "R5", 3);
  const [games] = await Promise.all([online(stats), report(stats, "R6", 1)]);
  assert.equal(games.ludo, 3);
  assert.deepEqual(await online(stats), { ludo: 4 });
  assert.deepEqual([...s.map.keys()].sort(), ["room:R5", "room:R6"]);
});
