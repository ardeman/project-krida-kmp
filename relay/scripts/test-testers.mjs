import { test } from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import ts from "typescript";

const source = await readFile(new URL("../src/testers.ts", import.meta.url), "utf8");
const compiled = ts.transpileModule(source, {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ES2022 },
}).outputText;
const testers = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}`);

test("a tester needs a name, an email and a password of 8 or more", () => {
  assert.equal(testers.cleanName("  Sari "), "Sari");
  assert.equal(testers.cleanContact("Sari@Example.com"), "sari@example.com");
  assert.equal(testers.cleanContact("not-an-email"), "");
  assert.equal(testers.cleanPassword("short"), "");
  assert.equal(testers.cleanPassword("long-enough"), "long-enough");
  assert.equal(testers.passwordsMatch("long-enough", "long-enough"), true);
  assert.equal(testers.passwordsMatch("long-enough", "other-pass"), false);
});

test("note ids stay in the unambiguous alphabet", () => {
  assert.match(testers.noteId(8), /^[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{8}$/);
  assert.match(testers.noteId(32), /^[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{32}$/);
});

test("the same password and salt hash the same way", async () => {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const hash = await testers.hashPassword("long-enough", salt);
  assert.equal(await testers.hashPassword("long-enough", salt), hash);
  assert.notEqual(await testers.hashPassword("other-pass", salt), hash);
});
