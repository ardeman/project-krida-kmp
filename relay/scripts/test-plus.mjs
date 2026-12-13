/** Unit tests for Plus status mapping (no store network). */
import assert from "node:assert/strict";
import { test } from "node:test";
import { mkdtemp, readFile, rm, writeFile } from "node:fs/promises";
import { generateKeyPairSync, sign, X509Certificate } from "node:crypto";
import { execFileSync } from "node:child_process";
import { tmpdir } from "node:os";
import { join } from "node:path";
import ts from "typescript";

async function moduleUrl(name, transform = (source) => source) {
  const source = await readFile(new URL(`../src/${name}.ts`, import.meta.url), "utf8");
  const compiled = ts.transpileModule(transform(source), {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ES2022 },
  }).outputText;
  return `data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}`;
}

const authUrl = await moduleUrl("webhook-auth");
const { verifyAppleJws, verifyGooglePush } = await import(authUrl);
const plus = await import(await moduleUrl("plus", (source) => source.replace('"./webhook-auth"', JSON.stringify(authUrl))));

test("plus constants", () => {
  assert.equal(plus.PLUS_PRODUCT_ID, "krida_plus_monthly");
  assert.equal(plus.PLUS_MONTHLY_STARS, 40);
});

test("maps Play subscription states", () => {
  assert.equal(plus.mapPlaySubscriptionState("SUBSCRIPTION_STATE_ACTIVE"), "active");
  assert.equal(plus.mapPlaySubscriptionState("SUBSCRIPTION_STATE_CANCELED"), "active");
  assert.equal(plus.mapPlaySubscriptionState("SUBSCRIPTION_STATE_IN_GRACE_PERIOD"), "grace");
  assert.equal(plus.mapPlaySubscriptionState("SUBSCRIPTION_STATE_EXPIRED"), "expired");
  assert.equal(plus.mapPlaySubscriptionState("SUBSCRIPTION_STATE_ON_HOLD"), "expired");
});

test("maps Apple subscription statuses", () => {
  assert.equal(plus.mapAppleStatus(1), "active");
  assert.equal(plus.mapAppleStatus(3), "grace");
  assert.equal(plus.mapAppleStatus(4), "grace");
  assert.equal(plus.mapAppleStatus(5), "refunded");
  assert.equal(plus.mapAppleStatus(2), "expired");
});

const b64 = (value) => Buffer.from(JSON.stringify(value)).toString("base64url");

function signedToken(header, payload, privateKey, dsaEncoding) {
  const data = `${b64(header)}.${b64(payload)}`;
  const signature = sign("sha256", Buffer.from(data), { key: privateKey, dsaEncoding });
  return `${data}.${signature.toString("base64url")}`;
}

function replacePayload(token, value) {
  const [header, , signature] = token.split(".");
  return `${header}.${b64(value)}.${signature}`;
}

test("Play push requires a Google signature for the configured audience and account", async (t) => {
  const { publicKey, privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
  const jwk = { ...publicKey.export({ format: "jwk" }), kid: "test-key", alg: "RS256", use: "sig" };
  t.mock.method(globalThis, "fetch", async (url) => {
    assert.equal(url, "https://www.googleapis.com/oauth2/v3/certs");
    return Response.json({ keys: [jwk] }, { headers: { "Cache-Control": "max-age=600" } });
  });
  const audience = "https://relay.example/v1/plus/play-rtdn";
  const email = "push@example.iam.gserviceaccount.com";
  const claims = {
    iss: "https://accounts.google.com", aud: audience, email, email_verified: true,
    iat: Math.floor(Date.now() / 1000), exp: Math.floor(Date.now() / 1000) + 300,
  };
  const header = { alg: "RS256", kid: jwk.kid };
  const token = signedToken(header, claims, privateKey);
  assert.equal(await verifyGooglePush(token, audience, email), true);
  assert.equal(await verifyGooglePush(token, audience + "/other", email), false);
  assert.equal(await verifyGooglePush(token, audience, "other@example.com"), false);
  assert.equal(await verifyGooglePush(replacePayload(token, { ...claims, exp: claims.exp + 1 }), audience, email), false);
  assert.equal(await verifyGooglePush(signedToken(header, { ...claims, exp: undefined }, privateKey), audience, email), false);
  assert.equal(await verifyGooglePush(signedToken(header, { ...claims, email_verified: false }, privateKey), audience, email), false);
  assert.equal(await verifyGooglePush(signedToken({ ...header, kid: "unknown" }, claims, privateKey), audience, email), false);
});

test("Apple requires a trusted signing chain, marker extensions, and an intact ES256 signature", async (t) => {
  const directory = await mkdtemp(join(tmpdir(), "krida-jws-test-"));
  t.after(() => rm(directory, { recursive: true, force: true }));
  const openssl = (...args) => execFileSync("openssl", args, { cwd: directory, stdio: "pipe" });
  openssl("req", "-new", "-x509", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1",
    "-nodes", "-subj", "/CN=Test Root", "-days", "1", "-addext", "basicConstraints=critical,CA:TRUE",
    "-keyout", "root.key", "-out", "root.pem");

  async function issue(name, issuer, extensions) {
    await writeFile(join(directory, `${name}.ext`), extensions.join("\n"));
    openssl("req", "-new", "-newkey", "ec", "-pkeyopt", "ec_paramgen_curve:prime256v1", "-nodes",
      "-subj", `/CN=${name}`, "-keyout", `${name}.key`, "-out", `${name}.csr`);
    openssl("x509", "-req", "-in", `${name}.csr`, "-CA", `${issuer}.pem`, "-CAkey", `${issuer}.key`,
      "-CAcreateserial", "-days", "1", "-extfile", `${name}.ext`, "-out", `${name}.pem`);
  }

  await issue("intermediate", "root", [
    "basicConstraints=critical,CA:TRUE", "keyUsage=critical,keyCertSign", "1.2.840.113635.100.6.2.1=ASN1:NULL",
  ]);
  await issue("leaf", "intermediate", [
    "basicConstraints=critical,CA:FALSE", "keyUsage=critical,digitalSignature", "1.2.840.113635.100.6.11.1=ASN1:NULL",
  ]);
  await issue("generic", "intermediate", ["basicConstraints=critical,CA:FALSE", "keyUsage=critical,digitalSignature"]);
  const cert = async (name) => new X509Certificate(await readFile(join(directory, `${name}.pem`)));
  const root = await cert("root");
  const chain = async (name) => Promise.all([name, "intermediate", "root"].map(async (entry) => (await cert(entry)).raw.toString("base64")));
  const leafKey = await readFile(join(directory, "leaf.key"));
  const header = { alg: "ES256", x5c: await chain("leaf") };
  const payload = { notificationType: "TEST", signedDate: Date.now() };
  const token = signedToken(header, payload, leafKey, "ieee-p1363");
  assert.deepEqual(await verifyAppleJws(token, root.fingerprint256), payload);

  if (process.env.KRIDA_TEST_WORKER_RUNTIME === "1") {
    const { Miniflare, convertV4MiniflareOptions } = await import("miniflare");
    const mf = new Miniflare(convertV4MiniflareOptions({
      compatibilityDate: "2026-11-01",
      compatibilityFlags: ["nodejs_compat"],
      modules: [
        { type: "ESModule", path: "entry.js", contents: `
          import { verifyAppleJws } from "./webhook-auth.js";
          export default { async fetch(request) {
            try {
              return Response.json(await verifyAppleJws(await request.text(), ${JSON.stringify(root.fingerprint256)}));
            } catch (error) {
              return new Response(String(error), { status: 401 });
            }
          } };
        ` },
        { type: "ESModule", path: "webhook-auth.js", contents: Buffer.from(authUrl.split(",")[1], "base64").toString() },
      ],
    }));
    t.after(() => mf.dispose());
    const valid = await mf.dispatchFetch("https://test.example", { method: "POST", body: token });
    assert.equal(valid.status, 200, await valid.clone().text());
    assert.deepEqual(await valid.json(), payload);
    const altered = await mf.dispatchFetch("https://test.example", {
      method: "POST",
      body: replacePayload(token, { ...payload, notificationType: "REFUND" }),
    });
    assert.equal(altered.status, 401);
  }

  await assert.rejects(verifyAppleJws(token), /certificate chain/);
  await assert.rejects(verifyAppleJws(replacePayload(token, { ...payload, notificationType: "REFUND" }), root.fingerprint256), /signature/);
  const expired = signedToken(header, { ...payload, signedDate: Date.now() - 86_400_000 }, leafKey, "ieee-p1363");
  await assert.rejects(verifyAppleJws(expired, root.fingerprint256), /certificate chain/);
  const generic = signedToken({ ...header, x5c: await chain("generic") }, payload,
    await readFile(join(directory, "generic.key")), "ieee-p1363");
  await assert.rejects(verifyAppleJws(generic, root.fingerprint256), /certificate chain/);
});

test("webhook routes reject unsigned traffic before reading purchase records", async () => {
  const request = (store, headers) => new Request(`https://relay.example/v1/plus/${store}`, { method: "POST", headers });
  const db = { prepare() { assert.fail("Unexpected database read"); } };
  for (const [store, body, headers] of [
    ["play-rtdn", {}, {}],
    ["play-rtdn", {}, { Authorization: "Bearer fake.token.signature" }],
    ["apple", { signedPayload: `${b64({ alg: "none" })}.${b64({ notificationType: "REFUND" })}.AA` }, {}],
  ]) {
    const req = request(store, headers);
    const env = { PLAY_RTDN_PUSH_EMAIL: "push@example.com", PLAY_RTDN_AUDIENCE: req.url };
    const response = await plus.routePlus(env, db, null, req, new URL(req.url).pathname, "POST", body);
    assert.equal(response.status, 401);
  }
});
