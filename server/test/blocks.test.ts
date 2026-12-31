import assert from "node:assert/strict";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { DatabaseSync } from "node:sqlite";
import { test } from "node:test";
import { MAX_MEMBERS, parseCode, parseName, randomBlockName, randomCode } from "../src/blocks.ts";
import { BLACK, NOW, RED, repeat, startServer } from "./helpers.ts";

type Server = Awaited<ReturnType<typeof startServer>>;
type Seen = { name: string; you: boolean; status: string; bestStreak: number };

function serverTest(name: string, options: Parameters<typeof startServer>[0], run: (server: Server) => Promise<void>) {
  test(name, async () => {
    const server = await startServer(options);
    try {
      await run(server);
    } finally {
      await server.stop();
    }
  });
}

const create = (s: Server, token: string, name: string) => s.call("POST", "/v1/blocks", { token, body: { name } });
const enter = (s: Server, token: string, code: string, name: string) =>
  s.call("POST", "/v1/blocks/join", { token, body: { code, name } });
const view = async (s: Server, token: string) => (await s.call("GET", "/v1/block", { token })).body.block;
const leave = (s: Server, token: string) => s.call("POST", "/v1/block/leave", { token });

/** The day's first nine cards. */
async function cards(s: Server, token: string, date?: string) {
  const seen = [];
  for (let i = 0; i < 9; i++) seen.push((await s.guess(token, i, "red", date)).body.card);
  return seen;
}

test("names are one word of 2-8 Finnish letters", () => {
  assert.equal(parseName("MATTI"), "Matti");
  assert.equal(parseName("äijä"), "Äijä");
  assert.equal(parseName("A\u030Ake"), "Åke");
  assert.equal(parseName("Kahdeksa"), "Kahdeksa");
  for (const bad of ["A", "Yhdeksäns", "Eka Toka", "Aku1", "Aku!", " Aku", "Aku\n", "", "José", 7, null, undefined]) {
    assert.equal(parseName(bad), null, String(bad));
  }
});

test("codes forgive case, spaces and hyphens", () => {
  assert.equal(parseCode(" k7m-4xp "), "K7M4XP");
  for (const bad of ["K7M4X", "K7M4XPP", "K7M4XA", "K7M4X0", "", 5]) assert.equal(parseCode(bad), null, String(bad));
  for (let i = 0; i < 500; i++) {
    const code = randomCode();
    assert.equal(parseCode(code), code);
    assert.match(randomBlockName(false), /^[A-Z][1-9][A-Z]$/);
    assert.match(randomBlockName(true), /^[A-Z][1-9][0-9][A-Z]$/);
  }
});

serverTest("members share the deck, and others don't", {}, async (s) => {
  const [aino, vaino, other] = [await s.newPlayer(), await s.newPlayer(), await s.newPlayer()];
  await s.today(aino); // Both already have an untouched deck of their own.
  await s.today(vaino);
  assert.equal(await view(s, aino), null);
  const { status, body } = await create(s, aino, "aino");
  assert.equal(status, 201);
  const check = await s.call("GET", `/v1/blocks/${body.block.code.toLowerCase()}`, { token: vaino });
  assert.deepEqual(check.body, { name: body.block.name });
  const joined = await enter(s, vaino, body.block.code, "Väinö");
  assert.equal(joined.status, 200);
  assert.deepEqual(joined.body.block.members.map((m: Seen) => [m.name, m.you]), [["Väinö", true], ["Aino", false]]);
  const shared = await cards(s, aino);
  assert.deepEqual(await cards(s, vaino), shared);
  assert.notDeepEqual(await cards(s, other), shared);
});

test("someone who has guessed keeps their deck today and shares it from tomorrow", async () => {
  let now = NOW;
  const s = await startServer({ now: () => now });
  try {
    const [aino, vaino] = [await s.newPlayer(), await s.newPlayer()];
    const before = await cards(s, vaino);
    const { code } = (await create(s, aino, "Aino")).body.block;
    await enter(s, vaino, code, "Väinö");
    assert.equal((await s.today(vaino)).body.nextIndex, 9);
    assert.deepEqual(await cards(s, vaino), before);
    assert.notDeepEqual(await cards(s, aino), before);

    now = new Date(NOW.getTime() + 24 * 3_600_000);
    assert.deepEqual((await view(s, aino)).members.map((m: Seen) => m.status), ["not_started", "not_started"]);
    assert.deepEqual(await cards(s, vaino, "2026-12-31"), await cards(s, aino, "2026-12-31"));
  } finally {
    await s.stop();
  }
});

test("a creator who has guessed shares their deck with those who haven't", async () => {
  let now = NOW;
  const s = await startServer({ now: () => now });
  try {
    const [aino, vaino, helmi] = [await s.newPlayer(), await s.newPlayer(), await s.newPlayer()];
    const before = await cards(s, aino);
    const others = await cards(s, helmi);
    await s.today(vaino); // Väinö has an untouched deck of their own.
    const { block } = (await create(s, aino, "Aino")).body;
    assert.equal(block.members[0].status, "playing");
    assert.equal((await s.today(aino)).body.nextIndex, 9, "no second try");
    await enter(s, vaino, block.code, "Väinö");
    await enter(s, helmi, block.code, "Helmi");
    assert.deepEqual(await cards(s, vaino), before);
    assert.deepEqual(await cards(s, helmi), others, "Helmi had guessed too");

    now = new Date(NOW.getTime() + 24 * 3_600_000);
    const tomorrow = await cards(s, aino, "2026-12-31");
    assert.notDeepEqual(tomorrow, before);
    assert.deepEqual(await cards(s, vaino, "2026-12-31"), tomorrow);
  } finally {
    await s.stop();
  }
});

test("leaving keeps today's deck and gives an own one tomorrow", async () => {
  let now = NOW;
  const s = await startServer({ now: () => now });
  try {
    const [aino, vaino] = [await s.newPlayer(), await s.newPlayer()];
    const { code } = (await create(s, aino, "Aino")).body.block;
    await enter(s, vaino, code, "Väinö");
    await s.today(vaino);
    const left = await leave(s, vaino);
    assert.deepEqual([left.status, left.body], [200, { block: null }]);
    assert.equal(await view(s, vaino), null);
    assert.deepEqual((await view(s, aino)).members.map((m: Seen) => m.name), ["Aino"]);
    assert.deepEqual(await cards(s, vaino), await cards(s, aino));
    now = new Date(NOW.getTime() + 24 * 3_600_000);
    assert.notDeepEqual(await cards(s, vaino, "2026-12-31"), await cards(s, aino, "2026-12-31"));
    assert.equal((await leave(s, vaino)).status, 200, "leaving twice is harmless");
  } finally {
    await s.stop();
  }
});

test("the last one to leave wipes the block, and nobody's game", async () => {
  const directory = mkdtempSync(join(tmpdir(), "vankilapako-"));
  const path = join(directory, "game.db");
  const s = await startServer({ path });
  try {
    const [aino, vaino] = [await s.newPlayer(), await s.newPlayer()];
    const { code } = (await create(s, aino, "Aino")).body.block;
    await enter(s, vaino, code, "Väinö");
    await s.guess(aino, 0, "red");
    const db = new DatabaseSync(path);
    const count = (table: string) => Number(db.prepare(`SELECT COUNT(*) AS n FROM ${table}`).get()!.n);
    await leave(s, aino);
    assert.equal(count("blocks"), 1);
    assert.equal((await s.call("GET", `/v1/blocks/${code}`, { token: aino })).status, 200);
    await leave(s, vaino);
    assert.deepEqual(["blocks", "block_members", "block_decks"].map(count), [0, 0, 0]);
    db.close();
    assert.equal((await enter(s, vaino, code, "Väinö")).body.error, "unknown_code");
    assert.equal((await s.today(aino)).body.nextIndex, 1);
  } finally {
    await s.stop();
    rmSync(directory, { recursive: true });
  }
});

serverTest("shows how each cell mate is doing", { deck: [...repeat(RED, 3), BLACK, ...repeat(RED, 10)] }, async (s) => {
  const [idle, opened, playing, escaped, out] = await Promise.all(Array.from({ length: 5 }, s.newPlayer));
  const { code } = (await create(s, idle!, "Idle")).body.block;
  await enter(s, opened!, code, "Opened");
  await enter(s, playing!, code, "Playing");
  await enter(s, escaped!, code, "Escaped");
  await enter(s, out!, code, "Out");
  await s.today(opened!);
  for (let i = 0; i < 5; i++) await s.guess(playing!, i, "red");
  for (let i = 0; i < 14; i++) await s.guess(escaped!, i, "red");
  for (let i = 0; i < 5; i++) await s.guess(out!, i, i === 4 ? "black" : "red");
  const found = await s.call("GET", "/v1/block", { token: idle! });
  assert.deepEqual(
    found.body.block.members.map((m: Seen) => [m.name, m.status, m.bestStreak]),
    [
      ["Idle", "not_started", 0],
      ["Opened", "not_started", 0],
      ["Playing", "playing", 3],
      ["Escaped", "escaped", 10],
      ["Out", "out", 3],
    ],
  );
  assert.doesNotMatch(found.text, /suit|rank|card|player|"id"/i);
});

serverTest("refuses bad names, taken names, unknown codes and a second block", {}, async (s) => {
  const [aino, vaino] = [await s.newPlayer(), await s.newPlayer()];
  assert.equal((await create(s, aino, "Aino 1")).status, 400);
  assert.equal((await s.call("POST", "/v1/blocks", { token: aino, body: "nonsense" })).status, 400);
  assert.equal((await s.call("GET", "/v1/block")).status, 401);
  const { code } = (await create(s, aino, "Aino")).body.block;
  const taken = await enter(s, vaino, code, "AINO");
  assert.deepEqual([taken.status, taken.body.error], [409, "name_taken"]);
  for (const wrong of ["222222", "xx"]) {
    const unknown = await enter(s, vaino, wrong, "Väinö");
    assert.deepEqual([unknown.status, unknown.body.error], [404, "unknown_code"]);
    assert.equal((await s.call("GET", `/v1/blocks/${wrong}`, { token: vaino })).status, 404);
  }
  assert.equal((await enter(s, vaino, code, "V")).status, 400);
  const own = (await create(s, vaino, "Väinö")).body.block;
  assert.equal((await create(s, vaino, "Väinö")).body.error, "already_in_block");
  assert.equal((await enter(s, vaino, code, "Väinö")).body.error, "already_in_block");
  const repeated = await enter(s, vaino, own.code, "Toinen");
  assert.deepEqual([repeated.status, repeated.body.block], [200, own]);
});

serverTest("a block has room for twenty", {}, async (s) => {
  const { code } = (await create(s, await s.newPlayer(), "Eka")).body.block;
  const letters = "ABCDEFGHIJKLMNOPQRST";
  for (let i = 1; i < MAX_MEMBERS; i++) {
    assert.equal((await enter(s, await s.newPlayer(), code, `Vanki${letters[i]}`)).status, 200);
  }
  const late = await s.newPlayer();
  assert.equal((await enter(s, late, code, "Myöhäs")).body.error, "block_full");
  const check = await s.call("GET", `/v1/blocks/${code}`, { token: late });
  assert.deepEqual([check.status, check.body.error], [409, "block_full"]);
});

test("picks another name and code when one is in use", async () => {
  const names = ["H1B", "H1B", "K2C"];
  const codes = ["K7M4XP", "K7M4XP", "222222"];
  const s = await startServer({ names: { blockName: () => names.shift()!, code: () => codes.shift()! } });
  try {
    await create(s, await s.newPlayer(), "Aino");
    const { block } = (await create(s, await s.newPlayer(), "Aino")).body;
    assert.deepEqual([block.name, block.code], ["K2C", "222222"]);
  } finally {
    await s.stop();
  }
});

test("limits code guesses by address, even with new players", async () => {
  const s = await startServer({ clock: () => 0 });
  try {
    const statuses = [];
    for (let i = 0; i < 31; i++) {
      const token = await s.newPlayer();
      statuses.push((await s.call("GET", "/v1/blocks/222222", { token })).status);
    }
    assert.deepEqual(statuses, [...Array(30).fill(404), 429]);
    assert.equal((await enter(s, await s.newPlayer(), "222222", "Aino")).status, 429);
  } finally {
    await s.stop();
  }
});
