/**
 * Tester point redemption (docs/decisions.md, "Tester point redemption").
 *
 * A tester account (`uji_people`, site login) links to one game account (`users`)
 * with a one-time code the game shows. Points from verified reports buy in-game
 * rewards for that game account; invite-code points never count. The lifetime
 * `uji_people.points` is left alone, so the Founding badge and credits never drop:
 * the spendable balance is earned report points minus the `uji_redemptions` ledger.
 *
 * No imports, so both `accounts.ts` (game side) and `testers.ts` (site side) can
 * use it, and tests can load it on its own.
 */

export const UJI_REDEEM_SCHEMA = [
  // One game account per tester and one tester per game account.
  `CREATE TABLE IF NOT EXISTS uji_links (
     person_id TEXT PRIMARY KEY, user_id TEXT NOT NULL UNIQUE, linked_at INTEGER NOT NULL)`,
  // The newest code per game account; issuing again replaces it.
  `CREATE TABLE IF NOT EXISTS uji_link_codes (
     user_id TEXT PRIMARY KEY, code_hash TEXT NOT NULL UNIQUE, expires INTEGER NOT NULL)`,
  `CREATE TABLE IF NOT EXISTS uji_redemptions (
     id TEXT PRIMARY KEY, person_id TEXT NOT NULL, user_id TEXT NOT NULL,
     reward TEXT NOT NULL, cost INTEGER NOT NULL, created_at INTEGER NOT NULL)`,
  `CREATE INDEX IF NOT EXISTS uji_redemptions_person ON uji_redemptions (person_id)`,
  `CREATE INDEX IF NOT EXISTS uji_links_newest ON uji_links (linked_at)`,
];

/** Points per verified report; must match REPORT_POINTS in testers.ts. */
export const REDEEM_REPORT_POINTS = 1;
export const LINK_CODE_MS = 10 * 60_000;
export const TESTER_FRAME = "frame_tester";
const STARS_AMOUNT = 50;

export type RewardId = "stars_50" | "frame_tester";

/** Starting prices (owner, 2026-12-14). Plus and merch come later. */
export const REWARDS: Record<RewardId, { cost: number; once: boolean }> = {
  stars_50: { cost: 2, once: false },
  frame_tester: { cost: 5, once: true },
};

const CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

export function linkCode(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(8));
  let out = "";
  for (const b of bytes) out += CODE_ALPHABET[b % CODE_ALPHABET.length];
  return out;
}

/** Upper-cases and drops spaces and dashes; empty when it cannot be a code. */
export function cleanLinkCode(raw: unknown): string {
  const s = String(raw ?? "").toUpperCase().replace(/[\s-]/g, "");
  return /^[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{8}$/.test(s) ? s : "";
}

async function hashCode(code: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode("uji-link:" + code));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

/** Game side: a fresh code for this game account, and whether it is already linked. */
export async function issueLinkCode(
  db: D1Database,
  userId: string,
  now = Date.now(),
): Promise<{ code: string; expiresIn: number; linked: boolean }> {
  const linked = !!await db.prepare("SELECT 1 AS ok FROM uji_links WHERE user_id = ?").bind(userId).first();
  if (linked) return { code: "", expiresIn: 0, linked: true };
  const code = linkCode();
  await db.batch([
    db.prepare("DELETE FROM uji_link_codes WHERE expires < ?").bind(now),
    db.prepare(
      `INSERT INTO uji_link_codes (user_id, code_hash, expires) VALUES (?, ?, ?)
       ON CONFLICT(user_id) DO UPDATE SET code_hash = excluded.code_hash, expires = excluded.expires`,
    ).bind(userId, await hashCode(code), now + LINK_CODE_MS),
  ]);
  return { code, expiresIn: LINK_CODE_MS / 1000, linked: false };
}

export type LinkResult =
  | { ok: true; name: string }
  | { ok: false; error: "bad_code" | "already_linked" | "account_taken" };

/** Site side: links the signed-in tester to the game account that showed `code`. */
export async function redeemLinkCode(
  db: D1Database,
  personId: string,
  code: string,
  now = Date.now(),
): Promise<LinkResult> {
  if (!code) return { ok: false, error: "bad_code" };
  const own = await db.prepare("SELECT user_id FROM uji_links WHERE person_id = ?").bind(personId).first();
  if (own) return { ok: false, error: "already_linked" };
  const row = await db
    .prepare("SELECT user_id FROM uji_link_codes WHERE code_hash = ? AND expires >= ?")
    .bind(await hashCode(code), now)
    .first<{ user_id: string }>();
  if (!row) return { ok: false, error: "bad_code" };
  const taken = await db.prepare("SELECT 1 AS ok FROM uji_links WHERE user_id = ?").bind(row.user_id).first();
  if (taken) return { ok: false, error: "account_taken" };
  await db.batch([
    // OR IGNORE: a concurrent link for either side loses quietly; the check below decides.
    db.prepare("INSERT OR IGNORE INTO uji_links (person_id, user_id, linked_at) VALUES (?, ?, ?)")
      .bind(personId, row.user_id, now),
    db.prepare("DELETE FROM uji_link_codes WHERE user_id = ?").bind(row.user_id),
  ]);
  const linked = await db
    .prepare("SELECT 1 AS ok FROM uji_links WHERE person_id = ? AND user_id = ?")
    .bind(personId, row.user_id)
    .first();
  if (!linked) return { ok: false, error: "account_taken" };
  const user = await db.prepare("SELECT name FROM users WHERE id = ?").bind(row.user_id).first<{ name: string }>();
  return { ok: true, name: user?.name ?? "" };
}

export interface StaffLink {
  contact: string;
  name: string;
  game: string;
  linkedAt: number;
  redeemed: number;
}

/** Staff side: the newest links, with how many rewards each tester has redeemed. */
export async function staffLinks(db: D1Database): Promise<StaffLink[]> {
  const rows = await db.prepare(
    `SELECT p.contact, p.name, COALESCE(u.name, '') AS game, l.linked_at AS linkedAt,
            (SELECT COUNT(*) FROM uji_redemptions r WHERE r.person_id = l.person_id) AS redeemed
     FROM uji_links l JOIN uji_people p ON p.id = l.person_id
     LEFT JOIN users u ON u.id = l.user_id
     ORDER BY l.linked_at DESC LIMIT 100`,
  ).bind().all<StaffLink>();
  return rows.results ?? [];
}

/**
 * Staff side: removes one link so both accounts can link again. `linkedAt` is the link the
 * staff member saw, so a newer one is never removed by mistake. Redeemed rewards and spent
 * points stay as they are. Answers the game account's id and name for the audit, or null.
 */
export async function unlink(
  db: D1Database,
  contact: string,
  linkedAt: number,
): Promise<{ userId: string; game: string } | null> {
  const gone = await db.prepare(
    `DELETE FROM uji_links
     WHERE person_id = (SELECT id FROM uji_people WHERE contact = ?) AND linked_at = ?
     RETURNING user_id`,
  ).bind(contact, linkedAt).first<{ user_id: string }>();
  if (!gone) return null;
  const user = await db.prepare("SELECT name FROM users WHERE id = ?").bind(gone.user_id).first<{ name: string }>();
  return { userId: gone.user_id, game: user?.name ?? "" };
}

/** SQL for the spendable balance of person `?`. Takes the person id twice. */
const BALANCE_SQL = `(
  (SELECT COUNT(*) FROM uji_reports WHERE person_id = ? AND status = 'verified') * ${REDEEM_REPORT_POINTS}
  - (SELECT COALESCE(SUM(cost), 0) FROM uji_redemptions WHERE person_id = ?))`;

export interface RewardsView {
  balance: number;
  linked: { name: string } | null;
  rewards: { id: RewardId; cost: number; available: boolean }[];
}

/** What the `/uji/` page shows: balance, link and the rewards still open. */
export async function rewardsView(db: D1Database, personId: string): Promise<RewardsView> {
  const bal = await db.prepare(`SELECT ${BALANCE_SQL} AS balance`).bind(personId, personId)
    .first<{ balance: number }>();
  const link = await db.prepare("SELECT user_id FROM uji_links WHERE person_id = ?").bind(personId)
    .first<{ user_id: string }>();
  // `users` belongs to accounts.ts and may not exist yet on a fresh database; a link
  // always comes from a game account, so read the name only when there is one.
  const user = link
    ? await db.prepare("SELECT name FROM users WHERE id = ?").bind(link.user_id).first<{ name: string }>()
    : null;
  const taken = await db
    .prepare("SELECT DISTINCT reward FROM uji_redemptions WHERE person_id = ?")
    .bind(personId)
    .all<{ reward: string }>();
  const done = new Set((taken.results ?? []).map((r) => r.reward));
  return {
    balance: Math.max(0, Number(bal?.balance ?? 0)),
    linked: link ? { name: user?.name ?? "" } : null,
    rewards: (Object.keys(REWARDS) as RewardId[]).map((id) => ({
      id,
      cost: REWARDS[id].cost,
      available: !(REWARDS[id].once && done.has(id)),
    })),
  };
}

export type RedeemResult =
  | { ok: true; reward: RewardId; balance: number }
  | { ok: false; error: "bad_reward" | "not_linked" | "insufficient_points" | "already_redeemed" };

/**
 * Spends points on one reward. The ledger row, the balance check and the grant run
 * in one D1 batch (one transaction): the grant only applies when its ledger row went
 * in, so two clicks at once cannot spend below zero or grant twice.
 */
export async function redeem(
  db: D1Database,
  personId: string,
  rawReward: unknown,
  now = Date.now(),
): Promise<RedeemResult> {
  const reward = String(rawReward ?? "") as RewardId;
  const spec = REWARDS[reward];
  if (!Object.hasOwn(REWARDS, reward) || !spec) return { ok: false, error: "bad_reward" };
  const link = await db.prepare("SELECT user_id FROM uji_links WHERE person_id = ?").bind(personId)
    .first<{ user_id: string }>();
  if (!link) return { ok: false, error: "not_linked" };
  const userId = link.user_id;
  const id = crypto.randomUUID();
  const onceGuard = spec.once
    ? `AND NOT EXISTS (SELECT 1 FROM uji_redemptions WHERE reward = ? AND (person_id = ? OR user_id = ?))`
    : "";
  const onceArgs = spec.once ? [reward, personId, userId] : [];
  const inserted = `EXISTS (SELECT 1 FROM uji_redemptions WHERE id = ?)`;
  const grant =
    reward === "stars_50"
      ? [
          db.prepare(`INSERT INTO progress (user_id, snapshot, updated_at)
            SELECT ?, json_object('totalXp', 0, 'stars', ?), ? WHERE ${inserted}
            ON CONFLICT(user_id) DO UPDATE SET snapshot = json_set(progress.snapshot, '$.stars',
              max(0, coalesce(json_extract(progress.snapshot, '$.stars'), 0)) + ?),
              updated_at = excluded.updated_at`)
            .bind(userId, STARS_AMOUNT, now, id, STARS_AMOUNT),
          db.prepare(`INSERT OR IGNORE INTO progress_grants (user_id, grant_key, created_at)
            SELECT ?, ?, ? WHERE ${inserted}`)
            .bind(userId, "uji_redeem:" + id, now, id),
        ]
      : [
          // Adds the frame to `owned` once; equipped stays the player's choice.
          db.prepare(`INSERT INTO cosmetics (user_id, snapshot, updated_at)
            SELECT ?, json_object('owned', json_array(?), 'equipped', json_object()), ? WHERE ${inserted}
            ON CONFLICT(user_id) DO UPDATE SET snapshot = CASE
              WHEN EXISTS (SELECT 1 FROM json_each(cosmetics.snapshot, '$.owned') WHERE value = ?)
                THEN cosmetics.snapshot
              WHEN json_type(cosmetics.snapshot, '$.owned') = 'array'
                THEN json_insert(cosmetics.snapshot, '$.owned[#]', ?)
              ELSE json_set(cosmetics.snapshot, '$.owned', json_array(?)) END,
              updated_at = excluded.updated_at`)
            .bind(userId, TESTER_FRAME, now, id, TESTER_FRAME, TESTER_FRAME, TESTER_FRAME),
        ];
  await db.batch([
    db.prepare(`INSERT INTO uji_redemptions (id, person_id, user_id, reward, cost, created_at)
      SELECT ?, ?, ?, ?, ?, ? WHERE ${BALANCE_SQL} >= ? ${onceGuard}`)
      .bind(id, personId, userId, reward, spec.cost, now, personId, personId, spec.cost, ...onceArgs),
    ...grant,
  ]);
  const done = await db.prepare("SELECT 1 AS ok FROM uji_redemptions WHERE id = ?").bind(id).first();
  if (!done) {
    if (spec.once) {
      const before = await db
        .prepare("SELECT 1 AS ok FROM uji_redemptions WHERE reward = ? AND (person_id = ? OR user_id = ?)")
        .bind(reward, personId, userId)
        .first();
      if (before) return { ok: false, error: "already_redeemed" };
    }
    return { ok: false, error: "insufficient_points" };
  }
  const view = await rewardsView(db, personId);
  return { ok: true, reward, balance: view.balance };
}
