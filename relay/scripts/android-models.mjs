/** Writes src/android-models.ts from Google Play's supported-device list. */
import { mkdir, readFile, writeFile } from "node:fs/promises";
import { dirname } from "node:path";
import { fileURLToPath } from "node:url";

const source = "https://storage.googleapis.com/play_public/supported_devices.csv";
const csvPath = process.argv[2] ?? fileURLToPath(new URL("../../.tmp/supported_devices.csv", import.meta.url));
const outPath = fileURLToPath(new URL("../src/android-models.ts", import.meta.url));

function parseCsv(text) {
  const rows = [];
  let row = [], field = "", quoted = false;
  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (quoted) {
      if (ch === '"') {
        if (text[i + 1] === '"') { field += '"'; i++; }
        else quoted = false;
      } else field += ch;
    } else if (ch === '"') quoted = true;
    else if (ch === ",") { row.push(field); field = ""; }
    else if (ch === "\n") { row.push(field); rows.push(row); row = []; field = ""; }
    else if (ch !== "\r") field += ch;
  }
  if (field || row.length) { row.push(field); rows.push(row); }
  return rows;
}

function label(brand, name) {
  if (!brand) return name;
  const lower = name.toLowerCase(), maker = brand.toLowerCase();
  return lower.startsWith(maker) || lower.includes(maker) ? name : `${brand} ${name}`;
}

let bytes;
try {
  bytes = await readFile(csvPath);
} catch {
  const response = await fetch(source);
  if (!response.ok) throw new Error(`device list ${response.status}`);
  bytes = Buffer.from(await response.arrayBuffer());
  await mkdir(dirname(csvPath), { recursive: true });
  await writeFile(csvPath, bytes);
}
const text = bytes[0] === 0xff && bytes[1] === 0xfe ? bytes.subarray(2).toString("utf16le") : bytes.toString("utf8");
const rows = parseCsv(text);
if (rows[0]?.[0] !== "Retail Branding") throw new Error("unexpected device list header");

const names = new Map();
for (const row of rows.slice(1)) {
  if (row.length < 4) continue;
  const brand = row[0].trim(), name = row[1].trim(), device = row[2].trim(), model = row[3].trim();
  if (!name) continue;
  const shop = label(brand, name);
  for (const key of new Set([model, device])) {
    if (!key || key === shop) continue;
    const seen = names.get(key) ?? new Set();
    seen.add(shop);
    names.set(key, seen);
  }
}

const models = {};
for (const [key, shops] of [...names].sort(([a], [b]) => a.localeCompare(b))) {
  if (shops.size === 1) models[key] = [...shops][0];
}
const body = `/**
 * Android model and device codes as shop names, from Google Play's supported-device list
 * (relay/scripts/android-models.mjs). A code missing here, or shared by two phones, stays as the phone sent it.
 */
export const ANDROID_MODELS: Record<string, string> = JSON.parse(${JSON.stringify(JSON.stringify(models))});
`;
await writeFile(outPath, body);
console.log(`${Object.keys(models).length} names, ${names.size - Object.keys(models).length} ambiguous codes left out`);
