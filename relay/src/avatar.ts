/** Player avatars on the wire: a drawn mix, an emoji or a Google picture. Same rules as `Avatar` in shared/. */
/** Only this host may appear as a Google picture URL returned to other phones. */
const GOOGLE_PICTURE_HOST = "lh3.googleusercontent.com";
/** Avatar mix, with a zero in front when it moves: shape 0–11, colour 0–13, background ≠ symbol. Same rules as shared Avatar. */
const AVATAR_MIX_RE = /^0?(\d{1,2})-(\d{1,2})-(\d{1,2})$/;
const AVATAR_SHAPES = 12;
const AVATAR_COLOURS = 14;
/** Emoji: `e{emoji}-{colour}`, or `a…` when it moves. */
const AVATAR_EMOJI_RE = /^([ea])(\d{1,3})-(\d{1,2})$/;
const AVATAR_EMOJI = 178;

/**
 * SQL: the avatar everyone sees. Players pick only the emoji; it moves while the owner has
 * Plus: `e…` becomes `a…`, and a shape from an older app (or none, "0") gets a zero in front,
 * which older apps still read as the same shape. The stored value never moves (`stillAvatar`).
 */
export const shownAvatar = (user: string) =>
  `CASE WHEN ${user}.avatar != 'g' AND EXISTS (SELECT 1 FROM plus ap WHERE ap.user_id = ${user}.id AND ap.status IN ('active', 'grace'))
    THEN CASE WHEN ${user}.avatar LIKE 'e%' THEN 'a' || substr(${user}.avatar, 2) ELSE '0' || ${user}.avatar END
    ELSE ${user}.avatar END`;

/** The value to store for a picked avatar, or null when it is not a valid one. */
export function stillAvatar(value: string): string | null {
  if (parseEmoji(value)) return "e" + value.slice(1);
  return parseMix(value) && value.replace(/^0(?=\d)/, "");
}

/** Wire avatar: the mix or emoji string, or the Google picture URL when the player chose `g`. */
export function resolvedAvatar(avatar: string, picture: string | null, id: string): string | undefined {
  if (avatar === "0") return "0" + defaultMix(id);
  if (avatar === "g") return googlePicture(picture) ?? undefined;
  return parseMix(avatar) || parseEmoji(avatar) ? avatar : undefined;
}

export function parseMix(value: string): string | null {
  const m = AVATAR_MIX_RE.exec(value);
  if (!m) return null;
  const shape = Number(m[1]);
  const background = Number(m[2]);
  const symbol = Number(m[3]);
  if (shape >= AVATAR_SHAPES || background >= AVATAR_COLOURS || symbol >= AVATAR_COLOURS) return null;
  if (background === symbol) return null;
  return value;
}

export function parseEmoji(value: string): string | null {
  const m = AVATAR_EMOJI_RE.exec(value);
  return m && Number(m[2]) < AVATAR_EMOJI && Number(m[3]) < AVATAR_COLOURS ? value : null;
}

export function googlePicture(raw: unknown): string | null {
  if (typeof raw !== "string" || !raw.startsWith("https://")) return null;
  try {
    if (new URL(raw).hostname !== GOOGLE_PICTURE_HOST) return null;
  } catch {
    return null;
  }
  return raw;
}

/** What the app draws for an account that never picked an avatar (`Avatar.defaultMix`). */
export function defaultMix(accountId: string): string {
  let h = 0;
  for (let i = 0; i < accountId.length; i++) h = (Math.imul(h, 31) + accountId.charCodeAt(i)) | 0;
  h = Math.abs(h);
  const background = Math.floor(h / AVATAR_SHAPES) % AVATAR_COLOURS;
  let symbol = Math.floor(h / (AVATAR_SHAPES * AVATAR_COLOURS)) % AVATAR_COLOURS;
  if (symbol === background) symbol = (symbol + 1) % AVATAR_COLOURS;
  return `${h % AVATAR_SHAPES}-${background}-${symbol}`;
}
