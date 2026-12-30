import assert from "node:assert/strict";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { test } from "node:test";
import { BLACK, NOW, RED, repeat, startServer, TODAY } from "./helpers.ts";

type Server = Awaited<ReturnType<typeof startServer>>;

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

serverTest("a new player starts with a full deck", {}, async (s) => {
  const { status, body } = await s.today(await s.newPlayer());
  assert.equal(status, 200);
  assert.equal(body.cardsLeft, 52);
  assert.equal(body.streak, 0);
  assert.equal(body.status, "playing");
  assert.equal(body.lastCard, null);
});

serverTest("each player gets a different deck, which stays the same all day", {}, async (s) => {
  const play = async () => {
    const token = await s.newPlayer();
    const cards = [];
    for (let i = 0; i < 9; i++) cards.push((await s.guess(token, i, "red")).body.card);
    const replay = [];
    for (let i = 0; i < 9; i++) replay.push((await s.guess(token, i, "red")).body.card);
    assert.deepEqual(replay, cards);
    return cards;
  };
  assert.notDeepEqual(await play(), await play());
});

serverTest("ten in a row escapes, counts it once, and locks the day", { deck: repeat(RED, 52) }, async (s) => {
  const token = await s.newPlayer();
  for (let i = 0; i < 10; i++) await s.guess(token, i, "red");
  await s.guess(token, 9, "red");
  const { body } = await s.today(token);
  assert.equal(body.status, "escaped");
  assert.equal(body.escapes, 1);
  const next = await s.guess(token, 10, "red");
  assert.equal(next.status, 409);
  assert.equal(next.body.error, "day_over");
});

serverTest("a repeated guess returns the first result, even with another colour", { deck: [RED, BLACK, ...repeat(RED, 10)] }, async (s) => {
  const token = await s.newPlayer();
  const first = await s.guess(token, 0, "red");
  const repeated = await s.guess(token, 0, "black");
  assert.deepEqual(repeated.body, first.body);
  assert.equal(repeated.body.state.streak, 1);
  assert.equal(repeated.body.state.nextIndex, 1);
});

serverTest("the guess that ended the day can be repeated", { deck: [BLACK, ...repeat(RED, 9)] }, async (s) => {
  const token = await s.newPlayer();
  const first = await s.guess(token, 0, "red");
  assert.equal(first.body.state.status, "out");
  assert.deepEqual(await s.guess(token, 0, "red"), first);
});

serverTest("simultaneous guesses for one card only play once", { deck: repeat(RED, 52) }, async (s) => {
  const token = await s.newPlayer();
  await s.today(token);
  await Promise.all(Array.from({ length: 12 }, () => s.guess(token, 0, "red")));
  const { body } = await s.today(token);
  assert.equal(body.nextIndex, 1);
  assert.equal(body.streak, 1);
});

serverTest("a guess ahead of the deck is refused", {}, async (s) => {
  const token = await s.newPlayer();
  const { status, body } = await s.guess(token, 5, "red");
  assert.equal(status, 409);
  assert.equal(body.error, "out_of_sync");
  assert.equal(body.state.nextIndex, 0);
});

test("midnight ends an unfinished game and starts a new one", async () => {
  let now = NOW;
  const s = await startServer({ now: () => now, deck: repeat(RED, 52) });
  try {
    const token = await s.newPlayer();
    await s.guess(token, 0, "red");
    now = new Date("2026-12-30T22:00:00Z");
    const stale = await s.guess(token, 1, "red");
    assert.equal(stale.status, 409);
    assert.equal(stale.body.error, "new_day");
    assert.equal(stale.body.state.date, "2026-12-31");
    assert.equal(stale.body.state.streak, 0);
    assert.equal(stale.body.state.cardsLeft, 52);
  } finally {
    await s.stop();
  }
});

test("a game survives a server restart", async () => {
  const dir = mkdtempSync(join(tmpdir(), "vankilapako-"));
  const path = join(dir, "test.db");
  try {
    const first = await startServer({ path });
    const token = await first.newPlayer();
    const played = await first.guess(token, 0, "red");
    await first.stop();
    const second = await startServer({ path });
    assert.deepEqual((await second.today(token)).body, played.body.state);
    await second.stop();
  } finally {
    rmSync(dir, { recursive: true });
  }
});

serverTest("responses never contain cards that haven't been played", { deck: [RED, "KC", "7D"] }, async (s) => {
  const token = await s.newPlayer();
  const texts = [
    (await s.today(token)).text,
    (await s.guess(token, 2, "red")).text,
    (await s.guess(token, 0, "red")).text,
  ];
  for (const text of texts) assert.doesNotMatch(text, /clubs|diamonds|"K"|"7"|KC|7D/);
});

serverTest("missing and unknown tokens are refused", {}, async (s) => {
  assert.equal((await s.call("GET", "/v1/today")).status, 401);
  assert.equal((await s.today("x".repeat(43))).status, 401);
  assert.equal((await s.guess("short", 0, "red")).status, 401);
});

serverTest("invalid guesses are refused", {}, async (s) => {
  const token = await s.newPlayer();
  const good = { date: TODAY, index: 0, color: "red" };
  const bad = ["", "nope", "null", { ...good, date: "today" }, { ...good, index: -1 }, { ...good, index: 0.5 },
    { ...good, index: "0" }, { ...good, color: "green" }, { ...good, padding: "x".repeat(2000) }];
  for (const body of bad) {
    assert.equal((await s.call("POST", "/v1/guess", { token, body })).status, 400, JSON.stringify(body));
  }
  assert.equal((await s.today(token)).body.nextIndex, 0);
});

serverTest("unknown routes return 404 and the health check works", {}, async (s) => {
  assert.equal((await s.call("GET", "/")).status, 404);
  assert.equal((await s.call("GET", "/healthz")).status, 200);
});

test("each player is limited to bursts of 20 requests, refilled at 5 per second", async () => {
  let time = 0;
  const s = await startServer({ clock: () => time });
  try {
    const token = await s.newPlayer();
    const other = await s.newPlayer();
    for (let i = 0; i < 20; i++) assert.equal((await s.today(token)).status, 200);
    assert.equal((await s.today(token)).status, 429);
    assert.equal((await s.today(other)).status, 200);
    time += 200;
    assert.equal((await s.today(token)).status, 200);
    assert.equal((await s.today(token)).status, 429);
  } finally {
    await s.stop();
  }
});

test("new players are limited per address, ignoring forged proxy entries", async () => {
  const s = await startServer({ clock: () => 0, trustProxy: true });
  try {
    const create = (forwarded: string) =>
      s.call("POST", "/v1/players", { headers: { "x-forwarded-for": forwarded } });
    for (let i = 0; i < 60; i++) assert.equal((await create(`10.0.0.${i}, 192.0.2.1`)).status, 201);
    assert.equal((await create("10.9.9.9, 192.0.2.1")).status, 429);
    assert.equal((await create("192.0.2.2")).status, 201);
  } finally {
    await s.stop();
  }
});
