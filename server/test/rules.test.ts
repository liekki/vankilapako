import assert from "node:assert/strict";
import { test } from "node:test";
import { applyGuess, colorOf, parseCard, shuffledDeck } from "../src/rules.ts";
import { BLACK, RED, repeat } from "./helpers.ts";

test("a deck has 52 different cards, half of them red", () => {
  const deck = shuffledDeck();
  assert.equal(new Set(deck).size, 52);
  assert.equal(deck.filter((code) => colorOf(parseCard(code)) === "red").length, 26);
  assert.notDeepEqual(deck, shuffledDeck());
});

test("a correct guess extends the streak and a wrong one resets it", () => {
  const start = { position: 0, streak: 4, status: "playing" } as const;
  const right = applyGuess(start, [RED, BLACK, RED], "red");
  assert.deepEqual(right.progress, { position: 1, streak: 5, status: "playing" });
  const wrong = applyGuess(right.progress, [RED, BLACK, RED], "red");
  assert.equal(wrong.correct, false);
  assert.deepEqual(wrong.progress, { position: 2, streak: 0, status: "playing" });
});

test("ten in a row on the last card is an escape, not an empty deck", () => {
  const result = applyGuess({ position: 9, streak: 9, status: "playing" }, repeat(RED, 10), "red");
  assert.equal(result.progress.status, "escaped");
});

test("the deck runs out after the last card", () => {
  const result = applyGuess({ position: 1, streak: 1, status: "playing" }, [RED, RED], "red");
  assert.equal(result.progress.status, "out");
});

test("a finished game can't be played", () => {
  assert.throws(() => applyGuess({ position: 1, streak: 10, status: "escaped" }, [RED, RED], "red"));
});

test("invalid card codes are rejected", () => {
  for (const code of ["", "H", "1H", "QX"]) assert.throws(() => parseCard(code));
});
