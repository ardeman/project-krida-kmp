/**
 * Stars for inviting friends: an invited new player who finishes a game on three different
 * days earns stars for both sides (docs/mockups/invite-stars.md). No purchase is involved.
 * One `invite_rewards` row per friend, so each pays once; the inviter's part waits there
 * until their site account is linked to a game account.
 */
const DAY_MS = 86_400_000;
export const INVITER_STARS = 50;
export const FRIEND_STARS = 30;
/** Different days with a finished game, and how long the friend has for them. */
export const ACTIVE_DAYS = 3;
export const WINDOW_MS = 30 * DAY_MS;
/** A code on an older game account earns commission only. */
const NEW_ACCOUNT_MS = 7 * DAY_MS;
/** Friends that pay the inviter per calendar month (Jakarta time). */
export const FRIENDS_PER_MONTH = 5;
/** Codes entered before the owner approved this (2026-12-16, Jakarta time) earn no stars. */
export const INVITE_STARS_FROM = Date.parse("2026-12-16T00:00:00+07:00");
const JAKARTA_MS = 7 * 3_600_000;

export const INVITE_STARS_SCHEMA = [
  // `stars` is the inviter's part: 0 once the month is full. `paid_id` is set when it is paid.
  `CREATE TABLE IF NOT EXISTS invite_rewards (
     friend TEXT PRIMARY KEY, partner TEXT NOT NULL, month TEXT NOT NULL, stars INTEGER NOT NULL,
     active_at INTEGER NOT NULL, claim_id TEXT NOT NULL, paid_id TEXT)`,
  `CREATE INDEX IF NOT EXISTS invite_rewards_partner ON invite_rewards (partner, month)`,
  `CREATE TABLE IF NOT EXISTS invite_stars_stopped (partner TEXT PRIMARY KEY, stopped_at INTEGER NOT NULL)`,
];

const month = (now: number) => new Date(now + JAKARTA_MS).toISOString().slice(0, 7);

/** Invited friends who can still become active: new account, inside the window, not paid. */
const OPEN_REFS = `FROM partner_refs r JOIN users u ON u.id = r.buyer
  WHERE r.joined >= ${INVITE_STARS_FROM} AND r.joined - u.created_at <= ${NEW_ACCOUNT_MS}
    AND NOT EXISTS (SELECT 1 FROM invite_rewards i WHERE i.friend = r.buyer)
    AND NOT EXISTS (SELECT 1 FROM invite_stars_stopped s WHERE s.partner = r.partner)
    AND NOT EXISTS (SELECT 1 FROM uji_links l WHERE l.person_id = r.partner AND l.user_id = r.buyer)`;

/** Adds stars to a balance: `from` selects the amount, and no row means nothing is paid. */
function credit(db: D1Database, user: string, id: string, from: string, arg: string, now: number) {
  return [
    db.prepare(`INSERT INTO star_log (id, user_id, day, kind, amount, created_at)
      SELECT ?, ?, ?, 'invite', amount, ? FROM (${from}) WHERE amount > 0`)
      .bind(id, user, new Date(now).toISOString().slice(0, 10), now, arg),
    db.prepare(`INSERT INTO progress (user_id, snapshot, updated_at)
      SELECT user_id, json_object('totalXp', 0, 'stars', amount), created_at FROM star_log WHERE id = ?
      ON CONFLICT(user_id) DO UPDATE SET snapshot = json_set(progress.snapshot, '$.stars',
        max(0, coalesce(json_extract(progress.snapshot, '$.stars'), 0)) + json_extract(excluded.snapshot, '$.stars')),
        updated_at = excluded.updated_at`).bind(id),
  ];
}

/** After a finished game: pays both sides once the friend is active. True when it paid now. */
export async function settleFriend(db: D1Database, friend: string, now = Date.now()): Promise<boolean> {
  const ref = await db.prepare(`SELECT r.partner, r.joined ${OPEN_REFS} AND r.buyer = ? AND r.joined >= ?`)
    .bind(friend, now - WINDOW_MS).first<{ partner: string; joined: number }>();
  if (!ref) return false;
  // Arrival time on the relay: games played offline on three days but sent at once are one day.
  const played = await db.prepare(
    `SELECT COUNT(DISTINCT (created_at + ${JAKARTA_MS}) / ${DAY_MS}) AS days FROM progress_grants
     WHERE user_id = ? AND grant_key >= 'finish:' AND grant_key < 'finish;' AND created_at >= ?`,
  ).bind(friend, ref.joined).first<{ days: number }>();
  if (Number(played?.days ?? 0) < ACTIVE_DAYS) return false;
  const claim = crypto.randomUUID();
  const when = month(now);
  const out = await db.batch([
    db.prepare(`INSERT OR IGNORE INTO invite_rewards (friend, partner, month, stars, active_at, claim_id)
      SELECT r.buyer, r.partner, ?, CASE WHEN (SELECT COUNT(*) FROM invite_rewards
          WHERE partner = r.partner AND month = ? AND stars > 0) < ${FRIENDS_PER_MONTH}
        THEN ${INVITER_STARS} ELSE 0 END, ?, ? ${OPEN_REFS} AND r.buyer = ?`)
      .bind(when, when, now, claim, friend),
    ...credit(db, friend, `invite:${claim}`,
      `SELECT ${FRIEND_STARS} AS amount FROM invite_rewards WHERE claim_id = ?`, claim, now),
  ]);
  if (!out[0]?.meta?.changes) return false;
  await payInviter(db, ref.partner, now);
  return true;
}

/** Pays what waits for an inviter whose site account is linked to a game account. */
export async function payInviter(db: D1Database, partner: string, now = Date.now()): Promise<void> {
  const link = await db.prepare(`SELECT l.user_id FROM uji_links l WHERE l.person_id = ?1
    AND EXISTS (SELECT 1 FROM invite_rewards WHERE partner = ?1 AND stars > 0 AND paid_id IS NULL)
    AND NOT EXISTS (SELECT 1 FROM invite_stars_stopped WHERE partner = ?1)`)
    .bind(partner).first<{ user_id: string }>();
  if (!link) return;
  const id = `invite:${crypto.randomUUID()}`;
  await db.batch([
    db.prepare(`UPDATE invite_rewards SET paid_id = ?1 WHERE partner = ?2 AND stars > 0 AND paid_id IS NULL
      AND EXISTS (SELECT 1 FROM uji_links WHERE person_id = ?2 AND user_id = ?3)`).bind(id, partner, link.user_id),
    ...credit(db, link.user_id, id, "SELECT SUM(stars) AS amount FROM invite_rewards WHERE paid_id = ?", id, now),
  ]);
}

export interface InviteStarsView {
  active: number;
  onWay: number;
  received: number;
  waiting: number;
  /** Friends that paid this month, and the most that can. */
  month: number;
  monthMax: number;
  stopped: boolean;
}

/** Counts for the inviter's own page; never who the friends are. */
export async function inviteStarsView(db: D1Database, partner: string, now = Date.now()): Promise<InviteStarsView> {
  const row = (await db.prepare(`SELECT COUNT(*) AS active,
      COALESCE(SUM(CASE WHEN paid_id IS NOT NULL THEN stars END), 0) AS received,
      COALESCE(SUM(CASE WHEN paid_id IS NULL THEN stars END), 0) AS waiting,
      COUNT(CASE WHEN month = ?2 AND stars > 0 THEN 1 END) AS month,
      EXISTS (SELECT 1 FROM invite_stars_stopped WHERE partner = ?1) AS stopped
    FROM invite_rewards WHERE partner = ?1`).bind(partner, month(now))
    .first<{ active: number; received: number; waiting: number; month: number; stopped: number }>())!;
  // `users` belongs to accounts.ts and may not exist on a fresh database; a ref needs one.
  const any = await db.prepare("SELECT 1 AS ok FROM partner_refs WHERE partner = ? LIMIT 1").bind(partner).first();
  const open = any ? await db.prepare(`SELECT COUNT(*) AS n ${OPEN_REFS} AND r.partner = ? AND r.joined >= ?`)
    .bind(partner, now - WINDOW_MS).first<{ n: number }>() : null;
  return {
    active: Number(row.active), onWay: Number(open?.n ?? 0), received: Number(row.received),
    waiting: Number(row.waiting), month: Number(row.month), monthMax: FRIENDS_PER_MONTH, stopped: !!row.stopped,
  };
}

/** Staff: stops or resumes the stars of one code. Commission is not touched. Null: no such code. */
export async function stopInviteStars(db: D1Database, code: string, stop: boolean, now = Date.now()) {
  const row = await db.prepare(`SELECT p.id, p.contact FROM uji_promos c JOIN uji_people p ON p.id = c.person_id
    WHERE c.code = ?`).bind(code).first<{ id: string; contact: string }>();
  if (!row) return null;
  return {
    contact: row.contact,
    run: () => (stop
      ? db.prepare("INSERT OR IGNORE INTO invite_stars_stopped (partner, stopped_at) VALUES (?, ?)").bind(row.id, now)
      : db.prepare("DELETE FROM invite_stars_stopped WHERE partner = ?").bind(row.id)).run(),
  };
}
