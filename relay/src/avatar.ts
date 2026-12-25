/** Player avatars on the wire: a drawn mix or a Google picture. Same rules as `Avatar` in shared/. */
/** Only this host may appear as a Google picture URL returned to other phones. */
const GOOGLE_PICTURE_HOST = "lh3.googleusercontent.com";
/** Avatar mix: shape 0–11, colour 0–13, background ≠ symbol. Same rules as shared Avatar. */
const AVATAR_MIX_RE = /^(\d{1,2})-(\d{1,2})-(\d{1,2})$/;
const AVATAR_SHAPES = 12;
const AVATAR_COLOURS = 14;

/** Wire avatar: the mix string, or the Google picture URL when the player chose `g`. */
export function resolvedAvatar(avatar: string, picture: string | null): string | undefined {
  if (avatar === "g") return googlePicture(picture) ?? undefined;
  return parseMix(avatar) ? avatar : undefined;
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
