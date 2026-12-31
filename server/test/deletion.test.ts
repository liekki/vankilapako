import assert from "node:assert/strict";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { test } from "node:test";
import { startServer } from "./helpers.ts";

const contact = { name: "Aku & Co <x>", email: "aku@example.com" };
const PATHS = ["/tietosuoja", "/privacy", "/poista-tiedot", "/delete-data"];

test("deleting a player erases everything about them and nothing about cell mates", async () => {
  const folder = mkdtempSync(join(tmpdir(), "vankilapako-"));
  const path = join(folder, "game.db");
  const s = await startServer({ path });
  const db = new DatabaseSync(path);
  try {
    const [leaver, mate] = [await s.newPlayer(), await s.newPlayer()];
    const made = await s.call("POST", "/v1/blocks", { token: leaver, body: { name: "Aino" } });
    const { code } = made.body.block;
    await s.call("POST", "/v1/blocks/join", { token: mate, body: { code, name: "Onni" } });
    for (const token of [leaver, mate]) {
      await s.guess(token, 0, "red");
      await s.call("PUT", "/v1/push", { token, body: { platform: "android", token: `address-${token}` } });
    }

    const { status, body } = await s.call("DELETE", "/v1/player", { token: leaver });
    assert.deepEqual([status, body], [200, { deleted: true }]);
    assert.equal((await s.today(leaver)).status, 401);
    assert.equal((await s.call("DELETE", "/v1/player", { token: leaver })).status, 401);
    for (const table of ["players", "games", "guesses", "block_members", "push_addresses"]) {
      assert.equal(db.prepare(`SELECT COUNT(*) AS n FROM ${table}`).get()!.n, 1, table);
    }
    const { block } = (await s.call("GET", "/v1/block", { token: mate })).body;
    assert.deepEqual(block.members.map((m: { name: string }) => m.name), ["Onni"]);
    assert.equal((await s.today(mate)).body.nextIndex, 1);
    assert.deepEqual(db.prepare("PRAGMA foreign_key_check").all(), []);

    // The last member takes the block along.
    await s.call("DELETE", "/v1/player", { token: mate });
    assert.equal(db.prepare("SELECT COUNT(*) AS n FROM blocks").get()!.n, 0);
  } finally {
    db.close();
    await s.stop();
    rmSync(folder, { recursive: true });
  }
});

test("deleting needs a player", async () => {
  const s = await startServer();
  try {
    assert.equal((await s.call("DELETE", "/v1/player")).status, 401);
  } finally {
    await s.stop();
  }
});

test("the owner can delete a member by code and name", async () => {
  const { Store } = await import("../src/store.ts");
  const store = new Store({ path: ":memory:" });
  const token = store.createPlayer();
  const block = store.createBlock(store.findPlayer(token)!, "Aino");
  assert.ok(typeof block !== "string");
  assert.equal(store.deleteMember(block.code, "Onni"), false);
  assert.equal(store.deleteMember(block.code, "Aino"), true);
  assert.equal(store.findPlayer(token), null);
  store.close();
});

test("the privacy pages show the contact, escaped", async () => {
  const s = await startServer({ contact });
  try {
    for (const path of PATHS) {
      const res = await fetch(s.base + path);
      const html = await res.text();
      assert.equal(res.status, 200);
      assert.equal(res.headers.get("content-type"), "text/html; charset=utf-8");
      assert.ok(html.includes("Aku &#38; Co &#60;x&#62;"), path);
      assert.ok(!html.includes("@") && !html.includes("mailto:"), "the address is disguised");
      const shown = html.replace(/&#(\d+);/g, (_, code) => String.fromCodePoint(Number(code)));
      assert.ok(shown.includes('<a href="mailto:aku@example.com">aku@example.com</a>'), path);
      for (const [, link] of html.matchAll(/href="(\/[^"]*)"/g)) assert.ok(PATHS.includes(link!), link);
      assert.equal((await fetch(s.base + path, { method: "HEAD" })).status, 200);
      assert.equal((await fetch(s.base + path, { method: "POST" })).status, 404);
    }
  } finally {
    await s.stop();
  }
});

test("without a contact there are no privacy pages", async () => {
  const s = await startServer();
  try {
    for (const path of PATHS) assert.equal((await fetch(s.base + path)).status, 404);
  } finally {
    await s.stop();
  }
});
