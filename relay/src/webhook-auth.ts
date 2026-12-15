import { X509Certificate } from "node:crypto";
import { logFailure } from "./log";

const GOOGLE_KEYS = "https://www.googleapis.com/oauth2/v3/certs";
const APPLE_ROOT_G3 = "63:34:3A:BF:B8:9A:6A:03:EB:B5:7E:9B:3F:5F:A7:BE:7C:4F:5C:75:6F:30:17:B3:A8:C4:88:C3:65:3E:91:79";
// DER encodings of Apple's App Store signing and WWDR certificate extension OIDs.
const APPLE_SIGNING_OID = "2a864886f76364060b01";
const APPLE_WWDR_OID = "2a864886f76364060201";
const encoder = new TextEncoder();
const decoder = new TextDecoder();
let googleKeys: { keys: JsonWebKeyWithId[]; expires: number } | undefined;
type JsonWebKeyWithId = JsonWebKey & { kid?: string };

function decode(value: string) {
  return Uint8Array.from(atob(value.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
}

function readJws(token: string) {
  const parts = token.split(".");
  if (parts.length !== 3 || parts.some((part) => !/^[A-Za-z0-9_-]+$/.test(part))) {
    throw new Error("Invalid compact JWS");
  }
  return {
    header: JSON.parse(decoder.decode(decode(parts[0]))),
    payload: JSON.parse(decoder.decode(decode(parts[1]))),
    data: encoder.encode(parts.slice(0, 2).join(".")),
    signature: decode(parts[2]),
  };
}

export async function verifyGooglePush(token: string, audience: string, email: string): Promise<boolean> {
  try {
    const { header, payload, data, signature } = readJws(token);
    const now = Date.now();
    if (
      header.alg !== "RS256" || typeof header.kid !== "string" ||
      !["https://accounts.google.com", "accounts.google.com"].includes(payload.iss) ||
      payload.aud !== audience || payload.email !== email || payload.email_verified !== true ||
      !Number.isFinite(payload.exp) || payload.exp * 1000 <= now ||
      !Number.isFinite(payload.iat) || payload.iat * 1000 > now + 60_000
    ) return false;
    if (!googleKeys || googleKeys.expires <= now) {
      const response = await fetch(GOOGLE_KEYS);
      if (!response.ok) {
        logFailure("google keys", response.status);
        return false;
      }
      const { keys } = await response.json<{ keys: JsonWebKeyWithId[] }>();
      const maxAge = Number(response.headers.get("Cache-Control")?.match(/\bmax-age=(\d+)/i)?.[1] ?? 0);
      const age = Number(response.headers.get("Age") ?? 0);
      googleKeys = { keys, expires: now + Math.max(0, Math.min(maxAge - age, 3600)) * 1000 };
    }
    const jwk = googleKeys.keys.find((key) => key.kid === header.kid && key.kty === "RSA" && key.alg === "RS256" && key.use === "sig");
    if (!jwk) return false;
    const algorithm = "RSASSA-PKCS1-v1_5";
    const key = await crypto.subtle.importKey("jwk", jwk, { name: algorithm, hash: "SHA-256" }, false, ["verify"]);
    return await crypto.subtle.verify(algorithm, key, signature, data);
  } catch {
    return false;
  }
}

export async function verifyAppleJws<T>(token: string, rootFingerprint = APPLE_ROOT_G3): Promise<T> {
  const { header, payload, data, signature } = readJws(token);
  if (header.alg !== "ES256" || !Array.isArray(header.x5c) || header.x5c.length !== 3 || signature.length !== 64) {
    throw new Error("Invalid Apple JWS header");
  }
  const [leaf, intermediate, root] = header.x5c.map((cert: string) => new X509Certificate(decode(cert)));
  const signedDate = payload?.signedDate;
  if (!Number.isFinite(signedDate) || signedDate > Date.now() + 60_000 ||
      root.fingerprint256 !== rootFingerprint || !root.ca || !intermediate.ca || leaf.ca ||
      !leaf.checkIssued(intermediate) || !leaf.verify(intermediate.publicKey) ||
      !intermediate.checkIssued(root) || !intermediate.verify(root.publicKey) ||
      ![leaf, intermediate, root].every((cert) => signedDate >= Date.parse(cert.validFrom) && signedDate <= Date.parse(cert.validTo)) ||
      !hasExtension(leaf.raw, APPLE_SIGNING_OID) || !hasExtension(intermediate.raw, APPLE_WWDR_OID)) {
    throw new Error("Invalid Apple signing certificate chain");
  }
  const algorithm = { name: "ECDSA", namedCurve: "P-256" };
  const key = await crypto.subtle.importKey("spki", leaf.publicKey.export({ type: "spki", format: "der" }), algorithm, false, ["verify"]);
  if (!await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, key, signature, data)) {
    throw new Error("Invalid Apple JWS signature");
  }
  return payload as T;
}

// Inspect only the X.509 certificate's Extensions sequence, not arbitrary bytes in subjects
// or extension values. X509Certificate handles the certificate and chain signatures.
function hasExtension(certificate: Uint8Array, oid: string): boolean {
  const [outer] = derElements(certificate);
  const [tbs] = derElements(outer.value);
  const extensions = derElements(tbs.value).find(({ tag }) => tag === 0xa3);
  if (!extensions) return false;
  const [sequence] = derElements(extensions.value);
  return derElements(sequence.value).some((entry) => {
    const [id] = derElements(entry.value);
    return entry.tag === 0x30 && id.tag === 0x06 &&
      Array.from(id.value, (byte) => byte.toString(16).padStart(2, "0")).join("") === oid;
  });
}

function derElements(bytes: Uint8Array) {
  const elements: { tag: number; value: Uint8Array }[] = [];
  let offset = 0;
  while (offset < bytes.length) {
    const tag = bytes[offset++];
    let length = bytes[offset++];
    if (length & 0x80) {
      const count = length & 0x7f;
      if (!count || count > 4 || offset + count > bytes.length) throw new Error("Invalid DER length");
      length = 0;
      for (let i = 0; i < count; i++) length = length * 256 + bytes[offset++];
    }
    if (!Number.isFinite(length) || offset + length > bytes.length) throw new Error("Incomplete DER value");
    elements.push({ tag, value: bytes.subarray(offset, offset + length) });
    offset += length;
  }
  return elements;
}
