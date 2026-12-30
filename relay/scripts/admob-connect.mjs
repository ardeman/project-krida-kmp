/**
 * Connects the owner dashboard to AdMob, once: opens Google's sign-in, then stores the
 * read-only token as relay secrets. Nothing secret is printed or written to disk.
 * Usage: node relay/scripts/admob-connect.mjs <client_secret_….json>  (docs/online.md, "AdMob on the dashboard")
 */
import { execFile, spawn } from "node:child_process";
import { createHash, randomBytes } from "node:crypto";
import { readFileSync } from "node:fs";
import { createServer } from "node:http";
import { fileURLToPath } from "node:url";

const file = process.argv[2];
if (!file) {
  console.error("Usage: node relay/scripts/admob-connect.mjs <OAuth client JSON from Google Cloud>");
  process.exit(1);
}
const client = JSON.parse(readFileSync(file, "utf8")).installed;
if (!client?.client_id || !client.client_secret) {
  console.error("This is not a Desktop app OAuth client.");
  process.exit(1);
}

const state = randomBytes(24).toString("base64url");
const verifier = randomBytes(48).toString("base64url");
const server = createServer();
await new Promise((done) => server.listen(0, "127.0.0.1", done));
const redirect = `http://127.0.0.1:${server.address().port}`;
const link = "https://accounts.google.com/o/oauth2/v2/auth?" + new URLSearchParams({
  client_id: client.client_id, redirect_uri: redirect, response_type: "code",
  scope: "https://www.googleapis.com/auth/admob.readonly", access_type: "offline", prompt: "consent",
  state, code_challenge: createHash("sha256").update(verifier).digest("base64url"), code_challenge_method: "S256",
});
console.log("Sign in with the Google account that owns AdMob. If no browser opens, open this link:\n" + link);
execFile("open", [link], () => {});

const code = await new Promise((done, fail) => {
  server.on("request", (req, res) => {
    const query = new URL(req.url, redirect).searchParams;
    if (query.get("state") !== state) return res.writeHead(404).end();
    res.end("You can close this tab and go back to the terminal.");
    if (query.get("code")) done(query.get("code"));
    else fail(new Error(`Google answered: ${query.get("error")}`));
  });
});
server.close();
server.closeAllConnections();

const answer = await fetch("https://oauth2.googleapis.com/token", {
  method: "POST",
  body: new URLSearchParams({
    grant_type: "authorization_code", code, redirect_uri: redirect, code_verifier: verifier,
    client_id: client.client_id, client_secret: client.client_secret,
  }),
});
const token = await answer.json();
if (!token.refresh_token) throw new Error(`No token from Google: ${token.error ?? answer.status}`);

// Checked before storing, so a wrong account or a disabled API shows here and not as an empty dashboard.
const check = await fetch("https://admob.googleapis.com/v1/accounts", { headers: { authorization: `Bearer ${token.access_token}` } });
const accounts = await check.json();
if (!check.ok) throw new Error(`AdMob refused: ${accounts.error?.message ?? check.status}`);
if (!accounts.account?.some((a) => a.name === "accounts/pub-4887874546732768")) {
  throw new Error("This Google account does not own Krida's AdMob account. Run again with the right one.");
}

const wrangler = spawn("npx", ["wrangler", "secret", "bulk"], {
  cwd: fileURLToPath(new URL("..", import.meta.url)), stdio: ["pipe", "inherit", "inherit"],
});
wrangler.stdin.end(JSON.stringify({
  ADMOB_CLIENT_ID: client.client_id, ADMOB_CLIENT_SECRET: client.client_secret, ADMOB_REFRESH_TOKEN: token.refresh_token,
}));
wrangler.on("exit", (status) => {
  console.log(status === 0 ? "Connected. Reload the dashboard." : "Wrangler could not store the secrets.");
  process.exitCode = status ?? 1;
});
