// Puts the built page into the built site: `web/dist/main/` (Indonesian) and `web/dist/en/play/`
// (English), which share one copy of the assets. Run after `npm run build` here and in web/.
import { cpSync, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const at = (path) => fileURLToPath(new URL(path, import.meta.url));
const built = at("../dist/");
const site = at("../../../web/dist/");
for (const [file, how] of [[`${built}index.html`, "npm run build"], [`${site}index.html`, "npm run build in web/"]]) {
  if (!existsSync(file)) throw new Error(`${file} is missing: run ${how} first`);
}

rmSync(`${site}main`, { recursive: true, force: true });
cpSync(built, `${site}main`, { recursive: true });

const page = readFileSync(`${built}index.html`, "utf8");
const english = page.replace('<html lang="id">', '<html lang="en">').replaceAll('"./assets/', '"../../main/assets/');
if (!english.includes('<html lang="en">') || !english.includes('"../../main/assets/') || english.includes('"./')) {
  throw new Error("index.html changed: the English page can't find its assets or language");
}
mkdirSync(`${site}en/play`, { recursive: true });
writeFileSync(`${site}en/play/index.html`, english);
console.log("Installed at web/dist/main/ and web/dist/en/play/");
