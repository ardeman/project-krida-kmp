/**
 * Seven free days of Krida Plus, once per account (docs/decisions.md, "Playing in a browser"). The
 * player starts them. They open what Plus opens except the monthly stars, and are never a `plus`
 * row: that table is for subscriptions bought in a store.
 */
export const TRIAL_MS = 7 * 24 * 60 * 60 * 1000;

/** `id` is a hash of the sign-in, and stays when the account is deleted, so a new account gets no new days. */
export const TRIAL_SCHEMA = [
  `CREATE TABLE IF NOT EXISTS plus_trials (
     id TEXT PRIMARY KEY, user_id TEXT, started_at INTEGER NOT NULL, ends_at INTEGER NOT NULL)`,
  `CREATE INDEX IF NOT EXISTS plus_trials_user ON plus_trials (user_id)`,
];

/** SQL: whether the account in [user] has Plus now, from a store or from the free days. */
export const hasPlus = (user: string) =>
  `(EXISTS (SELECT 1 FROM plus pa WHERE pa.user_id = ${user} AND pa.status IN ('active', 'grace'))
    OR EXISTS (SELECT 1 FROM plus_trials pt WHERE pt.user_id = ${user} AND pt.ends_at > unixepoch() * 1000))`;

async function trialId(db: D1Database, userId: string): Promise<string> {
  const row = await db.prepare("SELECT provider, sub FROM users WHERE id = ?").bind(userId)
    .first<{ provider: string; sub: string }>();
  if (!row) throw new Error("trial: no such user");
  const bytes = new TextEncoder().encode(`krida-plus-trial:${row.provider}:${row.sub}`);
  return [...new Uint8Array(await crypto.subtle.digest("SHA-256", bytes))].map((b) => b.toString(16).padStart(2, "0")).join("");
}

/** `{trialEnd}` while the free days run, `{trialAvailable: true}` before they are used, else nothing. */
export async function readTrial(db: D1Database, userId: string, now = Date.now()): Promise<{ trialEnd?: number; trialAvailable?: true }> {
  const row = await db.prepare("SELECT user_id, ends_at FROM plus_trials WHERE id = ?").bind(await trialId(db, userId))
    .first<{ user_id: string | null; ends_at: number }>();
  if (!row) return { trialAvailable: true };
  return row.user_id === userId && row.ends_at > now ? { trialEnd: row.ends_at } : {};
}

/** Starts the free days; false when they were used before. */
export async function startTrial(db: D1Database, userId: string, now = Date.now()): Promise<boolean> {
  const done = await db.prepare("INSERT OR IGNORE INTO plus_trials (id, user_id, started_at, ends_at) VALUES (?, ?, ?, ?)")
    .bind(await trialId(db, userId), userId, now, now + TRIAL_MS).run();
  return done.meta.changes > 0;
}
