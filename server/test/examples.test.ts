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
