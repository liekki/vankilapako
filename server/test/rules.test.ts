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
  const deck = [RED, BLACK, ...repeat(RED, 10)];
  const right = applyGuess(start, deck, "red");
  assert.deepEqual(right.progress, { position: 1, streak: 5, status: "playing" });
  const wrong = applyGuess(right.progress, deck, "red");
  assert.equal(wrong.correct, false);
  assert.deepEqual(wrong.progress, { position: 2, streak: 0, status: "playing" });
});

test("ten in a row on the last card is an escape, not an empty deck", () => {
  const result = applyGuess({ position: 9, streak: 9, status: "playing" }, repeat(RED, 10), "red");
  assert.equal(result.progress.status, "escaped");
});

test("a wrong guess ends the day when fewer than ten cards are left", () => {
  const wrongWith = (cardsLeft: number) =>
    applyGuess({ position: 0, streak: 5, status: "playing" }, [BLACK, ...repeat(RED, cardsLeft)], "red").progress.status;
  assert.equal(wrongWith(10), "playing");
  assert.equal(wrongWith(9), "out");
  assert.equal(wrongWith(0), "out");
});

test("a streak that can still be completed goes on with few cards left", () => {
  const result = applyGuess({ position: 0, streak: 6, status: "playing" }, repeat(RED, 4), "red");
  assert.deepEqual(result.progress, { position: 1, streak: 7, status: "playing" });
});

test("a finished game can't be played", () => {
  assert.throws(() => applyGuess({ position: 1, streak: 10, status: "escaped" }, [RED, RED], "red"));
});

test("invalid card codes are rejected", () => {
  for (const code of ["", "H", "1H", "QX"]) assert.throws(() => parseCard(code));
});
