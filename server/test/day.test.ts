import assert from "node:assert/strict";
import { test } from "node:test";
import { helsinkiDate, isoSeconds, nextMidnight } from "../src/day.ts";

const cases = [
  // [now, Helsinki date, next midnight]
  ["2026-12-30T21:59:59Z", "2026-12-30", "2026-12-30T22:00:00Z"],
  ["2026-12-30T22:00:00Z", "2026-12-31", "2026-12-31T22:00:00Z"],
  ["2026-07-01T20:59:59Z", "2026-07-01", "2026-07-01T21:00:00Z"],
  // Clocks go forward on 28 March 2027: a 23-hour day.
  ["2027-03-27T22:00:00Z", "2027-03-28", "2027-03-28T21:00:00Z"],
  // Clocks go back on 31 October 2027: a 25-hour day.
  ["2027-10-30T21:00:00Z", "2027-10-31", "2027-10-31T22:00:00Z"],
] as const;

for (const [now, date, midnight] of cases) {
  test(`Helsinki day at ${now}`, () => {
    assert.equal(helsinkiDate(new Date(now)), date);
    assert.equal(isoSeconds(nextMidnight(new Date(now))), midnight);
  });
}
