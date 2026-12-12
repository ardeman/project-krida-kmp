import { test } from "node:test";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import ts from "typescript";

const source = await readFile(new URL("../src/testers.ts", import.meta.url), "utf8");
const compiled = ts.transpileModule(source, {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ES2022 },
}).outputText;
const testers = await import(`data:text/javascript;base64,${Buffer.from(compiled).toString("base64")}`);

test("a note needs a name, email, device and text", () => {
  const ok = testers.cleanReport({
    name: "  Sari ",
    contact: "Sari@Example.com",
    device: "android",
    summary: "Congklak stuck",
    detail: "The sow did not finish.",
  });
  assert.equal(ok.name, "Sari");
  assert.equal(ok.contact, "sari@example.com");
  assert.equal(ok.device, "android");
  assert.equal(testers.cleanReport({ name: "", contact: "a@b.co", device: "iphone", summary: "x", detail: "y" }).error, "bad_name");
  assert.equal(testers.cleanReport({ name: "Sari", contact: "not-an-email", device: "iphone", summary: "x", detail: "y" }).error, "bad_email");
  assert.equal(testers.cleanReport({ name: "Sari", contact: "a@b.co", device: "ipad", summary: "x", detail: "y" }).error, "bad_device");
  assert.equal(testers.cleanReport({ name: "Sari", contact: "a@b.co", device: "other", summary: "", detail: "y" }).error, "bad_summary");
  assert.equal(testers.cleanReport({ name: "Sari", contact: "a@b.co", device: "other", summary: "x", detail: "  " }).error, "bad_detail");
});

test("note ids are six unambiguous letters", () => {
  const id = testers.noteId();
  assert.match(id, /^[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{6}$/);
});
