// Real responses must match the example files that both apps decode in their own tests.
// After an intended API change, run `npm run update-examples`.
import assert from "node:assert/strict";
import { readFileSync, writeFileSync } from "node:fs";
import { test } from "node:test";
import { BLACK, RED, repeat, startServer } from "./helpers.ts";

const directory = new URL("../../shared/api-examples/", import.meta.url);

function check(name: string, body: unknown) {
  const file = new URL(`${name}.json`, directory);
  if (process.env.UPDATE_EXAMPLES) writeFileSync(file, JSON.stringify(body, null, 2) + "\n");
  assert.deepEqual(body, JSON.parse(readFileSync(file, "utf8")), name);
}

test("responses match the shared examples", async () => {
  const s = await startServer({ deck: [BLACK, ...repeat(RED, 51)] });
  const short = await startServer({ deck: [BLACK, ...repeat(RED, 9)] });
  try {
    const token = await s.newPlayer();
    check("today-new", (await s.today(token)).body);
    check("guess-wrong", (await s.guess(token, 0, "red")).body);
    check("guess-correct", (await s.guess(token, 1, "red")).body);
    check("today-playing", (await s.today(token)).body);
    check("error-out-of-sync", (await s.guess(token, 9, "red")).body);
    check("error-new-day", (await s.guess(token, 2, "red", "2026-12-29")).body);
    for (let i = 2; i < 10; i++) await s.guess(token, i, "red");
    check("guess-escaped", (await s.guess(token, 10, "red")).body);
    check("error-day-over", (await s.guess(token, 11, "red")).body);

    const other = await short.newPlayer();
    await short.guess(other, 0, "red");
    check("today-out", (await short.today(other)).body);
  } finally {
    await s.stop();
    await short.stop();
  }
});

test("cell block responses match the shared examples", async () => {
  const s = await startServer({
    deck: [...repeat(RED, 7), BLACK, ...repeat(RED, 10)],
    names: { blockName: () => "H1B", code: () => "K7M4XP" },
  });
  try {
    const call = (token: string, path: string, body: unknown) => s.call("POST", path, { token, body });
    const [aino, vaino, late] = [await s.newPlayer(), await s.newPlayer(), await s.newPlayer()];
    check("block-none", (await s.call("GET", "/v1/block", { token: aino })).body);
    await call(aino, "/v1/blocks", { name: "Aino" });
    check("block-check", (await s.call("GET", "/v1/blocks/K7M4XP", { token: vaino })).body);
    check("error-name-taken", (await call(vaino, "/v1/blocks/join", { code: "K7M4XP", name: "Aino" })).body);
    check("error-unknown-code", (await call(vaino, "/v1/blocks/join", { code: "222222", name: "Aino" })).body);
    check("error-already-in-block", (await call(aino, "/v1/blocks", { name: "Aino" })).body);

    const join = async (name: string) => {
      const token = await s.newPlayer();
      await call(token, "/v1/blocks/join", { code: "K7M4XP", name });
      return token;
    };
    const play = async (token: string, colors: string[]) => {
      for (const [i, color] of colors.entries()) await s.guess(token, i, color);
    };
    await play(aino, [...repeat("red", 7), "red", "black", "black"]);
    await call(vaino, "/v1/blocks/join", { code: "K7M4XP", name: "Väinö" });
    await play(await join("Eetu"), repeat("red", 4));
    await play(await join("Helmi"), [...repeat("red", 7), "black", "red", "red"]);
    check("block", (await s.call("GET", "/v1/block", { token: aino })).body);

    for (let i = 0; i < 16; i++) await join("Vanki" + "ABCDEFGHIJKLMNOP"[i]);
    check("error-block-full", (await call(late, "/v1/blocks/join", { code: "K7M4XP", name: "Late" })).body);
  } finally {
    await s.stop();
  }
});
