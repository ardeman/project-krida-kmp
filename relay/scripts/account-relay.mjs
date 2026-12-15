/** The real account routes over in-memory SQLite, signed in as user `u`. For tests only. */
import { createHash } from "node:crypto";
import { fileURLToPath } from "node:url";
import { DatabaseSync } from "node:sqlite";
import { build } from "esbuild";

// A fresh module per test: accounts.ts creates its schema once per module.
const bundle = (await build({
  entryPoints: [fileURLToPath(new URL("../src/accounts.ts", import.meta.url))],
  bundle: true, write: false, format: "esm", platform: "neutral", external: ["node:*"],
})).outputFiles[0].text;
let copies = 0;

export async function relay() {
  const raw = new DatabaseSync(":memory:");
  const stmt = (sql, args = []) => ({
    bind: (...a) => stmt(sql, a),
    first: async () => raw.prepare(sql).get(...args) ?? null,
    all: async () => ({ results: raw.prepare(sql).all(...args) }),
    now: () => ({ meta: { changes: Number(raw.prepare(sql).run(...args).changes) } }),
    run: async () => ({ meta: { changes: Number(raw.prepare(sql).run(...args).changes) } }),
  });
  const DB = {
    prepare: (sql) => stmt(sql),
    // One transaction, as on D1: nothing else runs between its statements.
    batch: async (list) => {
      raw.exec("BEGIN");
      try {
        const out = list.map((s) => s.now());
        raw.exec("COMMIT");
        return out;
      } catch (e) {
        raw.exec("ROLLBACK");
        throw e;
      }
    },
  };
  const source = `${bundle}\n// ${copies++}`;
  const { handleAccounts } = await import(`data:text/javascript;base64,${Buffer.from(source).toString("base64")}`);
  const token = "t".repeat(43);
  const call = async (method, path, json) => {
    const url = new URL(`https://relay.test${path}`);
    const request = new Request(url, {
      method,
      headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
      body: json && JSON.stringify(json),
    });
    const response = await handleAccounts(request, { DB }, url);
    return { status: response.status, data: await response.json() };
  };
  await call("GET", "/v1/cosmetics"); // creates the schema
  const now = Date.now();
  raw.prepare("INSERT INTO users (id, provider, sub, name, created_at) VALUES ('u', 'apple', 's', 'U', ?)").run(now);
  raw.prepare("INSERT INTO sessions (token_hash, user_id, created_at, last_used) VALUES (?, 'u', ?, ?)")
    .run(createHash("sha256").update(token).digest("base64url"), now, now);
  return { raw, call };
}
